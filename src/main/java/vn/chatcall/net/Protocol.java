package vn.chatcall.net;

/** Hằng số giao thức dùng chung cho server và client. */
public final class Protocol {
    public static final int VERSION = 2;

    // Handshake (SRP-6a)
    public static final int HELLO = 1;
    public static final int JOIN = 2;
    public static final int AUTH_OK = 3;
    public static final int ERROR = 4;
    public static final int CHALLENGE = 5;
    public static final int PROOF = 6;

    // Phòng
    public static final int CHAT = 10;
    public static final int SYSTEM = 11;
    public static final int USERS = 12;
    public static final int VOICE = 13;
    public static final int PING = 14;
    public static final int PONG = 15;

    // Tệp
    public static final int FILE_META = 20;
    public static final int FILE_CHUNK = 21;
    public static final int FILE_END = 22;
    public static final int FILE_ACK = 23;

    public static final int MAX_CLIENTS = 200;
    public static final int MAX_FRAME = 1_200_000;
    public static final int CHUNK_SIZE = 32 * 1024;
    public static final long MAX_FILE_SIZE = 2L * 1024 * 1024 * 1024;
    public static final int MAX_CHAT_CHARS = 4_000;
    public static final int MAX_NAME_CHARS = 32;
    public static final int MAX_VOICE_BYTES = 8_192;

    private Protocol() {
    }
}
