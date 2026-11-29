package vn.chatcall.ui;

import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.net.BindException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import vn.chatcall.media.VoiceEngine;
import vn.chatcall.net.ChatClient;
import vn.chatcall.net.ChatServer;
import vn.chatcall.util.Net;
import vn.chatcall.util.TransferLog;

/** Cửa sổ chính: sảnh tạo/tham gia và phòng chat, gọi thoại. */
public final class MainFrame extends JFrame {

    private final JPanel root = new JPanel(new BorderLayout());
    private final LobbyPanel lobby;
    private final ChatClient.Listener events = new Events();

    private volatile RoomPanel room;
    private volatile ChatClient client;
    private ChatServer server;
    private VoiceEngine voice;
    private volatile String myName = "";
    private volatile List<String> lastUsers = List.of();

    public MainFrame() {
        super("Gọi & Nhắn");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(900, 660));
        setSize(1_020, 740);
        setLocationRelativeTo(null);
        root.setBackground(Theme.BG);
        lobby = new LobbyPanel(new LobbyActions());
        root.add(lobby, BorderLayout.CENTER);
        setContentPane(root);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                room = null;
                closeResources();
                dispose();
                System.exit(0);
            }
        });
    }

    private final class LobbyActions implements LobbyPanel.Actions {
        @Override
        public void host(String name, int port, String code) {
            lobby.setBusy(true, "Đang mở phòng trên cổng " + port + "…");
            Thread.startVirtualThread(() -> {
                ChatServer createdServer = null;
                ChatClient createdClient = null;
                try {
                    createdServer = new ChatServer(port, code, name);
                    createdServer.start();
                    createdClient = new ChatClient("127.0.0.1", createdServer.port(),
                            name, code, Paths.get("received"), events);
                    createdClient.connect();
                    ChatServer serverRef = createdServer;
                    ChatClient clientRef = createdClient;
                    int actualPort = createdServer.port();
                    SwingUtilities.invokeLater(() ->
                            enterRoom(serverRef, clientRef, true, code, actualPort));
                } catch (Exception e) {
                    if (createdClient != null) {
                        createdClient.close();
                    }
                    if (createdServer != null) {
                        createdServer.close();
                    }
                    String message = describe(e, true);
                    SwingUtilities.invokeLater(() -> lobby.showError(message));
                }
            });
        }

        @Override
        public void join(String name, String host, int port, String code) {
            lobby.setBusy(true, "Đang kết nối tới " + host + ":" + port + "…");
            Thread.startVirtualThread(() -> {
                ChatClient joining = new ChatClient(host, port, name, code,
                        Paths.get("received"), events);
                try {
                    joining.connect();
                } catch (Exception e) {
                    joining.close();
                    String message = describe(e, false);
                    SwingUtilities.invokeLater(() -> lobby.showError(message));
                    return;
                }
                SwingUtilities.invokeLater(() ->
                        enterRoom(null, joining, false, code, port));
            });
        }
    }

    private void enterRoom(ChatServer hostedServer, ChatClient joinedClient,
            boolean host, String code, int port) {
        server = hostedServer;
        client = joinedClient;
        myName = joinedClient.name();

        String invite = null;
        if (host) {
            String address = Net.preferredAddress() + ":" + port;
            invite = "Địa chỉ " + address + "  ·  "
                    + (code.isBlank() ? "không mã hóa" : "mã phòng " + code);
        }
        RoomPanel created = new RoomPanel(joinedClient.roomName(), myName, host,
                joinedClient.isEncrypted(), invite, new RoomActions());
        room = created;

        root.removeAll();
        root.add(created, BorderLayout.CENTER);
        root.revalidate();
        root.repaint();
        setTitle("Gọi & Nhắn — " + joinedClient.roomName());

        lobby.reset();
        created.setUsers(lastUsers.isEmpty() ? List.of(myName) : lastUsers);
        created.addSystem(host
                ? "Phòng đã mở. Chia sẻ địa chỉ và mã phòng cho máy còn lại."
                : "Đã kết nối tới phòng của " + joinedClient.roomName() + ".");
        if (!joinedClient.isEncrypted()) {
            created.addNotice("Phòng không mã hóa. Chỉ nên dùng khi đã có VPN tin cậy.", false);
        }
        startVoice();
        created.focusInput();
    }

    private void startVoice() {
        try {
            VoiceEngine engine = new VoiceEngine(client::sendVoice);
            engine.start();
            voice = engine;
            RoomPanel current = room;
            if (current != null) {
                current.setMicOn(false);
            }
        } catch (Exception e) {
            RoomPanel current = room;
            if (current != null) {
                current.audioUnavailable(e.getMessage() == null
                        ? "không xác định" : e.getMessage());
            }
        }
    }

    private final class RoomActions implements RoomPanel.Actions {
        @Override
        public void send(String text) {
            ChatClient connection = client;
            if (connection == null) {
                return;
            }
            try {
                connection.sendChat(text);
            } catch (IOException e) {
                RoomPanel current = room;
                if (current != null) {
                    current.addNotice("Không gửi được: " + e.getMessage(), true);
                }
            }
        }

        @Override
        public void attachFile() {
            ChatClient connection = client;
            RoomPanel current = room;
            if (connection == null || current == null) {
                return;
            }
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("Chọn tệp để gửi tới phòng");
            if (chooser.showOpenDialog(MainFrame.this) != JFileChooser.APPROVE_OPTION) {
                return;
            }
            Path file = chooser.getSelectedFile().toPath();
            String fileName = file.getFileName().toString();
            long size = 0;
            try {
                size = Files.size(file);
            } catch (Exception ignored) {
            }
            final long fileSize = size;
            long now = System.currentTimeMillis();
            if (ChatMedia.isImage(fileName)) {
                current.addImageMessage(myName, file, fileName, fileSize, now, true);
            } else {
                current.addFileMessage(myName, file, fileName, fileSize, now, true);
            }
            Thread.startVirtualThread(() -> {
                try {
                    connection.sendFile(file);
                } catch (Exception e) {
                    SwingUtilities.invokeLater(() -> {
                        RoomPanel view = room;
                        if (view != null) {
                            view.addNotice("Gửi tệp thất bại: " + e.getMessage(), true);
                        }
                    });
                }
            });
        }

        @Override
        public void mic(boolean on) {
            VoiceEngine engine = voice;
            RoomPanel current = room;
            if (engine == null) {
                if (current != null) {
                    current.audioUnavailable("Không mở được micro/loa.");
                }
                return;
            }
            engine.setMicOn(on);
            if (current != null) {
                current.setMicOn(on);
            }
        }

        @Override
        public void transferLog() {
            Path log = TransferLog.defaultPath();
            try {
                if (Files.exists(log) && Desktop.isDesktopSupported()
                        && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                    Desktop.getDesktop().open(log.toFile());
                    return;
                }
            } catch (IOException | RuntimeException ignored) {
                // Không mở được bằng ứng dụng ngoài: hiển thị đường dẫn trong phòng.
            }
            RoomPanel current = room;
            if (current != null) {
                current.addSystem(Files.exists(log)
                        ? "Nhật ký truyền tệp: " + log.toAbsolutePath()
                        : "Chưa có sự cố nào được ghi. Nhật ký sẽ tạo tại: "
                                + log.toAbsolutePath());
            }
        }

        @Override
        public void leave() {
            leaveRoom();
        }
    }

    private void leaveRoom() {
        room = null;
        myName = "";
        lastUsers = List.of();
        closeResources();
        root.removeAll();
        root.add(lobby, BorderLayout.CENTER);
        root.revalidate();
        root.repaint();
        lobby.reset();
        setTitle("Gọi & Nhắn");
    }

    private void closeResources() {
        VoiceEngine engine = voice;
        voice = null;
        if (engine != null) {
            engine.close();
        }
        ChatClient connection = client;
        client = null;
        if (connection != null) {
            connection.close();
        }
        ChatServer hosted = server;
        server = null;
        if (hosted != null) {
            hosted.close();
        }
    }

    private String describe(Exception error, boolean hosting) {
        if (error instanceof BindException) {
            return "Cổng đang được dùng. Hãy chọn cổng khác hoặc tắt chương trình đang chiếm cổng.";
        }
        if (error instanceof ConnectException) {
            return "Không kết nối được tới máy chủ. Kiểm tra IP VPN, cổng và firewall.";
        }
        if (error instanceof SocketTimeoutException) {
            return "Hết thời gian kết nối. Kiểm tra VPN và firewall của máy chủ.";
        }
        if (error instanceof UnknownHostException) {
            return "Không tìm thấy địa chỉ máy chủ.";
        }
        String message = error.getMessage();
        return (hosting ? "Không mở được phòng: " : "Không tham gia được: ")
                + (message == null || message.isBlank()
                        ? error.getClass().getSimpleName() : message);
    }

    private final class Events implements ChatClient.Listener {
        @Override
        public void onChat(String sender, String text, long time) {
            RoomPanel current = room;
            if (current == null) {
                return;
            }
            SwingUtilities.invokeLater(() -> {
                if (room == current) {
                    current.addMessage(sender, text, time, sender.equals(myName));
                }
            });
        }

        @Override
        public void onSystem(String text, long time) {
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        current.addSystem(text);
                    }
                });
            }
        }

        @Override
        public void onUsers(List<String> users) {
            lastUsers = List.copyOf(users);
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        current.setUsers(lastUsers);
                    }
                });
            }
        }

        @Override
        public void onVoice(String sender, byte[] pcm) {
            VoiceEngine engine = voice;
            if (engine != null) {
                engine.play(pcm);
            }
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        current.showSpeaking(sender);
                    }
                });
            }
        }

        @Override
        public void onLatency(long millis) {
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        current.setLatency(millis);
                    }
                });
            }
        }

        @Override
        public void onFileStart(String sender, String name, long size) {
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        current.addSystem(sender + " đang gửi tệp '" + name + "'…");
                    }
                });
            }
        }

        @Override
        public void onFile(String sender, String name, boolean ok, Path path, String message) {
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        if (ok && path != null && Files.exists(path)) {
                            long size = 0;
                            try {
                                size = Files.size(path);
                            } catch (Exception ignored) {
                            }
                            long now = System.currentTimeMillis();
                            if (ChatMedia.isImage(name)) {
                                current.addImageMessage(sender, path, name, size, now, false);
                            } else {
                                current.addFileMessage(sender, path, name, size, now, false);
                            }
                        } else {
                            current.addFileNotice(sender, name, ok, path, message);
                        }
                    }
                });
            }
        }

        @Override
        public void onFileSent(String name, long size) {
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        current.addSystem("Đã gửi xong '" + name + "'. Đang chờ phản hồi…");
                    }
                });
            }
        }

        @Override
        public void onFileAck(String receiver, String name, boolean ok, String message) {
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        current.addNotice(receiver + (ok
                                ? " đã nhận tệp '" + name + "' · " + message
                                : " báo lỗi nhận tệp '" + name + "': " + message), !ok);
                    }
                });
            }
        }

        @Override
        public void onDisconnected(String reason) {
            RoomPanel current = room;
            if (current != null) {
                SwingUtilities.invokeLater(() -> {
                    if (room == current) {
                        current.setDisconnected(reason);
                    }
                });
            }
        }
    }
}
