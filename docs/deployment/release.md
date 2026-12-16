# Kiểm tra image đã phát hành qua nginx

Chạy từ thư mục gốc với Node.js 22+, Docker Compose và quyền đọc package. Cập nhật tham chiếu main để lấy đúng SHA của bản cần thử. Nếu lần publish mới nhất chưa hoàn tất, có thể dùng SHA đầy đủ của một bản đã phát hành.

```powershell
git fetch origin main
node tools/deployment/verify.mjs --release (git rev-parse origin/main)
```

Script kéo tag `sha-<commit>` từ `ghcr.io/khanhvnmc/phase2-bus-booking` và dùng digest cho cả hai container. Nếu không kéo được tag, kiểm tra trạng thái job publish và quyền đọc package. Không dùng image build local để thay thế một lần pull lỗi.

Project thử sử dụng Redis 8.4, PostgreSQL, Mailpit và hai backend sau nginx. Các cổng host và điều kiện chạy giống [bài kiểm tra triển khai](README.md). Không chạy chung với `--recovery`. Mỗi lượt có tên riêng và dọn container cùng volume thử khi kết thúc.

## Cách xác minh

1. Đối chiếu ID image đang chạy trên từng replica với image đã kéo. Chờ cả hai Javalin khởi động.
2. Gửi 24 yêu cầu health qua nginx và kiểm tra cả hai địa chỉ backend đều nhận được yêu cầu. Không yêu cầu tỷ lệ 50/50.
3. Đọc danh sách chuyến để kiểm tra một đường dẫn có truy cập dữ liệu.
4. Gửi lần lượt các nhóm POST chứa JSON sai cú pháp đến bốn endpoint xác thực. Yêu cầu đã qua nginx trả HTTP 400 từ backend. Yêu cầu vượt giới hạn phải trả HTTP 429 từ nginx và không được chuyển đến backend.
5. Kiểm tra health còn truy cập được và thử đăng nhập lại sau 6,2 giây để quan sát việc cấp lại một lượt.

Bản sao nginx.conf trong thư mục kết quả tạm thêm hai header chỉ dành cho kiểm tra. `X-Test-Upstream` xác định địa chỉ backend và `X-Test-Limit` cho biết nginx đã cho qua hay từ chối. Nếu một nhóm yêu cầu kéo dài quá thời gian cấp lại một lượt, phép đo báo lỗi. Không đưa cấu hình có các header này vào triển khai thật.

## Lượt chạy với image d5ed068

[Bảng kết quả](release/summary.md) · [JSON và digest](release/report.json) · [CSV](release/checks.csv)

Cả 15 bước đạt. Mỗi backend nhận 12 trong số 24 yêu cầu health. Kết quả này xác nhận cả hai replica nhận lưu lượng trong lượt thử, chưa đo khả năng chuyển tải khi một replica dừng.

| Endpoint | Số yêu cầu qua nginx | Yêu cầu đầu bị chặn |
|---|---:|---:|
| register | 5 | 6 |
| login | 10 | 11 |
| verify-email | 20 | 21 |
| resend-verification | 5 | 6 |

Báo cáo ghi riêng commit của công cụ kiểm tra và tag của image. Các mã băm OpenAPI và Postman thuộc bản local đang chạy script. Lượt kiểm tra image không yêu cầu bản main đã có Swagger UI.
