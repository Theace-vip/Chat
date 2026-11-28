package vn.chatcall.ui;

import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import javax.swing.JComponent;
import javax.swing.JOptionPane;
import javax.swing.JPanel;

/** Tiện ích xử lý đa phương tiện (ảnh, tệp, mở tệp/thư mục) cho khung chat. */
public final class ChatMedia {

    private ChatMedia() {
    }

    public static boolean isImage(String filename) {
        if (filename == null || filename.isBlank()) {
            return false;
        }
        String lower = filename.toLowerCase(Locale.ROOT);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".png") || lower.endsWith(".gif")
                || lower.endsWith(".bmp") || lower.endsWith(".webp");
    }

    public static String formatSize(long bytes) {
        if (bytes < 0) {
            return "0 B";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
        }
        if (bytes < 1024 * 1024 * 1024) {
            return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
        }
        return String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    public static void openFile(Path path, Component parent) {
        if (path == null) {
            return;
        }
        Thread.startVirtualThread(() -> {
            try {
                if (!Files.exists(path)) {
                    JOptionPane.showMessageDialog(parent,
                            "Tệp không tồn tại hoặc đã bị xóa:\n" + path.toAbsolutePath(),
                            "Không tìm thấy tệp", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    Desktop.getDesktop().open(path.toFile());
                    return;
                }
                // Fallback trên Windows
                new ProcessBuilder("cmd", "/c", "start", "", path.toAbsolutePath().toString()).start();
            } catch (Exception e) {
                JOptionPane.showMessageDialog(parent,
                        "Không thể mở tệp: " + e.getMessage() + "\n" + path.toAbsolutePath(),
                        "Lỗi mở tệp", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    public static void openFolder(Path path, Component parent) {
        if (path == null) {
            return;
        }
        Thread.startVirtualThread(() -> {
            try {
                Path abs = path.toAbsolutePath();
                String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
                if (os.contains("win")) {
                    if (Files.exists(abs) && !Files.isDirectory(abs)) {
                        new ProcessBuilder("explorer.exe", "/select,", abs.toString()).start();
                        return;
                    }
                }
                Path dir = Files.isDirectory(abs) ? abs : abs.getParent();
                if (dir != null && Files.exists(dir)) {
                    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                        Desktop.getDesktop().open(dir.toFile());
                        return;
                    }
                    if (os.contains("win")) {
                        new ProcessBuilder("explorer.exe", dir.toString()).start();
                    }
                }
            } catch (Exception e) {
                JOptionPane.showMessageDialog(parent,
                        "Không thể mở thư mục: " + e.getMessage(),
                        "Lỗi mở thư mục", JOptionPane.ERROR_MESSAGE);
            }
        });
    }

    /** Tạo huy hiệu icon tệp đẹp mắt theo đuôi tệp. */
    public static JComponent createFileBadge(String filename) {
        String ext = "";
        int dot = filename == null ? -1 : filename.lastIndexOf('.');
        if (dot >= 0 && dot < filename.length() - 1) {
            ext = filename.substring(dot + 1).toUpperCase(Locale.ROOT);
        }
        if (ext.length() > 4) {
            ext = ext.substring(0, 4);
        }
        if (ext.isEmpty()) {
            ext = "FILE";
        }

        Color bg;
        switch (ext) {
            case "PDF" -> bg = new Color(0xEF4444);
            case "DOC", "DOCX" -> bg = new Color(0x2563EB);
            case "XLS", "XLSX", "CSV" -> bg = new Color(0x10B981);
            case "PPT", "PPTX" -> bg = new Color(0xF97316);
            case "ZIP", "RAR", "7Z", "TAR", "GZ" -> bg = new Color(0xD97706);
            case "TXT", "LOG", "JSON", "XML", "JAVA" -> bg = new Color(0x475569);
            case "MP3", "WAV", "OGG", "M4A" -> bg = new Color(0x8B5CF6);
            case "MP4", "MKV", "AVI", "MOV" -> bg = new Color(0xEC4899);
            default -> bg = new Color(0x64748B);
        }

        final String badgeText = ext;
        final Color badgeBg = bg;
        JPanel badge = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(badgeBg);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 10, 10);

                g2.setColor(Color.WHITE);
                g2.setFont(Theme.FONT.deriveFont(Font.BOLD, badgeText.length() > 3 ? 9f : 10f));
                var fm = g2.getFontMetrics();
                int textW = fm.stringWidth(badgeText);
                int textH = fm.getAscent() - fm.getDescent();
                int x = (getWidth() - textW) / 2;
                int y = (getHeight() + textH) / 2;
                g2.drawString(badgeText, x, y);
                g2.dispose();
            }
        };
        badge.setOpaque(false);
        badge.setPreferredSize(new Dimension(42, 42));
        badge.setMinimumSize(new Dimension(42, 42));
        badge.setMaximumSize(new Dimension(42, 42));
        return badge;
    }
}
