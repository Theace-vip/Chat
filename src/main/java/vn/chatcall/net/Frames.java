package vn.chatcall.net;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Đóng gói và phân tích payload của giao thức. */
final class Frames {

    record Hello(int version, boolean authRequired, byte[] salt) {
    }

    record Join(String name, byte[] connId, byte[] verifier) {
    }

    record AuthOk(String roomName, String name) {
    }

    record ChatMsg(String sender, String text, long time) {
    }

    record SystemMsg(String text, long time) {
    }

    record VoiceMsg(String sender, byte[] pcm) {
    }

    record FileMeta(String sender, String id, String name, long size) {
    }

    record FileMetaFromSender(String id, String name, long size) {
    }

    record FileChunk(String id, byte[] data) {
    }

    record FileEnd(String id, String sha256) {
    }

    record FileAckFromReceiver(String id, boolean ok, String message) {
    }

    record FileAck(String id, String receiver, boolean ok, String message) {
    }

    private interface Body {
        void write(DataOutputStream out) throws IOException;
    }

    private Frames() {
    }

    private static byte[] make(int type, Body body) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(type);
            body.write(out);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static DataInputStream input(byte[] payload) {
        return new DataInputStream(new ByteArrayInputStream(payload));
    }

    private static void writeBytes(DataOutputStream out, byte[] data) throws IOException {
        out.writeInt(data.length);
        out.write(data);
    }

    private static byte[] readBytes(DataInputStream in, int max) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > max) {
            throw new IOException("Độ dài dữ liệu không hợp lệ.");
        }
        byte[] data = in.readNBytes(length);
        if (data.length != length) {
            throw new IOException("Dữ liệu bị cắt.");
        }
        return data;
    }

    private static void writeString(DataOutputStream out, String value) throws IOException {
        writeBytes(out, value.getBytes(StandardCharsets.UTF_8));
    }

    private static String readString(DataInputStream in, int maxChars) throws IOException {
        byte[] data = readBytes(in, maxChars * 4 + 16);
        String value = new String(data, StandardCharsets.UTF_8);
        if (value.length() > maxChars) {
            throw new IOException("Chuỗi quá dài.");
        }
        return value;
    }

    static byte[] hello(boolean authRequired, byte[] salt) {
        return make(Protocol.HELLO, out -> {
            out.writeInt(Protocol.VERSION);
            out.writeBoolean(authRequired);
            writeBytes(out, salt);
        });
    }

    static Hello parseHello(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        int version = in.readInt();
        boolean auth = in.readBoolean();
        byte[] salt = readBytes(in, 64);
        if (salt.length != RoomCrypto.SALT_BYTES) {
            throw new IOException("Salt không hợp lệ.");
        }
        return new Hello(version, auth, salt);
    }

    static byte[] join(String name, byte[] connId, byte[] verifier) {
        return make(Protocol.JOIN, out -> {
            writeString(out, name);
            writeBytes(out, connId);
            writeBytes(out, verifier);
        });
    }

    static Join parseJoin(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        String name = readString(in, Protocol.MAX_NAME_CHARS);
        byte[] connId = readBytes(in, 64);
        byte[] verifier = readBytes(in, 64);
        if (connId.length != RoomCrypto.CONN_ID_BYTES) {
            throw new IOException("ConnId không hợp lệ.");
        }
        return new Join(name, connId, verifier);
    }

    static byte[] authOk(String roomName, String assignedName) {
        return make(Protocol.AUTH_OK, out -> {
            writeString(out, roomName);
            writeString(out, assignedName);
        });
    }

    static AuthOk parseAuthOk(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        return new AuthOk(readString(in, Protocol.MAX_NAME_CHARS),
                readString(in, Protocol.MAX_NAME_CHARS));
    }

    static byte[] text(int type, String message) {
        return make(type, out -> writeString(out, message));
    }

    static String parseText(byte[] payload) throws IOException {
        return readString(input(payload), 2_000);
    }

    static byte[] chatFromClient(String text) {
        return make(Protocol.CHAT, out -> writeString(out, text));
    }

    static String parseChatFromClient(byte[] payload) throws IOException {
        return readString(input(payload), Protocol.MAX_CHAT_CHARS);
    }

    static byte[] chat(String sender, String text, long time) {
        return make(Protocol.CHAT, out -> {
            writeString(out, sender);
            writeString(out, text);
            out.writeLong(time);
        });
    }

    static ChatMsg parseChat(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        return new ChatMsg(readString(in, Protocol.MAX_NAME_CHARS),
                readString(in, Protocol.MAX_CHAT_CHARS), in.readLong());
    }

    static byte[] system(String text, long time) {
        return make(Protocol.SYSTEM, out -> {
            writeString(out, text);
            out.writeLong(time);
        });
    }

    static SystemMsg parseSystem(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        return new SystemMsg(readString(in, 500), in.readLong());
    }

    static byte[] users(List<String> names) {
        return make(Protocol.USERS, out -> {
            out.writeInt(names.size());
            for (String name : names) {
                writeString(out, name);
            }
        });
    }

    static List<String> parseUsers(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        int count = in.readInt();
        if (count < 0 || count > 200) {
            throw new IOException("Danh sách người dùng không hợp lệ.");
        }
        List<String> names = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            names.add(readString(in, Protocol.MAX_NAME_CHARS));
        }
        return names;
    }

    static byte[] voice(String sender, byte[] pcm) {
        return make(Protocol.VOICE, out -> {
            writeString(out, sender);
            writeBytes(out, pcm);
        });
    }

    static VoiceMsg parseVoice(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        String sender = readString(in, Protocol.MAX_NAME_CHARS);
        byte[] pcm = readBytes(in, Protocol.MAX_VOICE_BYTES);
        return new VoiceMsg(sender, pcm);
    }

    static byte[] number(int type, long value) {
        return make(type, out -> out.writeLong(value));
    }

    static long parseNumber(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        return in.readLong();
    }

    static byte[] fileMetaFromSender(String id, String name, long size) {
        return make(Protocol.FILE_META, out -> {
            writeString(out, id);
            writeString(out, name);
            out.writeLong(size);
        });
    }

    static FileMetaFromSender parseFileMetaFromSender(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        String id = readString(in, 32);
        String name = readString(in, 200);
        long size = in.readLong();
        return new FileMetaFromSender(id, name, size);
    }

    static byte[] fileMeta(String sender, String id, String name, long size) {
        return make(Protocol.FILE_META, out -> {
            writeString(out, sender);
            writeString(out, id);
            writeString(out, name);
            out.writeLong(size);
        });
    }

    static FileMeta parseFileMeta(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        return new FileMeta(readString(in, Protocol.MAX_NAME_CHARS),
                readString(in, 32), readString(in, 200), in.readLong());
    }

    static byte[] fileChunk(String id, byte[] data) {
        return fileChunk(id, data, 0, data.length);
    }

    static byte[] fileChunk(String id, byte[] data, int offset, int length) {
        return make(Protocol.FILE_CHUNK, out -> {
            writeString(out, id);
            out.writeInt(length);
            out.write(data, offset, length);
        });
    }

    static FileChunk parseFileChunk(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        String id = readString(in, 32);
        int length = in.readInt();
        if (length < 0 || length > Protocol.CHUNK_SIZE) {
            throw new IOException("Chunk không hợp lệ.");
        }
        byte[] data = in.readNBytes(length);
        if (data.length != length) {
            throw new IOException("Chunk bị cắt.");
        }
        return new FileChunk(id, data);
    }

    static byte[] fileEnd(String id, String sha256) {
        return make(Protocol.FILE_END, out -> {
            writeString(out, id);
            writeString(out, sha256);
        });
    }

    static FileEnd parseFileEnd(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        return new FileEnd(readString(in, 32), readString(in, 64));
    }

    static byte[] fileAckFromReceiver(String id, boolean ok, String message) {
        return make(Protocol.FILE_ACK, out -> {
            writeString(out, id);
            out.writeBoolean(ok);
            writeString(out, message);
        });
    }

    static FileAckFromReceiver parseFileAckFromReceiver(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        return new FileAckFromReceiver(readString(in, 32), in.readBoolean(),
                readString(in, 300));
    }

    static byte[] fileAck(String id, String receiver, boolean ok, String message) {
        return make(Protocol.FILE_ACK, out -> {
            writeString(out, id);
            writeString(out, receiver);
            out.writeBoolean(ok);
            writeString(out, message);
        });
    }

    static FileAck parseFileAck(byte[] payload) throws IOException {
        DataInputStream in = input(payload);
        return new FileAck(readString(in, 32), readString(in, Protocol.MAX_NAME_CHARS),
                in.readBoolean(), readString(in, 300));
    }
}
