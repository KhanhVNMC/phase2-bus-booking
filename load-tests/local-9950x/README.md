# BusBooking · Kiểm thử tải trên máy local (Ryzen 9 9950X)

## Nguồn dữ liệu và cách kiểm chứng

Thư mục này chứa dữ liệu đo trên máy Ryzen 9 9950X dùng cho mục 3.2 của báo cáo, trích từ bộ kết quả gốc và chỉ giữ phần so sánh Phase 1 với Phase 2. Không có notebook hay script chạy lại trong thư mục này: mỗi lần chạy là một tệp `g<nhóm>_r<vòng>_<phiên bản>.json` gồm `info` (phiên bản, nhóm, vòng, thời gian khởi động, RAM khi rảnh, kết quả tranh ghế) và `results` theo từng kịch bản (`ok_rps`, p50/p95, số lỗi, CPU). Tên biến thể nội bộ cũ đã đổi thành `phase2` (kèm hậu tố như `_idcache`, `_legacy`, `_v2p` khi có); các phiên bản của nhóm khác và tệp thô theo từng endpoint (`raw/`) đã được lược bỏ.

Số liệu trong báo cáo là trung vị của các vòng sau khi loại nhiễu theo quy tắc cố định trước khi đo: một vòng bị loại chỉ khi điểm z đã sửa (trung vị/MAD) vượt 3,5 **và** giá trị lệch hơn 25% khỏi trung vị của ô; kịch bản tranh ghế không bị lọc. Các vòng bị loại được liệt kê trong `noise_removed.csv`. Với hai phép đo chính `ram_postgres_in_memory/` và `nvme_postgres_fsync/`, `summary.csv` ghi sẵn trung vị, min–max, p50/p95 theo từng ô; `correctness.csv` ghi kết quả tranh 40 ghế; `by_group.csv` ghi hệ số ảnh hưởng của từng nhóm môi trường lân cận (dao động ±4%).

## Phạm vi so sánh

Load generator là **k6 v2.4.0**. Máy chia thành bảy môi trường độc lập, mỗi môi trường gồm 2 nhân vật lý (4 thread) cố định bằng cgroup cpuset (`systemd` scope, `AllowedCPUs`), chạy trong `bwrap --unshare-net` với hệ tệp gốc chỉ đọc; mỗi môi trường có PostgreSQL 17, Redis 8, SMTP sink hủy thư, JVM của ứng dụng (`-Xms512m -Xmx1g`) và k6, governor `performance`. Các phiên bản xoay vòng qua bảy môi trường theo hình vuông Latin, mỗi phiên bản chạy một lần trên mỗi môi trường (7 vòng); các phiên bản nhóm khác từng nằm cùng hình vuông nên đã được lược bỏ khỏi bản trích này.

| Phiên bản | Mã | Nền tảng |
|---|---|---|
| `phase1` | `fd6b5f3` | Spring Boot 4.0.8, JDK 21 |
| `phase2` | `1f68682` | Javalin, JDK 25 |
| `phase2_idcache` | `73b2251` | Phase 2 + cache ID tìm kiếm |

Riêng phép đo NVMe riêng lẻ và kiểm tra load generator dùng Phase 2 mới nhất (`fc6ee01`); ở đó `phase2_legacy` là Phase 2 đo qua đường `POST /api/bookings` tương thích Phase 1, còn `phase2_v2p` là luồng giữ ghế + callback thanh toán đã ký.

Mỗi lần chạy dùng DB mới, Redis được xóa, JVM mới. Dữ liệu nạp qua chính API của từng ứng dụng (4 địa điểm, 3 tuyến, 4 xe, 100 chuyến đọc, 5 chuyến tranh 40 ghế, 5.000 chuyến kho vé, 300 người dùng) rồi chạy `ANALYZE`. Trước khi đo lịch sử, mỗi người dùng đặt đúng 50 vé; tìm chuyến và lịch sử đều gửi `page=0&size=100` để mọi ứng dụng trả đủ dữ liệu. Mỗi kịch bản gồm 5 giây khởi động và 15 giây đo.

| Kịch bản | Người dùng | Thao tác |
|---|---:|---|
| read | 200 | Tìm đúng 100 chuyến (một truy vấn lặp lại) |
| detail | 50 | Đọc luân phiên chi tiết 100 chuyến |
| browse | 100 | 30% địa điểm, 40% tìm chuyến, 30% chi tiết |
| history | 50 | Lịch sử 50 vé của từng tài khoản |
| book | 50 | Đặt trực tiếp một ghế mỗi yêu cầu (`POST /api/bookings`) |
| login | 10 | Đăng nhập (khác thuật toán băm, xem giới hạn) |
| hot | 100 | Mỗi người một yêu cầu tranh 40 ghế; cần đúng 40 vé xác nhận, không bán vượt |

Các thư mục con tương ứng với từng phần của báo cáo:

| Thư mục | Nội dung | Nguồn của |
|---|---|---|
| `ram_postgres_in_memory/` | Đo chính, PostgreSQL trong RAM, 7 vòng | Bảng 1, 2, 5; Hình 1, 2; Phụ lục A, B |
| `flag_trip_cache_off/`, `flag_trip_cache_on/` | Cùng Phase 2, tắt/bật `TRIP_CACHE_ENABLED`, PostgreSQL trên NVMe | Bảng 3; Hình 3 |
| `flag_search_id_cache/` | Cùng một jar, tắt/bật `SEARCH_ID_MEM_CACHE_ENABLED` (`old_1f68682` là bản trước khi có tính năng) | Bảng 4 |
| `nvme_isolated_booking/` | Đặt vé trên NVMe có fsync, đo riêng từng ứng dụng, 5 vòng | Bảng 8; Hình 4 (thanh đậm) |
| `nvme_postgres_fsync/` | Bảy môi trường cùng ghi một ổ NVMe, 7 vòng | Bảng 6; Hình 4 (thanh nhạt) |
| `pagination/` | Phân trang trên Phase 2, 3 lần chạy độc lập | Mục cải tiến phân trang (mục 2.4) |
| `generator_check_locust_vs_k6/` | Cùng một lượt JVM đo bằng k6 và Locust | Hình 7 (mục 3.1) |

## Kết quả chính

Trung vị req/s sau khi loại nhiễu, PostgreSQL trong RAM (`ram_postgres_in_memory/`):

| Kịch bản | Phase 1 | Phase 2 | Phase 2 / P1 | Phase 2 + cache ID | +ID / P1 |
|---|---:|---:|---:|---:|---:|
| Tìm chuyến | 1.815 | 2.541 | 1,40× | 5.592 | 3,08× |
| Chi tiết chuyến | 14.902 | 28.781 | 1,93× | 28.570 | 1,92× |
| Duyệt hỗn hợp | 4.397 | 5.171 | 1,18× | 9.717 | 2,21× |
| Lịch sử đặt vé | 2.661 | 6.490 | 2,44× | 6.648 | 2,50× |
| Đặt vé | 4.687 | 7.996 | 1,71× | 7.971 | 1,70× |

Khởi động: 4,7 giây so với 1,8 giây; RAM khi rảnh 680 MB so với 310 MB (trung vị 7 vòng, xem `info` trong từng JSON). Ở kịch bản đặt vé mọi phiên bản đều dùng gần hết 4 thread, nên mức tăng là hiệu quả trên cùng CPU chứ không phải dư địa nhàn rỗi.

Tác động riêng của từng cache (cùng một bản Phase 2, chỉ đổi cờ):

| So sánh | Tìm chuyến | Chi tiết chuyến | Duyệt hỗn hợp | Đặt vé |
|---|---:|---:|---:|---:|
| Cache chuyến bật/tắt | 1,19× | 1,68× | 1,17× | 1,00× |
| Cache ID bật/tắt | 1,35× | 1,00× | 1,29× | — |

Đặt vé trên NVMe có fsync, đo riêng từng ứng dụng (`nvme_isolated_booking/`): Phase 1 `POST /api/bookings` 3.613 req/s (p95 24,7 ms), Phase 2 đường tương thích 6.168 req/s (p95 16,2 ms, 1,71× — bằng mức trong RAM), luồng giữ chỗ + thanh toán 2.067 vé/s vì mỗi vé gồm hai yêu cầu. Khi bảy môi trường cùng ghi một ổ (`nvme_postgres_fsync/`) đặt vé tụt xuống 1.126 so với 1.659 req/s và dải giá trị rất rộng do các cửa sổ ghi chồng lên nhau; thư mục này chỉ giữ làm tham chiếu contention.

Phân trang (`pagination/`, 3 lần chạy, PostgreSQL trong RAM): tìm một tuyến có 3.000 chuyến trả toàn bộ đạt 134 req/s (p95 1.670,7 ms); `size=20` đạt 15.093 req/s (p95 14,0 ms), `size=100` đạt 5.557 req/s. Lịch sử 50 vé: không phân trang 7.428 req/s, một trang `size=100` 6.769 req/s, trang ngẫu nhiên `size=10` 13.260 req/s — với lịch sử nhỏ phân trang không thay đổi đáng kể thông lượng.

## Điều kiện đo và giới hạn so sánh

Báo cáo dùng trung vị 7 vòng; kênh lân cận trên cùng chip tạo dao động ±4% (xem `by_group.csv`), và số tuyệt đối phụ thuộc môi trường chạy, phiên bản JDK (Phase 1 JDK 21, Phase 2 JDK 25 — hiệu ứng của JDK chưa được đo riêng), việc các process có cùng ghi vào một ổ hay không. Vì vậy chỉ so sánh các phiên bản trong cùng một lần đo.

Kịch bản `read` và `browse` gửi một truy vấn lặp lại giống nhau, nên các bản có cache đạt tỷ lệ trúng tối đa: số đo ở hai kịch bản này là giới hạn trên của lợi ích cache. Kịch bản `login` không dùng để so sánh vì Phase 2 băm PBKDF2-HMAC-SHA256 (210.000 vòng) còn Phase 1 dùng BCrypt.

Đặt vé ở phép đo chính đi qua đường tương thích `POST /api/bookings`; luồng giữ ghế rồi thanh toán (`POST /api/v2/bookings`) chỉ được đo ở `nvme_isolated_booking/` (`phase2_v2p`) và cần so theo từng yêu cầu. Quy mô dữ liệu nhỏ (300 người dùng, 100 chuyến đọc, một dạng truy vấn) so với hệ thống thật; kết quả phản ánh tương quan giữa các phiên bản trong cùng điều kiện, không phải năng lực tuyệt đối. Không vòng nào bán vượt: 100 người tranh 40 ghế đều bán đúng 40 vé (`correctness.csv`).
