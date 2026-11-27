import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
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
import vn.chatcall.net.RawRoom;
import vn.chatcall.net.SrpCheck;

/** Kiểm thử tích hợp không giao diện. Chạy: xem test.bat. */
public final class SelfTest {
    private static int failures;

    public static void main(String[] args) throws Exception {
        try {
            crypto();
        } catch (Throwable t) {
            failures++;
            t.printStackTrace();
        }
        try {
            encryptedRoom();
        } catch (Throwable t) {
            failures++;
            t.printStackTrace();
        }
        try {
            unencryptedRoom();
        } catch (Throwable t) {
            failures++;
            t.printStackTrace();
        }
        try {
            interruptedFile();
        } catch (Throwable t) {
            failures++;
            t.printStackTrace();
        }
        if (failures > 0) {
            System.out.println("FAILED: " + failures + " test group(s)");
            System.exit(1);
        }
        System.out.println("ALL TESTS PASSED");
    }

    private static void crypto() throws Exception {
        System.out.println("[0] SRP-6a group, mutual proof, wrong code");
        SrpCheck.validate();
        System.out.println("    ok: N và (N-1)/2 nguyên tố, g sinh nhóm, khóa hai bên khớp");
        System.out.println("    ok: sai mã bị từ chối, mỗi phiên một khóa riêng");
    }

    private static void encryptedRoom() throws Exception {
        System.out.println("[1] Encrypted room: chat, ping, voice, file, journal, wrong code");
        ChatServer server = new ChatServer(0, "A7K2Q9-2024", "Chu phong");
        server.start();
        Path dirA = Files.createTempDirectory("chatcall-a");
        Path dirB = Files.createTempDirectory("chatcall-b");
        Path logA = dirA.resolve("transfer-log.csv");
        Path logB = dirB.resolve("transfer-log.csv");
        Events ea = new Events();
        Events eb = new Events();
        ChatClient a = new ChatClient("127.0.0.1", server.port(), "An", "A7K2Q9-2024", dirA, ea, logA);
        ChatClient b = new ChatClient("127.0.0.1", server.port(), "Binh", "A7K2Q9-2024", dirB, eb, logB);
        try {
            a.connect();
            b.connect();
            check(a.isEncrypted() && b.isEncrypted(), "both clients report encryption");
            check(a.name().equals("An") && b.name().equals("Binh"), "assigned names");

            waitFor(() -> ea.users.get() == 2 && eb.users.get() == 2, 5_000,
                    "two users visible");

            b.sendChat("Xin chao tu B");
            Chat chat = await(ea.chats, 5_000, c -> c.text.equals("Xin chao tu B"));
            check(chat.sender.equals("Binh"), "chat sender is Binh");
            await(eb.chats, 5_000, c -> c.text.equals("Xin chao tu B"));

            waitFor(() -> ea.latency.get() >= 0, 5_000, "ping latency");
            System.out.println("    RTT observed: " + ea.latency.get() + " ms");

            byte[] pcm = {1, 2, 3, 4, 5, 6};
            a.sendVoice(pcm);
            Voice voice = await(eb.voices, 5_000, v -> v.sender.equals("An"));
            check(java.util.Arrays.equals(pcm, voice.pcm), "voice payload relayed");

            Path upload = Files.createTempFile("chatcall-up", ".bin");
            byte[] data = new byte[3 * 1024 * 1024];
            new Random(7).nextBytes(data);
            Files.write(upload, data);
            String uploadName = upload.getFileName().toString();
            a.sendFile(upload);
            FileResult received = await(eb.files, 20_000,
                    f -> f.name.equals(uploadName) && f.ok);
            check(Files.size(received.path) == data.length, "received size matches");
            check(sha256(received.path).equals(sha256(upload)), "received SHA-256 matches");
            await(ea.acks, 10_000, ac -> ac.receiver.equals("Binh") && ac.ok);

            check(journalHas(logB, "receive", uploadName, "ok"),
                    "receiver journal records a successful transfer");
            check(journalHas(logA, "send", uploadName, "ok"),
                    "sender journal records the upload");

            ChatClient wrong = new ChatClient("127.0.0.1", server.port(), "Ke",
                    "SAI-MA-2024", dirB, new Events());
            boolean rejected = false;
            try {
                wrong.connect();
            } catch (IOException expected) {
                rejected = true;
                check(expected.getMessage() != null, "wrong-code error message");
            } finally {
                wrong.close();
            }
            check(rejected, "wrong room code is rejected");

            System.out.println("    chat, voice, 3 MB file, SHA-256, journal and wrong code: OK");
        } finally {
            a.close();
            b.close();
            server.close();
            deleteTree(dirA);
            deleteTree(dirB);
        }
    }

    private static void unencryptedRoom() throws Exception {
        System.out.println("[2] Unencrypted comparison room + five concurrent clients");
        ChatServer server = new ChatServer(0, "", "Phong mo");
        server.start();
        Path dir = Files.createTempDirectory("chatcall-c");
        ChatClient a = new ChatClient("127.0.0.1", server.port(), "An", "", dir, new Events());
        try {
            a.connect();
            check(!a.isEncrypted(), "client reports no encryption");

            int count = 5;
            List<ChatClient> clients = new java.util.ArrayList<>();
            List<Events> listeners = new java.util.ArrayList<>();
            try {
                for (int i = 0; i < count; i++) {
                    Events events = new Events(count * 4);
                    ChatClient client = new ChatClient("127.0.0.1", server.port(),
                            "May" + (i + 1), "", dir, events);
                    client.connect();
                    clients.add(client);
                    listeners.add(events);
                }
                for (ChatClient client : clients) {
                    for (int i = 0; i < 4; i++) {
                        client.sendChat(client.name() + " msg " + i);
                    }
                }
                for (Events events : listeners) {
                    check(events.chatLatch.await(10, TimeUnit.SECONDS),
                            "every concurrent client received all 20 broadcasts");
                }
                System.out.println("    " + count + " clients x 4 messages: OK");
            } finally {
                for (ChatClient client : clients) {
                    client.close();
                }
            }
        } finally {
            a.close();
            server.close();
            deleteTree(dir);
        }
    }

    /** Thiếu một chunk phải bị phát hiện, không được ghi tệp hỏng. */
    private static void interruptedFile() throws Exception {
        System.out.println("[3] Missing chunk is detected and journaled, no corrupt file saved");
        ChatServer server = new ChatServer(0, "GAP-CODE-2024", "Chu phong");
        server.start();
        Path dir = Files.createTempDirectory("chatcall-gap");
        Path log = dir.resolve("transfer-log.csv");
        Events events = new Events();
        ChatClient receiver = new ChatClient("127.0.0.1", server.port(), "Nhan",
                "GAP-CODE-2024", dir, events, log);
        RawRoom probe = null;
        try {
            receiver.connect();
            probe = new RawRoom("127.0.0.1", server.port(), "GAP-CODE-2024");
            waitFor(() -> events.users.get() == 2, 5_000, "probe visible in room");

            String id = "0011223344556677";
            probe.fileMeta(id, "gap.bin", 96);
            probe.chunk(id, 0, new byte[32]);
            probe.chunk(id, 2, new byte[32]);
            FileResult failed = await(events.files, 10_000, f -> !f.ok);
            check(failed.message.contains("chunk") || failed.message.contains("Thiếu"),
                    "receiver reports the missing chunk: " + failed.message);
            check(!savedFileExists(dir, "gap.bin"), "no corrupt file left in the folder");
            check(journalHas(log, "receive", "gap.bin", "aborted"),
                    "journal records the aborted transfer");
            System.out.println("    gap detected, temp file removed, journal line written");
        } finally {
            if (probe != null) {
                probe.close();
            }
            receiver.close();
            server.close();
            deleteTree(dir);
        }
    }

    private static boolean journalHas(Path log, String direction, String file, String result)
            throws IOException {
        if (!Files.exists(log)) {
            return false;
        }
        for (String line : Files.readAllLines(log)) {
            if (line.contains("," + direction + ",") && line.contains(file)
                    && line.contains("," + result + ",")) {
                return true;
            }
        }
        return false;
    }

    private static boolean savedFileExists(Path dir, String name) throws IOException {
        try (var stream = Files.list(dir)) {
            return stream.anyMatch(path -> path.getFileName().toString().contains(name));
        }
    }

    private static void check(boolean condition, String what) {
        if (!condition) {
            failures++;
            throw new AssertionError("FAILED: " + what);
        }
        System.out.println("    ok: " + what);
    }

    private static void waitFor(Check condition, long millis, String what) throws Exception {
        long end = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < end) {
            if (condition.ok()) {
                check(true, what);
                return;
            }
            Thread.sleep(25);
        }
        check(false, what);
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

    private interface Check {
        boolean ok();
    }

    private record Chat(String sender, String text) {
    }

    private record Voice(String sender, byte[] pcm) {
    }

    private record FileResult(String sender, String name, boolean ok, Path path, String message) {
    }

    private record Ack(String receiver, String name, boolean ok) {
    }

    private static final class Events implements ChatClient.Listener {
        final BlockingQueue<Chat> chats = new LinkedBlockingQueue<>();
        final BlockingQueue<Voice> voices = new LinkedBlockingQueue<>();
        final BlockingQueue<FileResult> files = new LinkedBlockingQueue<>();
        final BlockingQueue<Ack> acks = new LinkedBlockingQueue<>();
        final AtomicInteger users = new AtomicInteger();
        final AtomicLong latency = new AtomicLong(-1);
        final CountDownLatch chatLatch;

        Events() {
            this(0);
        }

        Events(int expectedChats) {
            this.chatLatch = new CountDownLatch(expectedChats);
        }

        @Override
        public void onChat(String sender, String text, long time) {
            chats.add(new Chat(sender, text));
            chatLatch.countDown();
        }

        @Override
        public void onUsers(java.util.List<String> names) {
            users.set(names.size());
        }

        @Override
        public void onVoice(String sender, byte[] pcm) {
            voices.add(new Voice(sender, pcm));
        }

        @Override
        public void onLatency(long millis) {
            latency.set(millis);
        }

        @Override
        public void onFile(String sender, String name, boolean ok, Path path, String message) {
            files.add(new FileResult(sender, name, ok, path, message));
        }

        @Override
        public void onFileAck(String receiver, String name, boolean ok, String message) {
            acks.add(new Ack(receiver, name, ok));
        }
    }
}
