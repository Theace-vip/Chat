package vn.chatcall.net;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Dẫn xuất khóa cho một phòng.
 *
 * <p>Khóa gốc = PBKDF2-HMAC-SHA256(mã phòng, salt || connId, 180.000 vòng).
 * Từ khóa gốc tách hai khóa AES-256 cho hai chiều, nhờ vậy nonce đếm từ 0 ở
 * mỗi chiều vẫn không trùng nhau.</p>
 */
public final class RoomCrypto {
    public static final int SALT_BYTES = 16;
    public static final int CONN_ID_BYTES = 16;
    public static final int VERIFIER_BYTES = 32;
    private static final int ITERATIONS = 180_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private RoomCrypto() {
    }

    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    public static byte[] baseKey(String password, byte[] salt, byte[] connId)
            throws GeneralSecurityException {
        byte[] saltAndId = new byte[salt.length + connId.length];
        System.arraycopy(salt, 0, saltAndId, 0, salt.length);
        System.arraycopy(connId, 0, saltAndId, salt.length, connId.length);
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), saltAndId, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec)
                    .getEncoded();
        } finally {
            spec.clearPassword();
            Arrays.fill(saltAndId, (byte) 0);
        }
    }

    public static byte[] verifier(byte[] baseKey) throws GeneralSecurityException {
        return hmac(baseKey, "chatcall-auth-v1");
    }

    public static SecretKey directionKey(byte[] baseKey, String direction)
            throws GeneralSecurityException {
        return new SecretKeySpec(hmac(baseKey, direction), "AES");
    }

    private static byte[] hmac(byte[] key, String label) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(label.getBytes(StandardCharsets.UTF_8));
    }
}
