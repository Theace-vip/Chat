package vn.chatcall.net;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * SRP-6a theo công thức của RFC 5054, dùng SHA-256 và nhóm 2048-bit.
 *
 * <p>Mã phòng không bao giờ được gửi qua mạng. Hai bên chứng minh cùng biết mã
 * phòng rồi mới dẫn xuất khóa phiên; kẻ nghe lén chỉ thấy A, B, salt, M1, M2 và
 * không thể thử mã phòng ngoại tuyến từ transcript. Đây là điểm khác biệt so với
 * cách gửi HMAC verifier như phiên bản trước.</p>
 *
 * <p>Tham số nhóm lấy từ RFC 5054 Appendix A (2048-bit, g = 2). Test
 * {@code SelfTest} kiểm tra lại N và (N-1)/2 là số nguyên tố và g sinh toàn bộ
 * nhóm, nhờ vậy một hằng số sai sẽ bị phát hiện.</p>
 */
final class Srp {

    /** Định danh dùng trong x = H(s | H(I | ":" | P)); mỗi server một mã phòng. */
    static final String IDENTITY = "chatcall-room-v2";

    private static final String N_HEX = ("""
            AC6BDB41 324A9A9B F166DE5E 1389582F AF72B665 1987EE07 FC319294
            3DB56050 A37329CB B4A099ED 8193E075 7767A13D D52312AB 4B03310D
            CD7F48A9 DA04FD50 E8083969 EDB767B0 CF609517 9A163AB3 661A05FB
            D5FAAAE8 2918A996 2F0B93B8 55F97993 EC975EEA A80D740A DBF4FF74
            7359D041 D5C33EA7 1D281E44 6B14773B CA97B43A 23FB8016 76BD207A
            436C6481 F1D2B907 8717461A 5B9D32E6 88F87748 544523B5 24B0D57D
            5EA77A27 75D2ECFA 032CFBDB F52FB378 61602790 04E57AE6 AF874E73
            03CE5329 9CCC041C 7BC308D8 2A5698F3 A8D0C382 71AE35F8 E9DBFBB6
            94B5C803 D89F7AE4 35DE236D 525F5475 9B65E372 FCD68EF2 0FA7111F
            9E4AFF73""").replaceAll("\\s", "");

    static final BigInteger N = new BigInteger(N_HEX, 16);
    static final BigInteger G = BigInteger.valueOf(2);
    static final int PAD_BYTES = (N.bitLength() + 7) / 8;
    static final int PUBLIC_BYTES = PAD_BYTES;
    static final int PROOF_BYTES = 32;

    private static final BigInteger K = multiplier();
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] IDENTITY_BYTES = IDENTITY.getBytes(StandardCharsets.UTF_8);

    private Srp() {
    }

    static BigInteger randomExponent() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return new BigInteger(1, bytes);
    }

    /** Số nguyên dương tối giản, không có byte 0 ở đầu, như RFC yêu cầu cho N. */
    static byte[] minimal(BigInteger value) {
        byte[] raw = value.toByteArray();
        if (raw.length > 1 && raw[0] == 0) {
            return Arrays.copyOfRange(raw, 1, raw.length);
        }
        return raw;
    }

    /** PAD(): biểu diễn đúng PAD_BYTES byte, thêm 0 ở đầu nếu thiếu. */
    static byte[] pad(BigInteger value) {
        byte[] raw = minimal(value);
        byte[] out = new byte[PAD_BYTES];
        int copy = Math.min(raw.length, PAD_BYTES);
        System.arraycopy(raw, raw.length - copy, out, PAD_BYTES - copy, copy);
        return out;
    }

    static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (byte[] part : parts) {
                digest.update(part);
            }
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Thiếu SHA-256", e);
        }
    }

    private static BigInteger multiplier() {
        return new BigInteger(1, sha256(minimal(N), pad(G)));
    }

    private static BigInteger x(String password, byte[] salt) {
        byte[] inner = sha256(IDENTITY_BYTES, ":".getBytes(StandardCharsets.UTF_8),
                password.getBytes(StandardCharsets.UTF_8));
        return new BigInteger(1, sha256(salt, inner));
    }

    private static BigInteger u(BigInteger a, BigInteger b) {
        return new BigInteger(1, sha256(pad(a), pad(b)));
    }

    private static byte[] evidenceHash(byte[] hNxorHg, byte[] salt, BigInteger a, BigInteger b,
            byte[] sessionKey) {
        return sha256(hNxorHg, sha256(IDENTITY_BYTES), salt, pad(a), pad(b), sessionKey);
    }

    private static byte[] nXorG() {
        byte[] hn = sha256(minimal(N));
        byte[] hg = sha256(minimal(G));
        byte[] out = new byte[hn.length];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) (hn[i] ^ hg[i]);
        }
        return out;
    }

    /** Phía client: tạo A, kiểm tra B, dẫn xuất khóa phiên và chứng minh M1. */
    static final class Client {
        private final String password;
        private final BigInteger privateA;
        private final BigInteger publicA;
        private byte[] sessionKey;
        private byte[] proof;
        private byte[] expectedEvidence;

        Client(String password) {
            this.password = password == null ? "" : password;
            this.privateA = randomExponent();
            this.publicA = G.modPow(privateA, N);
        }

        BigInteger publicValue() {
            return publicA;
        }

        byte[] proof(byte[] salt, BigInteger serverB) throws GeneralSecurityException {
            if (serverB.mod(N).signum() == 0) {
                throw new GeneralSecurityException("Tham số máy chủ không hợp lệ.");
            }
            BigInteger x = x(password, salt);
            BigInteger v = G.modPow(x, N);
            BigInteger u = u(publicA, serverB);
            if (u.signum() == 0) {
                throw new GeneralSecurityException("Tham số máy chủ không hợp lệ.");
            }
            BigInteger base = serverB.subtract(K.multiply(v)).mod(N);
            BigInteger secret = base.modPow(privateA.add(u.multiply(x)), N);
            sessionKey = sha256(pad(secret));
            proof = evidenceHash(nXorG(), salt, publicA, serverB, sessionKey);
            expectedEvidence = sha256(pad(publicA), proof, sessionKey);
            return proof;
        }

        boolean verifyServer(byte[] serverEvidence) {
            return expectedEvidence != null && serverEvidence != null
                    && MessageDigest.isEqual(expectedEvidence, serverEvidence);
        }

        byte[] sessionKey() {
            return sessionKey;
        }
    }

    /** Phía server: giữ v, b, B và xác thực M1 rồi trả M2. */
    static final class Server {
        private final byte[] salt;
        private final BigInteger verifier;
        private final BigInteger privateB;
        private final BigInteger publicB;
        private byte[] sessionKey;
        private byte[] evidence;

        Server(String password, byte[] salt) {
            this.salt = Arrays.copyOf(salt, salt.length);
            this.verifier = G.modPow(x(password == null ? "" : password, salt), N);
            BigInteger b;
            BigInteger candidate;
            do {
                b = randomExponent();
                candidate = K.multiply(verifier).add(G.modPow(b, N)).mod(N);
            } while (candidate.mod(N).signum() == 0);
            this.privateB = b;
            this.publicB = candidate;
        }

        byte[] salt() {
            return Arrays.copyOf(salt, salt.length);
        }

        BigInteger publicValue() {
            return publicB;
        }

        boolean verify(BigInteger clientA, byte[] clientProof) throws GeneralSecurityException {
            if (clientA.mod(N).signum() == 0) {
                return false;
            }
            BigInteger u = u(clientA, publicB);
            if (u.signum() == 0) {
                return false;
            }
            BigInteger secret = clientA.multiply(verifier.modPow(u, N)).mod(N).modPow(privateB, N);
            sessionKey = sha256(pad(secret));
            byte[] expected = evidenceHash(nXorG(), salt, clientA, publicB, sessionKey);
            if (clientProof == null || !MessageDigest.isEqual(expected, clientProof)) {
                return false;
            }
            evidence = sha256(pad(clientA), expected, sessionKey);
            return true;
        }

        byte[] evidence() {
            return evidence;
        }

        byte[] sessionKey() {
            return sessionKey;
        }
    }

    /** Kiểm tra tham số nhóm: N và (N-1)/2 nguyên tố, g sinh nhóm con bậc 2q. */
    static boolean groupIsSound() {
        if (!N.isProbablePrime(64)) {
            return false;
        }
        if (!N.subtract(BigInteger.ONE).shiftRight(1).isProbablePrime(64)) {
            return false;
        }
        return G.modPow(N.subtract(BigInteger.ONE).shiftRight(1), N)
                .equals(N.subtract(BigInteger.ONE));
    }
}
