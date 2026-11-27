package vn.chatcall;

import javax.swing.SwingUtilities;
import vn.chatcall.ui.MainFrame;
import vn.chatcall.ui.Theme;

/** Điểm khởi động ứng dụng Gọi & Nhắn. */
public final class Main {
    private Main() {
    }

    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
        SwingUtilities.invokeLater(() -> {
            Theme.install();
            new MainFrame().setVisible(true);
        });
    }
}
