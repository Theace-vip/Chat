package vn.chatcall.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.border.EmptyBorder;

/** Các thành phần giao diện nhỏ, tự vẽ để giữ phong cách thống nhất. */
public final class Widgets {
    private Widgets() {
    }

    public static JLabel text(String value, int size, int style, Color color) {
        JLabel label = new JLabel(value);
        label.setFont(Theme.FONT.deriveFont(style, size));
        label.setForeground(color);
        return label;
    }

    public static JLabel mute(String value) {
        return text(value, 11, Font.PLAIN, Theme.MUTED);
    }

    public static JTextField field() {
        JTextField field = new JTextField();
        field.setFont(Theme.FONT);
        field.setForeground(Theme.TEXT);
        field.setCaretColor(Theme.TEXT);
        field.setBackground(Color.WHITE);
        field.setOpaque(true);
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER, 1, true),
                new EmptyBorder(8, 11, 8, 11)));
        field.setPreferredSize(new Dimension(320, 38));
        return field;
    }

    public static String html(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static Graphics2D prepare(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        return g2;
    }

    public static class RoundedPanel extends JPanel {
        private final Color fill;
        private final int arc;

        public RoundedPanel(Color fill, int arc) {
            this.fill = fill;
            this.arc = arc;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = prepare(g);
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    public static class PrimaryButton extends JButton {
        public PrimaryButton(String text) {
            super(text);
            setFont(Theme.BOLD);
            setForeground(Color.WHITE);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(9, 18, 9, 18));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = prepare(g);
            Color fill;
            if (!isEnabled()) {
                fill = new Color(0xB8C4D8);
            } else if (getModel().isPressed()) {
                fill = Theme.ACCENT_HOVER.darker();
            } else if (getModel().isRollover()) {
                fill = Theme.ACCENT_HOVER;
            } else {
                fill = Theme.ACCENT;
            }
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 14, 14);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    public static class SoftButton extends JButton {
        private boolean active;

        public SoftButton(String text) {
            super(text);
            setFont(Theme.FONT.deriveFont(Font.BOLD, 12f));
            setForeground(Theme.TEXT);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(8, 14, 8, 14));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
        }

        public void setActive(boolean active) {
            this.active = active;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = prepare(g);
            Color fill;
            Color border;
            if (!isEnabled()) {
                fill = new Color(0xF8FAFC);
                border = Theme.BORDER;
            } else if (active) {
                fill = Theme.ACCENT_SOFT;
                border = new Color(0x93C5FD);
            } else if (getModel().isRollover() || getModel().isPressed()) {
                fill = new Color(0xF8FAFC);
                border = new Color(0xCBD5E1);
            } else {
                fill = Color.WHITE;
                border = Theme.BORDER;
            }
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
            g2.setColor(border);
            g2.setStroke(new BasicStroke(1f));
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 12, 12);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    public static class ModeButton extends JToggleButton {
        public ModeButton(String text) {
            super(text);
            setFont(Theme.FONT.deriveFont(Font.BOLD, 12f));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(8, 12, 8, 12));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setRolloverEnabled(true);
            setForeground(Theme.MUTED);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = prepare(g);
            if (isSelected()) {
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 10, 10);
                setForeground(Theme.ACCENT);
            } else {
                setForeground(Theme.MUTED);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    public static class Chip extends JLabel {
        private Color fill;
        private final int arc = 999;

        public Chip(String text, Color fill, Color foreground) {
            super(text, SwingConstants.CENTER);
            this.fill = fill;
            setForeground(foreground);
            setFont(Theme.FONT.deriveFont(Font.BOLD, 10.5f));
            setBorder(new EmptyBorder(4, 9, 4, 9));
            setOpaque(false);
        }

        public void setTone(Color fill, Color foreground) {
            this.fill = fill;
            setForeground(foreground);
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            Dimension size = super.getPreferredSize();
            FontMetrics metrics = getFontMetrics(getFont());
            Insets insets = getInsets();
            size.width = Math.max(size.width, metrics.stringWidth(getText()) + insets.left + insets.right);
            return size;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = prepare(g);
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, arc, arc);
            g2.dispose();
            super.paintComponent(g);
        }
    }
}
