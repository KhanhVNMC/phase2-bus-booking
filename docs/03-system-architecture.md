# 3. Kiến trúc hệ thống

## 3.1. Tổng quan

BusBooking là ứng dụng backend viết bằng **Java 25** và **Javalin 7.2.2**, giao tiếp qua REST/JSON, lưu dữ liệu bền vững trên **PostgreSQL** (Hibernate ORM 7.4.4 + HikariCP 6.3.0) và dùng **Redis 8.4+** (Jedis 7.5.3) cho OTP và lớp cache chuyến xe công khai.

Hệ thống tổ chức thành một ứng dụng monolithic phân tách rõ giữa hai phần:

- **Tầng hợp đồng (`domain`):** chứa các record mô tả dữ liệu nghiệp vụ, enum trạng thái và các interface cho truy cập dữ liệu, bảo mật, gửi email, xử lý nghiệp vụ và cấu hình.
- **Tầng triển khai (`impl`):** chứa entity và repository JPA, lớp cache decorator trên Redis, tiện ích bảo mật, mailer và 8 business service.

Toàn bộ dependency được khởi tạo và nối thủ công tại `dev.busbooking.Main`.

```mermaid
flowchart TB
    C["Client / Locust"] -->|HTTP / JSON| MW["AuthenticationMiddleware (before /api/*)"]
    MW --> API["API: Controllers, DTOs, ResponseMapper"]
    API --> SVC["Services (impl/services)"]
    SVC --> DOM["Domain: Entities, Enums, Ports, Settings"]
    JPA["JPA Repositories (Hibernate + HikariCP)"] -.->|implements| DOM
    CACHE["Trip Cache Decorators + Invalidation Queue"] -.->|decorates| DOM
    EPH["Ephemeral Redis Repos"] -.->|implements| DOM
    SEC["Security (JWT, PBKDF2, HMAC OTP)"] -.->|implements| DOM
    MAIL["Mailer (Console / SMTP)"] -.->|implements| DOM
    PSP["PSP (Fake / Enrique)"] -.->|implements| DOM
    PSP -.->|Webhook| API
    JPA --> PG[(PostgreSQL)]
    CACHE --> RD[(Redis 8.4+)]
    EPH --> RD
```

## 3.2. Các thành phần và trách nhiệm

| Thành phần | Package | Vai trò |
|---|---|---|
| Entrypoint | `dev.busbooking` (`Main`) | Kiểm tra JVM, khởi tạo Snowflake/Hibernate/Redis, lắp ráp các tầng, bootstrap `SUPER_ADMIN`, bật Javalin và shutdown hook |
| Bootstrap | `composition/` | `ApplicationConfig`, `HibernateRuntime`, `RedisRuntime` |
| API | `api/`, `api/dto/{inbound,outbound}` | Router Javalin (Virtual Threads), middleware JWT, 5 controller, `ResponseMapper`, `APIUtils` và 31 DTO record |
| Domain | `domain/{consts,entities,externals,repos,security,services,settings}` | Mô hình nghiệp vụ, hợp đồng repository/security/mailer, ngoại lệ `ServiceException` và giao diện cấu hình |
| Services | `impl/services/` | 8 lớp xử lý nghiệp vụ: Auth, User, Location, Operator, Vehicle, Route, Trip, Booking |
| Durable Data | `impl/entities/durable/`, `impl/repos/durable/` | 8 Hibernate `@Entity` và 9 JPA repository |
| Cache & Redis | `impl/repos/cached/`, `impl/repos/ephemeral/`, `impl/toolkit/` | Cache đọc chuyến công khai, hàng đợi xóa cache, lưu OTP và 3 primitive `RedisDict`, `RedisCounter`, `RedisLeaseDispenser` |
| Security, Mail & PSP | `impl/security/`, `impl/externals/` | `HmacJwtTokens`, `HmacVerificationCodes`, `Pbkdf2PasswordHasher`, `ConsoleVerificationMailer`, `SmtpVerificationMailer`, `FakePaymentServiceProvider`, `EnriquePaymentServiceProvider` |
| Utilities | `utils/` | `Snowflake` (ID 64-bit) và `Sputnik` (chuẩn hóa dữ liệu, ngày giờ `Asia/Ho_Chi_Minh`, `ObjectMapper`) |

### API layer

Năm controller đảm nhận 34 endpoint nghiệp vụ (cộng `/api/health` đăng ký trực tiếp trong `BusBookingAPI`):

- `AuthController`: đăng ký, đăng nhập, xác minh/gửi lại OTP, hồ sơ cá nhân (`/api/auth/me`, `/api/users/me`) và đổi role (`/api/admin/users/{userId}/role`).
- `AdminResourceController`: danh mục công khai `/api/locations` và quản trị locations, operators, routes, vehicles.
- `TripController`: tìm kiếm/xem chuyến công khai và quản trị chuyến xe.
- `BookingController`: tạo, xem, hủy booking, lịch sử cá nhân và tra cứu booking quản trị.
- `PaymentController`: nhận kết quả thu hoặc hoàn qua webhook.

### Tách giao diện cấu hình (`domain/settings`)

`ApplicationConfig` cài đặt sáu interface gồm `IApiSettings`, `IAuthSettings`, `IBookingSettings`, `IMailSettings`, `ITripSettings` và `ITripCacheSettings`. Mỗi service và lớp cache chỉ nhận đúng nhóm cài đặt cần dùng thay vì phụ thuộc vào toàn bộ `ApplicationConfig`.

## 3.3. Quy tắc phụ thuộc (Dependency Rule)

**Luồng gọi khi xử lý HTTP:**

```mermaid
flowchart TD
    A["Client"] --> B["AuthenticationMiddleware"]
    B --> C["Controller"]
    C --> D["Service"]
    D --> E["Repository Interface"]
    E --> F["Cache Decorator (nếu bật)"]
    F --> G["JPA Repository"]
    G --> H[("PostgreSQL")]
```

**Hướng phụ thuộc ở mã nguồn:**

```mermaid
flowchart TD
    API["api"] --> DOM_SVC["domain/services"]
    IMPL_SVC["impl/services"] --> DOM["domain (entities, repos, security, settings)"]
    JPA["impl/repos/durable"] -.->|implements| DOM
    CACHE["impl/repos/cached"] -.->|implements| DOM
    EPH["impl/repos/ephemeral"] -.->|implements| DOM
    SEC["impl/security & impl/externals"] -.->|implements| DOM
    BOOT["composition/ApplicationConfig"] -.->|implements settings| DOM
```

Ví dụ với nhánh đặt vé:

| Vai trò | Lớp / Interface |
|---|---|
| Repository port | `domain/repos/durable/IBookingRepository.java` |
| Cache decorator | `impl/repos/cached/CacheTicketingBookingRepository.java` |
| JPA repository | `impl/repos/durable/JPABookingRepository.java` |
| Entity | `impl/entities/durable/BookingEntity.java` |

## 3.4. Trip Cache trên Redis

Khi `TRIP_CACHE_ENABLED=true` (mặc định), `Main` bọc ba repository bằng decorator:

- `CachedTripPublicViewRepository` bọc `JPATripPublicViewRepository` để cache `TripPublicView`.
- `CacheTicketingTripRepository` bọc `JPATripRepository` để đẩy lệnh xóa cache mức **premium** khi admin cập nhật hoặc hủy chuyến.
- `CacheTicketingBookingRepository` bọc `JPABookingRepository` để đẩy lệnh xóa cache mức **economy** khi đặt hoặc nhả ghế thành công (`confirm` không đổi ghế nên không xóa cache).

Đặt `TRIP_CACHE_ENABLED=false` sẽ đi thẳng xuống PostgreSQL (tiện khi đo hiệu năng đối chiếu không cache).

### Đọc cache và tránh cache stampede

1. `searchIds` dùng cache ID trong JVM nếu bật `SEARCH_ID_MEM_CACHE_ENABLED` (xem mục bên dưới). Khi thiếu dữ liệu, repository tìm ID trong PostgreSQL.
2. `getMany` đọc hàng loạt qua `MGET` (`janitor:tripview:{tripId}`). Các chuyến có sẵn trong Redis được trả ngay không cần khóa.
3. Với các ID bị miss, hệ thống chia lô tối đa 500 chuyến (`REHYDRATE_CHUNK = 500`), lấy lease không chặn (`SET NX PX` lên `janitor:tripview:lease:{tripId}`) rồi gọi `JPATripPublicViewRepository.getMany` (chia tiếp lô 5.000 ID cho mệnh đề `IN` của PostgreSQL).
4. Trước khi ghi kết quả vào Redis (TTL mặc định 60 giây), luồng gọi `lease.renew()` (`SET ... IFEQ`) để đảm bảo lease chưa hết hạn hay bị luồng xóa cache chiếm mất; nếu mất lease thì bỏ qua bản ghi cũ thay vì ghi đè stale data. Lease được nhả trong `finally` bằng `DELEX ... IFEQ`.
5. Nếu một luồng hoặc phiên bản ứng dụng khác đang cập nhật cache cho chuyến đó, luồng hiện tại kiểm tra Redis mỗi 50 ms tối đa 10 giây (`TRIP_CACHE_WAIT_TIMEOUT_MS`); hết hạn sẽ trả `503 Service Unavailable`.

### Cache ID tìm kiếm trong JVM (`BustyInMemTtlCache`)

Bước tìm danh sách ID chuyến theo bộ lọc (`originId`, `destinationId`, `departureFrom`, `departureTo`) được cache **trong bộ nhớ của từng instance**, không qua Redis. Cache chỉ tồn tại khi `TRIP_CACHE_ENABLED=true` và `SEARCH_ID_MEM_CACHE_ENABLED=true` (cả hai mặc định bật).

- **Khóa:** băm 64-bit bốn tham số lọc bằng `Sputnik.uqhashQuadBoxedLong` (tham số `null` được thay bằng `-1`).
- **Giá trị:** `List<Long>` các `tripId` khớp bộ lọc, lấy từ `JPATripPublicViewRepository.searchIds`.
- **TTL:** dùng chung `TRIP_CACHE_TTL_SECONDS` (mặc định 60 giây).
- **Đọc:** `get` trả `null` nếu không có hoặc đã hết hạn; mục hết hạn bị gỡ bằng `remove(key, entry)` để không xóa nhầm giá trị vừa được luồng khác ghi.
- **Dọn dẹp:** không có thread nền. Mỗi lần `put`, nếu đã quá chu kỳ dọn (1 giây), một luồng giành được `compareAndSet` trên mốc dọn kế tiếp sẽ chạy `removeIf(isExpired)` trên một virtual thread, nên luồng gọi không bị chặn.
- **Đồng thời:** dựa trên `ConcurrentHashMap` và `AtomicLong`, không dùng khóa.

Lựa chọn thiết kế (có chủ đích):

- Cache ID **không bị xóa** khi tạo, sửa hoặc hủy chuyến; chỉ hết hạn theo TTL. Chuyến mới xuất hiện trong kết quả tìm kiếm chậm tối đa `TRIP_CACHE_TTL_SECONDS`, đổi lại không cần cơ chế xóa cache cho từng bộ lọc. Trạng thái và ghế của từng chuyến vẫn lấy từ `TripPublicView` (Redis/PostgreSQL) nên không bị cũ theo cache ID.
- Mỗi instance giữ cache riêng trong bộ nhớ, không chia sẻ qua Redis, để tránh thêm một lượt gọi mạng cho mỗi lần tìm kiếm. Các instance có thể trả danh sách khác nhau trong khoảng TTL.

Đặt `SEARCH_ID_MEM_CACHE_ENABLED=false` để luôn tìm ID trực tiếp trên PostgreSQL.

### Xóa cache hai mức (`TripCacheInvalidationQueue`)

Hệ thống chỉ **xóa key (`DEL`)** dưới lease chứ không ghi đè giá trị mới, lượt đọc kế tiếp sẽ tự nạp lại từ DB:

- **Economy:** gom `tripId` vào một tập deduplicated trong bộ nhớ; nhiều booking trên cùng chuyến trong cùng cửa sổ chỉ xóa một lần. Thread nền chạy mỗi 500 ms (`TRIP_CACHE_FLUSH_WINDOW_MS`), xóa từng lô tối đa 1.000 key sau khi lấy lease không chặn; chuyến nào đang bận lease sẽ thử lại ở chu kỳ sau.
- **Premium:** gỡ `tripId` khỏi hàng đợi economy, spin tối đa 500 ms (`TRIP_CACHE_PREMIUM_SPIN_MS`) để lấy lease và xóa ngay lập tức. Nếu hết thời gian spin vẫn bận thì chuyển về hàng đợi economy.

## 3.5. Luồng xử lý nghiệp vụ điển hình

### Đặt vé: `POST /api/bookings`

```mermaid
sequenceDiagram
    actor Client
    participant MW as AuthenticationMiddleware
    participant API as BookingController
    participant SVC as BookingService
    participant DEC as CacheTicketingBookingRepo
    participant JPA as JPABookingRepository
    participant PG as PostgreSQL
    participant RD as Redis
    participant PSP as PSP mô phỏng

    Client->>MW: POST /api/v2/bookings + Bearer JWT
    MW->>API: Gắn Principal vào Context
    API->>SVC: hold(...) hoặc bookLegacy(...)
    SVC->>JPA: Kiểm tra user, trip SCHEDULED và cutoff
    SVC->>DEC: reserve(booking, seatsType)
    DEC->>JPA: reserve(...)
    JPA->>PG: Transaction: UPDATE trips có điều kiện + INSERT bookings
    PG-->>JPA: RESERVED / conflict
    JPA-->>DEC: ReserveResult
    DEC->>RD: (nếu RESERVED) economy(tripId) -> DEL theo cửa sổ 500ms
    alt Chế độ hold mặc định
        SVC->>PSP: Tạo giao dịch và nhận paymentUrl
        SVC->>PG: Lưu PAYMENT_IN với txn_id
    end
    SVC-->>API: PaymentHold / Booking
    API-->>Client: 201 Created + BookingResponse
```

### Đăng ký và xác minh email

1. `AuthController` nhận yêu cầu đăng ký và chuyển sang `AuthService`.
2. `AuthService` băm mật khẩu bằng `Pbkdf2PasswordHasher`, lưu `User` (`emailVerified=false`) xuống PostgreSQL.
3. Hệ thống sinh OTP 6 chữ số, lưu digest vào Redis trong 10 phút và gửi mã qua console hoặc SMTP tùy cấu hình.
4. Khi gọi `verify-email`, `AuthService` tăng bộ đếm số lần thử trên Redis (`INCR`) trước khi so sánh digest hằng thời gian để chống đoán mã song song. Hợp lệ sẽ cập nhật `email_verified=true` và xóa challenge trên Redis.

## 3.6. Bảo mật và xử lý lỗi

### Xác thực và phân quyền

- Route công khai bỏ qua JWT. Route cần đăng nhập trả `401` nếu token thiếu, sai hoặc hết hạn. Callback kiểm tra chữ ký riêng qua `X-Gateway-Signature`.
- `HmacJwtTokens` ký và xác minh JWT HS256 stateless (mặc định hết hạn sau 3.600 giây), không cần truy vấn DB trên mỗi request. Riêng thao tác đổi role (`UserService.changeRole`) kiểm tra lại vai trò `SUPER_ADMIN` và trạng thái `ACTIVE` của người thực hiện trực tiếp trong PostgreSQL.
- `Pbkdf2PasswordHasher` dùng `PBKDF2WithHmacSHA256` (salt 16 byte, key 256-bit, mặc định 210.000 vòng). Khi đăng nhập sai email, `AuthService` vẫn so sánh với một hash giả (`dummyPasswordHash`) để tránh lộ sự tồn tại của tài khoản qua thời gian phản hồi.

### Xử lý ngoại lệ

Mọi lỗi nghiệp vụ ném `ServiceException(ServiceFailure, message)`. `BusBookingAPI` ánh xạ `ServiceFailure` sang HTTP status (`400`, `401`, `403`, `404`, `409`, `429`, `503`) và trả về `ErrorResponse` JSON thống nhất. Các ngoại lệ không lường trước ghi stack trace ra stderr và trả `500 Internal Server Error`.

## 3.7. Triển khai và vận hành

```mermaid
flowchart LR
    C["HTTP Client"] --> APP["Javalin Backend (Java 25)"]
    APP -->|JDBC / HikariCP| PG[(PostgreSQL)]
    APP -->|Jedis Pool| RD[(Redis 8.4+)]
```

- Server Javalin bật Virtual Threads (`config.concurrency.useVirtualThreads = true`), mặc định chạy ở `0.0.0.0:8080`. Javalin phục vụ giao diện web (HTML, CSS, JS thuần) đóng gói trong jar từ `src/main/resources/web`, tại đường dẫn `/`.
- Khi tiến trình nhận tín hiệu dừng, shutdown hook `busbooker-shutdown` lần lượt dừng Javalin, các tác vụ định kỳ và mailer, flush nốt hàng đợi xóa cache, đóng pool Redis và đóng Hibernate/HikariCP.
- Benchmark hiệu năng trên Kaggle CPU chạy Java 25, PostgreSQL 15.10, Redis 8.4 và Locust trong cùng notebook; xem chi tiết tại [`../load-tests/README.md`](../load-tests/README.md).
