# Gọi & Nhắn — Bài 04

Ứng dụng desktop Java để **nhắn tin, gọi thoại và gửi tệp** giữa hai máy thuộc hai mạng khác nhau. Kết nối chạy trên TCP; phòng có mã dùng **SRP-6a** để xác thực hai chiều rồi mã hóa mọi frame bằng **AES-256-GCM**.

## Chức năng

- Tạo phòng hoặc tham gia bằng IP VPN/LAN và cổng.
- Chat thời gian thực, có số người và độ trễ khứ hồi (ping mỗi 2 giây).
- Gọi thoại một chiều/đa chiều đơn giản: bật mic để truyền PCM 16 kHz tới những người còn lại.
- Gửi tệp theo chunk 32 KB kèm **số thứ tự chunk**, không nạp cả tệp vào RAM; bên nhận kiểm tra số byte, thứ tự chunk và **SHA-256** rồi mới đổi tên tệp tạm, cuối cùng gửi ACK/NACK lại bên gửi.
- **Nhật ký truyền tệp** ghi lại mọi lần gửi/nhận, kể cả sự cố, để tra cứu sau (nút *Nhật ký tệp* trong phòng).
- Tối đa **200 kết nối** mỗi phòng, tệp tối đa 2 GB.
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

1. Cửa sổ A: chọn **Tạo phòng**, nhập tên, giữ cổng `5050`, giữ mã phòng 10 ký tự được sinh sẵn, bấm **Tạo phòng**.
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

VPN bảo vệ ở tầng mạng; SRP-6a + AES-256-GCM bảo vệ thêm ở tầng ứng dụng. Có thể để trống mã khi demo trong VPN, nhưng khi đó dữ liệu chỉ còn được VPN bảo vệ và ứng dụng hiển thị cảnh báo màu vàng.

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

## Bảo mật: đang có gì và chưa có gì

### Đang có

- **SRP-6a (RFC 5054, nhóm 2048-bit, SHA-256)** cho phòng có mã:
  - Mã phòng **không bao giờ gửi qua mạng**, chỉ dùng để tính `x = H(s | H(I ":" P))` và `v = g^x mod N`.
  - Transcript (`A`, `B`, `salt`, `M1`, `M2`) **không cho phép dò mã phòng ngoại tuyến**. Cách cũ (gửi HMAC verifier) thì có.
  - **Xác thực hai chiều**: server kiểm `M1`, client kiểm `M2`, nên kẻ giả làm server không qua được.
  - **Bí mật chuyển tiếp (forward secrecy)** theo phiên: lộ mã phòng sau này không giải mã được phiên đã qua, vì khóa phiên phụ thuộc `a`, `b` ngẫu nhiên.
  - Tham số nhóm được **tự kiểm chứng** trong test: `N` và `(N-1)/2` là số nguyên tố, `g` sinh nhóm con bậc `2q`.
- **AES-256-GCM** cho mọi frame sau handshake: nonce 96-bit đếm tăng theo chiều, khóa riêng cho từng chiều, frame bị sửa sẽ bị từ chối (kiểm tra thẻ xác thực).
- **Chống dò mã trực tuyến**: quá 5 lần sai từ một địa chỉ IP thì bị chặn 60 giây; mã phòng mặc định 10 ký tự (~50 bit) từ bảng chữ không nhầm lẫn.
- **Chống lỗi giao thức**: giới hạn độ dài frame/chuỗi/chunk, kiểm tra `A mod N ≠ 0`, `B mod N ≠ 0`, `u ≠ 0`, so sánh bằng `MessageDigest.isEqual`.
- **Tên tệp được làm sạch** (bỏ đường dẫn, ký tự điều khiển, tên thiết bị Windows) và **giữ chỗ tên đích bằng `createFile` nguyên tử** để nhiều máy nhận cùng thư mục không ghi đè nhau.
- **Nhật ký truyền tệp** không chứa nội dung tệp, mã phòng hay khóa.

### Chưa có (giới hạn cần nêu trong báo cáo)

- **Không có PKI/chứng chỉ**: không xác thực danh tính máy chủ theo tên miền như TLS. SRP chứng minh "bên kia biết mã phòng", không chứng minh "đây đúng là máy của tôi". Muốn chống giả mạo tuyệt đối cần thêm chứng chỉ hoặc so sánh vân tay khóa ngoài kênh.
- **Không chống được từ chối dịch vụ**: kẻ tấn công vẫn mở được nhiều kết nối TCP và làm tốn CPU handshake; giới hạn tần suất chỉ giảm dò mã, không chặn được flooding.
- **Chế độ không mã hóa** vẫn tồn tại có chủ ý để so sánh giải pháp; chỉ nên dùng trong VPN tin cậy, giao diện hiển thị cảnh báo.
- **Nhật ký là tệp cục bộ, không mã hóa**: nó chứa tên tệp và địa chỉ/người gửi, nên là dữ liệu siêu dữ liệu cần bảo vệ khi chia sẻ máy.
- **Không có xác thực người dùng riêng lẻ**: mọi người biết mã phòng đều vào được; chưa có tài khoản, phân quyền hay thu hồi.
- **Không có resume**: tệp bị ngắt phải gửi lại từ đầu (đã phát hiện và ghi nhật ký, không lưu tệp hỏng).

## Truyền tệp: chống mất dữ liệu và nhật ký sự cố

### Luồng truyền

1. Bên gửi: `FILE_META` (id, tên, kích thước) → nhiều `FILE_CHUNK` (**có số thứ tự**) → `FILE_END` (SHA-256 của cả tệp).
2. Bên nhận: ghi vào tệp tạm `.part-*.tmp`, tăng `expectedSeq` sau mỗi chunk. Nếu nhận chunk **sai thứ tự/thiếu chunk**, huỷ ngay, xoá tệp tạm, báo NACK kèm lý do — **không bao giờ lưu tệp thiếu dữ liệu**.
3. Khi `FILE_END`: kiểm tra `received == size` và SHA-256; chỉ khi khớp mới đổi tên tệp tạm thành tên thật.
4. Server chuyển tiếp bằng hàng đợi có chặn. Nếu một máy nhận không theo kịp (hàng đợi đầy quá 5 giây), server **đóng kết nối máy đó** và báo bên gửi — thay vì âm thầm bỏ chunk làm hỏng tệp.

### Nhật ký truyền tệp

- Vị trí mặc định: `logs/transfer-log.csv` (đổi bằng `-Dchatcall.log.dir=<thư mục>`), tạo tự động.
- Mở nhanh trong ứng dụng: nút **Nhật ký tệp** ở góc phải phòng.
- Mỗi dòng là một sự kiện, gồm: `time, direction, peer, file, size_bytes, transferred_bytes, elapsed_ms, sha256, result, reason, encrypted`.
  - `direction`: `send` (bên gửi), `receive` (bên nhận), `relay` (server khi phải ngắt máy nhận chậm).
  - `result`: `ok`, `failed`, `aborted` (sai thứ tự/quá kích thước), `incomplete` (mất kết nối giữa lúc nhận).
- Lỗi ghi nhật ký không làm hỏng việc truyền tệp; ghi nối tiếp được đồng bộ nên nhiều luồng cùng ghi vẫn đúng dòng.

Dạng dòng ghi khi máy nhận mất kết nối giữa lúc nhận (giá trị minh hoạ):

```
2026-11-27 09:31:31,receive,May-A,drop-4mb.bin,4194304,1638400,412,incomplete,incomplete,mất kết nối khi đang nhận tệp,yes
```

## Kiểm thử

```bat
test.bat
```

`test.bat` chạy lần lượt ba bài (dừng nếu bài trước lỗi). Chạy tay từng bài:

```bat
javac -encoding UTF-8 -d build\test-classes @build\test-sources.txt
java -cp build\test-classes SelfTest
java -cp build\test-classes LoadTest
java -cp build\test-classes LinkTest
```

### `SelfTest` — đúng chức năng và an toàn

- [0] SRP-6a: `N`, `(N-1)/2` nguyên tố, `g` sinh nhóm; hai bên khớp khóa phiên; sai mã bị từ chối; mỗi phiên một khóa.
- [1] Phòng mã hóa: chat, ping, thoại, tệp 3 MB (SHA-256), **nhật ký ghi cả bên gửi và bên nhận**, sai mã bị từ chối.
- [2] Phòng không mã hóa: 5 client đồng thời, mỗi client nhận đủ 20 broadcast.
- [3] **Thiếu chunk bị phát hiện**: client thô gửi chunk #0 rồi #2 → bên nhận báo lỗi, không lưu tệp hỏng, nhật ký ghi `aborted`.

### `LoadTest` — tải lớn

- [A] **100 client** đồng thời, mỗi client thấy đủ 100 người; 100 × 5 tin = **50.000 lượt nhận**.
- [B] Tệp **64 MB** cho 5 máy nhận, mỗi máy kiểm SHA-256, đủ 5 ACK, không trùng đường dẫn.

### `LinkTest` — so sánh giải pháp và sự cố

- [A] Proxy nội bộ thêm 12 ms mỗi lần đọc, 16 KB mỗi lần: so sánh phòng **không mã hóa** với phòng **SRP-6a + AES-256-GCM** (RTT, thời gian 4 MB, tốc độ).
- [B] Đo riêng chi phí mật mã trên 64 MB, frame 32 KB.
- [C] Máy nhận **mất kết nối giữa lúc nhận**: nhật ký ghi `incomplete`, không còn tệp tạm.

### Số liệu một lần chạy trên máy phát triển (Windows, loopback)

Các số dưới đây là **loopback trên một máy**, không phải đo trên Internet/VPN thật; dùng để so sánh tương đối và làm bằng chứng chức năng, không dùng làm số liệu mạng thực tế.

| Phép đo | Kết quả |
| --- | --- |
| 100 client kết nối (SRP + AES) | 724 ms |
| 100 client × 5 tin = 50.000 lượt nhận | 277 ms (~180.000 lượt/s) |
| 64 MB → 5 máy nhận, SHA-256 khớp | 793 ms, 80,7 MB/s mỗi máy, 403,5 MB/s tổng |
| RTT qua proxy 12 ms/lần đọc | 31 ms (không mã hóa) · 32 ms (có mã hóa) |
| 4 MB qua proxy 12 ms/lần đọc | 4.100 ms (0,98 MB/s) · 4.112 ms (0,97 MB/s) |
| AES-256-GCM mã hóa + giải mã | 337 MB/s |
| SHA-256 kiểm tra tệp | 1.185 MB/s |
| Tệp 3 MB (SelfTest) | RTT 1 ms, SHA-256 khớp |

Hai lần chạy liên tiếp lệch nhau khoảng 5–10% (ví dụ 50.000 lượt nhận: 255 ms và 277 ms), nên chỉ nên so sánh tương đối.

Trên đường truyền chậm, chi phí mã hóa gần như không đáng kể (độ trễ chi phối); chi phí thật của AES-GCM đo riêng là 337 MB/s, tức khoảng 0,3 giây CPU cho mỗi 100 MB mỗi chiều.

## Năm tiêu chí và bằng chứng

| Tiêu chí | Cách đáp ứng | Bằng chứng |
| --- | --- | --- |
| Kết nối thời gian thực | TCP + frame có độ dài, broadcast ngay khi nhận, ping 2 giây hiển thị RTT | `SelfTest` [1] RTT 1 ms; `LinkTest` [A] RTT 30–31 ms qua proxy |
| Dữ liệu lớn, không mất thông tin | Chunk 32 KB có số thứ tự, kiểm SHA-256, tệp tạm chỉ đổi tên khi khớp, server không bỏ chunk âm thầm | `LoadTest` [B] 64 MB × 5 máy khớp SHA-256; `SelfTest` [3] thiếu chunk bị phát hiện và không lưu tệp hỏng |
| Nhiều người dùng đồng thời | Virtual thread mỗi kết nối, hàng đợi gửi riêng, giới hạn 200 người | `LoadTest` [A] 100 client, 50.000 lượt nhận trong 255 ms |
| Mã hóa khi kết nối/truyền tải | SRP-6a xác thực hai chiều + AES-256-GCM toàn bộ frame, giới hạn dò mã | `SelfTest` [0] kiểm tham số nhóm, xác thực hai chiều, sai mã bị từ chối; `SelfTest` [1] phiên báo "Đã mã hóa" |
| Nhiều hơn một giải pháp | So sánh VPN overlay / SSH tunnel / port forwarding, và trong ứng dụng so sánh phòng không mã hóa với phòng SRP + AES-GCM | `LinkTest` [A] bảng so sánh đo được; mục "Kết nối hai mạng khác nhau" |

## Giới hạn đã biết

- Mỗi server chỉ phục vụ một phòng; chưa có đăng nhập tài khoản, danh bạ hay gọi có chuông.
- Thoại là PCM thô 16 kHz, chưa có codec nén, khử vọng (echo) hay jitter buffer thích nghi. Khi mạng yếu, frame thoại có thể bị bỏ để ưu tiên chat/tệp.
- Chưa có TURN/STUN; muốn qua NAT cần VPN, SSH hoặc port forwarding.
- Chưa có resume tệp; tệp bị ngắt phải gửi lại và được ghi nhật ký là `incomplete`.
- Chat và tệp dùng chung một kết nối TCP nên khi gửi tệp lớn, tin nhắn có thể bị chậm theo.
- Mã phòng 10 ký tự phù hợp bài demo nhưng không thay thế mật khẩu mạnh hay chứng chỉ.
- Giao diện chưa được kiểm tra trực quan trên nhiều độ phân giải; nếu layout lệch, báo lại để chỉnh.
- Ứng dụng chưa đóng gói installer; chạy từ NetBeans hoặc file JAR.

## Cấu trúc

```
pom.xml                         project Maven cho NetBeans
src/main/java/vn/chatcall/
  Main.java                     điểm khởi động
  net/Protocol, Frames, Wire    giao thức, đóng gói frame, AES-GCM
  net/Srp.java                  SRP-6a (RFC 5054, nhóm 2048-bit)
  net/RoomCrypto.java           dẫn xuất khóa phiên theo chiều
  net/ChatServer.java           server đa client, chống dò mã, chuyển tiếp tệp
  net/ChatClient.java           handshake, chat/thoại/tệp, kiểm toàn vẹn
  media/VoiceEngine.java        thu/phát thoại
  ui/                           sảnh, phòng, widget
  util/TransferLog.java         nhật ký truyền tệp CSV
  util/Filenames, Codes, Net    tên tệp an toàn, mã phòng, IP cục bộ
test/SelfTest.java              kiểm thử chức năng và bảo mật
test/LoadTest.java              100 client + tệp 64 MB
test/LinkTest.java              so sánh giải pháp, chi phí mã hóa, sự cố mất kết nối
test/vn/chatcall/net/           kiểm thử SRP và client thô để gửi chunk sai thứ tự
build.bat / run.bat / test.bat  chạy nhanh trên Windows
```
