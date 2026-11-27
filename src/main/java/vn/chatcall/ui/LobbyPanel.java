package vn.chatcall.ui;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.util.Locale;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.border.EmptyBorder;
import vn.chatcall.ui.Widgets.ModeButton;
import vn.chatcall.ui.Widgets.PrimaryButton;
import vn.chatcall.ui.Widgets.RoundedPanel;
import vn.chatcall.util.Codes;

/** Sảnh chọn tạo phòng hoặc tham gia phòng. */
public final class LobbyPanel extends JPanel {

    public interface Actions {
        void host(String name, int port, String code);

        void join(String name, String host, int port, String code);
    }

    private final Actions actions;
    private final CardLayout formCards = new CardLayout();
    private final JPanel formStack = new JPanel(formCards);
    private final ModeButton hostMode = new ModeButton("Tạo phòng");
    private final ModeButton joinMode = new ModeButton("Tham gia");
    private final PrimaryButton primary = new PrimaryButton("Tạo phòng");
    private final JLabel errorLabel = new JLabel();
    private final JLabel statusLabel = Widgets.mute("");

    private final JTextField hostName = Widgets.field();
    private final JTextField hostPort = Widgets.field();
    private final JTextField hostCode = Widgets.field();
    private final JTextField joinName = Widgets.field();
    private final JTextField joinHost = Widgets.field();
    private final JTextField joinPort = Widgets.field();
    private final JTextField joinCode = Widgets.field();

    private boolean hosting = true;

    public LobbyPanel(Actions actions) {
        this.actions = actions;
        setBackground(Theme.BG);
        setLayout(new GridBagLayout());

        RoundedPanel card = new RoundedPanel(Theme.CARD, 22);
        card.setLayout(new javax.swing.BoxLayout(card, javax.swing.BoxLayout.Y_AXIS));
        card.setBorder(new EmptyBorder(26, 30, 26, 30));
        card.setMaximumSize(new Dimension(600, 1_000));

        JPanel heading = new JPanel(new BorderLayout());
        heading.setOpaque(false);
        heading.setAlignmentX(LEFT_ALIGNMENT);
        JLabel title = Widgets.text("Gọi & Nhắn", 25, Font.BOLD, Theme.TEXT);
        JLabel subtitle = Widgets.mute("Nhắn tin, gọi thoại và gửi tệp giữa hai máy khác mạng.");
        JPanel titleBox = new JPanel();
        titleBox.setOpaque(false);
        titleBox.setLayout(new javax.swing.BoxLayout(titleBox, javax.swing.BoxLayout.Y_AXIS));
        titleBox.add(title);
        titleBox.add(javax.swing.Box.createVerticalStrut(3));
        titleBox.add(subtitle);
        heading.add(titleBox, BorderLayout.WEST);
        Widgets.Chip transport = new Widgets.Chip("TCP · JAVA", Theme.ACCENT_SOFT, Theme.ACCENT);
        heading.add(transport, BorderLayout.EAST);

        RoundedPanel modes = new RoundedPanel(new Color(0xF1F5F9), 12);
        modes.setLayout(new GridLayout(1, 2, 4, 4));
        modes.setBorder(new EmptyBorder(4, 4, 4, 4));
        modes.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        modes.setAlignmentX(LEFT_ALIGNMENT);
        ButtonGroup group = new ButtonGroup();
        group.add(hostMode);
        group.add(joinMode);
        modes.add(hostMode);
        modes.add(joinMode);

        hostPort.setText("5050");
        hostCode.setText(Codes.roomCode());
        joinHost.setText("127.0.0.1");
        joinPort.setText("5050");
        hostName.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        hostPort.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        hostCode.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        joinName.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        joinHost.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        joinPort.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        joinCode.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));

        formStack.setOpaque(false);
        formStack.setAlignmentX(LEFT_ALIGNMENT);
        formStack.add(buildHostForm(), "host");
        formStack.add(buildJoinForm(), "join");

        errorLabel.setFont(Theme.FONT.deriveFont(12f));
        errorLabel.setForeground(Theme.DANGER);
        errorLabel.setAlignmentX(LEFT_ALIGNMENT);
        statusLabel.setAlignmentX(LEFT_ALIGNMENT);

        primary.setAlignmentX(LEFT_ALIGNMENT);
        primary.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));

        JLabel footer = new JLabel("<html><div style='width:410px;color:#64748B;'>"
                + "Máy A tạo phòng, máy B nhập IP VPN của máy A. "
                + "Mã phòng dùng để mã hóa dữ liệu; để trống chỉ nên dùng khi thử trong VPN."
                + "</div></html>");
        footer.setFont(Theme.SMALL);
        footer.setAlignmentX(LEFT_ALIGNMENT);

        card.add(heading);
        card.add(javax.swing.Box.createVerticalStrut(20));
        card.add(modes);
        card.add(javax.swing.Box.createVerticalStrut(18));
        card.add(formStack);
        card.add(javax.swing.Box.createVerticalStrut(6));
        card.add(errorLabel);
        card.add(statusLabel);
        card.add(javax.swing.Box.createVerticalStrut(10));
        card.add(primary);
        card.add(javax.swing.Box.createVerticalStrut(12));
        card.add(footer);

        JLabel tip = new JLabel("<html><div style='text-align:center;width:540px;color:#94A3B8;'>"
                + "Gợi ý: bật Tailscale hoặc ZeroTier trên cả hai máy, dùng IP 100.x để kết nối."
                + "</div></html>");
        tip.setFont(Theme.SMALL);

        JPanel center = new JPanel();
        center.setOpaque(false);
        center.setLayout(new javax.swing.BoxLayout(center, javax.swing.BoxLayout.Y_AXIS));
        card.setAlignmentX(CENTER_ALIGNMENT);
        tip.setAlignmentX(CENTER_ALIGNMENT);
        center.add(javax.swing.Box.createVerticalGlue());
        center.add(card);
        center.add(javax.swing.Box.createVerticalStrut(14));
        center.add(tip);
        center.add(javax.swing.Box.createVerticalGlue());

        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.weightx = 1;
        gc.weighty = 1;
        gc.anchor = GridBagConstraints.CENTER;
        add(center, gc);

        hostMode.setSelected(true);
        hostMode.addActionListener(e -> setMode(true));
        joinMode.addActionListener(e -> setMode(false));
        primary.addActionListener(e -> submit());
        for (JTextField field : new JTextField[] {hostName, hostPort, hostCode,
                joinName, joinHost, joinPort, joinCode}) {
            field.addActionListener(e -> submit());
        }
        setMode(true);
    }

    private JPanel buildHostForm() {
        JPanel form = form();
        form.add(fieldBlock("Tên hiển thị", hostName));
        form.add(javax.swing.Box.createVerticalStrut(10));
        form.add(fieldBlock("Cổng máy chủ (1024–65535)", hostPort));
        form.add(javax.swing.Box.createVerticalStrut(10));

        JPanel codeRow = new JPanel(new BorderLayout(8, 0));
        codeRow.setOpaque(false);
        codeRow.setAlignmentX(LEFT_ALIGNMENT);
        codeRow.add(hostCode, BorderLayout.CENTER);
        Widgets.SoftButton regenerate = new Widgets.SoftButton("Mã mới");
        regenerate.addActionListener(e -> hostCode.setText(Codes.roomCode()));
        codeRow.add(regenerate, BorderLayout.EAST);
        codeRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 38));
        form.add(fieldBlock("Mã phòng (bật SRP-6a + AES-256-GCM)", codeRow));
        return form;
    }

    private JPanel buildJoinForm() {
        JPanel form = form();
        form.add(fieldBlock("Tên hiển thị", joinName));
        form.add(javax.swing.Box.createVerticalStrut(10));
        form.add(fieldBlock("Địa chỉ máy chủ (IP VPN hoặc LAN)", joinHost));
        form.add(javax.swing.Box.createVerticalStrut(10));
        form.add(fieldBlock("Cổng (1024–65535)", joinPort));
        form.add(javax.swing.Box.createVerticalStrut(10));
        form.add(fieldBlock("Mã phòng", joinCode));
        return form;
    }

    private static JPanel form() {
        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new javax.swing.BoxLayout(form, javax.swing.BoxLayout.Y_AXIS));
        form.setAlignmentX(LEFT_ALIGNMENT);
        return form;
    }

    private static JPanel fieldBlock(String label, JComponent component) {
        JPanel block = new JPanel();
        block.setOpaque(false);
        block.setLayout(new javax.swing.BoxLayout(block, javax.swing.BoxLayout.Y_AXIS));
        block.setAlignmentX(LEFT_ALIGNMENT);
        JLabel fieldLabel = Widgets.mute(label);
        fieldLabel.setAlignmentX(LEFT_ALIGNMENT);
        component.setAlignmentX(LEFT_ALIGNMENT);
        block.add(fieldLabel);
        block.add(javax.swing.Box.createVerticalStrut(4));
        block.add(component);
        block.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        return block;
    }

    private void setMode(boolean host) {
        hosting = host;
        hostMode.setSelected(host);
        joinMode.setSelected(!host);
        formCards.show(formStack, host ? "host" : "join");
        primary.setText(host ? "Tạo phòng" : "Tham gia phòng");
        clearError();
        statusLabel.setText("");
    }

    private void submit() {
        if (!primary.isEnabled()) {
            return;
        }
        clearError();
        boolean host = hosting;
        String name = (host ? hostName : joinName).getText().trim();
        String portText = (host ? hostPort : joinPort).getText().trim();
        String code = (host ? hostCode : joinCode).getText().trim().toUpperCase(Locale.ROOT);

        if (name.isEmpty()) {
            showError("Hãy nhập tên hiển thị.");
            return;
        }
        if (name.length() > 32) {
            showError("Tên hiển thị tối đa 32 ký tự.");
            return;
        }
        int port;
        try {
            port = Integer.parseInt(portText);
        } catch (NumberFormatException e) {
            showError("Cổng phải là số từ 1024 đến 65535.");
            return;
        }
        if (port < 1024 || port > 65535) {
            showError("Cổng phải từ 1024 đến 65535.");
            return;
        }
        if (!code.isEmpty() && code.length() < 8) {
            showError("Mã phòng cần ít nhất 8 ký tự để khó dò (hoặc để trống).");
            return;
        }
        if (host) {
            actions.host(name, port, code);
        } else {
            String server = joinHost.getText().trim();
            if (server.isEmpty()) {
                showError("Hãy nhập địa chỉ IP của máy tạo phòng.");
                return;
            }
            actions.join(name, server, port, code);
        }
    }

    public void setBusy(boolean busy, String message) {
        primary.setEnabled(!busy);
        primary.setText(busy
                ? (hosting ? "Đang mở phòng…" : "Đang kết nối…")
                : (hosting ? "Tạo phòng" : "Tham gia phòng"));
        statusLabel.setText(message == null ? "" : message);
    }

    public void showError(String message) {
        setBusy(false, "");
        errorLabel.setText("<html><div style='width:410px;'>" + Widgets.html(message) + "</div></html>");
    }

    public void reset() {
        clearError();
        setBusy(false, "");
    }

    private void clearError() {
        errorLabel.setText("");
    }

}
