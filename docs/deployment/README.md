# Kiểm tra triển khai bằng Docker Compose

Chạy từ thư mục gốc với Git, Node.js 22 trở lên và Docker Desktop ở chế độ Linux containers. Lần đầu cần tải image và các dependency Maven. Không cần cài Java hay PostgreSQL trên máy chủ.

```powershell
node tools/api/postman.mjs --check
node tools/api/traceability.mjs --check
node tools/deployment/verify.mjs
```

Script dùng Dockerfile của dự án, gắn tag `busbooking-verify:local` rồi khởi tạo một project Compose có tên ngẫu nhiên bắt đầu bằng `bbcheck-`. Mỗi lần chạy có mật khẩu, khóa xác thực và volume PostgreSQL riêng. SMTP gửi thư vào Mailpit. Cổng thanh toán dùng chế độ giả lập mặc định. Script không sửa `.env`.

| Dịch vụ thử | Địa chỉ trên máy |
|---|---|
| nginx | http://127.0.0.1:28086 |
| Mailpit | http://127.0.0.1:28026 |
| PostgreSQL | 127.0.0.1:25435 |

Chỉ chạy một phiên mỗi lần vì các cổng cố định. Dùng `node tools/deployment/verify.mjs --no-build` để kiểm tra lại image vừa build. Nếu đã sửa Java, Dockerfile hoặc OpenAPI, hãy chạy lại lệnh mặc định.

## Cách đọc kết quả

Mỗi lượt tạo một thư mục `target/deployment/bbcheck-*`. Script dừng ở bước lỗi đầu tiên, cố gắng dọn container và volume của project thử rồi trả mã khác 0 nếu thất bại. Các bước sau lỗi không được tính là đạt. Nếu tắt cưỡng bức, dùng `docker compose ls` để tìm đúng project thử trước khi dọn.

Bản lưu của lượt chạy ngày 16/12/2026 gồm [bảng kết quả](results/summary.md), [dữ liệu JSON](results/report.json) và [CSV](results/checks.csv). JSON ghi commit gốc, phiên bản công cụ, ID image, mã băm OpenAPI và collection. Báo cáo không chứa nội dung thư, OTP, JWT hay mật khẩu.

- Qua nginx, cả hai URL đặc tả trả đúng nội dung file trong repo. Ba request GET công khai lấy từ collection được chạy bằng Node.js. Script không chạy mã kiểm tra trong Postman.
- Luồng tài khoản đi từ đăng ký qua Mailpit đến xác minh và đăng nhập. Sau khi khởi động lại backend, cùng tài khoản đăng nhập được và vẫn giữ nguyên ID. Phép thử này không khởi động lại PostgreSQL.
- Các tình huống lỗi gồm đăng ký thiếu trường, email trùng, truy cập hồ sơ khi chưa đăng nhập, USER truy cập API quản trị, phân trang sai và callback thiếu chữ ký.
- Lượt chạy dùng cơ sở dữ liệu mới. Tìm chuyến có thể trả mảng rỗng. Để kiểm tra đặt vé có dữ liệu và hoàn tiền, xem [hướng dẫn Postman](../../requests/README.md).

## Thời gian quan sát

Lượt chạy kéo dài khoảng 25,1 giây, gồm 2,35 giây build khi Docker đã có cache, 7,35 giây khởi tạo Compose và 4,21 giây chờ API sẵn sàng. Khởi động lại backend và đăng nhập lại mất 5,60 giây. Bước nhận OTP mất 1,02 giây với chu kỳ kiểm tra hộp thư một giây.

Các số trên gồm cả thời gian gọi Docker CLI, chờ và thử lại. Không dùng một lượt chạy này để suy ra p95 hay số yêu cầu mỗi giây. Xem [kiểm thử tải](../../load-tests/) khi cần so sánh hiệu năng.

## Khi một bước thất bại

| Bước | Kiểm tra |
|---|---|
| Build local image | Chạy `docker build -t busbooking-verify:local .` để xem log Maven và kiểm tra dung lượng ổ đĩa. |
| Start isolated stack | Xem `docker ps` và các cổng trên. Một lượt thử song song đã bị lỗi vì cổng bị chiếm. |
| nginx to Javalin readiness | Nếu Linux báo không tìm thấy entrypoint.sh dù file có trong image, dùng `git ls-files --eol entrypoint.sh`. Bản làm việc cần hiển thị `w/lf`. |
| Spec parity | Build lại image để lấy đặc tả hiện tại. |
| Mailpit receives OTP | Kiểm tra SMTP và địa chỉ nhận. Script chỉ lấy thư đúng người nhận của lượt thử. |
