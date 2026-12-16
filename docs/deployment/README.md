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

## Kiểm tra phục hồi sau gián đoạn

Từ thư mục gốc, chạy hai lệnh sau. Lệnh đầu kiểm tra bộ đọc số liệu, cấu hình và tình huống cổng bị chiếm. Lệnh thứ hai tạo môi trường Compose mới, chạy các bước thông thường rồi lần lượt dừng và khởi động lại dịch vụ trong project thử.

```powershell
node --test tools/deployment/deployment.test.mjs
node tools/deployment/verify.mjs --recovery
```

Script kiểm tra cấu hình Compose đã thay biến bằng giá trị thử trước khi khởi động. PostgreSQL phải dùng volume riêng của project. Chỉ nginx, Mailpit và PostgreSQL được mở cổng trên loopback. Thư phải đi qua Mailpit và cổng thanh toán phải ở chế độ giả lập. Script kiểm tra các cổng đang trống tại thời điểm chạy, nên tránh mở hai phiên cùng lúc.

| Dịch vụ bị dừng | Quan sát trong lúc dừng | Điều kiện phục hồi |
|---|---|---|
| PostgreSQL | Javalin vẫn trả UP trên `/api/health`. | Tiến trình PostgreSQL có giờ khởi động mới. Truy vấn SQL và đọc hồ sơ bằng JWT cũ đều thành công. |
| Backend | nginx trả 502 hoặc 504. | Health trả UP và JWT cũ đọc được đúng hồ sơ. |
| Redis | Health của backend vẫn trả UP. | Redis trả PONG. Tài khoản mới nhận được OTP qua Mailpit, xác minh và đăng nhập được. |

Sau khi PostgreSQL khởi động lại, script so sánh ID, email, họ tên, điện thoại, vai trò, trạng thái, cờ xác minh và thời điểm tạo tài khoản. Script cũng so sánh số migration thành công và thử đăng nhập bằng mật khẩu. Việc dừng có kiểm soát không mô phỏng mất điện hoặc mất volume.

Thời gian phục hồi tính từ lúc gọi `docker compose start` đến lần kiểm tra đạt đầu tiên, gồm thời gian gọi Docker CLI và chờ giữa các lần thử. Với Redis, mốc đo dừng tại PONG. Luồng OTP được kiểm tra riêng sau đó. Với nginx, client chờ tối đa 70 giây khi backend dừng để quan sát mã lỗi từ proxy. Các yêu cầu bình thường vẫn dùng giới hạn 3 giây.

Bốn lần lấy mẫu CPU và RAM tương ứng với lúc API sẵn sàng, sau các request thử, sau khi PostgreSQL phục hồi và sau khi cả ba dịch vụ hoạt động trở lại. Mỗi lần lấy số liệu cho năm container. Đây là các thời điểm riêng lẻ, không đủ để kết luận về tải tối đa hay rò rỉ bộ nhớ.

### Kết quả ngày 16/12/2026

Lượt thử [bbcheck-d4d937bf00](recovery/summary.md) có **44 bước đạt và 1 bước lỗi**. Xem [JSON](recovery/report.json), [CSV từng bước](recovery/checks.csv), [bảng tài nguyên](recovery/resources.md) và [CSV tài nguyên](recovery/resources.csv).

- Từ lúc gọi Compose đến khi API trả UP mất 11,72 giây. Sau khi khởi động lại PostgreSQL, hồ sơ đọc được sau 760 ms. Tám trường của tài khoản không đổi và đăng nhập lại thành công.
- Khi dừng backend, nginx trả HTTP 504 sau khoảng một phút. Sau lệnh khởi động, JWT cũ đọc lại được hồ sơ sau 5,13 giây.
- Redis trả PONG sau 639 ms. Yêu cầu đăng ký ngay sau đó trả HTTP 500. PostgreSQL đã có một tài khoản chưa xác minh cho email này. Gửi lại mã qua `POST /api/auth/resend-verification`, xác minh OTP và đăng nhập bằng chính tài khoản đó đều thành công. Script giữ trạng thái FAIL và mã thoát 1 cho lần đăng ký lỗi.
- RAM của backend ở bốn thời điểm lần lượt là 244,2, 262,7, 263,5 và 250,8 MiB. CPU tại các thời điểm lấy mẫu nằm trong khoảng 0,36% đến 0,67%. Không có tải đồng thời trong lượt thử.

Trong [AuthService.register](../../src/main/java/dev/busbooking/impl/services/AuthService.java), lệnh lưu người dùng chạy trước bước cấp OTP. Thứ tự này phù hợp với việc đã có tài khoản dù API trả lỗi. Chưa xác định nguyên nhân gốc của HTTP 500. Khi tái lập, kiểm tra log backend lúc Redis vừa khởi động và tránh thử đăng ký lại cùng email trước khi kiểm tra trạng thái tài khoản.

## Image từ GHCR

[Xác minh bản phát hành](release.md) bằng hai replica và kiểm tra giới hạn tần suất của nginx.
