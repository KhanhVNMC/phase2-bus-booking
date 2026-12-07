# Bus Booking System — Phase 2 

Hệ thống backend đặt vé xe khách trực tuyến, kế thừa các nghiệp vụ của Phase 1 và tái cấu trúc theo hướng tối ưu truy vấn, hỗ trợ xử lý đồng thời, bổ sung Redis và mở rộng vòng đời đặt vé.

**Phạm vi:** mã nguồn Phase 2 tại commit [`445fabf6`](https://github.com/KhanhVNMC/phase2-bus-booking/commit/445fabf6) (03/12/2026).

## 1. Tổng quan

Hệ thống cung cấp REST API phục vụ việc tìm kiếm chuyến xe, đặt vé xe khách trực tuyến và quản lý dữ liệu vận tải.

### Phase 1

Phase 1 đã xây dựng các chức năng nền tảng của hệ thống:

- Đăng ký, đăng nhập, xác thực email bằng OTP và phân quyền người dùng.
- Tìm kiếm chuyến xe theo địa điểm và thời gian khởi hành.
- Đặt vé, hủy vé và tra cứu lịch sử đặt vé.
- Quản lý địa điểm, nhà xe, phương tiện, tuyến đường và chuyến xe.

### Phase 2

Kế thừa các chức năng của Phase 1, Phase 2 tập trung vào ba mục tiêu:

- Tối ưu kiến trúc hệ thống và truy vấn dữ liệu, giảm độ trễ và nâng cao khả năng xử lý yêu cầu đồng thời.
- Cải tiến cơ chế quản lý ghế, đảm bảo tính nhất quán của dữ liệu khi nhiều người dùng đặt vé cùng lúc.
- Mở rộng nghiệp vụ đặt vé với cơ chế giữ ghế có thời hạn, thanh toán và hoàn tiền, đồng thời duy trì chế độ đặt vé tương thích với Phase 1.

## 2. Chức năng hệ thống

| Đối tượng | Chức năng |
|---|---|
| Khách | Tìm kiếm chuyến xe theo điểm đi, điểm đến, ngày khởi hành; xem chi tiết chuyến và địa điểm; đăng ký, xác minh email, đăng nhập |
| `USER` | Xem và cập nhật hồ sơ; đặt vé, chọn ghế hoặc số lượng ghế; tra cứu thông tin vé, xem lịch sử đặt vé và hủy vé |
| `ADMIN` | Quản lý địa điểm, nhà xe, phương tiện, tuyến đường và chuyến xe; tra cứu thông tin đặt vé |
| `SUPER_ADMIN` | Quyền quản trị và thay đổi vai trò người dùng theo quy tắc nghiệp vụ |

Luồng giữ ghế, xác nhận thanh toán, xử lý hết hạn và tạo bản ghi hoàn tiền đã có logic ở tầng nghiệp vụ. Cổng thanh toán và các tiến trình xử lý nền chưa được tích hợp đầy đủ vào ứng dụng.

## 3. Kiến trúc và công nghệ

### 3.1. Mục tiêu thiết kế

Từ đặc tả hệ thống đặt vé và kết quả đánh giá Phase 1, nhóm ưu tiên các thuộc tính chất lượng sau:

| Thuộc tính chất lượng | Kịch bản cần đáp ứng | Tiêu chí đánh giá |
|---|---|---|
| Performance | Nhiều người đồng thời tìm kiếm chuyến xe và đặt vé | Throughput (request/s), latency p99 |
| Reliability / Integrity | Nhiều người đồng thời đặt cùng một ghế hoặc chuyến xe | Không bán vé vượt quá số ghế hiện có, đảm bảo tính nhất quán của dữ liệu đặt vé |
| Modifiability | Thay đổi cơ chế lưu trữ, cache và nghiệp vụ thanh toán | Phạm vi thành phần cần sửa, mức độ phụ thuộc giữa các module |

### 3.2. Kiểu kiến trúc (Architecture Style)

Phase 2 duy trì **Layered Architecture** dưới dạng backend monolith: API tiếp nhận yêu cầu, service xử lý nghiệp vụ, repository truy cập dữ liệu. Nhóm không tách thành microservices vì các nghiệp vụ đặt vé và quản lý ghế có liên hệ chặt chẽ, cần transaction nhất quán; một backend thống nhất cũng giảm độ phức tạp triển khai và giao tiếp qua mạng.

Các service và repository được định nghĩa bằng interface. Các lớp triển khai được khởi tạo và liên kết trực tiếp tại `Main.java`. Cách tổ chức này giúp tách nghiệp vụ khỏi chi tiết triển khai của Hibernate, Redis và các thành phần hạ tầng.

```mermaid
flowchart TD
    C[Client] --> A[Javalin REST API]
    A --> M[Authentication middleware]
    M --> S[Controllers]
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

### 3.3. Design patterns và kiến trúc lựa chọn

| Pattern | Áp dụng trong hệ thống | Mục đích |
|---|---|---|
| Layered Architecture | API, service, repository và database | Tách biệt trách nhiệm (separation of concerns) |
| CQRS-oriented | Tách repository phục vụ truy vấn khỏi repository cập nhật dữ liệu | Tối ưu mô hình đọc độc lập với nghiệp vụ ghi. Phân tách trách nhiệm đọc và ghi ở mức logic, sử dụng chung cơ sở dữ liệu |
| Cache-Aside | Đọc view từ Redis. Khi dữ liệu không có trong cache, truy vấn PostgreSQL và đưa vào cache | Giảm chi phí đọc dữ liệu lặp lại |
| Decorator | Bổ sung lớp cache bên ngoài repository gốc | Bổ sung cache và invalidation mà không trộn logic cache vào nghiệp vụ |
| Dependency Inversion / Dependency Injection | Service phụ thuộc interface; `Main.java` cung cấp implementation | Giảm mức độ phụ thuộc giữa các thành phần, hỗ trợ thay thế implementation |
| Health Endpoint | `GET /api/health` | Kiểm tra ứng dụng còn phản hồi; chưa phải kiểm tra đầy đủ trạng thái DB/Redis |
| Atomic update và transaction | Kiểm tra điều kiện ghế ngay khi cập nhật, ghi booking trong cùng transaction | Bảo vệ tính toàn vẹn dữ liệu |

Liên hệ giáo trình: *Một số kiểu kiến trúc* (trang 3–7: Layered Architecture và Architecture Sinkhole); *DB - Design pattern* (trang 3–7: CQRS); *Thuộc tính chất lượng* (trang 22–24: giảm coupling, giảm overhead và tăng xử lý đồng thời); *Thiết kế cho độ tin cậy* (trang 12: Health Endpoint Monitoring). Đây là đối chiếu thiết kế hiện có với lý thuyết, không khẳng định nhóm đã thực hiện đầy đủ quy trình ADD hay mọi pattern trong giáo trình.

### 3.4. Công nghệ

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

| Hạng mục | Phase 1 | Phase 2 | Lý do cải tiến |
|---|---|---|---|
| Backend | Java 21, Spring Boot | Java 25, Javalin | Nhóm quen sử dụng Javalin hơn; chủ động cấu hình và kết nối thành phần |
| Xử lý đồng thời | Cơ chế xử lý HTTP của Spring Boot | Virtual threads | Hỗ trợ nhiều request chờ I/O đồng thời |
| Truy cập dữ liệu | Spring Data JPA | Hibernate/JPA trực tiếp | Chủ động kiểm soát truy vấn và transaction |
| Đọc chuyến xe | Luồng truy cập dữ liệu cũ | Tìm kiếm theo ID và truy vấn JOIN theo lô | Giảm chi phí truy xuất và xử lý dữ liệu |
| Cache chuyến xe | Không có Redis trip cache | Redis cache, TTL, lease, batch invalidation | Giảm truy vấn lặp lại và tranh chấp khi cache miss |
| Quản lý ghế | Quản lý số ghế và cập nhật có điều kiện | Bitmask cho ghế chỉ định, số lượng cho ghế không chỉ định | Biểu diễn gọn trạng thái ghế và hỗ trợ chọn ghế |
| Đặt vé | Xác nhận trực tiếp | Giữ ghế, thanh toán, hỗ trợ `legacy` | Đáp ứng nghiệp vụ thanh toán có thời hạn |
| Xác thực | Spring Security, BCrypt, JWT, OTP | Javalin middleware, PBKDF2, JWT/HMAC, Redis OTP | Phù hợp với nền tảng công nghệ mới, quản lý dữ liệu xác thực tạm thời |
| Schema | Flyway | Hibernate schema management | Đơn giản hóa khởi tạo môi trường phát triển; cần quản lý migration khi triển khai thực tế |

### 4.1. Tối ưu luồng xử lý yêu cầu và xử lý đồng thời

**Vấn đề:** Kết quả đo sơ bộ cho thấy Phase 1 có throughput thấp hơn và độ trễ cao hơn Phase 2 ở các kịch bản đọc và đặt vé. Cần giảm công việc không cần thiết trong luồng xử lý yêu cầu, xử lý đồng thời nhiều yêu cầu truy cập database.

**Giải pháp:** Nhóm chọn framework Javalin. Khởi tạo và liên kết trực tiếp controller, service và repository tại `Main.java`, sử dụng Hibernate trực tiếp và bật virtual threads. Kiến trúc phân tầng vẫn được giữ lại. Việc rà soát tầng trung gian liên hệ với anti-pattern Architecture Sinkhole trong giáo trình; chưa có số liệu chứng minh một tầng cụ thể của Phase 1 đạt ngưỡng 80% chỉ chuyển tiếp request.

**Đánh đổi:** Virtual threads không làm CPU hoặc database nhanh hơn một cách tự động; connection pool và database vẫn giới hạn thông lượng. Nhóm phải tự quản lý nhiều cấu hình vốn được Spring hỗ trợ.

### 4.2. Phân tách luồng đọc và ghi, tối ưu truy vấn

**Vấn đề:** Tìm kiếm chuyến xe cần thông tin từ nhiều thực thể như tuyến đường, địa điểm, xe và nhà xe. Luồng đọc và luồng ghi dữ liệu đặt vé có yêu cầu tối ưu khác nhau.

**Giải pháp:** Áp dụng phân tách trách nhiệm đọc/ghi theo hướng CQRS. `JPATripPublicViewRepository` tìm danh sách ID phù hợp, sau đó sử dụng truy vấn JOIN theo lô để tạo `TripPublicView`. Luồng đặt vé sử dụng repository nghiệp vụ và transaction riêng. Cả hai vẫn sử dụng PostgreSQL làm nguồn dữ liệu chính.

**Đánh đổi:** Phải duy trì thêm mô hình đọc và logic ánh xạ. Không mặc định Phase 1 có lỗi N+1 hoặc khẳng định số truy vấn giảm cụ thể khi chưa có nhật ký truy vấn SQL của hai phiên bản.

### 4.3. Redis caching

**Vấn đề:** Nhiều người có thể đọc thông tin cùng một chuyến xe; truy vấn lặp lại gây tải lên database. Khi cache hết hạn, nhiều request có thể cùng tái tạo dữ liệu.

**Giải pháp:** `CachedTripPublicViewRepository` thực hiện Cache-Aside kết hợp Redis lease theo chuyến để điều phối các yêu cầu khi dữ liệu chưa có trong cache. Việc tìm kiếm ID chuyến xe vẫn được thực hiện trên PostgreSQL; nội dung view được lấy từ Redis nếu có. Repository decorator đưa các thay đổi liên quan vào cơ chế vô hiệu hóa cache theo lô. Request chờ dữ liệu cache có timeout và có thể nhận HTTP 503.

**Đánh đổi:** Cache có thể trễ so với dữ liệu gốc; PostgreSQL vẫn xác định ghế còn trống. Redis làm tăng độ phức tạp và phụ thuộc hạ tầng. Kết quả benchmark khi tắt trip cache không chứng minh mức đóng góp của cache; cần đối chứng bật/tắt riêng.

### 4.4. Tính nhất quán và hiệu năng khi đặt vé đồng thời

**Vấn đề:** Nhiều người có thể đặt cùng một chuyến hoặc cùng một ghế. Việc kiểm tra ghế và cập nhật tách rời có nguy cơ tạo race condition nếu không được bảo vệ. Phase 1 đã có cơ chế bảo vệ dữ liệu; không mặc định phiên bản cũ bán vượt ghế.

**Giải pháp:** `JPABookingRepository` dùng conditional SQL update để kiểm tra và cập nhật bitmask/số ghế tại database, sau đó tạo bản ghi đặt vé trong cùng transaction. Nếu thao tác thất bại, giao dịch được hoàn tác (rollback). Partial unique index `uq_bookings_one_hold_per_user` giới hạn một lượt giữ ghế đang chờ thanh toán trên mỗi người dùng. Cập nhật trạng thái có điều kiện giúp tránh giải phóng ghế hoặc xác nhận booking lặp lại.

**Đánh đổi:** Bitmask gọn nhưng làm logic thao tác ghế khó đọc hơn; Các thao tác cập nhật cùng một bản ghi chuyến xe vẫn có thể tranh chấp khóa tại cơ sở dữ liệu. Cần kiểm tải cả trường hợp tập trung một chuyến và phân tán nhiều chuyến.

### 4.5. Mở rộng vòng đời đặt vé (booking)

**Vấn đề:** Cơ chế xác nhận vé ngay khi đặt chưa mô hình hóa khoảng thời gian người dùng thực hiện thanh toán và khả năng thanh toán thất bại hoặc quá thời hạn.

**Giải pháp:** Thêm trạng thái `PAYMENT_HOLDING`, thời hạn giữ ghế mặc định 600 giây, logic xác nhận, giải phóng ghế và tạo bản ghi hoàn tiền. Khi hủy vé đã thanh toán, cập nhật trạng thái, giải phóng ghế và tạo bản ghi hoàn tiền trong cùng transaction. Chế độ `legacy` cho phép đặt vé trực tiếp để đối chiếu nghiệp vụ cũ.

![Vòng đời booking](docs/booking-lifecycle.png)


**Đánh đổi:** Tăng số trạng thái và tình huống cần kiểm thử. Logic nghiệp vụ đã được triển khai, tuy nhiên luồng thanh toán, tự động giải phóng ghế hết hạn và hoàn tiền chưa được tích hợp hoàn chỉnh.

### 4.6. Cơ sở đánh giá trước và sau

Các cải tiến trên hướng đến chiến thuật giảm overhead, giảm thời gian đọc/ghi và tăng khả năng xử lý đồng thời trong giáo trình *Thuộc tính chất lượng*. Đánh giá cần sử dụng cùng dữ liệu, môi trường, mức tải và nghiệp vụ tương đương; đo throughput, p99 latency, tỷ lệ lỗi và đối chiếu số ghế với booking sau mỗi lần chạy. Kiểm thử với trip cache tắt giúp đánh giá tổng thể phần tái cấu trúc; kiểm thử bật/tắt cache giúp đánh giá riêng cache. Kết quả tổng thể không đủ để xác định mức đóng góp của từng cải tiến vào hiệu năng tổng thể. Số liệu và phương pháp kiểm tải chính thức được bổ sung tại mục 7.

## 5. Tài liệu thiết kế chi tiết

- [Tổng quan và yêu cầu hệ thống](docs/01-overview-and-requirements.md)
- [Thiết kế cơ sở dữ liệu](docs/02-database-design.md)
- [Thiết kế REST API](docs/04-api-design.md)

## 6. Cài đặt và chạy local

Hệ thống hỗ trợ hai phương thức khởi động: sử dụng Docker Compose hoặc chạy trực tiếp bằng Java và Maven. **Docker Compose là phương thức khuyến nghị** vì tự động thiết lập backend, PostgreSQL và Redis.

### 6.1. Chạy bằng Docker Compose (khuyến nghị)

**Yêu cầu:**

- Docker Desktop đã được cài đặt và Docker Engine đang hoạt động.
- Git để tải mã nguồn dự án.

Clone repository:

```bash
git clone https://github.com/KhanhVNMC/phase2-bus-booking.git
cd phase2-bus-booking
```

**Cấu hình môi trường**

Sao chép `.env.example` thành `.env` và cấu hình tối thiểu ba biến:

- `DB_PASSWORD`: Mật khẩu PostgreSQL.
- `JWT_SECRET`: Khóa bí mật JWT.
- `EMAIL_OTP_SECRET`: Khóa bí mật dùng cho OTP.

Hai secret key phải được tạo ngẫu nhiên và độc lập, mỗi khóa có độ dài ít nhất 32 byte trước khi mã hóa Base64.

Có thể tạo khóa bằng PowerShell:

```powershell
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 32

$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)

$rng.GetBytes($bytes)
[Convert]::ToBase64String($bytes)

$rng.Dispose()
```

Sao chép hai kết quả vào các biến tương ứng trong `.env`. Không commit file `.env` chứa thông tin bí mật.

**Build và khởi động**

```bash
docker compose up -d --build
```

Docker Compose sẽ khởi động ba service:

| Service | Công nghệ | Chức năng |
|---|---|---|
| `backend` | Java 25, Javalin | Cung cấp REST API |
| `postgres` | PostgreSQL 16 | Lưu trữ dữ liệu nghiệp vụ |
| `redis` | Redis 7 | Lưu trữ dữ liệu tạm thời và hỗ trợ cache |

Kiểm tra trạng thái:

```bash
docker compose ps
```

Kiểm tra API:

```powershell
Invoke-RestMethod http://localhost:8086/api/health
```

Phản hồi dự kiến:

```json
{"status":"UP"}
```

Có thể kiểm tra thêm các endpoint:

- `http://localhost:8086/api/locations`
- `http://localhost:8086/api/trips`

Xem log:

```bash
docker compose logs --tail=100
```

Dừng hệ thống:

```bash
docker compose down
```

Dữ liệu PostgreSQL được lưu trong Docker volume `phase2_data` và được giữ lại khi chạy `docker compose down` thông thường. Không sử dụng tùy chọn `-v` nếu muốn giữ dữ liệu.

### 6.2. Chạy trực tiếp bằng Java và Maven

**Yêu cầu:**

- JDK 25 và Maven.
- PostgreSQL đã khởi động, có database riêng dành cho Phase 2.
- Redis đang hoạt động.
- PostgreSQL có quyền tạo schema, index và extension `unaccent`, hoặc extension đã được chuẩn bị trước.

Tạo database mới, ví dụ `busbooking_phase2`. Không sử dụng trực tiếp database Phase 1 vì mô hình dữ liệu đã thay đổi.

**Cấu hình môi trường**

Ví dụ sử dụng PowerShell:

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
```

Đồng thời cấu hình `JWT_SECRET` và `EMAIL_OTP_SECRET` bằng hai khóa được tạo độc lập như hướng dẫn ở mục 6.1.

`DATABASE_URL` chỉ chứa JDBC URL đến máy chủ; ứng dụng tự nối thêm `DATABASE_NAME`.

**Build và khởi động**

```powershell
mvn clean package
java -jar target/busbooking-1.0-SNAPSHOT.jar
```

Kiểm tra:

```powershell
Invoke-RestMethod http://localhost:8080/api/health
```

### 6.3. Các cấu hình bổ sung

| Biến môi trường | Mặc định / ý nghĩa |
|---|---|
| `DATABASE_POOL_MAXIMUM_SIZE` | 16 kết nối |
| `REDIS_POOL_MAXIMUM_TOTAL` | 16 kết nối |
| `TRIP_CACHE_ENABLED` | `true`; đặt `false` để thử nghiệm không có trip cache |
| `TRIP_CACHE_TTL_SECONDS` | 60 giây |
| `TRIP_CACHE_FLUSH_WINDOW_MS` | 500 ms |
| `PAYMENT_HOLD_TTL_SECONDS` | 600 giây |
| `VERIFICATION_CODE_TTL_SECONDS` | 600 giây |
| `VERIFICATION_MAX_ATTEMPTS` | 5 |
| `VERIFICATION_RESEND_COOLDOWN_SECONDS` | 60 giây |
| `JWT_TTL_SECONDS` | 3600 giây |

Xem thêm cấu hình trong `src/main/java/dev/janitor/busbooking/bootstrap/ApplicationConfig.java`.

### 6.4. Tích hợp liên tục với GitHub Actions

Dự án sử dụng GitHub Actions để tự động kiểm tra khi có `push` hoặc `pull_request`.

Workflow `.github/workflows/ci.yml` thực hiện:

1. Checkout mã nguồn.
2. Build backend bằng Docker, bao gồm giai đoạn Maven package.
3. Khởi động backend, PostgreSQL và Redis bằng Docker Compose.
4. Kiểm tra endpoint `/api/health` trả về trạng thái `UP`.

Workflow đã chạy thành công trên nhánh `feat/docker-ci`. Đây là kiểm thử build và khởi động cơ bản, chưa thay thế kiểm thử nghiệp vụ hoặc kiểm thử hiệu năng.
## 7. Kiểm thử và đánh giá hiệu năng
Kiểm thử tải Pha 2 (Java 25/Javalin): Chạy notebook Kaggle Pha 2 theo hướng dẫn để đo API tra cứu chuyến, tạo và hủy giữ chỗ, đồng thời kiểm tra hai người dùng đặt cùng một ghế.

Load test Pha 1 (Kaggle CPU, Locust): tại 20 người dùng ảo, snapshot CSV ghi GET 2.834 request / 48,01 RPS, POST 2.789 / 47,21 RPS; console cuối lượt ghi tương ứng 2.864 / 48,05 RPS và 2.816 / 47,16 RPS. Cả hai nguồn ghi 0 lỗi; nguyên nhân chênh lệch và mốc thống kê chuẩn chưa xác minh. Đây là baseline thử nghiệm, không phải giới hạn hiệu năng của hệ thống. Xem kết quả kiểm thử tải.

## 8. Lịch sử dự án

- [Phase 1 — mã nguồn và tài liệu gốc](https://github.com/KhanhVNMC/phase2-bus-booking/tree/fd6b5f30)
- [Tài liệu Phase 1](https://github.com/KhanhVNMC/phase2-bus-booking/tree/fd6b5f30/docs) — chỉ dùng tham khảo nghiệp vụ và thiết kế cũ, không coi là hướng dẫn triển khai Phase 2.
- [So sánh Phase 1 và Phase 2](https://github.com/KhanhVNMC/phase2-bus-booking/compare/fd6b5f30...445fabf6)
- [Mã nguồn Phase 2](src/main/java/dev/janitor/busbooking/)
