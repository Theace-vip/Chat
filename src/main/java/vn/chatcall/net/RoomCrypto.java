package vn.chatcall.net;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

/**
 * Dẫn xuất khóa phiên AES-256 cho một kết nối.
 *
 * <p>Khóa phiên lấy từ SRP-6a (xem {@link Srp}), sau đó tách hai khóa riêng cho
 * hai chiều bằng HMAC-SHA256. Mỗi kết nối có khóa khác nhau nên nonce đếm từ 0
 * ở mỗi chiều vẫn không trùng.</p>
 */
public final class RoomCrypto {
    public static final int SALT_BYTES = 16;
    private static final byte[] LABEL_C2S = "chatcall-c2s-v2".getBytes(StandardCharsets.UTF_8);
    private static final byte[] LABEL_S2C = "chatcall-s2c-v2".getBytes(StandardCharsets.UTF_8);
    private static final SecureRandom RANDOM = new SecureRandom();

    private RoomCrypto() {
    }

    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    /** Khóa gửi/nhận của client theo thứ tự {out, in}. */
    public static SecretKey[] clientKeys(byte[] sessionKey) throws GeneralSecurityException {
        return new SecretKey[] {key(sessionKey, LABEL_C2S), key(sessionKey, LABEL_S2C)};
    }

    /** Khóa gửi/nhận của server theo thứ tự {out, in}. */
    public static SecretKey[] serverKeys(byte[] sessionKey) throws GeneralSecurityException {
        return new SecretKey[] {key(sessionKey, LABEL_S2C), key(sessionKey, LABEL_C2S)};
    }

    private static SecretKey key(byte[] sessionKey, byte[] label) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(sessionKey, "HmacSHA256"));
        byte[] derived = mac.doFinal(label);
        try {
            return new SecretKeySpec(derived, "AES");
        } finally {
            Arrays.fill(derived, (byte) 0);
        }
    }
}
