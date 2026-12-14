# 4. Thiết kế API

## 4.1. Quy ước chung

| Thuộc tính | Giá trị |
|---|---|
| Kiểu API | REST trên HTTP/JSON |
| Prefix | `/api` |
| URL mặc định | `http://localhost:8080` (`SERVER_HOST=0.0.0.0`, `SERVER_PORT=8080`) |
| Định dạng ID | Snowflake 64-bit, truyền dạng chuỗi (`"123456789"`) trong JSON, path và query |
| Ngày giờ | Múi giờ `Asia/Ho_Chi_Minh`: ngày giờ `yyyy-MM-dd'T'HH:mm:ss`, ngày lọc `yyyy-MM-dd` |
| Tiền tệ | Số nguyên `long`, đơn vị VND |
| Xác thực | `Authorization: Bearer <token>` (cũng chấp nhận token trực tiếp không có tiền tố `Bearer `) |
| Vai trò | `USER`, `ADMIN`, `SUPER_ADMIN` |
| Đặc tả API | File tĩnh [`openapi.json`](openapi.json) |

Endpoint công khai bỏ qua header JWT. Endpoint bảo vệ yêu cầu token hợp lệ. API quản trị dành cho `ADMIN` và `SUPER_ADMIN`, riêng đổi vai trò chỉ dành cho `SUPER_ADMIN`.

Các mã HTTP thường gặp: `200` (đọc/cập nhật/hủy thành công), `201` (tạo mới), `202` (tiếp nhận yêu cầu gửi lại OTP), `204` (xác minh email hoặc xử lý callback thành công, không có nội dung trả về), `400` (dữ liệu vào không hợp lệ), `401` (chưa xác thực hoặc sai thông tin đăng nhập), `403` (không đủ quyền), `404` (không tìm thấy), `409` (xung đột dữ liệu hoặc trạng thái), `410` (đã tắt API đặt vé Phase 1), `429` (vượt số lần thử hoặc cooldown OTP), `503` (quá thời gian chờ cache hoặc chưa tìm thấy giao dịch khi nhận callback), `500` (lỗi hệ thống).

## 4.2. Danh sách các API

| # | Method | Endpoint | Nhóm | Quyền truy cập |
|---:|---|---|---|---|
| 1 | GET | `/api/health` | System | Public |
| 2 | POST | `/api/auth/register` | Authentication | Public |
| 3 | POST | `/api/auth/login` | Authentication | Public |
| 4 | GET | `/api/auth/me` | Authentication | Đã đăng nhập |
| 5 | POST | `/api/auth/verify-email` | Authentication | Public |
| 6 | POST | `/api/auth/resend-verification` | Authentication | Public |
| 7 | GET | `/api/users/me` | User Profile | Đã đăng nhập |
| 8 | PUT | `/api/users/me` | User Profile | Đã đăng nhập |
| 9 | GET | `/api/users/me/bookings` | Booking History | USER |
| 10 | GET | `/api/locations` | Public Location | Public |
| 11 | GET | `/api/trips` | Public Trip | Public |
| 12 | GET | `/api/trips/{tripId}` | Public Trip | Public |
| 13 | POST | `/api/bookings` | Booking Phase 1 | USER |
| 14 | GET | `/api/bookings/{bookingId}` | Booking | Chủ booking / ADMIN / SUPER_ADMIN |
| 15 | DELETE | `/api/bookings/{bookingId}` | Booking | Chủ booking / ADMIN / SUPER_ADMIN |
| 16 | PUT | `/api/admin/users/{userId}/role` | Role Management | SUPER_ADMIN |
| 17 | GET | `/api/admin/trips` | Admin Trip | ADMIN / SUPER_ADMIN |
| 18 | POST | `/api/admin/trips` | Admin Trip | ADMIN / SUPER_ADMIN |
| 19 | PUT | `/api/admin/trips/{tripId}` | Admin Trip | ADMIN / SUPER_ADMIN |
| 20 | DELETE | `/api/admin/trips/{tripId}` | Admin Trip | ADMIN / SUPER_ADMIN |
| 21 | GET | `/api/admin/bookings` | Admin Booking | ADMIN / SUPER_ADMIN |
| 22 | GET | `/api/admin/locations` | Admin Location | ADMIN / SUPER_ADMIN |
| 23 | POST | `/api/admin/locations` | Admin Location | ADMIN / SUPER_ADMIN |
| 24 | PUT | `/api/admin/locations/{locationId}` | Admin Location | ADMIN / SUPER_ADMIN |
| 25 | GET | `/api/admin/operators` | Admin Operator | ADMIN / SUPER_ADMIN |
| 26 | POST | `/api/admin/operators` | Admin Operator | ADMIN / SUPER_ADMIN |
| 27 | PUT | `/api/admin/operators/{operatorId}` | Admin Operator | ADMIN / SUPER_ADMIN |
| 28 | GET | `/api/admin/routes` | Admin Route | ADMIN / SUPER_ADMIN |
| 29 | POST | `/api/admin/routes` | Admin Route | ADMIN / SUPER_ADMIN |
| 30 | PUT | `/api/admin/routes/{routeId}` | Admin Route | ADMIN / SUPER_ADMIN |
| 31 | GET | `/api/admin/vehicles` | Admin Vehicle | ADMIN / SUPER_ADMIN |
| 32 | POST | `/api/admin/vehicles` | Admin Vehicle | ADMIN / SUPER_ADMIN |
| 33 | PUT | `/api/admin/vehicles/{vehicleId}` | Admin Vehicle | ADMIN / SUPER_ADMIN |
| 34 | POST | `/api/v2/bookings` | Giữ ghế chờ thanh toán | USER |
| 35 | POST | `/api/payments/callback` | Kết quả thu hoặc hoàn tiền | Chữ ký PSP |

## 4.3. Hợp đồng và quy tắc nghiệp vụ chính

### 4.3.1. Health và Authentication

`GET /api/health` trả `200 OK` với nội dung `{"status": "UP"}` khi API phản hồi. Endpoint này không kiểm tra kết nối PostgreSQL hay Redis.

| API | Đầu vào / ý nghĩa | Thành công |
|---|---|---|
| `POST /api/auth/register` | Bắt buộc `fullName`, `email`, `password`, `phone`; tạo tài khoản `USER` chưa xác minh | `201`, `UserResponse` (`Cache-Control: no-store`); không trả JWT/OTP |
| `POST /api/auth/login` | Bắt buộc `email`, `password`; chỉ tài khoản `ACTIVE` đã xác minh được đăng nhập | `200`, `LoginResponse` gồm `token`, `tokenType` (`Bearer`), `expiresIn` (giây), `user` (`Cache-Control: no-store`) |
| `GET /api/auth/me` | JWT trong header | `200`, `UserResponse`: `id`, `fullName`, `email`, `phone`, `role`, `emailVerified` |
| `POST /api/auth/verify-email` | Bắt buộc `email`, `code` (chuỗi 6 chữ số) | `204`, không có body |
| `POST /api/auth/resend-verification` | Bắt buộc `email` hợp lệ | `202`, `{"message": "Resent verification email."}` |

Ví dụ đăng ký:

```http
POST /api/auth/register
Content-Type: application/json
```

```json
{
  "fullName": "Nguyen Van A",
  "email": "a@example.com",
  "password": "Password123",
  "phone": "0901234567"
}
```

Ví dụ xác minh OTP:

```json
{
  "email": "a@example.com",
  "code": "012345"
}
```

Quy tắc chính:

- Đăng ký luôn tạo `USER`/`ACTIVE`, `emailVerified=false`. Email được trim/lowercase, tối đa 100 ký tự; họ tên sau trim 1-100 ký tự, không chứa ký tự điều khiển; mật khẩu 8-128 ký tự; số điện thoại Việt Nam chuẩn hóa `+84` sang `0` (bỏ khoảng trắng, `.`, `-`).
- OTP dài 6 chữ số, hạn 10 phút, tối đa 5 lần nhập sai cho mỗi mã; gửi lại cách nhau ít nhất 60 giây. Khi vượt quá số lần thử hoặc yêu cầu gửi lại OTP khi chưa đủ 60 giây sẽ trả `429`.
- `resend-verification` trả chung mã `202` kể cả với email chưa đăng ký, đã xác minh hoặc `INACTIVE` để tránh dò tài khoản.
- Mật khẩu băm bằng PBKDF2-HMAC-SHA256; JWT ký bằng HS256 (mặc định hết hạn sau 3.600 giây).

**Phân trang:** `page` là chỉ số trang, bắt đầu từ `0`; `size` là số phần tử mỗi trang, từ `1` đến `1000`. Phân trang chỉ áp dụng khi gửi đủ cả hai tham số; thiếu một trong hai thì trả toàn bộ danh sách. Giá trị không hợp lệ (không phải số, `page` âm, `size` ngoài khoảng `1..1000`) trả `400 VALIDATION_ERROR`. Các endpoint có phân trang trả header `X-Total-Items` là tổng số phần tử khớp bộ lọc trước khi phân trang.

Lưu ý hành vi hiện tại: với `GET /api/trips`, nếu `page * size` vượt quá tổng số chuyến thì API trả toàn bộ danh sách; với các endpoint booking, trang vượt quá thì trả danh sách rỗng.

### 4.3.2. User Profile và Booking History

| API | Ý nghĩa | Quy tắc chính |
|---|---|---|
| `GET /api/users/me` | Xem hồ sơ | Trả `200 UserResponse` theo user của JWT (đọc lại từ DB; trả `401` nếu tài khoản không còn tồn tại) |
| `PUT /api/users/me` | Sửa hồ sơ | Bắt buộc `fullName`, `phone`; trả `200 UserResponse`; không cho tự sửa email, role, mật khẩu hay trạng thái |
| `GET /api/users/me/bookings` | `page`, `size` (tùy chọn, xem **Phân trang** ở trên) | Trả `200 List<BookingHistoryResponse>` của tài khoản hiện tại, sắp xếp mới nhất trước; kèm header `X-Total-Items` |

```json
{
  "fullName": "Nguyen Van B",
  "phone": "0912345678"
}
```

### 4.3.3. Public Location và Public Trip

| API | Tham số | Ý nghĩa |
|---|---|---|
| `GET /api/locations` | `q` (tùy chọn) | Danh sách địa điểm; lọc không phân biệt dấu và hoa thường trên `name`, `province`, `address` |
| `GET /api/trips` | `originId`, `destinationId`, `departureDate`, `page`, `size` (đều tùy chọn) | Tìm chuyến xe sắp xếp theo giờ khởi hành; `departureDate` dạng `yyyy-MM-dd`; kèm header `X-Total-Items` |
| `GET /api/trips/{tripId}` | `tripId` | Chi tiết một chuyến xe |

```http
GET /api/trips?originId=2567890123450001&destinationId=2567890123450002&departureDate=2026-12-20
```

Ví dụ `TripResponse` cho chuyến `ASSIGNED_SEATING` (với `OPEN_SEATING`, `assignedSeatNames` và `bookedSeatNames` là `[]`):

```json
{
  "id": "2567890123456789",
  "routeId": "2567890123450003",
  "vehicleId": "2567890123450004",
  "route": {
    "origin": "Ben xe My Dinh",
    "destination": "Ben xe Mien Dong",
    "estimatedDurationMinutes": 1800
  },
  "vehicle": {
    "vehicleType": "Giuong nam",
    "seatCapacity": 40,
    "operatorName": "Nha xe Phuong Trang"
  },
  "origin": "Ben xe My Dinh",
  "destination": "Ben xe Mien Dong",
  "vehicleType": "Giuong nam",
  "operatorName": "Nha xe Phuong Trang",
  "departureTime": "2026-12-20T08:00:00",
  "arrivalTime": "2026-12-21T14:00:00",
  "price": 350000,
  "availableSeats": 37,
  "status": "SCHEDULED",
  "seatsType": "ASSIGNED_SEATING",
  "totalSeats": 38,
  "assignedSeatNames": ["A1", "A2"],
  "bookedSeatNames": ["A1"]
}
```

### 4.3.4. Booking

| API | Ý nghĩa | Quy tắc chính |
|---|---|---|
| `POST /api/v2/bookings` | Giữ ghế | Chuyến phải còn `SCHEDULED` và trước hạn chốt. Trả `PAYMENT_HOLDING` kèm `paymentUrl`. Khi bật chế độ benchmark, `?instantly` xác nhận ngay. |
| `POST /api/bookings` | Đặt trực tiếp | Tạo vé `CONFIRMED` khi bật API Phase 1, trả 410 nếu đã tắt. |
| `GET /api/bookings/{bookingId}` | Xem chi tiết | Chủ booking hoặc `ADMIN`/`SUPER_ADMIN` |
| `DELETE /api/bookings/{bookingId}` | Hủy booking | Chủ vé hoặc quản trị được hủy trước hạn chốt. Vé đã thu tiền phát sinh khoản hoàn. Hủy lặp trả 400. |

Nếu bỏ trống `passengerName` hoặc `passengerPhone`, hệ thống tự lấy theo hồ sơ tài khoản đang đăng nhập. Với chuyến `OPEN_SEATING`, truyền `quantity` (`1..6` theo `MAX_SEATS_PER_BOOKING`, bỏ qua `seats`). Với chuyến `ASSIGNED_SEATING`, truyền danh sách tên ghế `seats` (không phân biệt hoa thường, không trùng, tối đa `MAX_SEATS_PER_BOOKING`, bỏ qua `quantity`).

Ví dụ đặt chuyến `OPEN_SEATING`:

```http
POST /api/v2/bookings
Content-Type: application/json
Authorization: Bearer <token>
```

```json
{
  "tripId": "2567890123456789",
  "passengerName": "Nguyen Van A",
  "passengerPhone": "0901234567",
  "quantity": 2
}
```

Ví dụ đặt chuyến `ASSIGNED_SEATING`:

```json
{
  "tripId": "2567890123456789",
  "seats": ["A1", "A2"]
}
```

Tạo thành công trả `201 Created` với `BookingResponse`:

```json
{
  "id": "2567890999000001",
  "bookingCode": "BK-1a2b3c4d5e6f7a8b9c0d",
  "tripId": "2567890123456789",
  "passengerName": "Nguyen Van A",
  "passengerPhone": "0901234567",
  "quantity": 2,
  "unitPrice": 350000,
  "totalAmount": 700000,
  "status": "PAYMENT_HOLDING",
  "bookedAt": null,
  "seats": ["A1", "A2"],
  "paymentStartTime": "2026-12-07T09:10:00",
  "paymentUrl": "https://very.sss.us/pay/gateway/TXN-example"
}
```

`BookingHistoryResponse` trả các trường tương tự trừ `unitPrice` và `paymentUrl`. Việc giữ ghế và nhả ghế được thực hiện nguyên tử trong PostgreSQL; hết ghế, trùng ghế hoặc đã có hold khác đều trả `409 Conflict`.

PSP gửi `txnId` và `outcome` (`APPROVED`, `DECLINED` hoặc `TIMED_OUT`) tới `POST /api/payments/callback`. Header `X-Gateway-Signature` chứa chữ ký HMAC-SHA256 của body gốc, mã hóa Base64. Callback hợp lệ trả 204.

### 4.3.5. Role Management

`PUT /api/admin/users/{userId}/role` chỉ dành cho `SUPER_ADMIN` đang `ACTIVE` (kiểm tra lại trong database).

```json
{
  "role": "ADMIN"
}
```

Chỉ chấp nhận `USER` hoặc `ADMIN`. Không thể đổi vai trò của một `SUPER_ADMIN`. Tài khoản được nâng lên `ADMIN` phải đang `ACTIVE` và đã xác minh email (nếu chưa đủ điều kiện trả `409`). Thành công trả `200 UserResponse`.

### 4.3.6. Admin Trip và Booking

| API | Tham số / dữ liệu | Quy tắc chính |
|---|---|---|
| `GET /api/admin/trips` | `routeId`, `status`, `departureDate` (tùy chọn) | Xem danh sách chuyến theo bộ lọc quản trị |
| `POST /api/admin/trips` | `routeId`, `vehicleId`, `departureTime`, `arrivalTime`, `price`, tùy chọn `seatsType`, `totalSeats`, `maskedSeatNames`, `bookingCutoffMinutes` | Tạo chuyến `SCHEDULED`; `seatsType` mặc định `OPEN_SEATING`, `bookingCutoffMinutes` mặc định 15 (`10..1440`) |
| `PUT /api/admin/trips/{tripId}` | Các trường `TripRequest` | Chỉ sửa chuyến `SCHEDULED` chưa khởi hành; `seatsType` và `bookingCutoffMinutes` bất biến |
| `DELETE /api/admin/trips/{tripId}` | `tripId` | Hủy chuyến `SCHEDULED` hoặc `IN_PROGRESS`, bỏ các hold và hủy + tạo refund cho các booking `CONFIRMED` |
| `GET /api/admin/bookings` | `userId`, `tripId`, `status`, `page`, `size` (đều tùy chọn) | Xem danh sách booking toàn hệ thống; kèm header `X-Total-Items` |

Ví dụ tạo chuyến `ASSIGNED_SEATING`:

```json
{
  "routeId": "2567890123450003",
  "vehicleId": "2567890123450004",
  "departureTime": "2026-12-20T08:00:00",
  "arrivalTime": "2026-12-20T14:00:00",
  "price": 350000,
  "seatsType": "ASSIGNED_SEATING",
  "maskedSeatNames": ["A1", "A2"],
  "bookingCutoffMinutes": 30
}
```

- Route và Vehicle phải tồn tại và đang `ACTIVE`. `departureTime` phải ở tương lai, `arrivalTime > departureTime`, `price >= 0`.
- Với `OPEN_SEATING`: `totalSeats` bỏ trống thì mặc định bằng `vehicle.seatCapacity`, bỏ qua `maskedSeatNames`. Với `ASSIGNED_SEATING`: phương tiện phải có `seatLabels`, trừ các ghế trong `maskedSeatNames` (không phân biệt hoa thường) và còn lại tối thiểu `MIN_SELLABLE_SEATS` (mặc định 1), bỏ qua `totalSeats`.
- Khi sửa chuyến: đổi phương tiện trên `ASSIGNED_SEATING` áp lại `maskedSeatNames` lên sơ đồ xe mới và yêu cầu tổng ghế mở bán mới không nhỏ hơn cũ; sửa `OPEN_SEATING` yêu cầu `totalSeats` mới đủ chứa số ghế đã đặt.
- Hủy lại chuyến `CANCELLED` trả về trạng thái hiện tại. Hủy chuyến `COMPLETED` trả 409.

### 4.3.7. Admin Location

| API | Hợp đồng chính |
|---|---|
| `GET /api/admin/locations` | Tùy chọn `q`; tìm không dấu trên tên, tỉnh và địa chỉ |
| `POST /api/admin/locations` | Tạo mới với `name`, `province`, `address`; trả `201` |
| `PUT /api/admin/locations/{locationId}` | Cập nhật `name`, `province`, `address`; trả `200` |

Bộ ba `(name, province, address)` duy nhất không phân biệt hoa thường (trùng trả `409`). Không có API xóa địa điểm.

### 4.3.8. Admin Operator

| API | Hợp đồng chính |
|---|---|
| `GET /api/admin/operators` | Tùy chọn `q` (tìm theo tên không dấu), `status` (`ACTIVE`/`INACTIVE`) |
| `POST /api/admin/operators` | Tạo với `name`, `address`, `phone`, `email`; mặc định `ACTIVE`; trả `201` |
| `PUT /api/admin/operators/{operatorId}` | Cập nhật đầy đủ thông tin và `status`; trả `200` |

Tên (không phân biệt hoa thường) và email (lowercase) là duy nhất. Không cho chuyển từ `ACTIVE` sang `INACTIVE` khi nhà xe vẫn sở hữu xe `ACTIVE` hoặc `MAINTENANCE` (`409`).

### 4.3.9. Admin Route

| API | Hợp đồng chính |
|---|---|
| `GET /api/admin/routes` | Tùy chọn `originId`, `destinationId`, `status` |
| `POST /api/admin/routes` | `originId`, `destinationId`, `estimatedDurationMinutes` (`1..10080`); khởi tạo `ACTIVE`; trả `201` |
| `PUT /api/admin/routes/{routeId}` | Cập nhật thông tin và `status`; trả `200` |

`originId` phải khác `destinationId`; cặp có hướng `(originId, destinationId)` duy nhất (chiều ngược lại là tuyến riêng). Tuyến đã từng có chuyến không được đổi điểm đầu/cuối; không được đặt `INACTIVE` khi còn chuyến `SCHEDULED` hoặc `IN_PROGRESS`.

### 4.3.10. Admin Vehicle

| API | Hợp đồng chính |
|---|---|
| `GET /api/admin/vehicles` | Tùy chọn `q` (biển số hoặc loại xe không dấu), `operatorId`, `status` (`ACTIVE`/`INACTIVE`/`MAINTENANCE`) |
| `POST /api/admin/vehicles` | `operatorId`, `licensePlate`, `vehicleType`, `seatCapacity` (`1..128`), tùy chọn `seatLabels`; khởi tạo `ACTIVE`; trả `201` |
| `PUT /api/admin/vehicles/{vehicleId}` | Cập nhật `operatorId` và `status` (gửi kèm các trường cũ không đổi); trả `200` |

Biển số được chuẩn hóa thành chữ hoa, gộp khoảng trắng liên tiếp thành một dấu cách và là duy nhất. Nếu cung cấp `seatLabels`, số phần tử phải bằng `seatCapacity`, mỗi nhãn tối đa 32 ký tự và không trùng (không phân biệt hoa thường). Các trường `licensePlate`, `vehicleType`, `seatCapacity` và `seatLabels` bất biến sau khi tạo (`409` nếu gửi giá trị khác); không được đổi nhà xe hoặc đưa xe khỏi `ACTIVE` khi xe còn chuyến `SCHEDULED`/`IN_PROGRESS`.

## 4.4. Phân quyền và xử lý lỗi

### Ma trận quyền

| Nhóm thao tác | Public | USER | ADMIN | SUPER_ADMIN |
|---|:---:|:---:|:---:|:---:|
| `/api/health`, xem địa điểm, tìm/xem chuyến công khai | Có | Có | Có | Có |
| Đăng ký, đăng nhập, xác minh email, gửi lại OTP | Có | Có | Có | Có |
| Xem/cập nhật hồ sơ của chính mình | - | Có | Có | Có |
| Tạo booking, xem lịch sử cá nhân | - | Có | - | - |
| Xem/hủy booking của chính mình | - | Có | Có | Có |
| Xem/hủy booking của người khác | - | - | Có | Có |
| Quản trị Location, Operator, Route, Vehicle, Trip, Booking | - | - | Có | Có |
| Nâng/hạ role `USER` <-> `ADMIN` | - | - | - | Có |

### Error response

Mọi lỗi đều trả về JSON theo cấu trúc `ErrorResponse`:

```json
{
  "timestamp": "2026-12-07T09:15:30",
  "status": 409,
  "error": "Conflict",
  "message": "An account with this email already exists",
  "path": "/api/auth/register",
  "details": null
}
```

| HTTP | Tình huống |
|---:|---|
| `400` | Dữ liệu vào không hợp lệ, JSON sai cú pháp, ID `<= 0`, enum/ngày giờ sai định dạng, OTP sai/hết hạn, danh sách ghế không hợp lệ |
| `401` | Thiếu hoặc sai JWT, sai thông tin đăng nhập, tài khoản chưa xác minh hoặc ngừng hoạt động, chữ ký callback sai |
| `403` | Không đủ vai trò hoặc quyền sở hữu |
| `404` | Tài nguyên hoặc đường dẫn không tồn tại |
| `409` | Trùng định danh, hết ghế hoặc trùng ghế chỉ định, đã có hold khác, quá hạn cutoff, đổi trường bất biến, vô hiệu hóa tài nguyên đang dùng, nâng role cho tài khoản chưa đủ điều kiện |
| `410` | Gọi `POST /api/bookings` khi `LEGACY_ENABLE_PHASE_1_API=false` |
| `429` | Nhập sai OTP quá số lần cho phép hoặc gọi gửi lại OTP khi còn trong cooldown |
| `503` | Quá thời gian chờ cập nhật cache chuyến hoặc chưa tìm thấy giao dịch theo `txnId` khi nhận callback thanh toán |
| `500` | Lỗi nội bộ không lường trước |

## 4.5. Đặc tả OpenAPI

File tĩnh [`openapi.json`](openapi.json) dùng OpenAPI 3.1.0. Bản này còn thiếu hai route giữ ghế v2 và callback. Hợp đồng hiện hành nằm ở mục 4.2 và 4.3.
