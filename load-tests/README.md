# BusBooking · So sánh tải giữa Pha 1 và Pha 2

**Đặt vé với 50 người dùng đồng thời**, bản P2 + ID xử lý thêm **66,2%** yêu cầu thành công mỗi giây trên Kaggle và **70,1%** trên máy local so với P1. Cả ba phiên bản đều bán đúng 40 vé khi 100 người cùng tranh 40 ghế.

P1 là bản gốc. P2 dùng Redis để lưu thông tin chuyến. P2 + ID lưu thêm danh sách mã chuyến theo điều kiện tìm kiếm trong RAM của backend. **Tỷ lệ trong ngoặc tính so với P1 trên cùng môi trường**, trước khi làm tròn.

## Thông lượng (RPS) · càng cao càng tốt

| Kịch bản | Người dùng | Kaggle P1 | Kaggle P2 | Kaggle P2 + ID | Local P1 | Local P2 | Local P2 + ID |
|---|---:|---:|---:|---:|---:|---:|---:|
| Tìm chuyến | 200 | 901 | 1.057 (+17,3%) | 1.650 (+83,1%) | 1.815 | 2.541 (+40,0%) | 5.592 (+208,1%) |
| Chi tiết chuyến | 50 | 4.120 | 6.752 (+63,9%) | 6.756 (+64,0%) | 14.902 | 28.781 (+93,1%) | 28.570 (+91,7%) |
| Duyệt hỗn hợp | 100 | 1.619 | 2.183 (+34,8%) | 2.993 (+84,8%) | 4.397 | 5.171 (+17,6%) | 9.717 (+121,0%) |
| Lịch sử vé | 50 | 1.102 | 2.328 (+111,3%) | 2.327 (+111,2%) | 2.661 | 6.490 (+143,9%) | 6.648 (+149,8%) |
| Đặt vé | 50 | 1.426 | 2.433 (+70,7%) | 2.370 (+66,2%) | 4.687 | 7.996 (+70,6%) | 7.971 (+70,1%) |

## Độ trễ p95 (ms) · càng thấp càng tốt

95% yêu cầu thành công hoàn tất trong thời gian bằng hoặc thấp hơn giá trị p95. Dấu âm trong ngoặc cho biết độ trễ đã giảm.

| Kịch bản | Người dùng | Kaggle P1 | Kaggle P2 | Kaggle P2 + ID | Local P1 | Local P2 | Local P2 + ID |
|---|---:|---:|---:|---:|---:|---:|---:|
| Tìm chuyến | 200 | 254,97 | 246,33 (−3,4%) | 145,94 (−42,8%) | 364,1 | 134,9 (−62,9%) | 81,0 (−77,8%) |
| Chi tiết chuyến | 50 | 16,09 | 7,82 (−51,4%) | 7,76 (−51,8%) | 7,4 | 4,0 (−45,9%) | 4,2 (−43,2%) |
| Duyệt hỗn hợp | 100 | 86,30 | 65,85 (−23,7%) | 43,11 (−50,1%) | 60,5 | 38,6 (−36,2%) | 22,6 (−62,6%) |
| Lịch sử vé | 50 | 71,25 | 32,32 (−54,6%) | 32,15 (−54,9%) | 46,0 | 13,8 (−70,0%) | 13,4 (−70,9%) |
| Đặt vé | 50 | 59,97 | 31,04 (−48,2%) | 32,36 (−46,0%) | 22,7 | 12,6 (−44,5%) | 12,7 (−44,1%) |

## Đánh giá hiệu năng

Ở cả hai môi trường, P2 + ID xử lý nhiều yêu cầu hơn mỗi giây và giảm p95 ở cả năm kịch bản so với P1. **Đặt vé** cho kết quả gần nhau nhất giữa hai môi trường, với p95 giảm 46,0% trên Kaggle và 44,1% trên máy local.

**Tìm chuyến** có mức tăng thông lượng chênh lệch lớn nhất (+83,1% và +208,1%). Truy vấn lặp lại thuận lợi cho cache, nên mức tăng có thể thấp hơn khi người dùng tìm nhiều tuyến và khung giờ khác nhau.

## Cách đọc kết quả

- **Điều kiện đo** — Kaggle dùng Locust (1 vòng), máy Ryzen 9 9950X dùng k6 (trung vị 7 vòng). Cả hai đặt PostgreSQL trong RAM, làm nóng 5 giây rồi đo 15 giây mỗi kịch bản. Kaggle ghi nhận giới hạn CPU. Truy vấn tìm chuyến lặp lại thuận lợi cho cache.
- **Đặt vé** — Bảng tính các yêu cầu thành công qua `POST /api/bookings`. Trên local, lượt đặt vé P2 và P2 + ID có cả phản hồi HTTP 409, xem cột `n409_med` trong [dữ liệu gốc](local-9950x/ram_postgres_in_memory/summary.csv).
- **Tranh ghế** — Trong phép thử riêng, mỗi người gửi một yêu cầu. Cả ba bản đều xác nhận 40 vé và từ chối 60 yêu cầu hết ghế, không ghi nhận bán vượt. Xem [kiểm kê Kaggle](kaggle/results/audit.csv) và [kiểm kê local](local-9950x/ram_postgres_in_memory/correctness.csv).
- **Phạm vi** — Đăng nhập dùng thuật toán băm khác nhau giữa hai pha. Giữ rồi hủy chỗ chỉ có ở P2. Hai kịch bản này được tách khỏi bảng so sánh.

## Hướng dẫn và dữ liệu

- [Kaggle](kaggle/README.md) — Notebook Locust, hướng dẫn chạy và [kết quả](kaggle/results/comparison.csv).
- [Ryzen 9 9950X](local-9950x/README.md) — Kết quả k6 với PostgreSQL trên [RAM](local-9950x/ram_postgres_in_memory/summary.csv) và [NVMe](local-9950x/nvme_postgres_fsync/summary.csv).
