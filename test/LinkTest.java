import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;
import vn.chatcall.net.ChatClient;
import vn.chatcall.net.ChatServer;

/**
 * So sánh hai giải pháp bảo mật trên cùng một đường truyền bị giới hạn:
 * phòng không mã hóa (chỉ dựa vào VPN) so với phòng SRP-6a + AES-256-GCM.
 *
 * <p>Một proxy TCP nội bộ thêm độ trễ 12 ms cho mỗi lần đọc và chỉ đọc 16 KB mỗi
 * lần, mô phỏng đường truyền chậm để thấy chi phí của mã hóa. Đây là mô phỏng
 * trên một máy, không phải phép đo Internet/VPN thật.</p>
 *
 * <p>Phần [C] kiểm tra nhật ký truyền tệp khi máy nhận mất kết nối giữa lúc nhận:
 * không có tệp hỏng được lưu và sự cố được ghi lại.</p>
 */
public final class LinkTest {
    private static final int FILE_MB = 4;

    public static void main(String[] args) throws Exception {
        Result plain = run("Không mã hóa (chỉ VPN)", "");
        Result secure = run("SRP-6a + AES-256-GCM", "LINK-CODE-2024");
        print(plain, secure);
        cipherThroughput();
        journalOnDisconnect();
        System.out.println("LINK TEST PASSED");
    }

    private static Result run(String label, String code) throws Exception {
        Path work = Files.createTempDirectory("chatcall-link");
        ChatServer server = new ChatServer(0, code, "Link test");
        server.start();
        try (ThrottledProxy proxy = new ThrottledProxy(server.port(), 12, 16 * 1024)) {
            Path dirA = Files.createDirectories(work.resolve("a"));
            Path dirB = Files.createDirectories(work.resolve("b"));
            Events ea = new Events();
            Events eb = new Events();
            ChatClient a = new ChatClient("127.0.0.1", proxy.port(), "May-A", code, dirA, ea,
                    dirA.resolve("transfer-log.csv"));
            ChatClient b = new ChatClient("127.0.0.1", proxy.port(), "May-B", code, dirB, eb,
                    dirB.resolve("transfer-log.csv"));
            try {
                a.connect();
                b.connect();
                long deadline = System.currentTimeMillis() + 10_000;
                while (ea.users.get() < 2 && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20);
                }
                if (ea.users.get() < 2) {
                    throw new AssertionError("Hai máy không thấy nhau qua proxy");
                }

                // Đợi vài mẫu ping để lấy RTT ổn định.
                Thread.sleep(2_500);
                long latency = eb.latency.get();

                Path upload = work.resolve("link-" + FILE_MB + "mb.bin");
                byte[] data = new byte[FILE_MB * 1024 * 1024];
                new Random(11).nextBytes(data);
                Files.write(upload, data);
                String expectedHash = sha256(upload);

                long started = System.nanoTime();
                a.sendFile(upload);
                FileResult received = await(eb.files, 180_000,
                        file -> file.ok && file.path != null);
                long elapsed = Math.max(1, (System.nanoTime() - started) / 1_000_000L);
                if (!sha256(received.path).equals(expectedHash)) {
                    throw new AssertionError("SHA-256 không khớp ở chế độ " + label);
                }
                await(ea.acks, 30_000, ack -> ack.ok);
                double megabytesPerSecond = FILE_MB * 1000.0 / elapsed;
                return new Result(label, latency, elapsed, megabytesPerSecond);
            } finally {
                a.close();
                b.close();
            }
        } finally {
            server.close();
            deleteTree(work);
        }
    }

    private static void print(Result plain, Result secure) {
        System.out.println("[A] So sánh chi phí bảo mật qua proxy 12 ms / 16 KB mỗi lần đọc");
        System.out.printf("    %-32s %6s %10s %12s%n",
                "Giải pháp", "RTT", "4 MB (ms)", "Tốc độ");
        System.out.printf("    %-32s %4d ms %10d %8.2f MB/s%n",
                plain.name(), plain.latencyMs(), plain.elapsedMs(), plain.megabytesPerSecond());
        System.out.printf("    %-32s %4d ms %10d %8.2f MB/s%n",
                secure.name(), secure.latencyMs(), secure.elapsedMs(), secure.megabytesPerSecond());
        double overhead = (double) secure.elapsedMs() / plain.elapsedMs();
        System.out.printf("    Chi phí mã hóa: %.2fx thời gian so với không mã hóa%n", overhead);
    }

    /** Chi phí thật của AES-256-GCM và SHA-256 trên cùng khối dữ liệu. */
    private static void cipherThroughput() throws Exception {
        System.out.println("[B] Chi phí mã hóa đo riêng trên 64 MB, frame 32 KB");
        int frame = 32 * 1024;
        int frames = 64 * 1024 * 1024 / frame;
        byte[] plain = new byte[frame];
        new Random(3).nextBytes(plain);
        javax.crypto.SecretKey key = new javax.crypto.spec.SecretKeySpec(
                java.util.Arrays.copyOf(plain, 32), "AES");
        javax.crypto.Cipher cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        MessageDigest digest = MessageDigest.getInstance("SHA-256");

        byte[] nonce = new byte[12];
        // Khởi động JIT trước khi đo để không báo thấp giả tạo.
        for (int i = 0; i < 512; i++) {
            nonce[10] = (byte) (i >> 8);
            nonce[11] = (byte) i;
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key,
                    new javax.crypto.spec.GCMParameterSpec(128, nonce));
            byte[] warm = cipher.doFinal(plain);
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key,
                    new javax.crypto.spec.GCMParameterSpec(128, nonce));
            cipher.doFinal(warm);
        }

        long started = System.nanoTime();
        for (int i = 0; i < frames; i++) {
            nonce[8] = (byte) (i >> 24);
            nonce[9] = (byte) (i >> 16);
            nonce[10] = (byte) (i >> 8);
            nonce[11] = (byte) i;
            cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key,
                    new javax.crypto.spec.GCMParameterSpec(128, nonce));
            byte[] sealed = cipher.doFinal(plain);
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key,
                    new javax.crypto.spec.GCMParameterSpec(128, nonce));
            cipher.doFinal(sealed);
        }
        long cipherMillis = Math.max(1, (System.nanoTime() - started) / 1_000_000L);

        started = System.nanoTime();
        for (int i = 0; i < frames; i++) {
            digest.update(plain);
        }
        digest.digest();
        long hashMillis = Math.max(1, (System.nanoTime() - started) / 1_000_000L);

        double megabytes = frames * (double) frame / (1024 * 1024);
        System.out.printf("    AES-256-GCM mã hóa + giải mã: %.0f MB/s%n",
                megabytes * 1000 / cipherMillis);
        System.out.printf("    SHA-256 (kiểm tra toàn vẹn tệp): %.0f MB/s%n",
                megabytes * 1000 / hashMillis);
    }

    private static void journalOnDisconnect() throws Exception {
        System.out.println("[C] Máy nhận mất kết nối giữa lúc nhận tệp");
        Path work = Files.createTempDirectory("chatcall-link-drop");
        ChatServer server = new ChatServer(0, "LINK-CODE-2024", "Link drop");
        server.start();
        Path dirA = Files.createDirectories(work.resolve("a"));
        Path dirB = Files.createDirectories(work.resolve("b"));
        Path logB = dirB.resolve("transfer-log.csv");
        Events ea = new Events();
        Events eb = new Events();
        // Dùng proxy để tệp đi đủ chậm và có thể bị ngắt giữa đường.
        ThrottledProxy proxy = new ThrottledProxy(server.port(), 12, 16 * 1024);
        ChatClient a = new ChatClient("127.0.0.1", proxy.port(), "May-A", "LINK-CODE-2024",
                dirA, ea, dirA.resolve("transfer-log.csv"));
        ChatClient b = new ChatClient("127.0.0.1", proxy.port(), "May-B", "LINK-CODE-2024",
                dirB, eb, logB);
        try {
            a.connect();
            b.connect();
            long deadline = System.currentTimeMillis() + 10_000;
            while (ea.users.get() < 2 && System.currentTimeMillis() < deadline) {
                Thread.sleep(20);
            }
            Path upload = work.resolve("drop-4mb.bin");
            byte[] data = new byte[4 * 1024 * 1024];
            new Random(5).nextBytes(data);
            Files.write(upload, data);

            Thread sender = Thread.startVirtualThread(() -> {
                try {
                    a.sendFile(upload);
                } catch (Exception ignored) {
                    // Bên gửi có thể báo lỗi khi bên nhận biến mất.
                }
            });

            if (!eb.fileStarted.await(30, TimeUnit.SECONDS)) {
                throw new AssertionError("Không bắt đầu nhận được tệp");
            }
            Thread.sleep(300);
            b.close();
            sender.join(30_000);

            String journal = Files.exists(logB) ? String.join("\n", Files.readAllLines(logB)) : "";
            if (!journal.contains("incomplete")) {
                throw new AssertionError("Nhật ký không ghi lần nhận dở:\n" + journal);
            }
            try (var stream = Files.list(dirB)) {
                if (stream.anyMatch(path -> path.getFileName().toString().endsWith(".tmp"))) {
                    throw new AssertionError("Còn tệp tạm sau khi mất kết nối");
                }
            }
            System.out.println("    ok: nhật ký ghi 'incomplete', không để lại tệp tạm");
        } finally {
            a.close();
            b.close();
            proxy.close();
            server.close();
            deleteTree(work);
        }
    }

    private record Result(String name, long latencyMs, long elapsedMs, double megabytesPerSecond) {
    }

    private record FileResult(boolean ok, Path path) {
    }

    private record Ack(boolean ok) {
    }

    private static final class Events implements ChatClient.Listener {
        final AtomicInteger users = new AtomicInteger();
        final AtomicLong latency = new AtomicLong(-1);
        final BlockingQueue<FileResult> files = new LinkedBlockingQueue<>();
        final BlockingQueue<Ack> acks = new LinkedBlockingQueue<>();
        final CountDownLatch fileStarted = new CountDownLatch(1);

        @Override
        public void onUsers(List<String> names) {
            users.set(names.size());
        }

        @Override
        public void onLatency(long millis) {
            latency.set(millis);
        }

        @Override
        public void onFileStart(String sender, String name, long size) {
            fileStarted.countDown();
        }

        @Override
        public void onFile(String sender, String name, boolean ok, Path path, String message) {
            files.add(new FileResult(ok, path));
        }

        @Override
        public void onFileAck(String receiver, String name, boolean ok, String message) {
            acks.add(new Ack(ok));
        }
    }

    /** Proxy TCP thêm độ trễ mỗi lần đọc để mô phỏng đường truyền chậm. */
    private static final class ThrottledProxy implements AutoCloseable {
        private final ServerSocket listener;
        private final int targetPort;
        private final int delayMs;
        private final int bufferSize;
        private final List<Socket> sockets = Collections.synchronizedList(new ArrayList<>());

        ThrottledProxy(int targetPort, int delayMs, int bufferSize) throws IOException {
            this.targetPort = targetPort;
            this.delayMs = delayMs;
            this.bufferSize = bufferSize;
            this.listener = new ServerSocket(0, 128, InetAddress.getByName("127.0.0.1"));
            Thread.ofVirtual().name("link-proxy").start(this::acceptLoop);
        }

        int port() {
            return listener.getLocalPort();
        }

        private void acceptLoop() {
            while (!listener.isClosed()) {
                try {
                    Socket client = listener.accept();
                    Socket upstream = new Socket("127.0.0.1", targetPort);
                    client.setTcpNoDelay(true);
                    upstream.setTcpNoDelay(true);
                    sockets.add(client);
                    sockets.add(upstream);
                    pump(client, upstream);
                    pump(upstream, client);
                } catch (IOException e) {
                    return;
                }
            }
        }

        private void pump(Socket from, Socket to) {
            Thread.ofVirtual().start(() -> {
                byte[] buffer = new byte[bufferSize];
                try (InputStream in = from.getInputStream();
                        OutputStream out = to.getOutputStream()) {
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        Thread.sleep(delayMs);
                        out.write(buffer, 0, read);
                        out.flush();
                    }
                } catch (IOException | InterruptedException ignored) {
                    // Kết nối đóng.
                } finally {
                    closeQuietly(from);
                    closeQuietly(to);
                }
            });
        }

        private static void closeQuietly(Socket socket) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // Đang đóng proxy.
            }
        }

        @Override
        public void close() {
            try {
                listener.close();
            } catch (IOException ignored) {
                // Đang đóng proxy.
            }
            synchronized (sockets) {
                for (Socket socket : sockets) {
                    closeQuietly(socket);
                }
                sockets.clear();
            }
        }
    }

    private static <T> T await(BlockingQueue<T> queue, long millis, Predicate<T> predicate)
            throws Exception {
        long end = System.currentTimeMillis() + millis;
        while (true) {
            long remaining = end - System.currentTimeMillis();
            if (remaining <= 0) {
                throw new AssertionError("Timeout waiting for event");
            }
            T value = queue.poll(remaining, TimeUnit.MILLISECONDS);
            if (value != null && predicate.test(value)) {
                return value;
            }
        }
    }

    private static String sha256(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void deleteTree(Path root) {
        try (var stream = Files.walk(root)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // Dọn thư mục tạm.
                }
            });
        } catch (IOException ignored) {
            // Không xóa được thư mục tạm.
        }
    }
}
