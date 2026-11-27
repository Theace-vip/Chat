package vn.chatcall.net;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import javax.crypto.SecretKey;

/**
 * Client tối giản dùng trong kiểm thử: hoàn tất SRP-6a rồi gửi frame tệp tùy ý.
 * Nhờ vậy kiểm thử được phản ứng của bên nhận với dữ liệu sai thứ tự.
 */
public final class RawRoom implements AutoCloseable {

    private final Wire wire;

    public RawRoom(String host, int port, String password) throws Exception {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 5_000);
        socket.setSoTimeout(15_000);
        this.wire = new Wire(socket);
        Frame hello = wire.read();
        Frames.Hello parsedHello = Frames.parseHello(hello.payload());
        Srp.Client srp = new Srp.Client(password);
        wire.writeFrame(Frames.join("Probe", Srp.minimal(srp.publicValue())));
        Frame challengeFrame = wire.read();
        if (challengeFrame.type() != Protocol.CHALLENGE) {
            throw new IllegalStateException("Không nhận được tham số SRP");
        }
        Frames.Challenge challenge = Frames.parseChallenge(challengeFrame.payload());
        wire.writeFrame(Frames.proof(srp.proof(challenge.salt(),
                new BigInteger(1, challenge.serverPublic()))));
        Frame reply = wire.read();
        if (reply.type() != Protocol.AUTH_OK) {
            throw new IllegalStateException("Không vào được phòng: " + reply.type());
        }
        if (!srp.verifyServer(Frames.parseAuthOk(reply.payload()).serverEvidence())) {
            throw new IllegalStateException("Server không chứng minh được mã phòng");
        }
        if (parsedHello.version() != Protocol.VERSION) {
            throw new IllegalStateException("Phiên bản không khớp");
        }
        SecretKey[] keys = RoomCrypto.clientKeys(srp.sessionKey());
        wire.enableEncryption(keys[0], keys[1]);
        socket.setSoTimeout(0);
    }

    public void fileMeta(String id, String name, long size) throws IOException {
        wire.writeFrame(Frames.fileMetaFromSender(id, name, size));
    }

    public void chunk(String id, long seq, byte[] data) throws IOException {
        wire.writeFrame(Frames.fileChunk(id, seq, data));
    }

    public void fileEnd(String id, String sha256) throws IOException {
        wire.writeFrame(Frames.fileEnd(id, sha256));
    }

    @Override
    public void close() throws IOException {
        wire.close();
    }
}
