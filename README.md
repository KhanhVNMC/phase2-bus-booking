# Bus Booking System — Phase 2 (Janitor)

Hệ thống backend đặt vé xe khách trực tuyến, kế thừa các nghiệp vụ của Phase 1 và tái cấu trúc theo hướng tối ưu truy vấn, hỗ trợ xử lý đồng thời, bổ sung Redis và mở rộng vòng đời đặt vé.

**Phạm vi:** mã nguồn Phase 2 tại commit [`445fabf6`](https://github.com/KhanhVNMC/phase2-bus-booking/commit/445fabf6) (03/12/2026).

## 1. Tổng quan

Hệ thống cung cấp REST API để tìm kiếm chuyến xe, quản lý ghế, đặt và hủy vé, xác thực người dùng và quản trị dữ liệu vận tải. Phase 2 tập trung vào ba mục tiêu:

- Tối ưu đường đi của request và truy vấn dữ liệu, giảm công việc không cần thiết khi đọc thông tin chuyến xe.
- Đảm bảo tính nhất quán của dữ liệu đặt vé khi nhiều yêu cầu tranh chấp cùng một chuyến.
- Mở rộng mô hình đặt vé sang giữ ghế có thời hạn, thanh toán và hoàn tiền, đồng thời giữ chế độ đặt vé tương thích với Phase 1.

## 2. Chức năng

| Đối tượng | Chức năng |
|---|---|
| Khách | Tìm kiếm chuyến xe theo điểm đi, điểm đến, ngày khởi hành; xem chi tiết chuyến và địa điểm; đăng ký, xác minh email, đăng nhập |
| `USER` | Xem và cập nhật hồ sơ; đặt vé, chọn ghế hoặc số lượng ghế; xem lịch sử, chi tiết và hủy booking |
| `ADMIN` | Quản lý địa điểm, nhà xe, phương tiện, tuyến đường và chuyến xe; tra cứu booking |
| `SUPER_ADMIN` | Quyền quản trị và thay đổi vai trò người dùng theo quy tắc nghiệp vụ |

Luồng giữ ghế, xác nhận thanh toán, xử lý hết hạn và tạo bản ghi hoàn tiền đã có logic ở tầng nghiệp vụ. Tích hợp cổng thanh toán và tiến trình xử lý nền chưa được nối đầy đủ tại entrypoint hiện tại (xem mục 8).

## 3. Kiến trúc và công nghệ

Phase 2 là backend monolith phân tầng, sử dụng interface cho các service và repository, triển khai cụ thể qua các adapter. Các thành phần được khởi tạo và kết nối tường minh tại `Main.java` thay cho cơ chế auto-configuration của Spring Boot.

```mermaid
flowchart TD
    C[Client] --> A[Javalin REST API]
    A --> M[Authentication middleware]
    M --> S[Controllers / Service interfaces]
    S --> B[Business services]
    B --> R[Repository interfaces]
    R --> P[JPA repositories / Hibernate]
    R --> K[Cache decorators]
    K --> P
    K --> D[(Redis)]
    P --> DB[(PostgreSQL)]
    B --> D
    B --> E[Console verification mailer]
```

| Thành phần | Công nghệ Phase 2 |
|---|---|
| Ngôn ngữ | Java 25 |
| HTTP server | Javalin 7.2.2, virtual threads |
| ORM | Hibernate ORM 7.4.4.Final / Jakarta Persistence |
| Database | PostgreSQL, JDBC 42.7.7 |
| Connection pooling | HikariCP 6.3.0 |
| Cache và dữ liệu tạm thời | Redis, Jedis 7.5.3 |
| Xác thực | JWT HS256, HMAC OTP, PBKDF2 password hashing |
| JSON / logging | Jackson, SLF4J |
| Build / test | Maven, Maven Shade Plugin, JUnit Jupiter |

### Tổ chức mã nguồn

```text
src/main/java/dev/janitor/busbooking/
├── Main.java        # Entry point, khởi tạo và kết nối các thành phần
├── api/             # REST controllers, middleware, DTO và mapper
├── bootstrap/       # ApplicationConfig, HibernateRuntime, RedisRuntime
├── consts/          # Enum, trạng thái nghiệp vụ, mã lỗi
├── model/           # Mô hình dữ liệu nghiệp vụ
├── service/         # Interface nghiệp vụ
├── repository/      # Interface truy cập dữ liệu và lưu trữ
├── database/redis/  # Tiện ích Redis, dictionary và lease
├── impl/
│   ├── auth/        # JWT, HMAC OTP, PBKDF2
│   ├── cache/       # Cache chuyến xe và cơ chế invalidation
│   ├── jpa/         # Entities và repository PostgreSQL
│   ├── mail/        # Mailer thử nghiệm
│   ├── payment/     # Bộ xử lý thanh toán mô phỏng
│   ├── redis/       # Lưu OTP và payment token
│   └── service/     # Hiện thực nghiệp vụ
└── utils/           # Snowflake ID và tiện ích chung
```

## 4. Những thay đổi so với Phase 1

| Hạng mục | Phase 1 | Phase 2 |
|---|---|---|
| Backend | Java 21, Spring Boot | Java 25, Javalin, virtual threads |
| Khởi tạo thành phần | Spring dependency injection | Kết nối tường minh tại `Main.java` |
| Truy cập dữ liệu | Spring Data JPA | Hibernate/JPA trực tiếp, quản lý transaction tường minh |
| Đọc thông tin chuyến | Luồng truy cập dữ liệu Phase 1 | Truy vấn ID theo điều kiện, truy vấn JOIN theo lô để tạo `TripPublicView` |
| Cache | Chưa có Redis cache chuyến xe | Redis cache tùy chọn, TTL, lease khi rebuild, invalidation theo lô |
| Booking | Xác nhận đặt vé trực tiếp | Giữ ghế chờ thanh toán; hỗ trợ chế độ `legacy` |
| Quản lý ghế | Quản lý số ghế và cập nhật có điều kiện | Hỗ trợ ghế chỉ định bằng bitmask và ghế không chỉ định bằng số lượng |
| Tranh chấp | Transaction và cơ chế khóa/cập nhật ghế | Conditional SQL update; cập nhật trạng thái và ghế trong transaction; partial unique index giới hạn một hold/người dùng |
| Hoàn tiền | Hủy booking | Bản ghi refund khi hủy vé đã thanh toán; logic xử lý thanh toán đến muộn |
| Xác thực | Spring Security, BCrypt, JWT, OTP | Middleware Javalin, PBKDF2, JWT/HMAC và Redis lưu OTP |
| Schema | Flyway migrations | Hibernate schema management và khởi tạo bổ sung extension/index PostgreSQL |

### 4.1. Tối ưu truy vấn và cache

`JPATripPublicViewRepository` sử dụng truy vấn JOIN để lấy thông tin chuyến, tuyến, địa điểm, phương tiện và nhà xe theo danh sách ID. Khi bật cache, truy vấn tìm ID vẫn chạy trên PostgreSQL, còn nội dung `TripPublicView` được đọc từ Redis nếu có.

Khi cache miss, cơ chế Redis lease điều phối việc tái tạo view theo từng chuyến; các request khác chờ kết quả hoặc nhận HTTP 503 nếu vượt timeout. Thay đổi booking/chuyến xe đi qua các repository decorator để đưa dữ liệu cache liên quan vào luồng invalidation. Cache có thể trễ so với dữ liệu gốc; PostgreSQL vẫn là nguồn quyết định tính khả dụng của ghế khi đặt vé.

### 4.2. Tính nhất quán khi đặt vé đồng thời

- Cập nhật ghế có điều kiện và thêm booking trong cùng một transaction; nếu thêm booking thất bại, thao tác giữ ghế được rollback.
- Partial unique index `uq_bookings_one_hold_per_user` ngăn một người dùng có đồng thời nhiều booking trạng thái `PAYMENT_HOLDING`.
- Khi xác nhận hoặc giải phóng ghế, cập nhật trạng thái có điều kiện giúp tránh xử lý lặp cùng một booking.
- Khi hủy vé đã thanh toán, bản ghi hoàn tiền được tạo cùng transaction với cập nhật trạng thái và giải phóng ghế.

### 4.3. Vòng đời booking

```mermaid
stateDiagram-v2
    [*] --> PAYMENT_HOLDING: Giữ ghế
    [*] --> CONFIRMED: Chế độ legacy
    PAYMENT_HOLDING --> CONFIRMED: Thanh toán thành công đúng hạn
    PAYMENT_HOLDING --> ABANDONED_PAYMENT: Hủy / thất bại / hết hạn
    CONFIRMED --> CANCELLED: Hủy theo điều kiện nghiệp vụ
    CANCELLED --> [*]
    ABANDONED_PAYMENT --> [*]
```

Mặc định thời hạn giữ ghế là 600 giây. Các chuyển trạng thái trên mô tả logic nghiệp vụ đã có, không đồng nghĩa toàn bộ luồng thanh toán đã được tích hợp vào HTTP API.

## 5. Cài đặt và chạy local

### Yêu cầu

- JDK 25 và Maven.
- PostgreSQL đang chạy, có database dành riêng cho Phase 2 và quyền tạo schema/index/extension `unaccent` (hoặc chuẩn bị extension trước).
- Redis đang chạy, kể cả khi tắt trip cache (Redis vẫn được dùng cho OTP và payment token).

```bash
git clone https://github.com/KhanhVNMC/phase2-bus-booking.git
cd phase2-bus-booking
```

Tạo database mới, ví dụ `busbooking_phase2`, trên PostgreSQL trước khi khởi động. Không sử dụng trực tiếp database Phase 1 vì schema và mô hình dữ liệu đã thay đổi.

### Cấu hình môi trường

Ví dụ chạy bằng PowerShell trên Windows. Thay mật khẩu bằng giá trị của database local. Hai secret được sinh độc lập, mã hóa Base64 và có độ dài 32 byte trước khi mã hóa.

```powershell
$env:DATABASE_URL = 'jdbc:postgresql://localhost:5432'
$env:DATABASE_NAME = 'busbooking_phase2'
$env:DATABASE_USERNAME = 'postgres'
$env:DATABASE_PASSWORD = 'YOUR_LOCAL_PASSWORD'
$env:DATABASE_SCHEMA_MODE = 'update'
$env:REDIS_HOST = 'localhost'
$env:REDIS_PORT = '6379'
$env:SERVER_HOST = '127.0.0.1'
$env:SERVER_PORT = '8080'
$env:INSTANCE_ID = '1'
$env:TRIP_CACHE_ENABLED = 'true'

$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 32
$rng.GetBytes($bytes)
$env:JWT_SECRET = [Convert]::ToBase64String($bytes)
$rng.GetBytes($bytes)
$env:EMAIL_OTP_SECRET = [Convert]::ToBase64String($bytes)
$rng.Dispose()
```

`DATABASE_URL` chỉ chứa JDBC URL đến máy chủ; ứng dụng tự nối thêm `DATABASE_NAME`. Nếu cần bootstrap tài khoản quản trị, cấu hình thêm `BOOTSTRAP_SUPER_ADMIN_EMAIL`, `BOOTSTRAP_SUPER_ADMIN_PASSWORD`, `BOOTSTRAP_SUPER_ADMIN_FULL_NAME` và `BOOTSTRAP_SUPER_ADMIN_PHONE` theo môi trường local.

| Biến môi trường | Mặc định / ý nghĩa |
|---|---|
| `DATABASE_POOL_MAXIMUM_SIZE` | 16 kết nối |
| `REDIS_POOL_MAXIMUM_TOTAL` | 16 kết nối |
| `TRIP_CACHE_ENABLED` | `true`; đặt `false` để đối chứng không cache |
| `TRIP_CACHE_TTL_SECONDS` | 60 giây |
| `TRIP_CACHE_FLUSH_WINDOW_MS` | 500 ms |
| `PAYMENT_HOLD_TTL_SECONDS` | 600 giây |
| `VERIFICATION_CODE_TTL_SECONDS` | 600 giây |
| `VERIFICATION_MAX_ATTEMPTS` | 5 |
| `VERIFICATION_RESEND_COOLDOWN_SECONDS` | 60 giây |
| `JWT_TTL_SECONDS` | 3600 giây |

Xem toàn bộ cấu hình trong [`ApplicationConfig.java`](src/main/java/dev/janitor/busbooking/bootstrap/ApplicationConfig.java).

### Build và khởi động

```powershell
mvn clean package
java -jar target/busbooking-1.0-SNAPSHOT.jar
```

Kiểm tra server:

```powershell
Invoke-RestMethod http://localhost:8080/api/health
```

Phản hồi dự kiến: `{"status":"UP"}`. Endpoint này kiểm tra HTTP server, không phải kiểm tra toàn diện tình trạng các dependency.

> Hướng dẫn trên được suy ra từ `pom.xml`, `Main.java` và cấu hình thực tế; chưa được chạy xác nhận trong lần cập nhật tài liệu này. `compose.yaml` hiện còn cấu hình Phase 1 và tham chiếu Dockerfile không có tại commit khảo sát. Không dùng nó để khởi chạy toàn bộ Phase 2 nếu chưa cập nhật.

## 6. REST API

Base URL mặc định: `http://localhost:8080`. API cần xác thực sử dụng header `Authorization: Bearer <token>`.

| Method | Endpoint | Chức năng |
|---|---|---|
| GET | `/api/health` | Kiểm tra server |
| POST | `/api/auth/register` | Đăng ký |
| POST | `/api/auth/verify-email` | Xác minh email |
| POST | `/api/auth/resend-verification` | Gửi lại mã |
| POST | `/api/auth/login` | Đăng nhập |
| GET | `/api/auth/me`, `/api/users/me` | Xem hồ sơ |
| PUT | `/api/users/me` | Cập nhật hồ sơ |
| GET | `/api/locations` | Tìm địa điểm |
| GET | `/api/trips` | Tìm chuyến theo `originId`, `destinationId`, `departureDate` |
| GET | `/api/trips/{tripId}` | Chi tiết chuyến |
| POST | `/api/bookings` | Giữ ghế, trả booking và đường dẫn thanh toán mô phỏng |
| POST | `/api/bookings?legacy` | Đặt vé trực tiếp, tương thích cơ chế Phase 1 |
| GET | `/api/bookings/{bookingId}` | Chi tiết booking |
| DELETE | `/api/bookings/{bookingId}` | Hủy booking |
| GET | `/api/users/me/bookings` | Lịch sử đặt vé |
| GET | `/api/admin/bookings` | Tra cứu booking |
| GET, POST | `/api/admin/trips` | Danh sách, tạo chuyến |
| PUT, DELETE | `/api/admin/trips/{tripId}` | Sửa, hủy chuyến |
| GET, POST | `/api/admin/{locations,operators,routes,vehicles}` | Danh sách, tạo tài nguyên |
| PUT | `/api/admin/{resource}/{id}` | Sửa tài nguyên tương ứng |
| PUT | `/api/admin/users/{userId}/role` | Thay đổi vai trò theo quyền |

Các path chứa nhóm tài nguyên trong ngoặc nhọn ở bảng trên là ký hiệu rút gọn. Xem route và DTO cụ thể tại [package API](src/main/java/dev/janitor/busbooking/api/).

## 7. Kiểm thử và đánh giá hiệu năng

```bash
mvn test
```

Sử dụng database và Redis thử nghiệm riêng nếu bài test cần tích hợp dữ liệu. Không sử dụng dữ liệu thật.

Để đánh giá tác động của Phase 2, đề xuất ba cấu hình đối chứng:

| Cấu hình | Mục đích |
|---|---|
| Phase 1 (`fd6b5f30`) | Baseline |
| Phase 2, `TRIP_CACHE_ENABLED=false` | Đánh giá thay đổi backend và truy vấn |
| Phase 2, `TRIP_CACHE_ENABLED=true` | Đánh giá thêm tác động của cache |

Giữ tương đương phần cứng, dữ liệu, số client, endpoint, workload, thời gian warm-up và thời gian đo. Với benchmark booking tương đương Phase 1, sử dụng chế độ `legacy` của Phase 2 và xác nhận hợp đồng request/response trước khi đo. Với cache, phân biệt cache lạnh và cache nóng.

Metric chính: throughput (RPS), latency p50/p95/p99, tỷ lệ lỗi, CPU/RAM, số booking thành công và tính nhất quán của ghế dưới tải đồng thời.

Chưa đưa ra con số cải thiện hiệu năng Phase 2 vì chưa kiểm tra được kết quả benchmark đối chứng đầy đủ. Commit [`3a7f621a`](https://github.com/KhanhVNMC/phase2-bus-booking/commit/3a7f621a) ghi nhận việc tối ưu truy vấn và thử nghiệm local, nhưng commit message không thay thế báo cáo benchmark.

## 8. Trạng thái triển khai và hạn chế

- Email OTP hiện dùng `ConsoleVerificationMailer`; chưa phải tích hợp SMTP thực tế.
- Service đã có logic giữ ghế, settle payment, thu hồi hold hết hạn và tạo refund. Tuy nhiên `Main.java` chưa đăng ký đầy đủ route fake gateway, tiến trình quét hold và tiến trình phát hành refund. Không coi đường dẫn thanh toán trả về là luồng end-to-end đã chạy được.
- Docker/Compose và hướng dẫn Spring Boot/Swagger cũ cần được cập nhật riêng cho Phase 2.
- `ApplicationConfig.verboseGetEnv()` hiện in giá trị biến môi trường ra console, kể cả biến nhạy cảm. Cần sửa cơ chế logging trước khi dùng secret thật hoặc chia sẻ log; chỉ dùng thông tin thử nghiệm ở môi trường local.
- Chưa xác nhận kết quả build, test, benchmark, khả năng chịu tải nhiều instance hoặc mức độ sẵn sàng production trong lần rà soát này.

## 9. Tài liệu và lịch sử dự án

- [Phase 1 — mã nguồn và tài liệu gốc](https://github.com/KhanhVNMC/phase2-bus-booking/tree/fd6b5f30)
- [Tài liệu Phase 1](https://github.com/KhanhVNMC/phase2-bus-booking/tree/fd6b5f30/docs) — chỉ dùng tham khảo nghiệp vụ và thiết kế cũ, không coi là hướng dẫn triển khai Phase 2.
- [So sánh Phase 1 và Phase 2](https://github.com/KhanhVNMC/phase2-bus-booking/compare/fd6b5f30...445fabf6)
- [Mã nguồn Phase 2](src/main/java/dev/janitor/busbooking/)

## 10. Thành viên Phase 2

- haidang
- KHANH
- buddiebear
- trandat

---

Không commit mật khẩu, JWT/OTP secret, payment token hoặc dữ liệu cá nhân. Tôn trọng thông báo bản quyền và điều kiện sử dụng trong các file mã nguồn được kế thừa.
