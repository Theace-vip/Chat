package vn.chatcall.net;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKey;
import vn.chatcall.util.Filenames;
import vn.chatcall.util.TransferLog;

/**
 * Client tham gia một phòng chat/gọi thoại.
 *
 * <p>Xác thực bằng SRP-6a nên mã phòng không đi qua mạng và không thể dò ngoại
 * tuyến từ transcript. Sau khi hai bên xác thực lẫn nhau, toàn bộ frame được
 * mã hóa AES-256-GCM.</p>
 *
 * <p>Tệp nhận được ghi ra tệp tạm, kiểm tra đủ số byte, đúng thứ tự chunk và
 * SHA-256 rồi mới đổi tên. Mọi sự cố truyền tệp được ghi vào
 * {@link TransferLog}.</p>
 */
public final class ChatClient implements AutoCloseable {

    public interface Listener {
        default void onChat(String sender, String text, long time) {
        }

        default void onSystem(String text, long time) {
        }

        default void onUsers(List<String> users) {
        }

        default void onVoice(String sender, byte[] pcm) {
        }

        default void onLatency(long millis) {
        }

        default void onFileStart(String sender, String name, long size) {
        }

        default void onFile(String sender, String name, boolean ok, Path path, String message) {
        }

        default void onFileSent(String name, long size) {
        }

        default void onFileAck(String receiver, String name, boolean ok, String message) {
        }

        default void onDisconnected(String reason) {
        }
    }

    private final String host;
    private final int port;
    private final String requestedName;
    private final String password;
    private final Path downloadDir;
    private final Path logFile;
    private final Listener listener;
    private final Map<String, Incoming> incoming = new ConcurrentHashMap<>();
    private final Map<String, String> sentNames = new ConcurrentHashMap<>();

    private Wire wire;
    private volatile boolean closed;
    private volatile boolean encrypted;
    private volatile String roomName = "";
    private volatile String name = "";
    private Thread readerThread;
    private Thread pingThread;

    public ChatClient(String host, int port, String name, String password,
            Path downloadDir, Listener listener) {
        this(host, port, name, password, downloadDir, listener, TransferLog.defaultPath());
    }

    public ChatClient(String host, int port, String name, String password,
            Path downloadDir, Listener listener, Path logFile) {
        this.host = host;
        this.port = port;
        this.requestedName = name == null ? "" : name.trim();
        this.password = password == null ? "" : password;
        this.downloadDir = downloadDir == null ? Paths.get("received") : downloadDir;
        this.listener = Objects.requireNonNull(listener);
        this.logFile = logFile;
    }

    public void connect() throws IOException {
        if (wire != null) {
            throw new IllegalStateException("Client đã kết nối.");
        }
        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), 10_000);
            socket.setSoTimeout(20_000);
            Wire connection = new Wire(socket);

            Frame helloFrame = connection.read();
            if (helloFrame.type() != Protocol.HELLO) {
                throw new IOException("Phản hồi mở kết nối không hợp lệ.");
            }
            Frames.Hello hello = Frames.parseHello(helloFrame.payload());
            if (hello.version() != Protocol.VERSION) {
                throw new IOException("Phiên bản chương trình không khớp.");
            }
            if (hello.authRequired() && password.isBlank()) {
                throw new IOException("Phòng này yêu cầu mã phòng.");
            }
            if (!hello.authRequired() && !password.isBlank()) {
                throw new IOException("Phòng này không đặt mã. Hãy xóa mã phòng để tham gia.");
            }

            byte[] sessionKey = null;
            Srp.Client srp = null;
            if (hello.authRequired()) {
                srp = new Srp.Client(password);
                connection.writeFrame(Frames.join(requestedName,
                        Srp.minimal(srp.publicValue())));
                Frame challengeFrame = connection.read();
                if (challengeFrame.type() == Protocol.ERROR) {
                    throw new IOException(Frames.parseText(challengeFrame.payload()));
                }
                if (challengeFrame.type() != Protocol.CHALLENGE) {
                    throw new IOException("Máy chủ không gửi tham số xác thực.");
                }
                Frames.Challenge challenge = Frames.parseChallenge(challengeFrame.payload());
                byte[] proof = srp.proof(challenge.salt(),
                        new BigInteger(1, challenge.serverPublic()));
                connection.writeFrame(Frames.proof(proof));
                sessionKey = srp.sessionKey();
            } else {
                connection.writeFrame(Frames.join(requestedName, new byte[0]));
            }

            Frame reply = connection.read();
            if (reply.type() == Protocol.ERROR) {
                throw new IOException(Frames.parseText(reply.payload()));
            }
            if (reply.type() != Protocol.AUTH_OK) {
                throw new IOException("Máy chủ từ chối kết nối.");
            }
            Frames.AuthOk authOk = Frames.parseAuthOk(reply.payload());
            if (srp != null && sessionKey != null) {
                if (!srp.verifyServer(authOk.serverEvidence())) {
                    throw new IOException("Máy chủ không chứng minh được mã phòng. Kết nối bị hủy.");
                }
                SecretKey[] keys = RoomCrypto.clientKeys(sessionKey);
                connection.enableEncryption(keys[0], keys[1]);
                encrypted = true;
            }
            socket.setSoTimeout(0);
            this.roomName = authOk.roomName();
            this.name = authOk.name();
            this.wire = connection;

            readerThread = Thread.ofVirtual().name("chatcall-reader").start(this::readLoop);
            pingThread = Thread.ofVirtual().name("chatcall-ping").start(this::pingLoop);
        } catch (GeneralSecurityException e) {
            closeSocket(socket);
            throw new IOException("Không tạo được khóa mã hóa.", e);
        } catch (IOException e) {
            closeSocket(socket);
            throw e;
        } catch (RuntimeException e) {
            closeSocket(socket);
            throw new IOException("Không thể kết nối: " + e.getMessage(), e);
        }
    }

    public String roomName() {
        return roomName;
    }

    public String name() {
        return name;
    }

    public boolean isEncrypted() {
        return encrypted;
    }

    public void sendChat(String text) throws IOException {
        ensureOpen();
        String clean = text == null ? "" : text.strip();
        if (clean.isEmpty()) {
            return;
        }
        if (clean.length() > Protocol.MAX_CHAT_CHARS) {
            throw new IOException("Tin nhắn tối đa " + Protocol.MAX_CHAT_CHARS + " ký tự.");
        }
        wire.writeFrame(Frames.chatFromClient(clean));
    }

    public void sendVoice(byte[] pcm) {
        if (closed || pcm == null || pcm.length == 0
                || pcm.length > Protocol.MAX_VOICE_BYTES) {
            return;
        }
        try {
            wire.write(Protocol.VOICE, pcm);
        } catch (IOException e) {
            fail(e);
        }
    }

    public void sendFile(Path file) throws IOException {
        ensureOpen();
        long size = Files.size(file);
        if (size > Protocol.MAX_FILE_SIZE) {
            throw new IOException("Tệp vượt quá giới hạn 2 GB.");
        }
        String fileName = Filenames.safe(file.getFileName().toString());
        String fileId = HexFormat.of().formatHex(RoomCrypto.randomBytes(8));
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("Máy không hỗ trợ SHA-256.", e);
        }

        long startedAt = System.nanoTime();
        long sent = 0;
        sentNames.put(fileId, fileName);
        try {
            wire.writeFrame(Frames.fileMetaFromSender(fileId, fileName, size));
            long seq = 0;
            byte[] buffer = new byte[Protocol.CHUNK_SIZE];
            try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
                int read;
                while ((read = in.read(buffer)) > 0) {
                    digest.update(buffer, 0, read);
                    wire.writeFrame(Frames.fileChunk(fileId, seq++, buffer, 0, read));
                    sent += read;
                }
            }
            if (sent != size) {
                throw new IOException("Tệp đã thay đổi trong khi gửi.");
            }
            wire.writeFrame(Frames.fileEnd(fileId, HexFormat.of().formatHex(digest.digest())));
        } catch (IOException e) {
            TransferLog.append(logFile, TransferLog.SEND, name, fileName, size, sent,
                    elapsed(startedAt), "n/a", TransferLog.FAILED, describe(e), encrypted);
            throw e;
        }
        TransferLog.append(logFile, TransferLog.SEND, name, fileName, size, sent,
                elapsed(startedAt), "computed", TransferLog.OK,
                "đã gửi đủ byte cho máy chủ", encrypted);
        listener.onFileSent(fileName, size);
    }

    private static long elapsed(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000L;
    }

    private static String describe(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    private void ensureOpen() throws IOException {
        if (closed || wire == null) {
            throw new IOException("Chưa kết nối tới phòng.");
        }
    }

    private static void closeSocket(Socket socket) {
        try {
            socket.close();
        } catch (IOException ignored) {
            // Đang dọn kết nối lỗi.
        }
    }

    private void pingLoop() {
        try {
            while (!closed) {
                Thread.sleep(2_000);
                if (closed) {
                    break;
                }
                long sentAt = System.nanoTime();
                wire.writeFrame(Frames.number(Protocol.PING, sentAt));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            fail(e);
        }
    }

    private void readLoop() {
        try {
            while (!closed) {
                handleFrame(wire.read());
            }
        } catch (IOException | RuntimeException e) {
            if (!closed) {
                String reason = e.getMessage() == null || e.getMessage().isBlank()
                        ? "Mất kết nối tới phòng." : e.getMessage();
                close();
                listener.onDisconnected(reason);
            }
        } finally {
            close();
        }
    }

    private void handleFrame(Frame frame) throws IOException {
        switch (frame.type()) {
            case Protocol.CHAT -> {
                Frames.ChatMsg chat = Frames.parseChat(frame.payload());
                listener.onChat(chat.sender(), chat.text(), chat.time());
            }
            case Protocol.SYSTEM -> {
                Frames.SystemMsg system = Frames.parseSystem(frame.payload());
                listener.onSystem(system.text(), system.time());
            }
            case Protocol.USERS -> listener.onUsers(Frames.parseUsers(frame.payload()));
            case Protocol.VOICE -> {
                Frames.VoiceMsg voice = Frames.parseVoice(frame.payload());
                listener.onVoice(voice.sender(), voice.pcm());
            }
            case Protocol.PONG -> {
                long sentAt = Frames.parseNumber(frame.payload());
                long elapsed = (System.nanoTime() - sentAt) / 1_000_000L;
                listener.onLatency(Math.max(0, elapsed));
            }
            case Protocol.FILE_META -> beginFile(Frames.parseFileMeta(frame.payload()));
            case Protocol.FILE_CHUNK -> appendFile(Frames.parseFileChunk(frame.payload()));
            case Protocol.FILE_END -> finishFile(Frames.parseFileEnd(frame.payload()));
            case Protocol.FILE_ACK -> {
                Frames.FileAck ack = Frames.parseFileAck(frame.payload());
                String fileName = sentNames.getOrDefault(ack.id(), "tệp");
                if (!ack.ok()) {
                    TransferLog.append(logFile, TransferLog.SEND, ack.receiver(), fileName,
                            0, 0, 0, "mismatch", TransferLog.FAILED, ack.message(), encrypted);
                }
                listener.onFileAck(ack.receiver(), fileName, ack.ok(), ack.message());
            }
            case Protocol.ERROR -> listener.onSystem(Frames.parseText(frame.payload()),
                    System.currentTimeMillis());
            default -> {
                // Bỏ qua frame không hỗ trợ.
            }
        }
    }

    private void beginFile(Frames.FileMeta meta) {
        if (incoming.containsKey(meta.id()) || meta.size() < 0
                || meta.size() > Protocol.MAX_FILE_SIZE) {
            return;
        }
        String safeName = Filenames.safe(meta.name());
        try {
            Path directory = downloadDir.toAbsolutePath();
            Files.createDirectories(directory);
            Path temp = Files.createTempFile(directory, ".part-", ".tmp");
            OutputStream out = new BufferedOutputStream(Files.newOutputStream(temp));
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            incoming.put(meta.id(), new Incoming(meta.id(), meta.sender(), safeName,
                    meta.size(), temp, out, digest));
            listener.onFileStart(meta.sender(), safeName, meta.size());
        } catch (IOException | NoSuchAlgorithmException e) {
            TransferLog.append(logFile, TransferLog.RECEIVE, meta.sender(), safeName, meta.size(),
                    0, 0, "n/a", TransferLog.FAILED, describe(e), encrypted);
            listener.onSystem("Không nhận được tệp '" + safeName + "': " + e.getMessage(),
                    System.currentTimeMillis());
            sendAck(meta.id(), false, "Không tạo được tệp nhận.");
        }
    }

    private void appendFile(Frames.FileChunk chunk) {
        Incoming file = incoming.get(chunk.id());
        if (file == null) {
            return;
        }
        if (chunk.seq() != file.expectedSeq) {
            abort(file, "Thiếu hoặc trùng chunk: nhận #" + chunk.seq()
                    + " nhưng cần #" + file.expectedSeq + ".");
            return;
        }
        if (file.received + chunk.data().length > file.size) {
            abort(file, "Dữ liệu vượt quá kích thước đã báo.");
            return;
        }
        try {
            file.out.write(chunk.data());
            file.digest.update(chunk.data());
            file.received += chunk.data().length;
            file.expectedSeq++;
        } catch (IOException e) {
            abort(file, "Không ghi được tệp.");
        }
    }

    private void finishFile(Frames.FileEnd end) {
        Incoming file = incoming.remove(end.id());
        if (file == null) {
            return;
        }
        String actualHash = HexFormat.of().formatHex(file.digest.digest());
        boolean ok = file.received == file.size && actualHash.equalsIgnoreCase(end.sha256());
        if (!ok) {
            discard(file);
            TransferLog.append(logFile, TransferLog.RECEIVE, file.sender, file.fileName, file.size,
                    file.received, elapsed(file.startedAt), "mismatch", TransferLog.FAILED,
                    "kích thước hoặc SHA-256 không khớp", encrypted);
            listener.onFile(file.sender, file.fileName, false, null,
                    "Kích thước hoặc SHA-256 không khớp.");
            sendAck(file.id, false, "Tệp không toàn vẹn.");
            return;
        }
        try {
            file.out.close();
        } catch (IOException e) {
            discard(file);
            TransferLog.append(logFile, TransferLog.RECEIVE, file.sender, file.fileName, file.size,
                    file.received, elapsed(file.startedAt), "ok", TransferLog.FAILED,
                    "không đóng được tệp tạm", encrypted);
            listener.onFile(file.sender, file.fileName, false, null, "Không đóng được tệp nhận.");
            sendAck(file.id, false, "Lỗi ghi tệp.");
            return;
        }
        Path target;
        try {
            target = saveReceived(file.temp, file.temp.getParent(), file.fileName);
        } catch (IOException e) {
            discard(file);
            TransferLog.append(logFile, TransferLog.RECEIVE, file.sender, file.fileName, file.size,
                    file.received, elapsed(file.startedAt), "ok", TransferLog.FAILED,
                    "không lưu được tệp: " + describe(e), encrypted);
            listener.onFile(file.sender, file.fileName, false, null,
                    "Không lưu được tệp: " + e.getMessage());
            sendAck(file.id, false, "Không lưu được tệp.");
            return;
        }
        TransferLog.append(logFile, TransferLog.RECEIVE, file.sender, file.fileName, file.size,
                file.received, elapsed(file.startedAt), "ok", TransferLog.OK,
                "SHA-256 khớp", encrypted);
        listener.onFile(file.sender, file.fileName, true, target, "SHA-256 khớp.");
        sendAck(file.id, true, "SHA-256 khớp");
    }

    private static Path saveReceived(Path temp, Path directory, String name) throws IOException {
        IOException last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            Path target;
            try {
                target = Filenames.reserve(directory, name);
            } catch (IOException e) {
                last = e;
                pause(attempt);
                continue;
            }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                return target;
            } catch (IOException e) {
                last = e;
                try {
                    Files.deleteIfExists(target);
                } catch (IOException ignored) {
                    // Thử lại với tên khác.
                }
                pause(attempt);
            }
        }
        throw last == null ? new IOException("Không lưu được tệp nhận.") : last;
    }

    private static void pause(int attempt) {
        try {
            Thread.sleep(20L * Math.min(10, attempt + 1));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void abort(Incoming file, String reason) {
        if (incoming.remove(file.id) == null) {
            return;
        }
        discard(file);
        TransferLog.append(logFile, TransferLog.RECEIVE, file.sender, file.fileName, file.size,
                file.received, elapsed(file.startedAt), "aborted", TransferLog.ABORTED,
                reason, encrypted);
        listener.onFile(file.sender, file.fileName, false, null, reason);
        sendAck(file.id, false, reason);
    }

    private void discard(Incoming file) {
        try {
            file.out.close();
        } catch (IOException ignored) {
            // Đang hủy tệp nhận dở.
        }
        try {
            Files.deleteIfExists(file.temp);
        } catch (IOException ignored) {
            // Không xóa được tệp tạm.
        }
    }

    private void sendAck(String fileId, boolean ok, String message) {
        if (closed) {
            return;
        }
        try {
            wire.writeFrame(Frames.fileAckFromReceiver(fileId, ok, message));
        } catch (IOException e) {
            fail(e);
        }
    }

    private void fail(IOException e) {
        if (closed) {
            return;
        }
        close();
        listener.onDisconnected(describe(e));
    }

    @Override
    public void close() {
        closed = true;
        Wire connection = wire;
        if (connection != null) {
            try {
                connection.close();
            } catch (IOException ignored) {
                // Đang đóng client.
            }
        }
        if (pingThread != null) {
            pingThread.interrupt();
        }
        for (Incoming file : incoming.values()) {
            discard(file);
            TransferLog.append(logFile, TransferLog.RECEIVE, file.sender, file.fileName,
                    file.size, file.received, elapsed(file.startedAt), "incomplete",
                    TransferLog.INCOMPLETE,
                    "mất kết nối khi đang nhận tệp", encrypted);
        }
        incoming.clear();
    }

    private static final class Incoming {
        final String id;
        final String sender;
        final String fileName;
        final long size;
        final Path temp;
        final OutputStream out;
        final MessageDigest digest;
        final long startedAt = System.nanoTime();
        long received;
        long expectedSeq;

        Incoming(String id, String sender, String fileName, long size, Path temp,
                OutputStream out, MessageDigest digest) {
            this.id = id;
            this.sender = sender;
            this.fileName = fileName;
            this.size = size;
            this.temp = temp;
            this.out = out;
            this.digest = digest;
        }
    }
}
