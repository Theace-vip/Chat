package vn.chatcall.util;

import java.security.SecureRandom;

/**
 * Mã phòng ngẫu nhiên, tránh ký tự dễ nhầm.
 *
 * <p>Mã mặc định dài 10 ký tự (~50 bit) để dò trực tuyến là bất khả thi; SRP
 * bảo vệ transcript khỏi dò ngoại tuyến, còn độ dài này bảo vệ thêm trước dò
 * trực tuyến có giới hạn tần suất.</p>
 */
public final class Codes {
    private static final char[] ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    public static final int LENGTH = 10;

    private Codes() {
    }

    public static String roomCode() {
        StringBuilder code = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            code.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return code.toString();
    }
}
