# BusBooking · Kiểm thử tải trên Kaggle

## Chạy trên Kaggle

1. Tạo notebook riêng tư và nhập [busbooking-benchmark-kaggle.ipynb](notebook/busbooking-benchmark-kaggle.ipynb).
2. Tải tệp `datasets/busbooking-benchmark.bundle` lên một dataset riêng tư. Gắn đúng một bản qua **Add Input**, giữ nguyên đuôi tệp. Git bỏ qua gói này. Sau khi clone, bạn cần lấy gói riêng hoặc chọn dataset đã có trên Kaggle.
3. Chọn CPU, Linux x86-64, Python 3.13, tắt Internet và chọn **Save & Run All**. Notebook kiểm tra SHA-256 của gói, chạy các dịch vụ trên localhost và ghi ZIP vào `/kaggle/working`.
4. Mở `comparison.html` trong ZIP để xem biểu đồ. Kiểm tra `complete`, `passed` trong `manifest.json`, số cặp hợp lệ và cảnh báo CPU trước khi sử dụng kết quả.

### Kiểm tra trước khi chạy

- **Chỉ xem kết quả** — Mở [biểu đồ so sánh](results/comparison.html) bằng trình duyệt sau khi tải tệp về, hoặc xem [bảng CSV](results/comparison.csv) ngay trên GitHub.
- **Kiểm tra môi trường** — Đặt `SMOKE=True` trong ô cấu hình đầu tiên. Mỗi kịch bản định thời dùng tối đa 3 người dùng, riêng phép thử tranh ghế vẫn dùng 100 tài khoản. Chuyển về `SMOKE=False` để đo hiệu năng.
- **Kiểm tra gói đầu vào** — Nếu notebook dừng ở bước tìm gói, đối chiếu SHA-256 của tệp với `bundle_sha256` trong [manifest.json](results/manifest.json). Notebook tìm tệp `*.bundle` theo nội dung, nên đổi tên tệp không khắc phục được lỗi sai mã băm.

## Phạm vi so sánh

Notebook dùng Locust 2.38.1 trên Kaggle. Notebook chạy Pha 1 (`fd6b5f3`), Pha 2 có Redis (`1f68682`) và Pha 2 có thêm cache ID tìm kiếm (`73b2251`). Mỗi bản khởi động JVM mới với heap 512–1.024 MiB, PostgreSQL mới và Redis mới khi cần. Để đo riêng tác động của cache trên cùng JAR, thêm `p2_off` và `p2_id_off` vào `VARIANTS`.

Mỗi lượt có 4 địa điểm, 3 tuyến, 4 xe, 100 chuyến đọc, 1 chuyến tranh ghế, 4 chuyến dành cho giữ chỗ, 5.000 chuyến bán vé và 300 tài khoản với 50 vé mỗi tài khoản. Chạy ANALYZE trước khi đo. Mỗi kịch bản định thời khởi động 5 giây rồi đo liên tục 15 giây.

| Kịch bản | Người dùng | Thao tác |
|---|---:|---|
| read | 200 | Tìm đúng 100 chuyến |
| detail | 50 | Đọc luân phiên chi tiết 100 chuyến |
| browse | 100 | 30% địa điểm, 40% tìm chuyến, 30% chi tiết |
| history | 50 | Kiểm tra 50 ID vé của từng tài khoản |
| book | 50 | Đặt trực tiếp một ghế mỗi yêu cầu |
| login | 10 | Đăng nhập và kiểm tra token |
| hot | 100 | Mỗi người gửi một yêu cầu đồng thời trên cùng chuyến, cần 40 vé xác nhận và 60 phản hồi 409 vì hết ghế |
| hold | 20 | Chỉ Pha 2, giữ rồi hủy chỗ với thanh toán giả lập |

### Cách tính yêu cầu và kiểm kê ghế

Hai tiến trình Locust chia nhau số người dùng trong bảng. Mỗi người gửi yêu cầu tiếp theo khi thao tác trước hoàn tất, không chèn thời gian nghỉ. Notebook tính các yêu cầu bắt đầu trong 15 giây đo, kể cả khi phản hồi đến sau thời điểm kết thúc.

- **Đặt trực tiếp** (`book`) gửi `POST /api/bookings`. Mỗi người dùng có nhóm chuyến riêng. HTTP 409 trong kịch bản này được tính là lỗi.
- **Tranh ghế** (`hot`) diễn ra sau các lượt đo thời gian. 100 luồng Python cùng chờ một tín hiệu rồi mỗi luồng đặt một ghế trên chuyến 101. Phép thử đạt khi có 40 mã vé khác nhau, 60 phản hồi 409 `INSUFFICIENT_SEATS` và PostgreSQL ghi nhận đúng 40 vé đã xác nhận.
- **Giữ và hủy** (`hold`) gửi `POST /api/v2/bookings` rồi `DELETE /api/bookings/{id}`. Một chu kỳ hoàn tất gồm hai yêu cầu HTTP. Nếu chu kỳ đi qua ranh giới thời gian đo, số lần giữ và hủy trong [operations.csv](results/operations.csv) có thể chênh nhau. Đối chiếu `holds` và `released` trong [audit.csv](results/audit.csv) để kiểm tra toàn bộ giao dịch, gồm cả lúc khởi động.

## Đọc kết quả

Trong [stages.csv](results/stages.csv), `r1_p1`, `r1_p2` và `r1_p2_id` lần lượt là ba bản chạy ở vòng đầu. Trong [comparison.csv](results/comparison.csv), `ref_*` thuộc bản tham chiếu (`reference`), còn `test_*` thuộc bản đối chiếu (`candidate`).

Notebook ghép các lượt cùng vòng khi cả hai bên đủ người dùng, có phản hồi hợp lệ, không có lỗi ở kịch bản đó và đạt kiểm kê. So sánh `valid_pairs` với `planned` để biết bao nhiêu vòng được dùng. Nếu chạy nhiều vòng, notebook lấy trung vị từng chỉ số ở mỗi bên trước khi tính phần trăm thay đổi.

### Ví dụ đặt vé với 50 người dùng

Lượt chạy ngày 15/12/2026 dùng một vòng trên 4 CPU logic và PostgreSQL trên tmpfs. Bảng dưới lấy hai dòng `book` trong tệp so sánh. RPS là số phản hồi hợp lệ mỗi giây. p95 là thời gian mà 95% phản hồi hợp lệ hoàn tất trong ngưỡng đó.

| Phiên bản | RPS | Tăng RPS so với Pha 1 | p95 (ms) | Giảm p95 so với Pha 1 |
|---|---:|---:|---:|---:|
| Pha 1 | 1.425,9 | — | 59,97 | — |
| Pha 2 có Redis | 2.433,5 | 70,7% | 31,04 | 48,2% |
| Pha 2 có thêm cache ID | 2.369,7 | 66,2% | 32,36 | 46,0% |

Cả ba lượt đặt vé đều có cảnh báo CPU. Các số trên mô tả phiên đo này. Để đánh giá riêng ảnh hưởng của cache, cần chạy thêm cấu hình tắt cache trên cùng JAR.

### Khi kết quả có cảnh báo

| Dấu hiệu | Cách kiểm tra |
|---|---|
| `complete=false` | Tìm lượt bị gián đoạn trong `runs` của [manifest.json](results/manifest.json) và xem log Kaggle. |
| `passed=false` | Kiểm tra `errors`, `active` và `diagnostics` trong `stages.csv`, sau đó xem `inventory_mismatches` trong `audit.csv`. |
| `generator CPU` | CPU trung bình của các tiến trình Locust đạt ít nhất 85% mỗi tiến trình. Bộ tạo tải có thể giới hạn RPS. |
| `system CPU` hoặc `CPU throttled` | CPU hệ thống trung bình đạt ít nhất 90% hoặc môi trường giới hạn CPU trong lúc đo. Xem [resources.csv](results/resources.csv) theo từng thời điểm và `throttled_periods` trong `stages.csv`. |

[Thời gian khởi động và RSS khi rảnh](results/startup.csv) được ghi riêng. Pha 1 chờ `GET /api/trips` trả HTTP 200. Pha 2 chờ `GET /api/health` trả HTTP 200 với trạng thái `UP`.

## Điều kiện chạy và giới hạn so sánh

Mặc định `ROUNDS=1` cho một lượt mỗi bản. Đặt `ROUNDS=7` để lấy bảy mẫu mỗi bản với thứ tự luân phiên. Một vòng chưa đo được độ biến thiên. `SMOKE=True` chỉ kiểm tra kỹ thuật với dữ liệu nhỏ.

Kaggle chạy tuần tự, dùng chung CPU cho Locust và dịch vụ, Java 25 cho cả hai pha, PostgreSQL 15.10 và Redis 8.4. Danh mục được nạp bằng SQL, tài khoản và vé qua API. Phép đo đăng nhập chịu ảnh hưởng của thuật toán băm và cấu hình giới hạn tần suất.

`PG_STORAGE='auto'` ưu tiên tmpfs trên /dev/shm khi còn ít nhất 1 GiB, sau đó dùng /tmp. Chọn `'ram'` để bắt buộc tmpfs. Xem `postgres_fs` trong manifest. Kaggle không xác nhận được NVMe. Cảnh báo CPU cho biết máy tạo tải hoặc giới hạn CPU có thể ảnh hưởng đến kết quả. Chỉ so sánh trực tiếp các bản trong cùng phiên Kaggle.
