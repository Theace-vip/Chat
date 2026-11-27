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

/** Bài tải cục bộ: nhiều client đồng thời và một tệp lớn. */
public final class LoadTest {
    private static final int CLIENTS = 20;
    private static final int MESSAGES = 10;
    private static final int FILE_MB = 25;

    public static void main(String[] args) throws Exception {
        ChatServer server = new ChatServer(0, "LOAD01", "Load test");
        server.start();
        Path sourceDir = Files.createTempDirectory("chatcall-load-src");
        Path downloadDir = Files.createTempDirectory("chatcall-load-dst");
        List<ChatClient> clients = new ArrayList<>();
        List<Events> listeners = new ArrayList<>();
        try {
            for (int i = 0; i < CLIENTS; i++) {
                Events events = new Events(CLIENTS * MESSAGES);
                ChatClient client = new ChatClient("127.0.0.1", server.port(),
                        "Load" + (i + 1), "LOAD01", downloadDir, events);
                client.connect();
                clients.add(client);
                listeners.add(events);
            }

            long deadline = System.currentTimeMillis() + 15_000;
            for (Events events : listeners) {
                while (events.users.get() < CLIENTS
                        && System.currentTimeMillis() < deadline) {
                    Thread.sleep(20);
                }
                if (events.users.get() < CLIENTS) {
                    throw new AssertionError("Not all clients see " + CLIENTS + " users");
                }
            }
            System.out.println("20 clients connected, each sees 20 users");

            long started = System.nanoTime();
            for (int i = 0; i < CLIENTS; i++) {
                ChatClient client = clients.get(i);
                for (int message = 0; message < MESSAGES; message++) {
                    client.sendChat("client-" + (i + 1) + "-msg-" + message);
                }
            }
            for (Events events : listeners) {
                if (!events.chatLatch.await(30, TimeUnit.SECONDS)) {
                    throw new AssertionError("A client did not receive all chat broadcasts");
                }
            }
            long chatMillis = (System.nanoTime() - started) / 1_000_000L;
            long deliveries = (long) CLIENTS * MESSAGES * CLIENTS;
            System.out.printf("chat: %d clients x %d messages = %d deliveries in %d ms%n",
                    CLIENTS, MESSAGES, deliveries, chatMillis);

            Path upload = sourceDir.resolve("load-" + FILE_MB + "mb.bin");
            byte[] data = new byte[FILE_MB * 1024 * 1024];
            new Random(99).nextBytes(data);
            Files.write(upload, data);
            String expectedHash = sha256(upload);

            long fileStarted = System.nanoTime();
            clients.get(0).sendFile(upload);
            System.out.printf("sender finished writing after %d ms%n",
                    (System.nanoTime() - fileStarted) / 1_000_000L);

            List<Path> saved = new ArrayList<>();
            for (int i = 1; i < listeners.size(); i++) {
                FileResult result = await(listeners.get(i).files, 120_000,
                        file -> file.name.equals(upload.getFileName().toString()) && file.ok);
                if (Files.size(result.path) != data.length) {
                    throw new AssertionError("Received file size mismatch on client " + (i + 1));
                }
                if (!sha256(result.path).equals(expectedHash)) {
                    throw new AssertionError("Received file hash mismatch on client " + (i + 1));
                }
                saved.add(result.path);
            }
            if (saved.stream().distinct().count() != CLIENTS - 1) {
                throw new AssertionError("Two receivers wrote to the same path");
            }
            for (int i = 0; i < CLIENTS - 1; i++) {
                await(listeners.get(0).acks, 20_000, ack -> ack.ok);
            }
            long fileMillis = Math.max(1, (System.nanoTime() - fileStarted) / 1_000_000L);
            double perReceiver = FILE_MB * 1000.0 / fileMillis;
            double aggregate = FILE_MB * (CLIENTS - 1) * 1000.0 / fileMillis;
            System.out.printf("file: %d MB to %d clients, all SHA-256 OK, %d ACKs in %d ms "
                            + "(%.1f MB/s per receiver, %.1f MB/s aggregate)%n",
                    FILE_MB, CLIENTS - 1, CLIENTS - 1, fileMillis, perReceiver, aggregate);
            System.out.println("LOAD TEST PASSED");
        } finally {
            for (ChatClient client : clients) {
                client.close();
            }
            server.close();
            deleteTree(sourceDir);
            deleteTree(downloadDir);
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
