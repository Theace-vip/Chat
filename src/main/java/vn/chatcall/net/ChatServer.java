package vn.chatcall.net;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import javax.crypto.SecretKey;
import vn.chatcall.util.Filenames;
import vn.chatcall.util.TransferLog;

/**
 * Server phòng chat/gọi thoại, mỗi kết nối do một virtual thread phục vụ.
 *
 * <p>Xác thực phòng bằng SRP-6a: mã phòng không rời máy khách và transcript
 * không cho phép dò mã ngoại tuyến. Sau xác thực, mọi frame đi qua AES-256-GCM.
 * Số lần nhập sai bị giới hạn theo địa chỉ IP để chặn dò mã trực tuyến.</p>
 *
 * <p>Khi chuyển tiếp tệp, server dùng hàng đợi có chặn: nếu một máy nhận không
 * theo kịp, kết nối đó bị đóng và bên gửi được báo ngay, thay vì âm thầm bỏ
 * chunk khiến tệp bị hỏng.</p>
 */
public final class ChatServer implements AutoCloseable {
    private static final byte[] POISON = new byte[0];
    private static final int OUTBOX_FRAMES = 256;
    private static final long RELIABLE_TIMEOUT_MS = 5_000;
    private static final int MAX_AUTH_FAILURES = 5;
    private static final long AUTH_BLOCK_MS = 60_000;

    private final int requestedPort;
    private final String password;
    private final String roomName;
    private final Set<ClientHandler> clients = ConcurrentHashMap.newKeySet();
    private final Map<String, ClientHandler> fileOwners = new ConcurrentHashMap<>();
    private final Map<String, Attempts> authAttempts = new ConcurrentHashMap<>();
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
        String remote = socket.getInetAddress() == null
                ? "?" : socket.getInetAddress().getHostAddress();
        try {
            wire = new Wire(socket);
            wire.setReadTimeout(15_000);
            boolean authRequired = !password.isBlank();
            wire.writeFrame(Frames.hello(authRequired));

            if (authRequired && blocked(remote)) {
                wire.writeFrame(Frames.text(Protocol.ERROR,
                        "Quá nhiều lần nhập sai. Hãy chờ khoảng một phút."));
                return;
            }

            Frame joinFrame = wire.read();
            if (joinFrame.type() != Protocol.JOIN) {
                wire.writeFrame(Frames.text(Protocol.ERROR, "Cần gửi yêu cầu tham gia."));
                return;
            }
            Frames.Join join = Frames.parseJoin(joinFrame.payload());
            String requestedName = sanitizeName(join.name());

            if (clients.size() >= Protocol.MAX_CLIENTS) {
                wire.writeFrame(Frames.text(Protocol.ERROR, "Phòng đã đủ người."));
                return;
            }

            SecretKey[] keys = null;
            byte[] evidence = new byte[0];
            if (authRequired) {
                Srp.Server srp = new Srp.Server(password, RoomCrypto.randomBytes(RoomCrypto.SALT_BYTES));
                wire.writeFrame(Frames.challenge(srp.salt(), Srp.minimal(srp.publicValue())));
                Frame proofFrame = wire.read();
                if (proofFrame.type() != Protocol.PROOF) {
                    wire.writeFrame(Frames.text(Protocol.ERROR, "Thiếu bước xác thực."));
                    fail(remote);
                    return;
                }
                java.math.BigInteger clientPublic;
                try {
                    clientPublic = new java.math.BigInteger(1, join.clientPublic());
                } catch (RuntimeException e) {
                    wire.writeFrame(Frames.text(Protocol.ERROR, "Tham số xác thực không hợp lệ."));
                    fail(remote);
                    return;
                }
                if (!srp.verify(clientPublic, Frames.parseProof(proofFrame.payload()))) {
                    wire.writeFrame(Frames.text(Protocol.ERROR, "Sai mã phòng."));
                    fail(remote);
                    return;
                }
                keys = RoomCrypto.serverKeys(srp.sessionKey());
                evidence = srp.evidence();
                clear(remote);
            } else if (join.clientPublic().length != 0) {
                wire.writeFrame(Frames.text(Protocol.ERROR,
                        "Phòng này không đặt mã. Hãy xóa mã phòng để tham gia."));
                return;
            }

            synchronized (this) {
                String assigned = uniqueName(requestedName);
                wire.writeFrame(Frames.authOk(roomName, assigned, evidence));
                if (keys != null) {
                    wire.enableEncryption(keys[0], keys[1]);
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
            // Chỉ tính là nhập sai khi đã qua bước kiểm chứng; lỗi mạng giữa chừng
            // không được làm khoá người dùng thật.
            if (handler != null) {
                handler.close();
            }
        } finally {
            if (handler == null && wire != null) {
                try {
                    wire.close();
                } catch (IOException ignored) {
                    // Đóng kết nối handshake lỗi.
                }
            }
        }
    }

    private boolean blocked(String remote) {
        Attempts attempts = authAttempts.get(remote);
        if (attempts == null) {
            return false;
        }
        synchronized (attempts) {
            if (attempts.blockedUntil <= System.currentTimeMillis()) {
                if (attempts.failures >= MAX_AUTH_FAILURES) {
                    authAttempts.remove(remote);
                }
                return false;
            }
            return true;
        }
    }

    private void fail(String remote) {
        Attempts attempts = authAttempts.computeIfAbsent(remote, key -> new Attempts());
        synchronized (attempts) {
            attempts.failures++;
            if (attempts.failures >= MAX_AUTH_FAILURES) {
                attempts.blockedUntil = System.currentTimeMillis() + AUTH_BLOCK_MS;
                attempts.failures = 0;
            }
        }
    }

    private void clear(String remote) {
        authAttempts.remove(remote);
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

    /**
     * Chuyển tiếp dữ liệu tệp: máy nào không nhận kịp sẽ bị đóng để không có tệp
     * thiếu chunk mà vẫn tưởng là nhận đủ. Trả về số máy bị ngắt.
     */
    private int relayFileFrame(byte[] frame, ClientHandler except) {
        int dropped = 0;
        for (ClientHandler client : clients) {
            if (client != except && !client.send(frame, true)) {
                client.close();
                dropped++;
            }
        }
        return dropped;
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

    /** Đếm số lần nhập sai mã phòng của một địa chỉ. */
    private static final class Attempts {
        int failures;
        long blockedUntil;
    }

    /** Một kết nối đã xác thực, có hàng đợi gửi riêng để client chậm không chặn cả phòng. */
    private final class ClientHandler {
        private final Wire wire;
        private final String name;
        private final ArrayBlockingQueue<byte[]> outbox = new ArrayBlockingQueue<>(OUTBOX_FRAMES);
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
                        ? outbox.offer(frame, RELIABLE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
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
                    int dropped = relayFileFrame(
                            Frames.fileMeta(name, meta.id(), safeName, meta.size()), this);
                    reportDropped(meta.id(), safeName, dropped);
                }
                case Protocol.FILE_CHUNK -> {
                    Frames.FileChunk chunk = Frames.parseFileChunk(frame.payload());
                    if (fileOwners.get(chunk.id()) != this) {
                        return;
                    }
                    int dropped = relayFileFrame(
                            Frames.fileChunk(chunk.id(), chunk.seq(), chunk.data()), this);
                    reportDropped(chunk.id(), null, dropped);
                }
                case Protocol.FILE_END -> {
                    Frames.FileEnd end = Frames.parseFileEnd(frame.payload());
                    if (fileOwners.get(end.id()) != this || end.sha256().length() != 64) {
                        return;
                    }
                    int dropped = relayFileFrame(Frames.fileEnd(end.id(), end.sha256()), this);
                    reportDropped(end.id(), null, dropped);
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

        /** Báo bên gửi biết có máy bị ngắt giữa lúc nhận tệp. */
        private void reportDropped(String fileId, String fileName, int dropped) {
            if (dropped <= 0) {
                return;
            }
            TransferLog.record(TransferLog.RELAY, name, fileName == null ? fileId : fileName,
                    0, 0, 0, "n/a", TransferLog.FAILED,
                    dropped + " máy nhận không theo kịp tốc độ và đã bị ngắt", wire.isEncrypted());
            send(Frames.system("Đã ngắt " + dropped
                    + " máy nhận không theo kịp tốc độ truyền tệp; họ cần tham gia lại.",
                    System.currentTimeMillis()), true);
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
