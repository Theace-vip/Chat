package vn.chatcall.media;

import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/**
 * Thu micro và phát loa với PCM 16 kHz, mono, 16-bit.
 *
 * <p>Mỗi frame 20 ms = 640 byte. Thoại là best-effort: nếu hàng đợi phát đầy
 * thì bỏ frame cũ thay vì làm chậm chat/tệp.</p>
 */
public final class VoiceEngine implements AutoCloseable {

    public interface Sender {
        void send(byte[] pcm);
    }

    public static final int SAMPLE_RATE = 16_000;
    public static final int FRAME_BYTES = 640;
    private static final AudioFormat FORMAT =
            new AudioFormat(SAMPLE_RATE, 16, 1, true, false);

    private final Sender sender;
    private final ArrayBlockingQueue<byte[]> playback = new ArrayBlockingQueue<>(80);
    private volatile boolean running;
    private volatile boolean micOn;
    private TargetDataLine microphone;
    private SourceDataLine speaker;
    private Thread captureThread;
    private Thread playbackThread;

    public VoiceEngine(Sender sender) {
        this.sender = sender;
    }

    public static boolean supported() {
        return AudioSystem.isLineSupported(new DataLine.Info(TargetDataLine.class, FORMAT))
                && AudioSystem.isLineSupported(new DataLine.Info(SourceDataLine.class, FORMAT));
    }

    public void start() throws LineUnavailableException {
        if (running) {
            return;
        }
        if (!supported()) {
            throw new LineUnavailableException(
                    "Thiết bị âm thanh không hỗ trợ 16 kHz mono 16-bit.");
        }
        try {
            TargetDataLine input = (TargetDataLine) AudioSystem.getLine(
                    new DataLine.Info(TargetDataLine.class, FORMAT));
            input.open(FORMAT, FRAME_BYTES * 5);
            SourceDataLine output = (SourceDataLine) AudioSystem.getLine(
                    new DataLine.Info(SourceDataLine.class, FORMAT));
            output.open(FORMAT, FRAME_BYTES * 12);
            microphone = input;
            speaker = output;
            running = true;
            output.start();
            captureThread = new Thread(this::captureLoop, "chatcall-mic");
            captureThread.setDaemon(true);
            captureThread.start();
            playbackThread = new Thread(this::playbackLoop, "chatcall-speaker");
            playbackThread.setDaemon(true);
            playbackThread.start();
        } catch (LineUnavailableException | IllegalArgumentException e) {
            close();
            throw new LineUnavailableException(
                    "Không mở được micro/loa: " + e.getMessage());
        }
    }

    public void setMicOn(boolean on) {
        micOn = on;
    }

    public void play(byte[] pcm) {
        if (!running || pcm == null || pcm.length == 0) {
            return;
        }
        playback.offer(pcm);
    }

    private void captureLoop() {
        byte[] buffer = new byte[FRAME_BYTES];
        while (running) {
            try {
                int read = microphone.read(buffer, 0, buffer.length);
                if (read > 0 && micOn) {
                    sender.send(Arrays.copyOf(buffer, read));
                }
            } catch (RuntimeException e) {
                break;
            }
        }
    }

    private void playbackLoop() {
        while (running) {
            try {
                byte[] pcm = playback.poll(200, TimeUnit.MILLISECONDS);
                if (pcm != null) {
                    speaker.write(pcm, 0, pcm.length);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                return;
            }
        }
    }

    @Override
    public void close() {
        running = false;
        micOn = false;
        playback.clear();
        if (microphone != null) {
            microphone.stop();
            microphone.close();
            microphone = null;
        }
        if (speaker != null) {
            speaker.stop();
            speaker.close();
            speaker = null;
        }
        if (captureThread != null) {
            captureThread.interrupt();
            captureThread = null;
        }
        if (playbackThread != null) {
            playbackThread.interrupt();
            playbackThread = null;
        }
    }
}
