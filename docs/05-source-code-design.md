# 5. Tổ chức mã nguồn

## 5.1. Tổng quan

Backend dùng Java 25 và Javalin. Package `domain` định nghĩa mô hình nghiệp vụ và các interface. Package `impl` chứa phần triển khai cho PostgreSQL, Redis, bảo mật và các nghiệp vụ đặt vé. `Main` khởi tạo và kết nối các thành phần này.

Các thành phần chính gồm:

- `api/`: router Javalin, middleware xác thực, 5 controller, `ResponseMapper`, `APIUtils` và DTO inbound/outbound.
- `domain/`: enum hằng số, domain record, interface repository/security/mailer/service/settings và `ServiceException`.
- `impl/`: JPA entities, JPA repositories, lớp cache Redis cho chuyến xe, lưu trữ tạm (OTP), bộ tiện ích Redis, bảo mật, mailer console/SMTP và các service nghiệp vụ.
- `composition/`: nạp cấu hình biến môi trường (`ApplicationConfig`) và quản lý vòng đời Hibernate/HikariCP, Jedis.
- `utils/` và `contracts/`: sinh ID `Snowflake`, tiện ích `Sputnik` và marker interface.

## 5.2. Cấu trúc mã nguồn

Package gốc: `dev.busbooking`.

```text
src/main/java/dev/busbooking/
├── Main.java
├── api/
│   ├── APIUtils.java
│   ├── AdminResourceController.java
│   ├── AuthController.java
│   ├── AuthenticationMiddleware.java
│   ├── PaymentController.java
│   ├── BookingController.java
│   ├── BusBookingAPI.java
│   ├── ResponseMapper.java
│   ├── TripController.java
│   └── dto/
│       ├── inbound/           # 16 request records
│       └── outbound/          # 15 response records
├── composition/
│   ├── ApplicationConfig.java
│   ├── HibernateRuntime.java
│   ├── RedisRuntime.java
│   └── Repeater.java
├── contracts/
│   ├── DatabaseEntityObject.java
│   └── RemoteCompatibleObject.java
├── domain/
│   ├── consts/                # 11 enums
│   ├── entities/              # 11 records (SeatSet, TripPublicView, ...)
│   ├── externals/             # IVerificationMailer, IPaymentServiceProvider
│   ├── repos/
│   │   ├── durable/           # 9 durable repository interfaces
│   │   └── ephemeral/         # IPendingVerificationRepository
│   ├── security/              # IAccessTokens, IPasswordHasher, IVerificationCodes
│   ├── services/              # 8 service interfaces + ServiceException
│   └── settings/              # IAuthSettings, IBookingSettings, ITripSettings, ITripCacheSettings
├── impl/
│   ├── entities/durable/      # 8 Hibernate @Entity classes
│   ├── externals/             # ConsoleVerificationMailer
│   ├── repos/
│   │   ├── cached/            # CachedTripPublicViewRepository, CacheTicketing*, TripCacheInvalidationQueue
│   │   ├── durable/           # 9 JPA repositories
│   │   └── ephemeral/         # PendingVerificationRepository
│   ├── security/              # HmacJwtTokens, HmacVerificationCodes, Pbkdf2PasswordHasher
│   ├── services/              # Service nghiệp vụ và RefundIssuer
│   └── toolkit/               # RedisCounter, RedisDict, RedisLeaseDispenser
└── utils/
    ├── Snowflake.java
    └── Sputnik.java
```

## 5.3. API Layer - `api/`

### Router, Middleware và Controller

- `BusBookingAPI` khởi tạo Javalin với virtual thread, đăng ký `AuthenticationMiddleware` cho `/api/*` và khai báo `/api/health` cùng các route của 5 controller. Khi service ném `ServiceException`, API trả về `ErrorResponse`.
- `AuthenticationMiddleware`: xác thực JWT từ header `Authorization` và lưu `Principal` vào `ctx.attribute("principal")`.
- `APIUtils`: parse ID 64-bit, enum query, JSON body và kiểm tra `principal` / `admin`.

| Nhóm | Controller | Endpoint chính |
|---|---|---|
| Xác thực, hồ sơ và role | `AuthController` | `/api/auth/*`, `/api/users/me`, `/api/admin/users/{userId}/role` |
| Danh mục địa điểm, nhà xe, xe, tuyến | `AdminResourceController` | `/api/locations`, `/api/admin/{locations,operators,routes,vehicles}` |
| Chuyến xe | `TripController` | `/api/trips*`, `/api/admin/trips*` |
| Đặt vé và lịch sử | `BookingController` | `/api/v2/bookings`, `/api/bookings`, lịch sử và danh sách quản trị |
| Thanh toán | `PaymentController` | `/api/payments/callback` |

### DTO và Mapper

- `api/dto/inbound/`: `BookingRequest`, `ChangeRoleRequest`, `CreateOperatorRequest`, `CreateRouteRequest`, `CreateVehicleRequest`, `LocationRequest`, `LoginRequest`, `OperatorRequest`, `PaymentCallbackRequest`, `RegisterRequest`, `ResendVerificationRequest`, `RouteRequest`, `TripRequest`, `UpdateProfileRequest`, `VehicleRequest`, `VerifyEmailRequest`.
- `api/dto/outbound/`: `BookingHistoryResponse`, `BookingResponse`, `ErrorResponse`, `LocationResponse`, `LoginResponse`, `MessageResponse`, `OperatorDetails`, `OperatorResponse`, `PaymentPageResponse`, `RouteDetails`, `RouteResponse`, `TripResponse`, `UserResponse`, `VehicleDetails`, `VehicleResponse`.
- `ResponseMapper`: chuyển domain record sang DTO (đổi ID 64-bit sang chuỗi, định dạng thời gian sang `Asia/Ho_Chi_Minh`, ánh xạ bitset ghế sang tên ghế và dùng map tạm theo từng request khi dựng danh sách booking/history).

## 5.4. Domain Layer - `domain/`

- `domain/consts`: `ActiveStatus`, `BookingStatus`, `PaymentOutcome`, `LedgerStatus`, `LedgerEntryType`, `ReserveResult`, `SeatsType`, `ServiceFailure`, `TripStatus`, `UserRole`, `VehicleStatus`.
- `domain/entities`: gồm `Booking`, `Trip`, `SeatSet` (128 bit), `PaymentLedgerEntry` và các mô hình tài khoản, danh mục, xác minh email.
- `domain/repos/durable`: 9 interface repository (`IBookingRepository`, `ILocationRepository`, `IOperatorRepository`, `IPaymentLedgerRepository`, `IRouteRepository`, `ITripPublicViewRepository`, `ITripRepository`, `IUserRepository`, `IVehicleRepository`).
- `domain/repos/ephemeral`: `IPendingVerificationRepository`.
- `domain/security` & `domain/externals`: `IAccessTokens`, `IPasswordHasher`, `IVerificationCodes`, `IVerificationMailer`.
- `domain/settings`: `IAuthSettings`, `IBookingSettings`, `ITripSettings`, `ITripCacheSettings`.
- `domain/services`: 8 interface `I*Service` và `ServiceException`.

## 5.5. Business Services - `impl/services/`

| Nhóm | Lớp service | Trách nhiệm chính |
|---|---|---|
| Tài khoản và quyền | `AuthService`, `UserService` | Đăng ký, OTP email, đăng nhập, xác thực token, bootstrap `SUPER_ADMIN`, sửa hồ sơ và đổi role |
| Danh mục vận hành | `LocationService`, `OperatorService`, `VehicleService`, `RouteService` | CRUD và kiểm tra ràng buộc trạng thái/bất biến cho từng danh mục |
| Chuyến xe và đặt vé | `TripService`, `BookingService`, `RefundIssuer` | Quản lý lịch trình, giữ ghế, xử lý callback, hủy vé và phát lệnh hoàn |

## 5.6. Data Access và Cache - `impl/entities`, `impl/repos`, `impl/toolkit`

### Persistence (PostgreSQL / Hibernate)

- `impl/entities/durable/`: 8 `@Entity` (`BookingEntity`, `LocationEntity`, `OperatorEntity`, `PaymentLedgerEntity`, `RouteEntity`, `TripEntity`, `UserEntity`, `VehicleEntity`), tất cả cài đặt `DatabaseEntityObject` và có cặp hàm `fromModel()` / `toModel()`. `TripEntity` dùng `@DynamicUpdate` để không ghi đè các cột ghế đã đặt.
- `impl/repos/durable/`: 9 lớp `JPA*Repository` thao tác qua `HibernateRuntime.openEntityManager()` và `HibernateRuntime.transact(...)`. `JPABookingRepository` và `JPATripRepository` sử dụng native SQL `UPDATE` có điều kiện cho thao tác giữ/nhả ghế và hủy chuyến; `JPATripPublicViewRepository` chia lô 5.000 ID khi truy vấn `IN`.

### Trip Cache và Redis

- `impl/repos/cached/`:
  - `CachedTripPublicViewRepository`: đọc `MGET`, rebuild cache miss theo lô 500 ID dưới lease phân tán và poll chờ tối đa `TRIP_CACHE_WAIT_TIMEOUT_MS`.
  - `CacheTicketingBookingRepository` & `CacheTicketingTripRepository`: decorator bao quanh repository JPA để phát vé xóa cache (`economy` khi giữ/nhả ghế, `premium` khi admin sửa/hủy chuyến).
  - `TripCacheInvalidationQueue`: quản lý tập vé `economy` deduplicated, flush định kỳ mỗi 500 ms dưới lease và xử lý xóa ngay `premium` (hạ cấp sang `economy` nếu bận).
- `impl/repos/ephemeral/`: `PendingVerificationRepository` lưu dữ liệu xác minh email.
- `impl/toolkit/`: `RedisDict<V>` (serialize JSON bằng Jackson, hỗ trợ `SET ... IFEQ` và `DELEX ... IFEQ`), `RedisCounter`, `RedisLeaseDispenser` và `BustyInMemTtlCache<K, V>` (cache TTL trong bộ nhớ, không khóa, dọn mục hết hạn theo cơ hội; dùng cho cache ID tìm kiếm chuyến, xem [3.4](03-system-architecture.md#cache-id-tìm-kiếm-trong-jvm-bustyinmemttlcache)).

Đường đi dữ liệu khi đặt vé (khi bật cache):

```mermaid
flowchart TD
    A["BookingService"] -->|"gọi interface"| B["IBookingRepository"]
    C["CacheTicketingBookingRepository"] -.->|"decorates"| B
    C -->|"economy(tripId)"| Q["TripCacheInvalidationQueue -> Redis"]
    C --> D["JPABookingRepository"]
    D --> E["BookingEntity"]
    D -->|"Hibernate / HikariCP"| PG[("PostgreSQL")]
```

## 5.7. Security và Mailer - `impl/security`, `impl/externals`

| Thành phần | Mục đích |
|---|---|
| `HmacJwtTokens` | Ký và xác minh JWT HS256 stateless |
| `Pbkdf2PasswordHasher` | Băm và kiểm tra mật khẩu bằng `PBKDF2WithHmacSHA256` |
| `HmacVerificationCodes` | Sinh OTP 6 chữ số và tạo digest `HMAC-SHA256(email:code)` |
| `ConsoleVerificationMailer` / `SmtpVerificationMailer` | Khi bật SMTP, `AsyncVerificationMailer` chuyển thư cho SMTP. Mặc định in mã OTP ra console (`[FAKE MAIL] ...`) phục vụ chạy local |

## 5.8. Bootstrap và Tiện ích - `composition/`, `utils/`

- `ApplicationConfig`: đọc biến môi trường qua `System.getenv()`, cài đặt các settings interface cho các tầng nghiệp vụ và cache.
- `HibernateRuntime`: cấu hình HikariCP, chạy Flyway migration khi `DATABASE_SCHEMA_MODE=validate`, tạo `EntityManagerFactory` với 8 entity, kiểm tra/cài extension `unaccent`; chỉ ở chế độ `update` mới tự tạo partial unique index `uq_bookings_one_hold_per_user`. Migration nằm ở `src/main/resources/db/migration` (xem [2.7](02-database-design.md#27-khởi-tạo-và-quản-lý-schema)).
- `RedisRuntime`: khởi tạo `RedisClient` kèm connection pool (tên client `janitor-redis`) và kiểm tra `PING` lúc khởi động.
- `Snowflake`: sinh ID 64-bit phân tán theo `INSTANCE_ID` (`0..1023`), tối đa 4.096 ID/ms mỗi instance.
- `Sputnik`: cấu hình Jackson `ObjectMapper` dùng chung, hàm bỏ dấu `unaccent`, chuẩn hóa text/email/SĐT Việt Nam và chuyển đổi thời gian theo múi giờ `Asia/Ho_Chi_Minh`.

## 5.9. Ví dụ luồng xử lý: tạo Booking

1. Client gửi `POST /api/v2/bookings` với Bearer JWT và JSON `BookingRequest`.
2. `AuthenticationMiddleware` kiểm tra chữ ký/hạn JWT và gắn `Principal` vào `Context`.
3. `BookingController` đọc `tripId` và gọi `BookingService.hold` cho luồng thanh toán thường.
4. `BookingService` lấy thông tin user/trip, kiểm tra trạng thái `SCHEDULED`, hạn chốt `bookingCutoffMinutes` và ánh xạ `quantity` hoặc `seats` sang `SeatSet`.
5. `JPABookingRepository.reserve` chạy transaction PostgreSQL: cập nhật ghế có điều kiện trên `trips`, chèn `BookingEntity` và bắt vi phạm `uq_bookings_one_hold_per_user`.
6. Khi cache bật, repository đưa ID chuyến vào hàng đợi xóa cache. `BookingService` yêu cầu PSP tạo giao dịch rồi ghi khoản thu vào `payment_ledger`.
7. `ResponseMapper` chuyển kết quả thành `BookingResponse` (kèm `paymentUrl` nếu là hold) và trả `201 Created`.

## 5.10. Quy tắc phụ thuộc và kiểm thử

```mermaid
flowchart TD
    MAIN["Main"] --> API["api"]
    MAIN --> IMPL["impl"]
    MAIN --> BOOT["composition"]
    API --> DOM["domain"]
    IMPL --> DOM
    BOOT -.->|"implements settings"| DOM
```

- Chạy kiểm thử Maven: `mvn test` (dùng JUnit Jupiter 5.11.0 và Surefire 3.5.4 khai báo trong `pom.xml`).
- Bộ request thử nghiệm thủ công nằm trong `requests/*.http` (chỉnh `@baseUrl` về `http://localhost:8080` và ID thực tế trước khi chạy).
- [Kiểm thử tải trên Kaggle CPU](../load-tests/kaggle/README.md) dùng Locust để so sánh hai pha và kiểm tra luồng giữ chỗ của Pha 2.
