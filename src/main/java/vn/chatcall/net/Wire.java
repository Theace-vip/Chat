package vn.chatcall.net;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Khung truyền có độ dài tường minh trên TCP.
 *
 * <p>Trước khi xác thực, frame là plaintext. Sau khi bật mã hóa, toàn bộ
 * frame được mã hóa AES-256-GCM với nonce đếm tăng dần theo từng chiều.
 * TCP bảo đảm thứ tự nên bên nhận kiểm tra được đúng nonce.</p>
 */
final class Wire implements Closeable {
    private final Socket socket;
    private final DataInputStream in;
    private final DataOutputStream out;
    private final Object writeLock = new Object();
    private Crypto crypto;

    Wire(Socket socket) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        socket.setKeepAlive(true);
        this.in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        this.out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
    }

    void setReadTimeout(int millis) throws IOException {
        socket.setSoTimeout(millis);
    }

    boolean isEncrypted() {
        return crypto != null;
    }

    void enableEncryption(SecretKey outKey, SecretKey inKey) {
        this.crypto = new Crypto(outKey, inKey);
    }

    void write(int type, byte[] payload) throws IOException {
        byte[] plain = new byte[payload.length + 1];
        plain[0] = (byte) type;
        System.arraycopy(payload, 0, plain, 1, payload.length);
        writeFrame(plain);
    }

    void writeFrame(byte[] plainFrame) throws IOException {
        synchronized (writeLock) {
            byte[] body;
            if (crypto == null) {
                body = plainFrame;
            } else {
                try {
                    body = crypto.encrypt(plainFrame);
                } catch (GeneralSecurityException e) {
                    throw new IOException("Không mã hóa được dữ liệu.", e);
                }
            }
            out.writeInt(body.length);
            out.write(body);
            out.flush();
        }
    }

    Frame read() throws IOException {
        int length = in.readInt();
        if (length < 1 || length > Protocol.MAX_FRAME) {
            throw new IOException("Kích thước frame không hợp lệ: " + length);
        }
        byte[] body = in.readNBytes(length);
        if (body.length != length) {
            throw new EOFException("Kết nối đóng giữa frame.");
        }
        byte[] plain;
        if (crypto == null) {
            plain = body;
        } else {
            try {
                plain = crypto.decrypt(body);
            } catch (GeneralSecurityException e) {
                throw new IOException("Dữ liệu không giải mã được hoặc đã bị sửa.", e);
            }
        }
        if (plain.length < 1) {
            throw new IOException("Frame rỗng.");
        }
        return new Frame(plain[0] & 0xFF, Arrays.copyOfRange(plain, 1, plain.length));
    }

    @Override
    public void close() throws IOException {
        socket.close();
    }

    /** Mã hóa/giải mã một chiều với nonce 96-bit đếm tăng dần. */
    private static final class Crypto {
        private final SecretKey outKey;
        private final SecretKey inKey;
        private long outCounter;
        private long inCounter;

        Crypto(SecretKey outKey, SecretKey inKey) {
            this.outKey = outKey;
            this.inKey = inKey;
        }

        synchronized byte[] encrypt(byte[] plain) throws GeneralSecurityException {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, outKey, new GCMParameterSpec(128, nonce(outCounter++)));
            return cipher.doFinal(plain);
        }

        synchronized byte[] decrypt(byte[] cipherText) throws GeneralSecurityException {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, inKey, new GCMParameterSpec(128, nonce(inCounter++)));
            return cipher.doFinal(cipherText);
        }

        private static byte[] nonce(long counter) {
            byte[] nonce = new byte[12];
            long value = counter;
            for (int i = 11; i >= 4; i--) {
                nonce[i] = (byte) value;
                value >>>= 8;
            }
            return nonce;
        }
    }
}
