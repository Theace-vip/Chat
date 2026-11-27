import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import vn.chatcall.net.ChatClient;
import vn.chatcall.net.ChatServer;

/**
 * Bài tải cục bộ: nhiều người dùng đồng thời và một tệp lớn.
 *
 * <p>Hai pha tách riêng để không nhân bản tệp lớn cho hàng trăm máy nhận:
 * pha A đo 100 client đồng thời, pha B đo một tệp 64 MB cho 5 máy nhận. Số liệu
 * này là loopback trên một máy, không thay thế đo trên mạng thật.</p>
 */
public final class LoadTest {
    private static final int CLIENTS = 100;
    private static final int MESSAGES = 5;
    private static final int FILE_MB = 64;
    private static final int FILE_CLIENTS = 6;

    public static void main(String[] args) throws Exception {
        Path work = Files.createTempDirectory("chatcall-load");
        try {
            manyUsers(work.resolve("users"));
            largeFile(work.resolve("file"));
            System.out.println("LOAD TEST PASSED");
        } finally {
            deleteTree(work);
        }
    }

    private static void manyUsers(Path work) throws Exception {
        System.out.printf("[A] %d concurrent clients, %d messages each%n", CLIENTS, MESSAGES);
        Files.createDirectories(work);
        ChatServer server = new ChatServer(0, "LOAD-CODE-01", "Load test");
        server.start();
        List<ChatClient> clients = new ArrayList<>();
        List<Events> listeners = new ArrayList<>();
        try {
            long connectStarted = System.nanoTime();
            for (int i = 0; i < CLIENTS; i++) {
                Path dir = Files.createDirectories(work.resolve("c" + i));
                Events events = new Events(CLIENTS * MESSAGES);
                ChatClient client = new ChatClient("127.0.0.1", server.port(),
                        "Load" + (i + 1), "LOAD-CODE-01", dir, events,
                        dir.resolve("transfer-log.csv"));
                client.connect();
                clients.add(client);
                listeners.add(events);
            }
            long connectMillis = (System.nanoTime() - connectStarted) / 1_000_000L;
            System.out.printf("    %d clients connected in %d ms (SRP-6a + AES-256-GCM)%n",
                    CLIENTS, connectMillis);

            long deadline = System.currentTimeMillis() + 20_000;
            for (Events events : listeners) {
                while (events.users.get() < CLIENTS
                        && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20);
                }
                if (events.users.get() < CLIENTS) {
                    throw new AssertionError("Not all clients see " + CLIENTS + " users");
                }
            }
            System.out.printf("    every client sees %d users%n", CLIENTS);

            long started = System.nanoTime();
            for (int i = 0; i < CLIENTS; i++) {
                ChatClient client = clients.get(i);
                for (int message = 0; message < MESSAGES; message++) {
                    client.sendChat("client-" + (i + 1) + "-msg-" + message);
                }
            }
            for (Events events : listeners) {
                if (!events.chatLatch.await(60, TimeUnit.SECONDS)) {
                    throw new AssertionError("A client did not receive all chat broadcasts");
                }
            }
            long chatMillis = Math.max(1, (System.nanoTime() - started) / 1_000_000L);
            long deliveries = (long) CLIENTS * MESSAGES * CLIENTS;
            System.out.printf("    chat: %d x %d = %d deliveries in %d ms%n",
                    CLIENTS, MESSAGES, deliveries, chatMillis);
            System.out.printf("    chat throughput: %.0f deliveries/s%n",
                    deliveries * 1000.0 / chatMillis);
        } finally {
            for (ChatClient client : clients) {
                client.close();
            }
            server.close();
        }
    }

    private static void largeFile(Path work) throws Exception {
        System.out.printf("[B] %d MB file to %d receivers, SHA-256 verified%n",
                FILE_MB, FILE_CLIENTS - 1);
        Files.createDirectories(work);
        ChatServer server = new ChatServer(0, "LOAD-CODE-01", "Load test");
        server.start();
        List<ChatClient> clients = new ArrayList<>();
        List<Events> listeners = new ArrayList<>();
        try {
            for (int i = 0; i < FILE_CLIENTS; i++) {
                Path dir = Files.createDirectories(work.resolve("c" + i));
                Events events = new Events(0);
                ChatClient client = new ChatClient("127.0.0.1", server.port(),
                        "File" + (i + 1), "LOAD-CODE-01", dir, events,
                        dir.resolve("transfer-log.csv"));
                client.connect();
                clients.add(client);
                listeners.add(events);
            }

            Path upload = work.resolve("load-" + FILE_MB + "mb.bin");
            byte[] data = new byte[FILE_MB * 1024 * 1024];
            new Random(99).nextBytes(data);
            Files.write(upload, data);
            String expectedHash = sha256(upload);

            long started = System.nanoTime();
            clients.get(0).sendFile(upload);
            List<Path> saved = new ArrayList<>();
            for (int i = 1; i < FILE_CLIENTS; i++) {
                FileResult result = await(listeners.get(i).files, 180_000,
                        file -> file.name.equals(upload.getFileName().toString()) && file.ok);
                if (Files.size(result.path) != data.length) {
                    throw new AssertionError("Size mismatch on client " + (i + 1));
                }
                if (!sha256(result.path).equals(expectedHash)) {
                    throw new AssertionError("Hash mismatch on client " + (i + 1));
                }
                saved.add(result.path);
            }
            for (int i = 0; i < FILE_CLIENTS - 1; i++) {
                await(listeners.get(0).acks, 30_000, ack -> ack.ok);
            }
            long fileMillis = Math.max(1, (System.nanoTime() - started) / 1_000_000L);
            double perReceiver = FILE_MB * 1000.0 / fileMillis;
            double aggregate = FILE_MB * (FILE_CLIENTS - 1) * 1000.0 / fileMillis;
            System.out.printf("    %d MB -> %d receivers, all SHA-256 OK, %d ACKs in %d ms%n",
                    FILE_MB, FILE_CLIENTS - 1, FILE_CLIENTS - 1, fileMillis);
            System.out.printf("    %.1f MB/s per receiver, %.1f MB/s aggregate%n",
                    perReceiver, aggregate);
            if (saved.stream().distinct().count() != FILE_CLIENTS - 1) {
                throw new AssertionError("Two receivers wrote to the same path");
            }
        } finally {
            for (ChatClient client : clients) {
                client.close();
            }
            server.close();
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
        try (java.io.InputStream in = Files.newInputStream(path)) {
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

    private record FileResult(String name, boolean ok, Path path) {
    }

    private record Ack(String receiver, boolean ok) {
    }

    private static final class Events implements ChatClient.Listener {
        final CountDownLatch chatLatch;
        final AtomicInteger users = new AtomicInteger();
        final BlockingQueue<FileResult> files = new LinkedBlockingQueue<>();
        final BlockingQueue<Ack> acks = new LinkedBlockingQueue<>();

        Events(int expectedChats) {
            chatLatch = new CountDownLatch(expectedChats);
        }

        @Override
        public void onChat(String sender, String text, long time) {
            chatLatch.countDown();
        }

        @Override
        public void onUsers(List<String> names) {
            users.set(names.size());
        }

        @Override
        public void onFile(String sender, String name, boolean ok, Path path, String message) {
            files.add(new FileResult(name, ok, path));
        }

        @Override
        public void onFileAck(String receiver, String name, boolean ok, String message) {
            acks.add(new Ack(receiver, ok));
        }

        @Override
        public void onDisconnected(String reason) {
            System.out.println("client disconnected: " + reason);
        }
    }
}
