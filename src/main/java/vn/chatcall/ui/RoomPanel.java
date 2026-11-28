package vn.chatcall.ui;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Image;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import vn.chatcall.ui.Widgets.PrimaryButton;

/** Giao diện một phòng đã kết nối. */
public final class RoomPanel extends JPanel {

    public interface Actions {
        void send(String text);

        void attachFile();

        void mic(boolean on);

        void transferLog();

        void leave();
    }

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault());
    private final Actions actions;
    private final JPanel messages = new JPanel();
    private final JScrollPane scroll;
    private final JTextField input = Widgets.field();
    private final PrimaryButton sendButton = new PrimaryButton("Gửi");
    private final Widgets.SoftButton attachButton = new Widgets.SoftButton("Gửi tệp");
    private final Widgets.SoftButton micButton = new Widgets.SoftButton("Bật mic");
    private final Widgets.Chip usersChip = new Widgets.Chip("1 người", Theme.ACCENT_SOFT, Theme.ACCENT);
    private final Widgets.Chip cryptoChip;
    private final Widgets.Chip latencyChip = new Widgets.Chip("— ms", new Color(0xF1F5F9), Theme.MUTED);
    private final JLabel speakingLabel = Widgets.mute("");
    private final JLabel micStatus = Widgets.mute("Mic tắt · nên dùng tai nghe");
    private final Timer speakingTimer;
    private boolean micOn;
    private boolean disconnected;

    public RoomPanel(String roomName, String myName, boolean host, boolean encrypted,
            String invite, Actions actions) {
        this.actions = actions;
        this.cryptoChip = new Widgets.Chip(
                encrypted ? "Đã mã hóa" : "Không mã hóa",
                encrypted ? Theme.OK_SOFT : Theme.WARN_SOFT,
                encrypted ? Theme.OK : Theme.WARN);
        setBackground(Theme.BG);
        setLayout(new BorderLayout(0, 12));
        setBorder(new EmptyBorder(18, 20, 12, 20));

        JPanel titleBox = new JPanel();
        titleBox.setOpaque(false);
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));
        JLabel title = Widgets.text("Phòng của " + roomName, 19, Font.BOLD, Theme.TEXT);
        titleBox.add(title);
        titleBox.add(Box.createVerticalStrut(2));
        titleBox.add(Widgets.mute("Bạn là " + myName + " · nhắn tin, bật mic để gọi thoại"));

        JPanel chips = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        chips.setOpaque(false);
        chips.add(usersChip);
        chips.add(cryptoChip);
        chips.add(latencyChip);
        Widgets.SoftButton log = new Widgets.SoftButton("Nhật ký tệp");
        log.setToolTipText("Mở nhật ký truyền tệp để tra cứu sự cố");
        log.addActionListener(e -> actions.transferLog());
        chips.add(log);
        Widgets.SoftButton leave = new Widgets.SoftButton("Rời phòng");
        leave.addActionListener(e -> actions.leave());
        chips.add(leave);

        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setOpaque(false);
        header.add(titleBox, BorderLayout.CENTER);
        header.add(chips, BorderLayout.EAST);

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setAlignmentX(LEFT_ALIGNMENT);
        header.setAlignmentX(LEFT_ALIGNMENT);
        top.add(header);

        if (host && invite != null && !invite.isBlank()) {
            Widgets.RoundedPanel inviteBar = new Widgets.RoundedPanel(Theme.SOFT_BLUE, 12);
            inviteBar.setLayout(new BorderLayout(10, 0));
            inviteBar.setBorder(new EmptyBorder(8, 12, 8, 8));
            inviteBar.setAlignmentX(LEFT_ALIGNMENT);
            JLabel inviteLabel = Widgets.text(invite, 12, Font.BOLD, new Color(0x1E40AF));
            inviteLabel.setToolTipText(invite);
            inviteBar.add(inviteLabel, BorderLayout.CENTER);
            Widgets.SoftButton copy = new Widgets.SoftButton("Sao chép");
            copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard()
                    .setContents(new StringSelection(invite), null));
            inviteBar.add(copy, BorderLayout.EAST);
            inviteBar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
            top.add(Box.createVerticalStrut(10));
            top.add(inviteBar);
        }

        messages.setLayout(new BoxLayout(messages, BoxLayout.Y_AXIS));
        messages.setBackground(Theme.CARD);
        messages.setBorder(new EmptyBorder(16, 18, 16, 18));
        scroll = new JScrollPane(messages);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getViewport().setBackground(Theme.CARD);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        Widgets.RoundedPanel messagesCard = new Widgets.RoundedPanel(Theme.CARD, 18);
        messagesCard.setLayout(new BorderLayout());
        messagesCard.add(scroll, BorderLayout.CENTER);

        input.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        sendButton.setPreferredSize(new Dimension(76, 38));
        micButton.setToolTipText("Bật/tắt micro và truyền thoại tới phòng");
        micButton.addActionListener(e -> {
            if (!disconnected) {
                actions.mic(!micOn);
            }
        });
        sendButton.addActionListener(e -> submit());
        attachButton.addActionListener(e -> {
            if (!disconnected) {
                actions.attachFile();
            }
        });
        input.addActionListener(e -> submit());

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(micButton);
        right.add(sendButton);

        Widgets.RoundedPanel composer = new Widgets.RoundedPanel(Theme.CARD, 16);
        composer.setLayout(new BorderLayout(8, 0));
        composer.setBorder(new EmptyBorder(10, 10, 10, 10));
        composer.add(attachButton, BorderLayout.WEST);
        composer.add(input, BorderLayout.CENTER);
        composer.add(right, BorderLayout.EAST);

        speakingLabel.setForeground(Theme.OK);
        JPanel statusRow = new JPanel(new BorderLayout());
        statusRow.setOpaque(false);
        statusRow.add(micStatus, BorderLayout.WEST);
        statusRow.add(speakingLabel, BorderLayout.EAST);

        JPanel bottom = new JPanel();
        bottom.setOpaque(false);
        bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
        bottom.add(composer);
        bottom.add(Box.createVerticalStrut(6));
        bottom.add(statusRow);

        add(top, BorderLayout.NORTH);
        add(messagesCard, BorderLayout.CENTER);
        add(bottom, BorderLayout.SOUTH);

        speakingTimer = new Timer(900, e -> speakingLabel.setText(""));
        speakingTimer.setRepeats(false);
        setEncrypted(encrypted);
        setMicOn(false);
    }

    public void focusInput() {
        SwingUtilities.invokeLater(input::requestFocusInWindow);
    }

    public void addMessage(String author, String text, long time, boolean own) {
        String body = "<font color='#0F172A'>" + Widgets.html(text).replace("\n", "<br>")
                + "</font>";
        JLabel bodyLabel = new JLabel("<html><body style='width:420px'>" + body + "</body></html>");
        bodyLabel.setFont(Theme.FONT);
        addBubble(own ? "Bạn" : author, bodyLabel, time, own);
    }

    public void addImageMessage(String author, Path path, String filename, long size, long time, boolean own) {
        JPanel card = new JPanel();
        card.setOpaque(false);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));

        JLabel imgLabel = new JLabel("Đang tải ảnh…", SwingConstants.CENTER);
        imgLabel.setFont(Theme.SMALL);
        imgLabel.setForeground(Theme.MUTED);
        imgLabel.setPreferredSize(new Dimension(240, 160));
        imgLabel.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        imgLabel.setToolTipText("Nhấp để phóng to ảnh");

        Thread.startVirtualThread(() -> {
            try {
                if (path != null && Files.exists(path)) {
                    BufferedImage original = ImageIO.read(path.toFile());
                    if (original != null) {
                        int maxW = 260;
                        int maxH = 200;
                        int origW = original.getWidth();
                        int origH = original.getHeight();
                        double scale = Math.min((double) maxW / origW, (double) maxH / origH);
                        int thumbW = Math.max(1, (int) Math.round(origW * scale));
                        int thumbH = Math.max(1, (int) Math.round(origH * scale));

                        Image scaled = original.getScaledInstance(thumbW, thumbH, Image.SCALE_SMOOTH);
                        ImageIcon icon = new ImageIcon(scaled);
                        SwingUtilities.invokeLater(() -> {
                            imgLabel.setIcon(icon);
                            imgLabel.setText("");
                            imgLabel.setPreferredSize(new Dimension(thumbW, thumbH));
                            card.revalidate();
                            refresh();
                        });
                    } else {
                        SwingUtilities.invokeLater(() -> imgLabel.setText("[Không xem được ảnh]"));
                    }
                }
            } catch (Exception e) {
                SwingUtilities.invokeLater(() -> imgLabel.setText("[Lỗi xem ảnh]"));
            }
        });

        imgLabel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                ImageViewer.open(path, filename);
            }
        });

        String captionText = filename;
        if (captionText.length() > 28) {
            captionText = captionText.substring(0, 25) + "…";
        }
        JLabel info = Widgets.text(captionText + " · " + ChatMedia.formatSize(size),
                11, Font.PLAIN, Theme.MUTED);
        info.setToolTipText(filename + " (" + ChatMedia.formatSize(size) + ")");
        info.setAlignmentX(LEFT_ALIGNMENT);
        imgLabel.setAlignmentX(LEFT_ALIGNMENT);

        card.add(imgLabel);
        card.add(Box.createVerticalStrut(6));
        card.add(info);

        addBubble(own ? "Bạn" : author, card, time, own);
    }

    public void addFileMessage(String author, Path path, String filename, long size, long time, boolean own) {
        JPanel card = new JPanel(new BorderLayout(10, 0));
        card.setOpaque(false);
        card.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        JComponent badge = ChatMedia.createFileBadge(filename);
        card.add(badge, BorderLayout.WEST);

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new BoxLayout(center, BoxLayout.Y_AXIS));

        String displayName = filename;
        if (displayName.length() > 24) {
            displayName = displayName.substring(0, 21) + "…";
        }
        JLabel nameLabel = Widgets.text(displayName, 13, Font.BOLD, Theme.TEXT);
        nameLabel.setToolTipText(filename);

        JLabel sizeLabel = Widgets.text(ChatMedia.formatSize(size), 11, Font.PLAIN, Theme.MUTED);

        center.add(nameLabel);
        center.add(Box.createVerticalStrut(2));
        center.add(sizeLabel);
        card.add(center, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        actions.setOpaque(false);

        JButton openBtn = new JButton("Mở");
        openBtn.setFont(Theme.SMALL);
        openBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        openBtn.addActionListener(e -> ChatMedia.openFile(path, this));

        JButton folderBtn = new JButton("Thư mục");
        folderBtn.setFont(Theme.SMALL);
        folderBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        folderBtn.addActionListener(e -> ChatMedia.openFolder(path, this));

        actions.add(openBtn);
        actions.add(folderBtn);
        card.add(actions, BorderLayout.EAST);

        card.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                ChatMedia.openFile(path, RoomPanel.this);
            }
        });

        card.setPreferredSize(new Dimension(320, 48));
        addBubble(own ? "Bạn" : author, card, time, own);
    }

    private void addBubble(String author, JComponent content, long time, boolean own) {
        JLabel meta = Widgets.text((own ? "Bạn" : author) + " · "
                + TIME.format(Instant.ofEpochMilli(time)), 10, Font.PLAIN, Theme.MUTED);
        meta.setHorizontalAlignment(own ? SwingConstants.RIGHT : SwingConstants.LEFT);

        Widgets.RoundedPanel bubble = new Widgets.RoundedPanel(
                own ? Theme.ACCENT_SOFT : Theme.BUBBLE, 15);
        bubble.setLayout(new BorderLayout());
        bubble.setBorder(new EmptyBorder(8, 12, 8, 12));
        bubble.add(content, BorderLayout.CENTER);

        JPanel column = new JPanel();
        column.setOpaque(false);
        column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
        meta.setAlignmentX(own ? RIGHT_ALIGNMENT : LEFT_ALIGNMENT);
        bubble.setAlignmentX(own ? RIGHT_ALIGNMENT : LEFT_ALIGNMENT);
        column.add(meta);
        column.add(Box.createVerticalStrut(3));
        column.add(bubble);

        JPanel row = new JPanel(new FlowLayout(own ? FlowLayout.RIGHT : FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.add(column);
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        messages.add(row);
        messages.add(Box.createVerticalStrut(10));
        refresh();
    }

    public void addSystem(String text) {
        addNotice(text, false);
    }

    public void addNotice(String text, boolean error) {
        JLabel label = new JLabel("<html><body style='width:560px;text-align:center'>"
                + "<font color='" + (error ? "#DC2626" : "#64748B") + "'>"
                + Widgets.html(text) + "</font></body></html>");
        label.setFont(Theme.SMALL.deriveFont(12f));
        label.setHorizontalAlignment(SwingConstants.CENTER);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        row.setOpaque(false);
        row.add(label);
        row.setAlignmentX(LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        messages.add(row);
        messages.add(Box.createVerticalStrut(8));
        refresh();
    }

    public void addFileNotice(String sender, String name, boolean ok, Path path, String message) {
        String detail = ok
                ? "Đã nhận · " + message + " · lưu tại " + (path == null ? "received" : path.getFileName())
                : "Không nhận được · " + message;
        addNotice(sender + " · tệp '" + name + "': " + detail, !ok);
    }

    public void setUsers(List<String> users) {
        usersChip.setText(users.size() + " người");
        usersChip.setToolTipText("<html>" + String.join("<br>",
                users.stream().map(Widgets::html).toList()) + "</html>");
    }

    public void setLatency(long millis) {
        latencyChip.setText(millis + " ms");
        latencyChip.setToolTipText("Độ trễ khứ hồi client ↔ server");
    }

    public void setEncrypted(boolean encrypted) {
        cryptoChip.setText(encrypted ? "Đã mã hóa" : "Không mã hóa");
        cryptoChip.setTone(encrypted ? Theme.OK_SOFT : Theme.WARN_SOFT,
                encrypted ? Theme.OK : Theme.WARN);
        cryptoChip.setToolTipText(encrypted
                ? "SRP-6a xác thực hai chiều, sau đó AES-256-GCM cho mọi frame"
                : "Chưa mã hóa · chỉ nên dùng trong VPN tin cậy");
    }

    public void setMicOn(boolean on) {
        micOn = on;
        micButton.setActive(on);
        micButton.setText(on ? "Tắt mic" : "Bật mic");
        micStatus.setText(on ? "Mic đang bật · nên dùng tai nghe" : "Mic tắt · nên dùng tai nghe");
    }

    public void audioUnavailable(String reason) {
        micButton.setEnabled(false);
        micStatus.setText("Không có âm thanh: " + reason);
    }

    public void showSpeaking(String name) {
        speakingLabel.setText("Đang nói: " + name);
        speakingTimer.restart();
    }

    public void setDisconnected(String reason) {
        disconnected = true;
        setMicOn(false);
        micButton.setEnabled(false);
        attachButton.setEnabled(false);
        sendButton.setEnabled(false);
        input.setEnabled(false);
        micStatus.setText("Đã mất kết nối");
        addNotice("Mất kết nối: " + reason, true);
    }

    private void submit() {
        if (disconnected) {
            return;
        }
        String text = input.getText().strip();
        if (text.isEmpty()) {
            return;
        }
        if (text.length() > 2_000) {
            addNotice("Tin nhắn tối đa 2.000 ký tự.", true);
            return;
        }
        actions.send(text);
        input.setText("");
    }

    private void refresh() {
        messages.revalidate();
        messages.repaint();
        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = scroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }
}
