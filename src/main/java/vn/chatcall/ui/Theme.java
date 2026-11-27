package vn.chatcall.ui;

import java.awt.Color;
import java.awt.Font;
import javax.swing.UIManager;

/** Bảng màu và font dùng chung cho giao diện. */
public final class Theme {
    public static final Color BG = new Color(0xF3F5F9);
    public static final Color CARD = Color.WHITE;
    public static final Color TEXT = new Color(0x0F172A);
    public static final Color MUTED = new Color(0x64748B);
    public static final Color BORDER = new Color(0xE2E8F0);
    public static final Color ACCENT = new Color(0x2563EB);
    public static final Color ACCENT_HOVER = new Color(0x1D4ED8);
    public static final Color ACCENT_SOFT = new Color(0xDBEAFE);
    public static final Color BUBBLE = new Color(0xF1F5F9);
    public static final Color DANGER = new Color(0xDC2626);
    public static final Color OK = new Color(0x059669);
    public static final Color WARN = new Color(0xB45309);
    public static final Color WARN_SOFT = new Color(0xFEF3C7);
    public static final Color OK_SOFT = new Color(0xD1FAE5);
    public static final Color SOFT_BLUE = new Color(0xEFF6FF);

    public static final Font FONT = new Font("Segoe UI", Font.PLAIN, 13);
    public static final Font SMALL = FONT.deriveFont(11f);
    public static final Font BOLD = FONT.deriveFont(Font.BOLD);
    public static final Font TITLE = FONT.deriveFont(Font.BOLD, 25f);
    public static final Font HEADING = FONT.deriveFont(Font.BOLD, 19f);

    private Theme() {
    }

    public static void install() {
        try {
            for (UIManager.LookAndFeelInfo info : UIManager.getInstalledLookAndFeels()) {
                if ("Nimbus".equals(info.getName())) {
                    UIManager.setLookAndFeel(info.getClassName());
                    break;
                }
            }
        } catch (Exception ignored) {
            // Dùng look and feel mặc định nếu Nimbus không có.
        }
        UIManager.put("control", BG);
        UIManager.put("info", CARD);
        UIManager.put("nimbusBase", ACCENT);
        UIManager.put("nimbusBlueGrey", BORDER);
        UIManager.put("nimbusLightBackground", CARD);
        UIManager.put("text", TEXT);
        UIManager.put("TextField.background", CARD);
        UIManager.put("TextField.foreground", TEXT);
        UIManager.put("TextField.caretForeground", TEXT);
        UIManager.put("TextArea.background", CARD);
        UIManager.put("ScrollPane.background", CARD);
        UIManager.put("Viewport.background", CARD);
        UIManager.put("Panel.background", BG);
        UIManager.put("Label.foreground", TEXT);
        UIManager.put("ToolTip.background", CARD);
        UIManager.put("defaultFont", FONT);
    }
}
