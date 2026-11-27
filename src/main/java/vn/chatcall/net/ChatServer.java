package vn.chatcall.net;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.crypto.SecretKey;
import vn.chatcall.util.Filenames;

/** Server phòng chat/gọi thoại, mỗi kết nối do một virtual thread phục vụ. */
public final class ChatServer implements AutoCloseable {
    private static final int MAX_CLIENTS = 50;
    private static final byte[] POISON = new byte[0];

    private final int requestedPort;
    private final String password;
    private final String roomName;
    private final Set<ClientHandler> clients = ConcurrentHashMap.newKeySet();
    private final Map<String, ClientHandler> fileOwners = new ConcurrentHashMap<>();
    private volatile boolean running;
    private ServerSocket serverSocket;

    public ChatServer(int port, String password, String roomName) {
        this.requestedPort = port;
        this.password = password == null ? "" : password;
        this.roomName = sanitizeName(roomName);
    }

    public synchronized void start() throws IOException {
        if (running) {
            return;
        }
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(requestedPort));
        serverSocket = socket;
        running = true;
        Thread.ofVirtual().name("chatcall-accept").start(this::acceptLoop);
    }

    public int port() {
        ServerSocket socket = serverSocket;
        return socket == null ? requestedPort : socket.getLocalPort();
    }

    public String roomName() {
        return roomName;
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = serverSocket.accept();
                Thread.ofVirtual().name("chatcall-handshake").start(() -> handle(socket));
            } catch (IOException e) {
                if (running) {
                    System.err.println("Lỗi chấp nhận kết nối: " + e.getMessage());
                }
            }
        }
    }

    private void handle(Socket socket) {
        Wire wire = null;
        ClientHandler handler = null;
        try {
            wire = new Wire(socket);
            wire.setReadTimeout(10_000);
            boolean authRequired = !password.isBlank();
            byte[] salt = RoomCrypto.randomBytes(RoomCrypto.SALT_BYTES);
            wire.writeFrame(Frames.hello(authRequired, salt));

            Frame frame = wire.read();
            if (frame.type() != Protocol.JOIN) {
                wire.writeFrame(Frames.text(Protocol.ERROR, "Cần gửi yêu cầu tham gia."));
                return;
            }
            Frames.Join join = Frames.parseJoin(frame.payload());
            String requestedName = sanitizeName(join.name());

            if (clients.size() >= MAX_CLIENTS) {
                wire.writeFrame(Frames.text(Protocol.ERROR, "Phòng đã đủ người."));
                return;
            }

            SecretKey outKey = null;
            SecretKey inKey = null;
            if (authRequired) {
                if (join.verifier().length != RoomCrypto.VERIFIER_BYTES) {
                    wire.writeFrame(Frames.text(Protocol.ERROR, "Sai mã phòng."));
                    return;
                }
                byte[] base = RoomCrypto.baseKey(password, salt, join.connId());
                byte[] expected = RoomCrypto.verifier(base);
                if (!MessageDigest.isEqual(expected, join.verifier())) {
                    wire.writeFrame(Frames.text(Protocol.ERROR, "Sai mã phòng."));
                    return;
                }
                outKey = RoomCrypto.directionKey(base, "s2c");
                inKey = RoomCrypto.directionKey(base, "c2s");
            } else if (join.verifier().length != 0) {
                wire.writeFrame(Frames.text(Protocol.ERROR,
                        "Phòng này không đặt mã. Hãy xóa mã phòng để tham gia."));
                return;
            }

            synchronized (this) {
                String assigned = uniqueName(requestedName);
                wire.writeFrame(Frames.authOk(roomName, assigned));
                if (authRequired) {
                    wire.enableEncryption(outKey, inKey);
                }
                handler = new ClientHandler(wire, assigned);
                clients.add(handler);
            }
            wire.setReadTimeout(0);
            handler.start();
            broadcastUsers();
            broadcast(Frames.system(handler.name + " đã tham gia phòng.", System.currentTimeMillis()),
                    true, null);
        } catch (Exception e) {
            if (handler != null) {
                handler.close();
            } else if (wire != null) {
                try {
                    wire.close();
                } catch (IOException ignored) {
                    // Đóng kết nối handshake lỗi.
                }
            }
        } finally {
            if (handler == null && wire != null) {
                try {
                    wire.close();
                } catch (IOException ignored) {
                    // Đảm bảo socket bị từ chối không bị treo.
                }
            }
        }
    }

    private void broadcastUsers() {
        List<String> names = clients.stream().map(client -> client.name).sorted().toList();
        broadcast(Frames.users(names), true, null);
    }

    private void broadcast(byte[] frame, boolean reliable, ClientHandler except) {
        for (ClientHandler client : clients) {
            if (client != except) {
                client.send(frame, reliable);
            }
        }
    }

    private String uniqueName(String base) {
        String candidate = base;
        int suffix = 2;
        while (true) {
            boolean used = false;
            for (ClientHandler client : clients) {
                if (client.name.equalsIgnoreCase(candidate)) {
                    used = true;
                    break;
                }
            }
            if (!used) {
                return candidate;
            }
            String tail = " (" + suffix++ + ")";
            candidate = base.substring(0, Math.min(base.length(),
                    Protocol.MAX_NAME_CHARS - tail.length())) + tail;
        }
    }

    private static String sanitizeName(String raw) {
        String name = raw == null ? "" : raw.replaceAll("[\\p{Cntrl}]", "").trim();
        if (name.isEmpty()) {
            return "Khách";
        }
        return name.length() > Protocol.MAX_NAME_CHARS
                ? name.substring(0, Protocol.MAX_NAME_CHARS) : name;
    }

    @Override
    public void close() {
        running = false;
        ServerSocket socket = serverSocket;
        serverSocket = null;
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Đang đóng server.
            }
        }
        for (ClientHandler client : List.copyOf(clients)) {
            client.close();
        }
        clients.clear();
    }

    /** Một kết nối đã xác thực, có hàng đợi gửi riêng để client chậm không chặn cả phòng. */
    private final class ClientHandler {
        private final Wire wire;
        private final String name;
        private final ArrayBlockingQueue<byte[]> outbox = new ArrayBlockingQueue<>(128);
        private volatile boolean closed;
        private volatile boolean started;
        private Thread writer;

        ClientHandler(Wire wire, String name) {
            this.wire = wire;
            this.name = name;
        }

        void start() {
            started = true;
            writer = Thread.ofVirtual().name("chatcall-send-" + name).start(this::writeLoop);
            Thread.ofVirtual().name("chatcall-recv-" + name).start(this::readLoop);
        }

        boolean send(byte[] frame, boolean reliable) {
            if (closed) {
                return false;
            }
            try {
                return reliable
                        ? outbox.offer(frame, 5, TimeUnit.SECONDS)
                        : outbox.offer(frame);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        private void writeLoop() {
            try {
                while (!closed) {
                    byte[] frame = outbox.take();
                    if (frame == POISON) {
                        break;
                    }
                    wire.writeFrame(frame);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                close();
            }
        }

        private void readLoop() {
            try {
                while (!closed) {
                    handleFrame(wire.read());
                }
            } catch (IOException | RuntimeException e) {
                // Client đóng hoặc gửi dữ liệu sai: kết thúc kết nối này.
            } finally {
                close();
            }
        }

        private void handleFrame(Frame frame) throws IOException {
            switch (frame.type()) {
                case Protocol.CHAT -> {
                    String text = Frames.parseChatFromClient(frame.payload());
                    if (text.isBlank() || text.length() > Protocol.MAX_CHAT_CHARS) {
                        return;
                    }
                    broadcast(Frames.chat(name, text, System.currentTimeMillis()), true, null);
                }
                case Protocol.VOICE -> {
                    byte[] pcm = frame.payload();
                    if (pcm.length == 0 || pcm.length > Protocol.MAX_VOICE_BYTES) {
                        return;
                    }
                    broadcast(Frames.voice(name, pcm), false, this);
                }
                case Protocol.PING -> send(Frames.number(Protocol.PONG,
                        Frames.parseNumber(frame.payload())), false);
                case Protocol.FILE_META -> {
                    Frames.FileMetaFromSender meta = Frames.parseFileMetaFromSender(frame.payload());
                    if (meta.id().length() != 16 || meta.size() < 0
                            || meta.size() > Protocol.MAX_FILE_SIZE || meta.name().isBlank()) {
                        return;
                    }
                    String safeName = Filenames.safe(meta.name());
                    fileOwners.put(meta.id(), this);
                    broadcast(Frames.fileMeta(name, meta.id(), safeName, meta.size()), true, this);
                }
                case Protocol.FILE_CHUNK -> {
                    Frames.FileChunk chunk = Frames.parseFileChunk(frame.payload());
                    if (fileOwners.get(chunk.id()) != this) {
                        return;
                    }
                    broadcast(Frames.fileChunk(chunk.id(), chunk.data()), true, this);
                }
                case Protocol.FILE_END -> {
                    Frames.FileEnd end = Frames.parseFileEnd(frame.payload());
                    if (fileOwners.get(end.id()) != this || end.sha256().length() != 64) {
                        return;
                    }
                    broadcast(Frames.fileEnd(end.id(), end.sha256()), true, this);
                }
                case Protocol.FILE_ACK -> {
                    Frames.FileAckFromReceiver ack = Frames.parseFileAckFromReceiver(frame.payload());
                    ClientHandler owner = fileOwners.get(ack.id());
                    if (owner != null && !owner.closed) {
                        owner.send(Frames.fileAck(ack.id(), name, ack.ok(), ack.message()), true);
                    }
                }
                default -> {
                    // Bỏ qua loại frame không hỗ trợ.
                }
            }
        }

        void close() {
            if (closed) {
                return;
            }
            closed = true;
            clients.remove(this);
            outbox.clear();
            outbox.offer(POISON);
            if (writer != null) {
                writer.interrupt();
            }
            try {
                wire.close();
            } catch (IOException ignored) {
                // Đang đóng kết nối.
            }
            if (started && running) {
                fileOwners.values().removeIf(owner -> owner == this);
                broadcastUsers();
                broadcast(Frames.system(name + " đã rời phòng.", System.currentTimeMillis()),
                        true, null);
            }
        }
    }
}
