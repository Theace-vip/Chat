package vn.chatcall.net;

import java.math.BigInteger;
import java.security.MessageDigest;

/** Kiểm thử cấu trúc cho SRP-6a và nhóm 2048-bit lấy từ RFC 5054. */
public final class SrpCheck {

    private SrpCheck() {
    }

    public static void validate() throws Exception {
        if (Srp.N.bitLength() != 2048) {
            throw new AssertionError("Nhóm SRP phải là 2048-bit, nhận " + Srp.N.bitLength());
        }
        if (!Srp.N.isProbablePrime(64)) {
            throw new AssertionError("N không phải số nguyên tố");
        }
        if (!Srp.N.subtract(BigInteger.ONE).shiftRight(1).isProbablePrime(64)) {
            throw new AssertionError("N không phải số nguyên tố an toàn");
        }
        if (!Srp.groupIsSound()) {
            throw new AssertionError("g không sinh nhóm con bậc 2q");
        }
        if (Srp.PAD_BYTES != 256) {
            throw new AssertionError("PAD phải là 256 byte cho nhóm 2048-bit");
        }

        String password = "+m4t-khau-phong";
        byte[] salt = RoomCrypto.randomBytes(RoomCrypto.SALT_BYTES);
        Srp.Client client = new Srp.Client(password);
        Srp.Server server = new Srp.Server(password, salt);
        byte[] proof = client.proof(server.salt(), server.publicValue());
        if (!server.verify(client.publicValue(), proof)) {
            throw new AssertionError("Server không xác thực được client đúng mã");
        }
        if (!client.verifyServer(server.evidence())) {
            throw new AssertionError("Client không xác thực được server");
        }
        if (!MessageDigest.isEqual(client.sessionKey(), server.sessionKey())) {
            throw new AssertionError("Hai bên tính ra khóa phiên khác nhau");
        }

        Srp.Client impostor = new Srp.Client(password + "x");
        Srp.Server other = new Srp.Server(password, salt);
        byte[] wrong = impostor.proof(other.salt(), other.publicValue());
        if (other.verify(impostor.publicValue(), wrong)) {
            throw new AssertionError("Server chấp nhận sai mã phòng");
        }

        Srp.Client first = new Srp.Client(password);
        Srp.Server firstServer = new Srp.Server(password, salt);
        first.proof(firstServer.salt(), firstServer.publicValue());
        Srp.Client second = new Srp.Client(password);
        Srp.Server secondServer = new Srp.Server(password, salt);
        second.proof(secondServer.salt(), secondServer.publicValue());
        if (MessageDigest.isEqual(first.sessionKey(), second.sessionKey())) {
            throw new AssertionError("Hai phiên phải có khóa khác nhau");
        }

        // Transcript không còn verifier dò được: A, B, salt đổi mỗi phiên.
        if (first.publicValue().equals(second.publicValue())
                || firstServer.publicValue().equals(secondServer.publicValue())) {
            throw new AssertionError("Giá trị công khai phải ngẫu nhiên theo phiên");
        }
    }
}
