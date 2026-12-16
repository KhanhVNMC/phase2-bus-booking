# Gọi API bằng Postman

Import [phase2.postman_collection.json](phase2.postman_collection.json) dưới dạng Collection v2.1. Tên từng request là `operationId` trong [OpenAPI](../docs/openapi.json). Các file `.http` trong thư mục này vẫn dùng được với HTTP Client của IntelliJ.

Chạy từng request trên dữ liệu thử. Collection có cả lệnh hủy chuyến, hủy vé và đổi quyền. Chạy toàn bộ theo thứ tự thư mục có thể làm thay đổi dữ liệu và không đảm bảo các bước phụ thuộc đã hoàn tất.

## Xem tài liệu khi không chạy backend

Mở [bảng tra cứu](../docs/api-reference.md) trực tiếp trên GitHub. Muốn gửi cho người khác một trang Swagger dùng được khi mất mạng, chạy hai lệnh sau từ thư mục gốc trong PowerShell với Java 25 và Maven.

```powershell
mvn package
./tools/api/offline.ps1
```

Gửi file `target/BusBooking-API.html`. Người nhận mở bằng trình duyệt, không cần Java hoặc Docker. File chứa bản đặc tả tại thời điểm xuất và chỉ cho xem. Muốn gửi request, mở Swagger UI trên backend riêng hoặc dùng Postman.

## Chuẩn bị

Chọn một environment riêng. Đặt các biến sau bằng giá trị local và giữ trống giá trị chia sẻ của mật khẩu, JWT, OTP và chữ ký. Không xuất environment chứa thông tin đăng nhập vào Git.

| Biến | Cách lấy |
|---|---|
| `baseUrl` | Mặc định `http://localhost:8086` qua nginx. Chạy Javalin trực tiếp thì dùng `http://localhost:8080`. Bỏ dấu / cuối URL. |
| `email`, `password` | Dùng email thử chưa đăng ký và mật khẩu từ 8 đến 128 ký tự. |
| `code` | Sáu chữ số trong thư xác minh. Giữ cả số 0 ở đầu. |
| `token` | Trường `token` khi đăng nhập bằng tài khoản USER. Chỉ sao chép chuỗi JWT, Postman thêm tiền tố Bearer. |
| `adminToken` | JWT của ADMIN hoặc SUPER_ADMIN cho nhóm quản trị. |
| `superAdminToken` | JWT của SUPER_ADMIN cho `changeUserRole`. |
| `tripId`, `bookingId` | Sao chép nguyên chuỗi `id` từ kết quả tìm chuyến hoặc đặt vé. Không đổi Snowflake ID sang số JavaScript. |

Các bộ lọc trong tab Params mặc định tắt. Bật cả `page` và `size` để phân trang, bắt đầu từ trang 0. Hai biến thời gian trong dữ liệu mẫu dùng giờ Việt Nam. Chọn thời điểm trong tương lai trước khi tạo chuyến.

## Đăng ký và xác minh

1. Gửi `health`. Kết quả mong đợi là HTTP 200 và `{"status":"UP"}`.
2. Gửi `register`. Kiểm tra HTTP 201, vai trò USER và `emailVerified=false`. Nếu nhận 409, đổi email hoặc đăng nhập tài khoản hiện có.
3. Mở [Mailpit](http://localhost:8026), chọn thư gửi đến đúng địa chỉ, cập nhật `code` rồi gửi `verifyEmail`. HTTP 204 không có body.
4. Gửi `login`, lưu JWT vào `token`. Dùng `getMyProfile` để so sánh ID tài khoản với bước 2.
5. Gửi `myBookingHistory`. Tài khoản vừa tạo có lịch sử rỗng.

Nếu cần mã mới, gửi `resendVerification` sau thời gian chờ. HTTP 202 không xác nhận địa chỉ có tài khoản. Nếu nhận 429, kiểm tra thời gian chờ và giới hạn tần suất ở nginx.

## Chuẩn bị chuyến trên cơ sở dữ liệu trống

Dùng tài khoản quản trị của môi trường thử. Nếu đã có chuyến phù hợp thì chuyển thẳng đến bước tìm chuyến.

| Thứ tự | Request | Dữ liệu cần chuyển sang bước tiếp theo |
|---|---|---|
| 1 | `createLocation` hai lần | Đổi tên, tỉnh và địa chỉ cho điểm thứ hai. Lưu hai ID khác nhau vào `originId`, `destinationId`. |
| 2 | `createRoute` | Lưu `routeId`. Đổi chiều đi sẽ tạo một tuyến khác. |
| 3 | `createOperator` | Lưu `operatorId`. Dùng tên và email chưa có trong hệ thống. |
| 4 | `createVehicle` | Lưu `vehicleId`. Mẫu có bốn ghế với nhãn A1, A2, B1, B2. |
| 5 | `createTrip` | Chọn giờ đến sau giờ đi. Lưu `tripId` và kiểm tra lại bằng `getPublicTrip`. |

Với lệnh cập nhật, đọc dữ liệu hiện tại trước khi sửa. Ví dụ, khi cập nhật xe phải giữ nguyên biển số, loại xe, sức chứa và sơ đồ ghế.

## Giữ chỗ và bỏ ghế

Gửi `searchPublicTrips`, chọn chuyến còn mở bán và điền `tripId`. Gửi `holdBooking` bằng tài khoản USER. Giữ tham số `instantly` ở trạng thái tắt. Khi chế độ benchmark được bật, chỉ cần xuất hiện tham số này là luồng xử lý có thể thay đổi.

Với chuyến không chọn ghế, gửi số lượng.

```json
{
  "tripId": "{{tripId}}",
  "quantity": 2
}
```

Với chuyến cho chọn ghế, dùng nhãn thực tế còn trống trên chuyến.

```json
{
  "tripId": "{{tripId}}",
  "seats": ["A1", "A2"]
}
```

Sau HTTP 201, lưu `id` vào `bookingId`. Kiểm tra `PAYMENT_HOLDING` và `paymentUrl` bằng phản hồi tạo mới. Dùng `getBooking` để đọc lại trạng thái. Nếu muốn bỏ ghế trước hạn, gửi `cancelBooking` rồi kiểm tra lịch sử. Với vé đã xác nhận, thao tác hủy có thể tạo yêu cầu hoàn tiền.

- `createBooking` là API đặt trực tiếp của Phase 1. Khi tắt tương thích, HTTP 410 là kết quả dự kiến và phép kiểm tra 201 trong Postman sẽ báo lỗi.
- `paymentCallback` dành cho cổng thanh toán. `gatewaySignature` phải khớp chính xác các byte JSON đã gửi, kể cả khoảng trắng. Không đưa khóa webhook vào collection. Dùng [công cụ PSP](../tools/README.md) để thử giao dịch có chữ ký.

## Cập nhật collection

Từ thư mục gốc, dùng Node.js 22 trở lên.

```powershell
node tools/api/postman.mjs
node tools/api/reference.mjs
node tools/api/postman.mjs --check
node tools/api/reference.mjs --check
node tools/api/traceability.mjs --check
```

Hai lệnh đầu tạo lại collection và bảng tra cứu từ đặc tả. Các lệnh có `--check` chỉ đối chiếu file. Các kiểm tra trong Postman giả định request thành công, nên khi chủ động thử lỗi hãy đối chiếu mã HTTP với OpenAPI.

## Xuất Swagger UI lên GitHub Pages

Sau khi chạy Maven package, dùng PowerShell 7 chạy `./tools/api/pages.ps1`. Thư mục `target/pages` chỉ chứa index.html và openapi.json. Mở index.html để xem thử. Trang chỉ cho đọc và tìm kiếm API. Để gửi yêu cầu thực tế, dùng Swagger UI của backend.

Workflow [Swagger UI on GitHub Pages](../.github/workflows/swagger-pages.yml) chạy thủ công trên main sau khi merge. Chủ repo cần chọn GitHub Actions làm nguồn Pages và kiểm tra repo chưa dùng Pages cho trang khác. Khi muốn xuất bản, chọn Run workflow và mở URL ở job deploy. Chạy lại workflow sau khi cập nhật đặc tả.
