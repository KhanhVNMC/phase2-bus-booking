# Bus Booking System - Phase 2

Hệ thống đặt vé xe khách trực tuyến, kế thừa nghiệp vụ của Phase 1 và tái cấu trúc để tối ưu truy vấn, xử lý đồng thời, thêm Redis và mở rộng vòng đời đặt vé.

## 1. Tổng quan

Hệ thống cung cấp REST API để tìm kiếm chuyến xe, quản lý ghế, đặt và hủy vé, xác thực người dùng và quản trị dữ liệu vận tải. Phase 2 tập trung vào ba mục tiêu:

- Tối ưu luồng xử lý request và truy vấn dữ liệu, giảm thao tác thừa khi đọc thông tin chuyến xe.
- Giữ dữ liệu đặt vé nhất quán khi nhiều request tranh chấp cùng một chuyến.
- Mở rộng mô hình đặt vé sang giữ ghế có thời hạn, thanh toán và hoàn tiền, đồng thời giữ chế độ đặt vé tương thích với Phase 1.

## 2. Chức năng

| Đối tượng | Chức năng |
|---|---|
| Khách | Tìm kiếm chuyến xe theo điểm đi, điểm đến, ngày khởi hành; xem chi tiết chuyến và địa điểm; đăng ký, xác minh email, đăng nhập |
| `USER` | Xem và cập nhật hồ sơ; đặt vé, chọn ghế hoặc số lượng ghế; xem lịch sử, chi tiết và hủy booking |
| `ADMIN` | Quản lý địa điểm, nhà xe, phương tiện, tuyến đường và chuyến xe; tra cứu booking |
| `SUPER_ADMIN` | Quyền quản trị và thay đổi vai trò người dùng theo quy tắc nghiệp vụ |

Backend nhận kết quả thanh toán qua webhook. Tác vụ nền thu hồi lượt giữ quá hạn và gửi yêu cầu hoàn tiền.

## 3. Kiến trúc và công nghệ

Backend Phase 2 chạy trong một ứng dụng Java duy nhất. `Main.java` khởi tạo các repository, truyền vào service rồi nối service với controller.

```mermaid
flowchart TD
    C[Client] --> N[nginx: cân bằng tải, giới hạn tốc độ]
    N --> A[Javalin REST API]
    A --> M[Authentication middleware]
    M --> S[Controllers / Service interfaces]
    S --> B[Business services]
    B --> R[Repository interfaces]
    R --> P[JPA repositories / Hibernate]
    R --> K[Cache decorators]
    R --> V[Redis repositories]
    K --> P
    K --> D[(Redis)]
    V --> D
    P --> DB[(PostgreSQL)]
    B --> E[Console hoặc SMTP]
    B --> PSP[PSP giả lập hoặc Enrique PSP]
    PSP -->|Webhook| A
    C -.->|Thanh toán| PSP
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
src/main/java/dev/busbooking/
├── Main.java        # Entry point, khởi tạo và kết nối các thành phần
├── api/             # REST controllers, middleware, DTO và mapper
├── composition/       # ApplicationConfig, HibernateRuntime, RedisRuntime
├── domain/          # Mô hình, trạng thái và interface nghiệp vụ
├── contracts/       # Giao diện dùng chung
├── impl/
│   ├── security/    # JWT, HMAC và PBKDF2
│   ├── toolkit/     # Tiện ích Hibernate và Redis
│   ├── entities/    # Ánh xạ JPA
│   ├── externals/   # Mailer và PSP mô phỏng
│   ├── repos/       # Repository bền vững, tạm thời và cache
│   └── services/    # Hiện thực nghiệp vụ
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
| Cổng vào hệ thống | Client gọi thẳng backend, không giới hạn tốc độ | Docker Compose đặt nginx phía trước: cân bằng tải `least_conn` giữa các bản sao backend, giới hạn tốc độ theo IP cho bốn endpoint xác thực, trả HTTP 429 khi vượt ngưỡng |
| Schema | Flyway migrations `V1`–`V16` | Tiếp tục Flyway: `V17` tạo schema Phase 2, `V18` chuyển dữ liệu từ Phase 1; Hibernate chỉ `validate` |

### 4.1. Tối ưu truy vấn và cache

`JPATripPublicViewRepository` dùng truy vấn JOIN để lấy thông tin chuyến, tuyến, địa điểm, phương tiện và nhà xe theo danh sách ID. Khi bật cache, danh sách ID theo bộ lọc được cache trong bộ nhớ từng instance bằng `BustyInMemTtlCache` (`SEARCH_ID_MEM_CACHE_ENABLED`, TTL theo `TRIP_CACHE_TTL_SECONDS`), còn nội dung `TripPublicView` được đọc từ Redis nếu có. Cache ID chủ ý chỉ để hết hạn theo TTL (không xóa khi tạo/hủy chuyến), nên chuyến mới có thể xuất hiện trong kết quả tìm kiếm chậm tối đa một TTL.

Khi một chuyến chưa có trong cache, hệ thống chỉ cho một request đọc từ PostgreSQL rồi lưu vào Redis; các request khác chờ kết quả và nhận HTTP 503 nếu chờ quá lâu. Khi vé hoặc chuyến thay đổi, repository đánh dấu dữ liệu liên quan để xóa khỏi cache. Vì danh sách ghế hiển thị có thể cập nhật chậm, hệ thống kiểm tra lại ghế trong PostgreSQL khi đặt vé.

### 4.2. Tính nhất quán khi đặt vé đồng thời

- Cập nhật ghế có điều kiện và thêm booking trong cùng một transaction; nếu thêm booking thất bại, thao tác giữ ghế được rollback.
- Partial unique index `uq_bookings_one_hold_per_user` ngăn một người dùng có đồng thời nhiều booking trạng thái `PAYMENT_HOLDING`.
- Khi xác nhận hoặc bỏ ghế, cập nhật trạng thái có điều kiện giúp tránh xử lý lặp cùng một booking.
- Khi hủy vé đã thanh toán, bản ghi hoàn tiền được tạo cùng transaction với cập nhật trạng thái vé và trả ghế về danh sách ghế trống.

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

Mặc định giữ ghế 900 giây. PSP mô phỏng cấp mã giao dịch và URL. Backend nhận kết quả tại `POST /api/payments/callback`. Có hai PSP: bản giả lập chạy trong backend (mặc định) và PSP Enrique chạy riêng (`tools/fake_psp.py`); chọn bằng `PSP_STUB_ENABLED`. Xem [`tools/README.md`](tools/README.md).

> **Lưu ý:** PSP Enrique là PSP giả lập nhưng mô phỏng đầy đủ luồng của một PSP thật (chạy độc lập qua HTTP, có trang thanh toán trên trình duyệt và gửi webhook callback có chữ ký), không kết nối ngân hàng hay xử lý giao dịch tiền thật.

## 5. Cài đặt và chạy local

### Yêu cầu

- JDK 25 và Maven.
- PostgreSQL đang chạy, có database dành riêng cho Phase 2 và quyền tạo schema/index/extension `unaccent` (hoặc chuẩn bị extension trước).
- Redis đang chạy, kể cả khi tắt trip cache (Redis vẫn được dùng cho OTP).

```bash
git clone https://github.com/KhanhVNMC/phase2-bus-booking.git
cd phase2-bus-booking
```

Tạo database mới trên PostgreSQL (ví dụ `busbooking_phase2`) trước khi khởi động; Flyway sẽ tạo schema. Cũng có thể dùng trực tiếp database Phase 1 (đang ở migration `V16`): Flyway chạy `V17`, `V18` để nâng cấp schema và chuyển dữ liệu (tài khoản Phase 1 dùng BCrypt hiện chưa đăng nhập được). Database Phase 2 cũ do Hibernate `update` tạo thì cần tạo lại.

### Cấu hình môi trường

Ví dụ chạy bằng PowerShell trên Windows. Thay mật khẩu bằng mật khẩu database local. Ba khóa được sinh độc lập, mỗi khóa dài 32 byte trước khi mã hóa Base64.

```powershell
$env:DATABASE_URL = 'jdbc:postgresql://localhost:5432'
$env:DATABASE_NAME = 'busbooking_phase2'
$env:DATABASE_USERNAME = 'postgres'
$env:DATABASE_PASSWORD = 'YOUR_LOCAL_PASSWORD'
$env:DATABASE_SCHEMA_MODE = 'validate'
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
$rng.GetBytes($bytes)
$env:PSP_WEBHOOK_SECRET = [Convert]::ToBase64String($bytes)
$rng.Dispose()
```

`DATABASE_URL` chỉ chứa JDBC URL đến máy chủ; ứng dụng tự nối thêm `DATABASE_NAME`. Nếu cần bootstrap tài khoản quản trị, cấu hình thêm `BOOTSTRAP_SUPER_ADMIN_EMAIL`, `BOOTSTRAP_SUPER_ADMIN_PASSWORD`, `BOOTSTRAP_SUPER_ADMIN_FULL_NAME` và `BOOTSTRAP_SUPER_ADMIN_PHONE` theo môi trường local.

| Biến môi trường | Mặc định / ý nghĩa |
|---|---|
| `DATABASE_POOL_MAXIMUM_SIZE` | 16 kết nối |
| `REDIS_POOL_MAXIMUM_TOTAL` | 16 kết nối |
| `TRIP_CACHE_ENABLED` | `true`; đặt `false` để đối chứng không cache |
| `DATABASE_SCHEMA_MODE` | `validate`: chạy Flyway migration rồi Hibernate kiểm tra schema |
| `TRIP_CACHE_TTL_SECONDS` | 60 giây (cũng là TTL của cache ID tìm kiếm) |
| `SEARCH_ID_MEM_CACHE_ENABLED` | `true`; cache ID tìm kiếm trong bộ nhớ từng instance |
| `TRIP_CACHE_FLUSH_WINDOW_MS` | 500 ms |
| `PAYMENT_HOLD_TTL_SECONDS` | 900 giây |
| `VERIFICATION_CODE_TTL_SECONDS` | 600 giây |
| `VERIFICATION_MAX_ATTEMPTS` | 5 |
| `VERIFICATION_RESEND_COOLDOWN_SECONDS` | 60 giây |
| `JWT_TTL_SECONDS` | 3600 giây |
| `PSP_STUB_ENABLED` | `true`: PSP giả lập trong backend; `false`: PSP Enrique qua HTTP |
| `PSP_BASE_URL` | `http://localhost:9090`; địa chỉ PSP Enrique khi tắt bản giả lập |

Xem toàn bộ cấu hình trong [`ApplicationConfig.java`](src/main/java/dev/busbooking/composition/ApplicationConfig.java).

### Build và khởi động

```powershell
mvn clean package
java -jar target/busbooking-1.0-SNAPSHOT.jar
```

Kiểm tra server:

```powershell
Invoke-RestMethod http://localhost:8080/api/health
```

Kết quả mong đợi: `{"status":"UP"}`. Endpoint này kiểm tra HTTP server, không kiểm tra đầy đủ tình trạng các dependency.

### Chạy nhanh bằng Docker Compose

Cài Docker Compose v2 có hỗ trợ `depends_on.required` và khởi động Docker. Windows cần PowerShell và `curl.exe`, Linux cần `curl`. Chạy lệnh tương ứng từ thư mục gốc dự án.

| Hệ điều hành | Khởi động | Kiểm tra cấu hình | Dừng và giữ dữ liệu |
|---|---|---|---|
| Windows | `.\run-local.bat` | `.\run-local.bat check` | `.\run-local.bat down` |
| Linux | `sh run-local.sh` | `sh run-local.sh check` | `sh run-local.sh down` |

Khi khởi động hoặc kiểm tra, script tạo `.env` từ `.env.docker.example` nếu chưa có, sinh mật khẩu PostgreSQL và ba khóa độc lập; file `.env` có sẵn sẽ được giữ nguyên. Nếu đã có dữ liệu PostgreSQL, dùng lại mật khẩu đã tạo cho database đó. Lệnh `check` chỉ kiểm tra cấu hình Compose.

Lệnh khởi động build backend và chạy nginx, backend, PostgreSQL, Redis 8.4 và Mailpit ở chế độ nền. Script đợi API phản hồi và in địa chỉ API cùng Mailpit. Nếu khởi động lỗi, xem `docker compose logs backend nginx`.

#### Chạy thủ công

Để chạy nhiều bản sao backend, dùng `docker compose up -d --build --scale backend=N`. Mở PowerShell ở thư mục gốc dự án; nếu chưa có file `.env`, tạo từ file mẫu bằng lệnh sau:

```powershell
if (-not (Test-Path .env)) { Copy-Item .env.docker.example .env }
```

Trong `.env`, đặt mật khẩu PostgreSQL cho `DB_PASSWORD`. Điền ba khóa riêng biệt cho `JWT_SECRET`, `EMAIL_OTP_SECRET` và `PSP_WEBHOOK_SECRET`. Mỗi khóa được tạo từ 32 byte ngẫu nhiên rồi mã hóa Base64 như ở phần cấu hình môi trường.

```powershell
docker compose up -d --build
docker compose ps
```

Khi backend khởi động xong, chạy `Invoke-RestMethod http://localhost:8086/api/health`. Kết quả mong đợi có `status` là `UP`. Mở [Mailpit](http://localhost:8026) để xem email chứa mã OTP.

Để chạy kèm PSP Enrique, bỏ comment **cả hai** dòng sau trong `.env` rồi chạy lại `docker compose up -d --build`:

```
COMPOSE_PROFILES=enrique
PSP_STUB_ENABLED=false
```

Service `enrique-psp` lắng nghe tại `http://localhost:9090` (`ENRIQUE_PSP_PORT`), lưu trạng thái trong volume `enrique_data` và gửi callback tới `backend`. Nếu chỉ đặt một trong hai dòng, PSP sẽ chạy mà không được dùng, hoặc backend gọi tới PSP không tồn tại khiến mọi lượt giữ ghế đều thất bại. Cần Docker Compose 2.20 trở lên.

### Giao diện web

Backend serve giao diện web (HTML, CSS, JavaScript thuần, không framework) tại `http://localhost:8080/` (Docker: `http://localhost:8086/`). Mã nguồn nằm trong [`src/main/resources/web`](src/main/resources/web) và được đóng gói vào jar.

- Khách hàng: tìm chuyến, lọc và sắp xếp, chọn ghế trên sơ đồ, giữ chỗ và thanh toán, xem, in và huỷ vé, quản lý tài khoản, đăng ký và xác minh email.
- Quản trị (`ADMIN`, `SUPER_ADMIN`): tổng quan trong ngày, chuyến xe, đặt vé, tuyến đường, phương tiện và sơ đồ ghế, nhà xe, địa điểm, phân quyền (chỉ `SUPER_ADMIN`).

Trang thanh toán tự cập nhật khi PSP gửi callback. Với PSP giả lập trong backend (`PSP_STUB_ENABLED=true`), URL thanh toán không mở được; dùng PSP Enrique để thanh toán thật trên trình duyệt.

## 6. REST API

Để xem API ngay trên GitHub, mở **[Tra cứu 35 thao tác API](docs/api-reference.md)** hoặc [đặc tả OpenAPI dạng JSON](docs/openapi.json). Hai liên kết này theo nhánh đang xem và không cần khởi động backend. Xem [hướng dẫn Postman và bản Swagger offline](requests/README.md) nếu muốn tải về máy.

Các địa chỉ `localhost` dưới đây trỏ đến máy của người mở liên kết. Khởi động backend trên máy đó trước khi mở Swagger UI. Các lệnh **Try it out** gửi yêu cầu đến máy chủ đang mở trang tài liệu.

| Cách chạy | Swagger UI | OpenAPI JSON |
|---|---|---|
| Java trực tiếp | [Cổng 8080](http://localhost:8080/swagger-ui/index.html) | [Đặc tả](http://localhost:8080/v3/api-docs) |
| Docker Compose qua nginx | [Cổng 8086](http://localhost:8086/swagger-ui/index.html) | [Đặc tả](http://localhost:8086/v3/api-docs) |

Có thể dùng đường dẫn ngắn `/swagger` và `/openapi.json`. Với API cần đăng nhập, chọn **Authorize** và nhập JWT. Callback thanh toán yêu cầu chữ ký do cổng thanh toán tạo cho đúng nội dung gửi đi.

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
| GET | `/api/trips` | Tìm chuyến theo `originId`, `destinationId`, `departureDate` (hỗ trợ `page`, `size` và header `X-Total-Items`) |
| GET | `/api/trips/{tripId}` | Chi tiết chuyến |
| POST | `/api/v2/bookings` | Giữ ghế và trả URL thanh toán |
| POST | `/api/bookings` | Đặt vé trực tiếp, tương thích Phase 1 |
| POST | `/api/payments/callback` | Nhận kết quả từ PSP qua webhook có chữ ký |
| GET | `/api/bookings/{bookingId}` | Chi tiết booking |
| DELETE | `/api/bookings/{bookingId}` | Hủy booking |
| GET | `/api/users/me/bookings` | Lịch sử đặt vé (hỗ trợ `page`, `size` và header `X-Total-Items`) |
| GET | `/api/admin/bookings` | Tra cứu booking (hỗ trợ `page`, `size` và header `X-Total-Items`) |
| GET, POST | `/api/admin/trips` | Danh sách, tạo chuyến |
| PUT, DELETE | `/api/admin/trips/{tripId}` | Sửa, hủy chuyến |
| GET, POST | `/api/admin/{locations,operators,routes,vehicles}` | Danh sách, tạo tài nguyên |
| PUT | `/api/admin/{resource}/{id}` | Sửa tài nguyên tương ứng |
| PUT | `/api/admin/users/{userId}/role` | Thay đổi vai trò theo quyền |

Các path chứa nhóm tài nguyên trong ngoặc nhọn ở bảng trên là ký hiệu rút gọn. Xem route và DTO cụ thể tại [package API](src/main/java/dev/busbooking/api/).

### Thử luồng đặt vé

Khi chạy bằng Docker Compose, dùng địa chỉ `http://localhost:8086`. Để thử đặt vé, cần có ít nhất một chuyến còn mở bán và còn ghế trống.

1. Đăng ký qua `POST /api/auth/register`, lấy mã OTP trong Mailpit rồi xác minh email qua `POST /api/auth/verify-email`.
2. Đăng nhập qua `POST /api/auth/login` và dùng token trả về cho các request cần xác thực.
3. Tìm chuyến qua `GET /api/trips` và xem ghế trống qua `GET /api/trips/{tripId}`.
4. Gọi `POST /api/v2/bookings` để giữ ghế. API trả về vé ở trạng thái `PAYMENT_HOLDING` cùng đường dẫn thanh toán `paymentUrl`.
5. Khi cổng thanh toán mô phỏng gửi kết quả thành công có chữ ký hợp lệ tới `POST /api/payments/callback` trong thời hạn giữ ghế, vé chuyển sang `CONFIRMED`. Kiểm tra trạng thái bằng `GET /api/bookings/{bookingId}`.

Xem [hướng dẫn chạy thử API](docs/06-running-guide.md) và [các request mẫu](requests/).

## 7. Tài liệu chi tiết

| Tài liệu | Nội dung |
|---|---|
| [01. Tổng quan và yêu cầu hệ thống](docs/01-overview-and-requirements.md) | Vai trò người dùng, quy tắc đặt vé, giữ ghế và hủy chuyến |
| [02. Thiết kế Database và Redis](docs/02-database-design.md) | Sơ đồ quan hệ, cấu trúc bảng, ràng buộc khi đặt ghế đồng thời và khóa Redis |
| [03. Kiến trúc hệ thống](docs/03-system-architecture.md) | Các tầng xử lý, luồng yêu cầu và cơ chế cache chuyến xe |
| [04. Thiết kế API](docs/04-api-design.md) | Endpoint, phân quyền, mẫu dữ liệu gửi và nhận, mã lỗi HTTP |
| [05. Tổ chức mã nguồn](docs/05-source-code-design.md) | Cấu trúc package, trách nhiệm của từng lớp và luồng tạo booking |
| [06. Hướng dẫn chạy](docs/06-running-guide.md) | Chuẩn bị PostgreSQL và Redis, cấu hình môi trường, chạy backend và xử lý lỗi |
| [07. Ma trận truy vết](docs/07-traceability.md) | Đối chiếu 23 yêu cầu với API, mã xử lý và tình huống kiểm thử |
| [Kiểm tra triển khai](docs/deployment/README.md) | Chạy thử Docker Compose và đọc báo cáo JSON, CSV, Markdown |

## 8. Kiểm thử và đánh giá hiệu năng

```bash
mvn test
```

Lệnh trên chạy các unit test có trong nhánh đang checkout. Nhánh [test/unit-tests](https://github.com/KhanhVNMC/phase2-bus-booking/tree/c843f561f07cbfbd651fb8870b44e35a09b6e11d/src/test/java/dev/busbooking) có thêm test cho phân quyền API, xác minh OTP, chữ ký webhook và các service nghiệp vụ.

[Kiểm thử tải trên Kaggle](load-tests/kaggle/README.md) mô tả cách chạy, so sánh hai phase và kiểm tra riêng luồng giữ chỗ của Phase 2.

## 9. Trạng thái triển khai và hạn chế

- OTP được ghi ra console theo mặc định. Bật `SMTP_ENABLED` để gửi qua SMTP.
- PSP mô phỏng cấp mã và URL. Bên gọi gửi callback để xác nhận kết quả thu hoặc hoàn tiền.
- Compose dùng Redis 7. Cache chuyến cần Redis 8.4 trở lên để sử dụng `DELEX`.

## 10. Tài liệu và lịch sử dự án

- [Phase 1 - mã nguồn và tài liệu gốc](https://github.com/KhanhVNMC/phase2-bus-booking/tree/fd6b5f30)
- [Tài liệu Phase 1](https://github.com/KhanhVNMC/phase2-bus-booking/tree/fd6b5f30/docs) - chỉ dùng tham khảo nghiệp vụ và thiết kế cũ, không coi là hướng dẫn triển khai Phase 2.
- [So sánh Phase 1 và Phase 2](https://github.com/KhanhVNMC/phase2-bus-booking/compare/fd6b5f30...445fabf6)
- [Mã nguồn Phase 2](src/main/java/dev/busbooking/)
