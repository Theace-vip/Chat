package vn.chatcall.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;

/** Cửa sổ hiển thị ảnh phóng to riêng biệt giống Zalo. */
public final class ImageViewer extends JFrame {

    private final Path imagePath;
    private final String fileName;
    private BufferedImage image;
    private final JLabel statusLabel = new JLabel("Đang tải ảnh…");
    private final ImageCanvas canvas = new ImageCanvas();

    public static void open(Path path, String fileName) {
        SwingUtilities.invokeLater(() -> {
            ImageViewer viewer = new ImageViewer(path, fileName);
            viewer.setVisible(true);
        });
    }

    private ImageViewer(Path path, String fileName) {
        super("Xem ảnh — " + fileName);
        this.imagePath = path;
        this.fileName = fileName;

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(920, 680);
        setMinimumSize(new Dimension(480, 360));
        setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(new Color(0x0F, 0x17, 0x2A));

        // Header thanh công cụ
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBackground(new Color(0x0F, 0x17, 0x2A));
        header.setBorder(new EmptyBorder(10, 16, 10, 16));

        JPanel titleBox = new JPanel();
        titleBox.setOpaque(false);
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));

        JLabel title = new JLabel(fileName);
        title.setFont(Theme.FONT.deriveFont(Font.BOLD, 14f));
        title.setForeground(Color.WHITE);

        statusLabel.setFont(Theme.SMALL);
        statusLabel.setForeground(new Color(0x94, 0xA3, 0xB8));

        titleBox.add(title);
        titleBox.add(Box.createVerticalStrut(2));
        titleBox.add(statusLabel);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);

        JButton openExternal = createHeaderButton("Mở ứng dụng ngoài");
        openExternal.addActionListener(e -> ChatMedia.openFile(imagePath, this));

        JButton openFolder = createHeaderButton("Mở thư mục");
        openFolder.addActionListener(e -> ChatMedia.openFolder(imagePath, this));

        JButton close = createHeaderButton("Đóng");
        close.addActionListener(e -> dispose());

        actions.add(openExternal);
        actions.add(openFolder);
        actions.add(close);

        header.add(titleBox, BorderLayout.CENTER);
        header.add(actions, BorderLayout.EAST);

        root.add(header, BorderLayout.NORTH);
        root.add(canvas, BorderLayout.CENTER);

        setContentPane(root);

        loadImageAsync();
    }

    private JButton createHeaderButton(String text) {
        JButton btn = new JButton(text);
        btn.setFont(Theme.SMALL);
        btn.setForeground(Color.WHITE);
        btn.setBackground(new Color(0x33, 0x41, 0x55));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.setFocusPainted(false);
        btn.setBorder(new EmptyBorder(6, 12, 6, 12));
        return btn;
    }

    private void loadImageAsync() {
        Thread.startVirtualThread(() -> {
            try {
                if (imagePath != null && Files.exists(imagePath)) {
                    BufferedImage loaded = ImageIO.read(imagePath.toFile());
                    long size = Files.size(imagePath);
                    SwingUtilities.invokeLater(() -> {
                        if (loaded != null) {
                            this.image = loaded;
                            statusLabel.setText(loaded.getWidth() + " × " + loaded.getHeight()
                                    + " px · " + ChatMedia.formatSize(size));
                            canvas.repaint();
                        } else {
                            statusLabel.setText("Không đọc được định dạng ảnh.");
                        }
                    });
                } else {
                    SwingUtilities.invokeLater(() -> statusLabel.setText("Không tìm thấy tệp ảnh."));
                }
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> statusLabel.setText("Lỗi đọc ảnh: " + e.getMessage()));
            }
        });
    }

    private final class ImageCanvas extends JPanel {
        ImageCanvas() {
            setBackground(new Color(0x02, 0x06, 0x17));
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (image == null) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int panelW = getWidth();
            int panelH = getHeight();
            int imgW = image.getWidth();
            int imgH = image.getHeight();

            if (panelW <= 0 || panelH <= 0 || imgW <= 0 || imgH <= 0) {
                g2.dispose();
                return;
            }

            // Tỉ lệ vừa vặn khung hình (fit)
            double scale = Math.min((double) panelW / imgW, (double) panelH / imgH);
            // Nếu ảnh nhỏ hơn màn hình, có thể giữ nguyên kích thước 100% nếu muốn, hoặc scale up nhẹ
            if (scale > 1.0) {
                scale = 1.0;
            }

            int drawW = Math.max(1, (int) Math.round(imgW * scale));
            int drawH = Math.max(1, (int) Math.round(imgH * scale));
            int x = (panelW - drawW) / 2;
            int y = (panelH - drawH) / 2;

            g2.drawImage(image, x, y, drawW, drawH, null);
            g2.dispose();
        }
    }
}
