# Gọi & Nhắn — Bài 04

Ứng dụng desktop Java để **nhắn tin, gọi thoại và gửi tệp** giữa hai máy thuộc hai mạng khác nhau. Kết nối chạy trên TCP; khi phòng có mã, toàn bộ frame được mã hóa **AES-256-GCM** với khóa dẫn xuất từ mã phòng.

## Chức năng

- Tạo phòng hoặc tham gia bằng IP VPN/LAN và cổng.
- Chat thời gian thực, có số người và độ trễ khứ hồi (ping mỗi 2 giây).
- Gọi thoại một chiều/đa chiều đơn giản: bật mic để truyền PCM 16 kHz tới những người còn lại.
- Gửi tệp theo chunk 32 KB, không nạp cả tệp vào RAM; bên nhận kiểm tra kích thước và **SHA-256**, gửi ACK/NACK lại bên gửi.
- Tối đa 50 kết nối mỗi phòng, tệp tối đa 2 GB.
- Có chế độ không mã hóa (mã phòng để trống) để đối chiếu khi demo.

## Yêu cầu

- JDK 21 trở lên.
- NetBeans (bản có Maven) hoặc dùng `build.bat`/`run.bat` trên Windows.
- Hai máy đã nối với nhau bằng VPN, hoặc có đường SSH/port forwarding phù hợp.
- Micro và loa nếu muốn thử gọi thoại; nên dùng tai nghe để tránh vọng.

## Mở bằng NetBeans

1. `File → Open Project…`
2. Chọn thư mục project (thư mục có `pom.xml`).
3. NetBeans nhận đây là **Java with Maven**. Bấm **Run** (F6).

Nếu dùng dòng lệnh có Maven:

```bash
mvn clean package
java -jar target/goi-va-nhan.jar
```

Không có Maven trên máy Windows vẫn chạy được:

```bat
build.bat
run.bat
```

## Thử nhanh trên một máy

Mở hai cửa sổ ứng dụng:

1. Cửa sổ A: chọn **Tạo phòng**, nhập tên, giữ cổng `5050`, giữ mã phòng được sinh sẵn, bấm **Tạo phòng**.
2. Cửa sổ B: chọn **Tham gia**, nhập tên, địa chỉ `127.0.0.1`, cổng `5050`, nhập đúng mã phòng, bấm **Tham gia phòng**.
3. Gửi tin nhắn, bật mic ở một cửa sổ, gửi một tệp và kiểm tra thông báo ACK.

Đây chỉ là kiểm tra cục bộ, **không phải** bằng chứng kết nối hai mạng vật lý.

## Kết nối hai mạng khác nhau

### Cách 1 — VPN overlay (khuyến nghị)

Ví dụ Tailscale hoặc ZeroTier (đều có gói miễn phí cho cá nhân; kiểm tra lại điều kiện gói trước khi dùng):

1. Cài client VPN trên máy A và máy B, đăng nhập cùng một tài khoản/mạng riêng.
2. Kiểm tra hai máy thấy nhau, ví dụ `tailscale status` và `tailscale ping <IP-máy-B>`.
3. Máy A mở ứng dụng, tạo phòng. Thanh màu xanh trong phòng hiển thị địa chỉ để chia sẻ, thường là IP `100.x.x.x` và mã phòng.
4. Máy B chọn **Tham gia**, nhập IP `100.x` của máy A, cổng và mã phòng.
5. Nếu Windows Firewall hỏi, cho phép Java trên mạng riêng. Ứng dụng không cần mở cổng trên router.

VPN bảo vệ ở tầng mạng; mã phòng bảo vệ thêm ở tầng ứng dụng. Có thể để trống mã khi demo trong VPN, nhưng khi đó dữ liệu chỉ còn được VPN bảo vệ.

### Cách 2 — SSH tunneling

SSH tunnel chỉ dùng được khi máy B SSH tới được máy A (A có SSH công khai) hoặc cả hai cùng SSH tới một máy trung gian.

Khi B SSH được tới A:

```bash
ssh -L 5050:127.0.0.1:5050 user@IP-cua-A
```

Giữ phiên SSH mở, trên B tạo phòng/tham gia với địa chỉ `127.0.0.1`, cổng `5050`. Lưu ý: nếu A tạo phòng thì server A lắng nghe trên mọi giao diện; tunnel chuyển tiếp cổng 5050 của B tới 5050 của A.

Khi A nằm sau NAT nhưng có thể SSH ra máy trung gian C, và B cũng SSH được tới C:

```bash
# Trên A: mở reverse tunnel tới C
ssh -R 5050:127.0.0.1:5050 user@C

# Trên B: forward cổng local qua C
ssh -L 5050:127.0.0.1:5050 user@C
```

Sau đó B kết nối `127.0.0.1:5050`. Cần kiểm tra cấu hình `AllowTcpForwarding` của SSH server; không dùng mật khẩu yếu và nên dùng SSH key.

### Cách 3 — Port forwarding (chỉ khi hiểu rủi ro)

Chỉ mở đúng cổng TCP của ứng dụng trên router/firewall, giới hạn nguồn nếu được, bật mã phòng mạnh và đóng rule sau khi thử. Không khuyến nghị cho môi trường thật vì làm lộ dịch vụ ra Internet.

## Bảo mật và toàn vẹn

- Mã phòng → PBKDF2-HMAC-SHA256 (180.000 vòng, salt 16 byte + connId 16 byte) → tách khóa AES-256 cho từng chiều.
- Mỗi frame được mã hóa AES-256-GCM; nonce 96-bit đếm tăng, kiểm tra thứ tự; sai khóa/sửa dữ liệu sẽ bị từ chối.
- Server xác thực bằng HMAC verifier trước khi vào phòng.
- Tệp được ghi vào tệp tạm, kiểm tra đủ kích thước và SHA-256 rồi mới đổi tên; tên tệp được làm sạch để tránh ghi đè/đường dẫn lạ.
- Không có mã phòng: không mã hóa ứng dụng; chỉ nên dùng trong VPN tin cậy. Đây là lựa chọn có chủ ý để so sánh hai giải pháp.

## Kiểm thử

```bat
test.bat
java -cp build\test-classes LoadTest
```

Bài kiểm thử tích hợp (không giao diện) `SelfTest` kiểm tra:

- handshake và mã hóa;
- chat một chiều/nhiều client, ping RTT;
- chuyển tiếp frame thoại;
- gửi tệp 3 MB, so khớp kích thước và SHA-256, nhận ACK;
- từ chối sai mã phòng;
- 5 client đồng thời, mỗi client gửi 4 tin và nhận đủ 20 broadcast.

`LoadTest` kiểm tra thêm:

- 20 client kết nối đồng thời, mỗi client thấy đủ 20 người;
- 20 client × 10 tin nhắn = 4.000 lượt nhận broadcast;
- gửi tệp 25 MB cho 19 client, mỗi bản kiểm tra kích thước và SHA-256, đủ 19 ACK, không trùng đường dẫn lưu.

Kết quả lần chạy trên máy phát triển (loopback, **không phải mạng thật**): các test đều đạt; RTT cục bộ 2–5 ms; 4.000 lượt chat khoảng 50–70 ms; tệp 25 MB cho 19 client khoảng 1,4 giây, tất cả SHA-256 khớp và đủ ACK. Đây chỉ là số liệu tham khảo trên một máy, **không dùng làm số liệu đo Internet/VPN**. Cần chạy lại trên hai máy ở hai mạng thật và chụp ảnh để đưa vào báo cáo.

## Giới hạn đã biết

- Mỗi server chỉ phục vụ một phòng; chưa có đăng nhập tài khoản, danh bạ hay gọi có chuông.
- Thoại là PCM thô 16 kHz, chưa có codec nén, khử vọng (echo) hay jitter buffer thích nghi. Khi mạng yếu, frame thoại có thể bị bỏ để ưu tiên chat/tệp.
- Chưa có TURN/STUN; muốn qua NAT cần VPN, SSH hoặc port forwarding.
- Mã phòng ngắn phù hợp bài demo, không thay thế mật khẩu mạnh.
- Giao diện chưa được kiểm tra trực quan trên nhiều độ phân giải; nếu layout lệch, báo lại để chỉnh.
- Ứng dụng chưa đóng gói installer; chạy từ NetBeans hoặc file JAR.

## Cấu trúc

```
pom.xml                         project Maven cho NetBeans
src/main/java/vn/chatcall/
  Main.java                     điểm khởi động
  net/                          giao thức, server, client, mã hóa
  media/VoiceEngine.java        thu/phát thoại
  ui/                           sảnh, phòng, widget
  util/                         mã phòng, tên tệp, IP cục bộ
test/SelfTest.java              kiểm thử tích hợp
build.bat / run.bat / test.bat  chạy nhanh trên Windows
```
