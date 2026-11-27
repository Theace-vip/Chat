package vn.chatcall.util;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Nhật ký truyền tệp: mỗi lần gửi/nhận tệp được ghi một dòng CSV để tra cứu sự cố.
 *
 * <p>Chỉ ghi siêu dữ liệu: thời điểm, chiều truyền, người gửi/nhận, tên tệp, kích
 * thước, số byte đã truyền, thời gian, kết quả kiểm tra SHA-256, lý do lỗi và
 * trạng thái mã hóa. Không ghi nội dung tệp, mã phòng hay khóa.</p>
 *
 * <p>Ghi nối tiếp, đồng bộ và best-effort: lỗi ghi nhật ký không được làm hỏng
 * việc truyền tệp. Vị trí mặc định {@code logs/transfer-log.csv}, đổi bằng
 * thuộc tính hệ thống {@code chatcall.log.dir}.</p>
 */
public final class TransferLog {

    public static final String OK = "ok";
    public static final String FAILED = "failed";
    public static final String ABORTED = "aborted";
    public static final String INCOMPLETE = "incomplete";
    public static final String SEND = "send";
    public static final String RECEIVE = "receive";
    public static final String RELAY = "relay";

    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Object LOCK = new Object();
    private static final String HEADER =
            "time,direction,peer,file,size_bytes,transferred_bytes,elapsed_ms,"
            + "sha256,result,reason,encrypted";

    private TransferLog() {
    }

    public static Path defaultPath() {
        return Paths.get(System.getProperty("chatcall.log.dir", "logs"))
                .resolve("transfer-log.csv");
    }

    public static void record(String direction, String peer, String file, long size,
            long transferred, long elapsedMillis, String sha256, String result, String reason,
            boolean encrypted) {
        append(defaultPath(), direction, peer, file, size, transferred, elapsedMillis,
                sha256, result, reason, encrypted);
    }

    public static void append(Path path, String direction, String peer, String file, long size,
            long transferred, long elapsedMillis, String sha256, String result, String reason,
            boolean encrypted) {
        if (path == null) {
            return;
        }
        String row = String.join(",",
                csv(LocalDateTime.now().format(TIME)),
                csv(direction),
                csv(peer),
                csv(file),
                Long.toString(size),
                Long.toString(transferred),
                Long.toString(Math.max(0, elapsedMillis)),
                csv(sha256),
                csv(result),
                csv(reason),
                encrypted ? "yes" : "no") + System.lineSeparator();
        synchronized (LOCK) {
            try {
                Path parent = path.toAbsolutePath().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                boolean exists = Files.exists(path);
                try (BufferedWriter writer = Files.newBufferedWriter(path,
                        StandardCharsets.UTF_8, StandardOpenOption.CREATE,
                        StandardOpenOption.APPEND)) {
                    if (!exists) {
                        writer.write(HEADER);
                        writer.write(System.lineSeparator());
                    }
                    writer.write(row);
                }
            } catch (IOException ignored) {
                // Nhật ký là phụ trợ: không được làm hỏng luồng truyền tệp.
            }
        }
    }

    /** Đọc tối đa {@code maxLines} dòng cuối để hiển thị hoặc kiểm thử. */
    public static java.util.List<String> tail(Path path, int maxLines) throws IOException {
        java.util.List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        int from = Math.max(0, lines.size() - maxLines);
        return java.util.List.copyOf(lines.subList(from, lines.size()));
    }

    private static String csv(String value) {
        String text = value == null ? "" : value;
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
    }
}
