# 5. Tổ chức mã nguồn

## 5.1. Tổng quan

BusBooking là ứng dụng backend Java 25/Javalin cung cấp REST API với dữ liệu PostgreSQL và Redis. Mã nguồn tổ chức thành một khối monolithic chia rõ giữa `domain` (hợp đồng và mô hình nghiệp vụ) và `impl` (triển khai lưu trữ, cache, bảo mật và xử lý nghiệp vụ), không phụ thuộc framework DI.

Các thành phần chính gồm:

- `api/`: router Javalin, middleware xác thực, 4 controller, `ResponseMapper`, `APIUtils` và DTO inbound/outbound.
- `domain/`: enum hằng số, domain record, interface repository/security/mailer/service/settings và `ServiceException`.
- `impl/`: JPA entities, JPA repositories, lớp cache Redis cho chuyến xe, lưu trữ tạm (OTP và payment token), bộ tiện ích Redis, bảo mật, console mailer và 8 service.
- `bootstrap/`: nạp cấu hình biến môi trường (`ApplicationConfig`) và quản lý vòng đời Hibernate/HikariCP, Jedis.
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
│   ├── BookingController.java
│   ├── BusBookingAPI.java
│   ├── ResponseMapper.java
│   ├── TripController.java
│   └── dto/
│       ├── inbound/           # 16 request records
│       └── outbound/          # 15 response records
├── bootstrap/
│   ├── ApplicationConfig.java
│   ├── HibernateRuntime.java
│   └── RedisRuntime.java
├── contracts/
│   ├── DatabaseEntityObject.java
│   └── RemoteCompatibleObject.java
├── domain/
│   ├── consts/                # 10 enums
│   ├── entities/              # 11 records (SeatSet, TripPublicView, ...)
│   ├── externals/             # IVerificationMailer
│   ├── repos/
│   │   ├── durable/           # 9 durable repository interfaces
│   │   └── ephemeral/         # IPaymentTokenRepository, IPendingVerificationRepository
│   ├── security/              # IAccessTokens, IPasswordHasher, IVerificationCodes
│   ├── services/              # 8 service interfaces + ServiceException
│   └── settings/              # IAuthSettings, IBookingSettings, ITripSettings, ITripCacheSettings
├── impl/
│   ├── entities/durable/      # 8 Hibernate @Entity classes
│   ├── externals/             # ConsoleVerificationMailer
│   ├── repos/
│   │   ├── cached/            # CachedTripPublicViewRepository, CacheTicketing*, TripCacheInvalidationQueue
│   │   ├── durable/           # 9 JPA repositories
│   │   └── ephemeral/         # PaymentTokenRepository, PendingVerificationRepository
│   ├── security/              # HmacJwtTokens, HmacVerificationCodes, Pbkdf2PasswordHasher
│   ├── services/              # 8 service implementations
│   └── toolkit/               # RedisCounter, RedisDict, RedisLeaseDispenser
└── utils/
    ├── Snowflake.java
    └── Sputnik.java
```

## 5.3. API Layer - `api/`

### Router, Middleware và Controller

- `BusBookingAPI`: khởi tạo Javalin (bật Virtual Threads), đăng ký `AuthenticationMiddleware` cho `/api/*`, route `/api/health`, ánh xạ `ServiceException` sang `ErrorResponse` và gắn route của 4 controller.
- `AuthenticationMiddleware`: xác thực JWT từ header `Authorization` và lưu `Principal` vào `ctx.attribute("principal")`.
- `APIUtils`: parse ID 64-bit, enum query, JSON body và kiểm tra `principal` / `admin`.

| Nhóm | Controller | Endpoint chính |
|---|---|---|
| Xác thực, hồ sơ và role | `AuthController` | `/api/auth/*`, `/api/users/me`, `/api/admin/users/{userId}/role` |
| Danh mục địa điểm, nhà xe, xe, tuyến | `AdminResourceController` | `/api/locations`, `/api/admin/{locations,operators,routes,vehicles}` |
| Chuyến xe | `TripController` | `/api/trips*`, `/api/admin/trips*` |
| Đặt vé và lịch sử | `BookingController` | `/api/bookings*`, `/api/users/me/bookings`, `/api/admin/bookings` |

### DTO và Mapper

- `api/dto/inbound/`: `BookingRequest`, `ChangeRoleRequest`, `CreateOperatorRequest`, `CreateRouteRequest`, `CreateVehicleRequest`, `LocationRequest`, `LoginRequest`, `OperatorRequest`, `PaymentCallbackRequest`, `RegisterRequest`, `ResendVerificationRequest`, `RouteRequest`, `TripRequest`, `UpdateProfileRequest`, `VehicleRequest`, `VerifyEmailRequest`.
- `api/dto/outbound/`: `BookingHistoryResponse`, `BookingResponse`, `ErrorResponse`, `LocationResponse`, `LoginResponse`, `MessageResponse`, `OperatorDetails`, `OperatorResponse`, `PaymentPageResponse`, `RouteDetails`, `RouteResponse`, `TripResponse`, `UserResponse`, `VehicleDetails`, `VehicleResponse`.
- `ResponseMapper`: chuyển domain record sang DTO (đổi ID 64-bit sang chuỗi, định dạng thời gian sang `Asia/Ho_Chi_Minh`, ánh xạ bitset ghế sang tên ghế và dùng map tạm theo từng request khi dựng danh sách booking/history).

## 5.4. Domain Layer - `domain/`

- `domain/consts`: `ActiveStatus`, `BookingStatus`, `PaymentOutcome`, `RefundStatus`, `ReserveResult`, `SeatsType`, `ServiceFailure`, `TripStatus`, `UserRole`, `VehicleStatus`.
- `domain/entities`: 11 Java `record` bất biến gồm `Booking`, `Location`, `Operator`, `PendingEmailVerification`, `Refund`, `Route`, `SeatSet` (bitset 128-bit `lo`/`hi` với `of`, `get`, `popcount`, `intersects`, `or`, `andNot`), `Trip`, `TripPublicView` (kèm `availableSeats()` và `bookedSeatNames()`), `User`, `Vehicle`.
- `domain/repos/durable`: 9 interface repository (`IBookingRepository`, `ILocationRepository`, `IOperatorRepository`, `IRefundRepository`, `IRouteRepository`, `ITripPublicViewRepository`, `ITripRepository`, `IUserRepository`, `IVehicleRepository`).
- `domain/repos/ephemeral`: `IPaymentTokenRepository`, `IPendingVerificationRepository`.
- `domain/security` & `domain/externals`: `IAccessTokens`, `IPasswordHasher`, `IVerificationCodes`, `IVerificationMailer`.
- `domain/settings`: `IAuthSettings`, `IBookingSettings`, `ITripSettings`, `ITripCacheSettings`.
- `domain/services`: 8 interface `I*Service` và `ServiceException`.

## 5.5. Business Services - `impl/services/`

| Nhóm | Lớp service | Trách nhiệm chính |
|---|---|---|
| Tài khoản và quyền | `AuthService`, `UserService` | Đăng ký, OTP email, đăng nhập, xác thực token, bootstrap `SUPER_ADMIN`, sửa hồ sơ và đổi role |
| Danh mục vận hành | `LocationService`, `OperatorService`, `VehicleService`, `RouteService` | CRUD và kiểm tra ràng buộc trạng thái/bất biến cho từng danh mục |
| Chuyến xe và đặt vé | `TripService`, `BookingService` | Quản lý lịch trình, khóa ghế, đổi xe, giữ chỗ, `?legacy`, hủy vé và hoàn tiền |

## 5.6. Data Access và Cache - `impl/entities`, `impl/repos`, `impl/toolkit`

### Persistence (PostgreSQL / Hibernate)

- `impl/entities/durable/`: 8 `@Entity` (`BookingEntity`, `LocationEntity`, `OperatorEntity`, `RefundEntity`, `RouteEntity`, `TripEntity`, `UserEntity`, `VehicleEntity`), tất cả cài đặt `DatabaseEntityObject` và có cặp hàm `fromModel()` / `toModel()`. `TripEntity` dùng `@DynamicUpdate` để không ghi đè các cột ghế đã đặt.
- `impl/repos/durable/`: 9 lớp `JPA*Repository` thao tác qua `HibernateRuntime.openEntityManager()` và `HibernateRuntime.transact(...)`. `JPABookingRepository` và `JPATripRepository` sử dụng native SQL `UPDATE` có điều kiện cho thao tác giữ/nhả ghế và hủy chuyến; `JPATripPublicViewRepository` chia lô 5.000 ID khi truy vấn `IN`.

### Trip Cache và Redis

- `impl/repos/cached/`:
  - `CachedTripPublicViewRepository`: đọc `MGET`, rebuild cache miss theo lô 500 ID dưới lease phân tán và poll chờ tối đa `TRIP_CACHE_WAIT_TIMEOUT_MS`.
  - `CacheTicketingBookingRepository` & `CacheTicketingTripRepository`: decorator bao quanh repository JPA để phát vé xóa cache (`economy` khi giữ/nhả ghế, `premium` khi admin sửa/hủy chuyến).
  - `TripCacheInvalidationQueue`: quản lý tập vé `economy` deduplicated, flush định kỳ mỗi 500 ms dưới lease và xử lý xóa ngay `premium` (hạ cấp sang `economy` nếu bận).
- `impl/repos/ephemeral/`: `PaymentTokenRepository` và `PendingVerificationRepository`.
- `impl/toolkit/`: `RedisDict<V>` (serialize JSON bằng Jackson, hỗ trợ `SET ... IFEQ` và `DELEX ... IFEQ`), `RedisCounter` và `RedisLeaseDispenser`.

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
| `ConsoleVerificationMailer` | In mã OTP ra console (`[FAKE MAIL] ...`) phục vụ chạy local |

## 5.8. Bootstrap và Tiện ích - `bootstrap/`, `utils/`

- `ApplicationConfig`: đọc biến môi trường qua `System.getenv()`, cài đặt 4 settings interface cho các tầng nghiệp vụ và cache.
- `HibernateRuntime`: cấu hình HikariCP, `EntityManagerFactory` với 8 entity, tự tạo extension `unaccent` và partial unique index `uq_bookings_one_hold_per_user`.
- `RedisRuntime`: khởi tạo `RedisClient` kèm connection pool (tên client `janitor-redis`) và kiểm tra `PING` lúc khởi động.
- `Snowflake`: sinh ID 64-bit phân tán theo `INSTANCE_ID` (`0..1023`), tối đa 4.096 ID/ms mỗi instance.
- `Sputnik`: cấu hình Jackson `ObjectMapper` dùng chung, hàm bỏ dấu `unaccent`, chuẩn hóa text/email/SĐT Việt Nam và chuyển đổi thời gian theo múi giờ `Asia/Ho_Chi_Minh`.

## 5.9. Ví dụ luồng xử lý: tạo Booking

1. Client gửi `POST /api/bookings` kèm Bearer JWT và JSON `BookingRequest`.
2. `AuthenticationMiddleware` kiểm tra chữ ký/hạn JWT và gắn `Principal` vào `Context`.
3. `BookingController` đọc `tripId`, phân nhánh `bookLegacy` (nếu có `?legacy`) hoặc `hold` (mặc định).
4. `BookingService` lấy thông tin user/trip, kiểm tra trạng thái `SCHEDULED`, hạn chốt `bookingCutoffMinutes` và ánh xạ `quantity` hoặc `seats` sang `SeatSet`.
5. `JPABookingRepository.reserve` chạy transaction PostgreSQL: cập nhật ghế có điều kiện trên `trips`, chèn `BookingEntity` và bắt vi phạm `uq_bookings_one_hold_per_user`.
6. Nếu thành công và trip cache đang bật, `CacheTicketingBookingRepository` đưa `tripId` vào hàng đợi xóa cache `economy`; ở chế độ hold, `BookingService` lưu thêm `paymentToken` vào Redis.
7. `ResponseMapper` chuyển kết quả thành `BookingResponse` (kèm `paymentUrl` nếu là hold) và trả `201 Created`.

## 5.10. Quy tắc phụ thuộc và kiểm thử

```mermaid
flowchart TD
    MAIN["Main"] --> API["api"]
    MAIN --> IMPL["impl"]
    MAIN --> BOOT["bootstrap"]
    API --> DOM["domain"]
    IMPL --> DOM
    BOOT -.->|"implements settings"| DOM
```

- Chạy kiểm thử Maven: `mvn test` (dùng JUnit Jupiter 5.11.0 và Surefire 3.5.4 khai báo trong `pom.xml`).
- Bộ request thử nghiệm thủ công nằm trong `requests/*.http` (chỉnh `@baseUrl` về `http://localhost:8080` và ID thực tế trước khi chạy).
- Kịch bản và kết quả kiểm thử tải trên Kaggle CPU nằm trong `load-tests/`.
