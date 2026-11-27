package vn.chatcall.util;

import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/** Chuẩn hóa tên tệp nhận từ mạng để tránh ghi đè hoặc thoát khỏi thư mục nhận. */
public final class Filenames {
    private static final Set<String> RESERVED = Set.of(
            "con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private Filenames() {
    }

    public static String safe(String raw) {
        String name = raw == null ? "" : raw.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\p{Cntrl}<>:\"/\\\\|?*]", "_").trim();
        while (name.endsWith(".")) {
            name = name.substring(0, name.length() - 1);
        }
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            name = "tep-nhan";
        }
        if (name.length() > 100) {
            int dot = name.lastIndexOf('.');
            String extension = dot > 0 && name.length() - dot <= 12 ? name.substring(dot) : "";
            name = name.substring(0, 100 - extension.length()) + extension;
        }
        int dot = name.indexOf('.');
        String stem = (dot > 0 ? name.substring(0, dot) : name).toLowerCase(Locale.ROOT);
        if (RESERVED.contains(stem)) {
            name = "_" + name;
        }
        return name;
    }

    public static Path unique(Path directory, String name) {
        Path candidate = directory.resolve(name);
        if (!Files.exists(candidate)) {
            return candidate;
        }
        String extension = "";
        String stem = name;
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            stem = name.substring(0, dot);
            extension = name.substring(dot);
        }
        for (int i = 2; i < 10_000; i++) {
            candidate = directory.resolve(stem + " (" + i + ")" + extension);
            if (!Files.exists(candidate)) {
                return candidate;
            }
        }
        return directory.resolve(stem + "-" + System.nanoTime() + extension);
    }

    /**
     * Giữ chỗ tên đích bằng createFile (atomic), tránh hai client cùng chọn một tên
     * khi nhận tệp đồng thời vào cùng thư mục.
     */
    public static synchronized Path reserve(Path directory, String name) throws IOException {
        for (int attempt = 0; attempt < 10_000; attempt++) {
            Path candidate = unique(directory, name);
            try {
                Files.createFile(candidate);
                return candidate;
            } catch (FileAlreadyExistsException ignored) {
                // Client khác vừa giữ tên này; thử tên kế tiếp.
            }
        }
        throw new IOException("Không tạo được tên tệp duy nhất.");
    }
}
