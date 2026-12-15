# BusBooking · Kiểm thử tải trên Kaggle

## Chạy trên Kaggle

1. Tạo notebook riêng tư và nhập [busbooking-benchmark-kaggle.ipynb](notebook/busbooking-benchmark-kaggle.ipynb).
2. Tải tệp `datasets/busbooking-benchmark.bundle` lên một dataset riêng tư. Gắn đúng một bản qua **Add Input**, giữ nguyên đuôi tệp. Tệp này có sẵn trong workspace và được bỏ qua khi dùng Git.
3. Chọn CPU, Linux x86-64, Python 3.13, tắt Internet và chọn **Save & Run All**. Notebook kiểm tra SHA-256 của gói, chạy các dịch vụ trên localhost và ghi ZIP vào `/kaggle/working`.
4. Mở `comparison.html` trong ZIP để xem biểu đồ. Kiểm tra `complete`, `passed` trong `manifest.json`, số cặp hợp lệ và cảnh báo CPU trước khi sử dụng kết quả.

## Phạm vi so sánh

Notebook dùng Locust 2.38.1 trên Kaggle. Notebook chạy Pha 1 (`fd6b5f3`), Pha 2 có Redis (`1f68682`) và Pha 2 có thêm cache ID tìm kiếm (`73b2251`). Mỗi bản khởi động JVM mới với heap 512–1.024 MiB, PostgreSQL mới và Redis mới khi cần. Để đo riêng tác động của cache trên cùng JAR, thêm `p2_off` và `p2_id_off` vào `VARIANTS`.

Mỗi lượt có 4 địa điểm, 3 tuyến, 4 xe, 100 chuyến đọc, 5 chuyến tranh ghế, 5.000 chuyến bán vé và 300 tài khoản với 50 vé mỗi tài khoản. Chạy ANALYZE trước khi đo. Mỗi kịch bản định thời khởi động 5 giây rồi đo liên tục 15 giây.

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

Notebook ghi đường dẫn API và điều kiện kiểm tra từng thao tác. `stages.csv` ghi RPS hợp lệ, p50/p95/p99, lỗi, CPU và RSS. `operations.csv` tách từng thao tác. `audit.csv` kiểm tra tranh ghế và đối chiếu dữ liệu. `comparison.csv` chỉ ghép các kịch bản cùng vòng đủ tải, không lỗi và đạt kiểm kê. Notebook lấy trung vị mỗi bên trước khi tính phần trăm thay đổi.

## Điều kiện chạy và giới hạn so sánh

Mặc định `ROUNDS=1` cho một lượt mỗi bản. Đặt `ROUNDS=7` để lấy bảy mẫu mỗi bản với thứ tự luân phiên. Một vòng chưa đo được độ biến thiên. `SMOKE=True` chỉ kiểm tra kỹ thuật với dữ liệu nhỏ.

Kaggle chạy tuần tự, dùng chung CPU cho Locust và dịch vụ, Java 25 cho cả hai pha, PostgreSQL 15.10 và Redis 8.4. Danh mục được nạp bằng SQL, tài khoản và vé qua API. Hai pha dùng điểm kiểm tra khởi động khác nhau. Phép đo đăng nhập chịu ảnh hưởng của thuật toán băm và cấu hình giới hạn tần suất.

`PG_STORAGE='auto'` ưu tiên tmpfs trên /dev/shm khi còn ít nhất 1 GiB, sau đó dùng /tmp. Chọn `'ram'` để bắt buộc tmpfs. Xem `postgres_fs` trong manifest. Kaggle không xác nhận được NVMe. Cảnh báo CPU cho biết máy tạo tải hoặc giới hạn CPU có thể ảnh hưởng đến kết quả. Chỉ so sánh trực tiếp các bản trong cùng phiên Kaggle.
