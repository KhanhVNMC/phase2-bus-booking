# 2. Thiết kế Database và Redis

## 2.1. Tổng quan

BusBooking dùng **PostgreSQL** để lưu dữ liệu bền vững (qua Hibernate ORM 7.4.4 và HikariCP) và **Redis 8.4+** cho dữ liệu tạm thời cùng lớp cache đọc chuyến xe công khai.

Cơ sở dữ liệu PostgreSQL gồm **8 bảng**:

| Bảng | Vai trò |
|---|---|
| `users` | Tài khoản, vai trò (`USER`, `ADMIN`, `SUPER_ADMIN`) và trạng thái xác minh email |
| `locations` | Địa điểm đi/đến |
| `operators` | Thông tin nhà xe |
| `vehicles` | Phương tiện thuộc nhà xe và mảng nhãn ghế (`seat_labels`) |
| `routes` | Tuyến đường có hướng giữa hai địa điểm |
| `trips` | Lịch khởi hành, chế độ ghế, hạn chốt và trạng thái ghế đã đặt |
| `bookings` | Đơn giữ chỗ / đặt vé của người dùng |
| `payment_ledger` | Sổ các khoản thu và hoàn theo booking |

**Quy ước dữ liệu:**

- Khóa chính toàn hệ thống là `BIGINT` 64-bit sinh bằng Snowflake (`dev.busbooking.utils.Snowflake`, epoch `2026-01-01T00:00:00Z`).
- Các mốc thời gian lưu dưới dạng `BIGINT` (epoch milliseconds). Giá trị 0 ở `booked_at` và `invalidated_at` biểu thị sự kiện chưa xảy ra.
- Giá vé và tổng tiền lưu dạng `BIGINT` theo đơn vị VND.
- Các bảng tham chiếu nhau qua cột ID (`BIGINT NOT NULL`). Các entity JPA không khai báo khóa ngoại (`FOREIGN KEY`). Tầng service kiểm tra bản ghi được tham chiếu có tồn tại hay không.

## 2.2. Sơ đồ quan hệ (ERD)

```mermaid
erDiagram
    OPERATORS ||--o{ VEHICLES : owns
    LOCATIONS ||--o{ ROUTES : origin
    LOCATIONS ||--o{ ROUTES : destination
    ROUTES ||--o{ TRIPS : contains
    VEHICLES ||--o{ TRIPS : serves
    USERS ||--o{ BOOKINGS : makes
    TRIPS ||--o{ BOOKINGS : receives
    BOOKINGS ||--o{ PAYMENT_LEDGER : transactions

    USERS {
        bigint user_id PK
        varchar full_name
        varchar email UK
        varchar password_hash
        varchar phone
        varchar role
        varchar status
        boolean email_verified
        bigint created_at
        bigint updated_at
    }
    LOCATIONS {
        bigint location_id PK
        varchar name
        varchar province
        varchar address
    }
    OPERATORS {
        bigint operator_id PK
        varchar name
        varchar address
        varchar phone
        varchar email
        varchar status
        bigint created_at
    }
    VEHICLES {
        bigint vehicle_id PK
        bigint operator_id
        varchar license_plate UK
        varchar vehicle_type
        int seat_capacity
        text_array seat_labels
        varchar status
        bigint created_at
    }
    ROUTES {
        bigint route_id PK
        bigint origin_id
        bigint destination_id
        int estimated_duration_minutes
        varchar status
    }
    TRIPS {
        bigint trip_id PK
        bigint route_id
        bigint vehicle_id
        bigint departure_time
        bigint arrival_time
        bigint price
        varchar seats_type
        varchar status
        bigint created_at
        int booking_cutoff_minutes
        int total_seats
        text_array assigned_seat_names
        int open_seating_booked
        bigint assigned_seating_booked_lo
        bigint assigned_seating_booked_hi
    }
    BOOKINGS {
        bigint booking_id PK
        varchar booking_code UK
        bigint user_id
        bigint trip_id
        varchar passenger_name
        varchar passenger_phone
        bigint unit_price
        bigint desired_assigned_seats_lo
        bigint desired_assigned_seats_hi
        int desired_open_seats_count
        bigint total_amount
        varchar status
        bigint payment_start_time
        bigint booked_at
        bigint invalidated_at
    }
    PAYMENT_LEDGER {
        bigint ledger_id PK
        bigint booking_id
        bigint amount
        varchar status
        varchar entry_type
        bigint created_at
        varchar txn_id UK
        varchar refunding_for_txn_id UK
        bigint updated_at
    }
```

Một booking có thể có nhiều giao dịch. Khoản hoàn tham chiếu mã khoản thu gốc qua `refunding_for_txn_id`.

## 2.3. Các bảng và trường chính

### 2.3.1. Tài khoản

**`users`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `user_id` | BIGINT | PK (Snowflake) |
| `full_name` | VARCHAR | Họ tên (1-100 ký tự) |
| `email` | VARCHAR | Email đăng nhập, lowercase, duy nhất |
| `password_hash` | VARCHAR | Băm PBKDF2 (`pbkdf2$<iter>$<salt>$<hash>`) |
| `phone` | VARCHAR | Số điện thoại Việt Nam đã chuẩn hóa |
| `role` | VARCHAR | `USER`, `ADMIN`, `SUPER_ADMIN` |
| `status` | VARCHAR | `ACTIVE`, `INACTIVE` |
| `email_verified` | BOOLEAN | Đã xác minh email hay chưa |
| `created_at`, `updated_at` | BIGINT | Mốc tạo và cập nhật (epoch ms) |

### 2.3.2. Nhà xe, địa điểm và phương tiện

**`operators`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `operator_id` | BIGINT | PK |
| `name` | VARCHAR | Tên nhà xe (tối đa 150 ký tự) |
| `address` | VARCHAR | Địa chỉ (tối đa 255 ký tự) |
| `phone` | VARCHAR | Điện thoại liên hệ đã chuẩn hóa |
| `email` | VARCHAR | Email liên hệ (lowercase) |
| `status` | VARCHAR | `ACTIVE`, `INACTIVE` |
| `created_at` | BIGINT | Mốc tạo (epoch ms) |

**`locations`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `location_id` | BIGINT | PK |
| `name` | VARCHAR | Tên địa điểm (tối đa 100 ký tự) |
| `province` | VARCHAR | Tỉnh/thành phố (tối đa 100 ký tự) |
| `address` | VARCHAR | Địa chỉ (tối đa 255 ký tự) |

**`vehicles`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `vehicle_id` | BIGINT | PK |
| `operator_id` | BIGINT | ID nhà xe sở hữu |
| `license_plate` | VARCHAR | Biển số chuẩn hóa (chữ hoa, gộp khoảng trắng), duy nhất |
| `vehicle_type` | VARCHAR | Loại xe (tối đa 50 ký tự) |
| `seat_capacity` | INT | Sức chứa `1..128` |
| `seat_labels` | TEXT[] | Mảng tên ghế theo thứ tự bit; mảng rỗng nghĩa là chỉ bán `OPEN_SEATING` |
| `status` | VARCHAR | `ACTIVE`, `INACTIVE`, `MAINTENANCE` |
| `created_at` | BIGINT | Mốc tạo (epoch ms) |

### 2.3.3. Tuyến, chuyến, đặt vé và hoàn tiền

**`routes`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `route_id` | BIGINT | PK |
| `origin_id` | BIGINT | ID điểm đi |
| `destination_id` | BIGINT | ID điểm đến (`!= origin_id`) |
| `estimated_duration_minutes` | INT | Thời gian di chuyển dự kiến (`1..10080` phút) |
| `status` | VARCHAR | `ACTIVE`, `INACTIVE` |

**`trips`**

`TripEntity` bật `@DynamicUpdate` để thao tác lưu thông thường không ghi đè các cột ghế đã đặt đang được cập nhật bằng SQL nguyên tử.

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `trip_id` | BIGINT | PK |
| `route_id` | BIGINT | ID tuyến đường |
| `vehicle_id` | BIGINT | ID phương tiện |
| `departure_time`, `arrival_time` | BIGINT | Giờ khởi hành và giờ đến (epoch ms) |
| `price` | BIGINT | Giá vé mỗi ghế (VND) |
| `seats_type` | VARCHAR | `OPEN_SEATING` hoặc `ASSIGNED_SEATING` |
| `status` | VARCHAR | `SCHEDULED`, `IN_PROGRESS`, `COMPLETED`, `CANCELLED` |
| `created_at` | BIGINT | Mốc tạo (epoch ms) |
| `booking_cutoff_minutes` | INT | Số phút trước giờ khởi hành mà hệ thống ngừng nhận đặt và hủy vé |
| `total_seats` | INT | Tổng số ghế mở bán |
| `assigned_seat_names` | TEXT[] | Danh sách tên ghế mở bán; vị trí `i` ứng với bit `i` trong bitset |
| `open_seating_booked` | INT | Số ghế đã giữ/đặt khi `OPEN_SEATING` |
| `assigned_seating_booked_lo`, `assigned_seating_booked_hi` | BIGINT | Bitset 128-bit đánh dấu các ghế đã đặt (bit `0..63` ở `lo`, `64..127` ở `hi`) |

**`bookings`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `booking_id` | BIGINT | PK |
| `booking_code` | VARCHAR | Mã đặt vé duy nhất dạng `BK-<20 ký tự hex>` |
| `user_id` | BIGINT | ID người đặt |
| `trip_id` | BIGINT | ID chuyến xe |
| `passenger_name`, `passenger_phone` | VARCHAR | Tên và số điện thoại hành khách |
| `unit_price` | BIGINT | Đơn giá chụp từ chuyến lúc đặt (VND) |
| `desired_assigned_seats_lo`, `desired_assigned_seats_hi` | BIGINT | Bitset ghế đã chọn khi `ASSIGNED_SEATING` |
| `desired_open_seats_count` | INT | Số lượng ghế khi `OPEN_SEATING` |
| `total_amount` | BIGINT | Tổng tiền `unit_price * số ghế` (VND) |
| `status` | VARCHAR | `PAYMENT_HOLDING`, `CONFIRMED`, `ABANDONED_PAYMENT`, `CANCELLED` |
| `payment_start_time` | BIGINT | Mốc tạo booking / bắt đầu giữ chỗ (epoch ms) |
| `booked_at` | BIGINT | Mốc xác nhận `CONFIRMED` (`0` nếu chưa xác nhận) |
| `invalidated_at` | BIGINT | Mốc hủy hoặc bỏ giữ chỗ (`0` nếu chưa hủy) |

Giữ cố định `unit_price` và `total_amount` trong `bookings` để đổi giá chuyến về sau không ảnh hưởng các đơn đã đặt.

**`payment_ledger`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `ledger_id` | BIGINT | PK |
| `booking_id` | BIGINT | ID booking |
| `amount` | BIGINT | Số tiền thu (dương) hoặc hoàn (âm), VND |
| `status` | VARCHAR | `PENDING`, `SUCCEEDED`, `FAILED` |
| `entry_type` | VARCHAR | `PAYMENT_IN` hoặc `REFUND_OUT` |
| `created_at` | BIGINT | Mốc tạo yêu cầu (epoch ms) |
| `txn_id` | VARCHAR | Mã giao dịch PSP, duy nhất khi có giá trị |
| `refunding_for_txn_id` | VARCHAR | Mã khoản thu gốc của khoản hoàn, duy nhất khi có giá trị |
| `updated_at` | BIGINT | Mốc cập nhật |

## 2.4. Ràng buộc toàn vẹn và xử lý đặt ghế đồng thời

| Nhóm | Quy tắc |
|---|---|
| Duy nhất ở mức DB | `users.email`, `vehicles.license_plate`, `bookings.booking_code`, `payment_ledger.txn_id`, `payment_ledger.refunding_for_txn_id` |
| Tối đa 1 hold mỗi user | Partial unique index `uq_bookings_one_hold_per_user` trên `bookings (user_id) WHERE status = 'PAYMENT_HOLDING'` |
| Duy nhất ở tầng nghiệp vụ | Bộ ba `(name, province, address)` không phân biệt hoa thường ở `locations`; `name`/`email` ở `operators`; cặp có hướng `(origin_id, destination_id)` ở `routes` |

Khi giữ ghế (`JPABookingRepository.reserve`), hệ thống chạy câu `UPDATE` có điều kiện trực tiếp trên `trips` rồi chèn `bookings` trong cùng transaction:

- `OPEN_SEATING`: tăng `open_seating_booked` chỉ khi `status = 'SCHEDULED'` và `open_seating_booked + :seat_count <= total_seats`.
- `ASSIGNED_SEATING`: đặt bit bằng phép OR (`|`) chỉ khi `(assigned_seating_booked_lo & :seats_lo) = 0` và `(assigned_seating_booked_hi & :seats_hi) = 0`.
- Nếu người dùng gửi hai request giữ chỗ cùng lúc, lệnh `INSERT` thứ hai vi phạm `uq_bookings_one_hold_per_user`, làm rollback cả phần giữ ghế trước đó và trả `409 Conflict`.

Khi hủy vé, repository đổi trạng thái bằng `UPDATE ... WHERE status = :from_status`. Chỉ thao tác thành công mới trả ghế và ghi khoản hoàn nếu đã thu tiền.

## 2.5. Index PostgreSQL

| Bảng | Index | Cột / điều kiện | Mục đích |
|---|---|---|---|
| `vehicles` | `idx_vehicles_operator` | `(operator_id)` | Lọc xe theo nhà xe, kiểm tra nhà xe còn xe hoạt động |
| `routes` | `idx_routes_endpoints` | `(origin_id, destination_id)` | Tìm tuyến theo điểm đi/đến và kiểm tra trùng tuyến |
| `trips` | `idx_trips_route_departure` | `(route_id, departure_time)` | Tìm chuyến theo tuyến và khung ngày khởi hành |
| `trips` | `idx_trips_departure` | `(departure_time)` | Tìm chuyến theo ngày khởi hành không kèm tuyến |
| `bookings` | `idx_bookings_user` | `(user_id)` | Lấy lịch sử booking của người dùng |
| `bookings` | `idx_bookings_trip` | `(trip_id)` | Tra cứu và hủy booking theo chuyến |
| `bookings` | `idx_bookings_status_payment_start` | `(status, payment_start_time)` | Tìm các booking giữ chỗ quá hạn |
| `bookings` | `uq_bookings_one_hold_per_user` | `UNIQUE (user_id) WHERE status = 'PAYMENT_HOLDING'` | Chặn một user giữ nhiều booking cùng lúc |
| `payment_ledger` | `idx_payment_ledger_booking` | `(booking_id)` | Tra các giao dịch của một booking |

Ngoài ra các cột PK và `UNIQUE` tự tạo index tương ứng trong PostgreSQL.

## 2.6. Lưu trữ tạm và cache trên Redis

Toàn bộ key dùng tiền tố `janitor:`:

| Key pattern | Giá trị lưu | TTL mặc định | Biến cấu hình TTL |
|---|---|---|---|
| `janitor:tripview:{tripId}` | JSON của `TripPublicView` | 60 giây | `TRIP_CACHE_TTL_SECONDS` |
| `janitor:tripview:lease:{tripId}` | UUID token giữ quyền rebuild/xóa cache | 2.000 ms | `TRIP_CACHE_LEASE_TTL_MS` |
| `janitor:verify:pending:{email}` | JSON `PendingEmailVerification(userId, codeDigest)` | 600 giây | `VERIFICATION_CODE_TTL_SECONDS` |
| `janitor:verify:attempts:{email}` | Bộ đếm số lần nhập sai OTP (`INCR`) | 600 giây | `VERIFICATION_CODE_TTL_SECONDS` |
| `janitor:verify:cooldown:{email}` | Cờ cooldown gửi lại OTP (`SET NX PX`) | 60 giây | `VERIFICATION_RESEND_COOLDOWN_SECONDS` |

Thông tin chuyến dùng Redis, còn danh sách ID theo bộ lọc có thể được cache trong bộ nhớ JVM bằng `BustyInMemTtlCache` (`SEARCH_ID_MEM_CACHE_ENABLED`, không dùng Redis; xem [3.4](03-system-architecture.md#cache-id-tìm-kiếm-trong-jvm-bustyinmemttlcache)).

Cơ chế lease trên Redis sử dụng lệnh có điều kiện `SET ... IFEQ` (gia hạn lease) và `DELEX ... IFEQ` (nhả lease đúng chủ sở hữu), nên cần **Redis 8.4 trở lên** khi bật trip cache.

## 2.7. Khởi tạo và quản lý schema

Schema PostgreSQL được quản lý bằng **Flyway** (`src/main/resources/db/migration`). Cách khởi tạo phụ thuộc `DATABASE_SCHEMA_MODE` (giá trị `hibernate.hbm2ddl.auto`, mặc định `validate`):

| `DATABASE_SCHEMA_MODE` | Flyway | Hibernate | Partial index `uq_bookings_one_hold_per_user` |
|---|---|---|---|
| `validate` (mặc định) | Chạy `migrate` trước khi tạo `EntityManagerFactory` | Chỉ kiểm tra schema khớp với entity | Tạo bởi migration `V17` |
| `update` | Không chạy | Tự tạo/cập nhật bảng | `HibernateRuntime` tự tạo lúc khởi động |
| `create`, `create-drop`, `none` | Không chạy | Theo chế độ tương ứng của Hibernate | Không tạo |

Danh sách migration:

| Phiên bản | Nội dung |
|---|---|
| `V1`–`V16` | Migration nguyên bản của Phase 1 (khôi phục từ lịch sử git, giữ nguyên không sửa) |
| `V17__phase2_new_database_schema` | Cài `unaccent`, chuyển các bảng Phase 1 sang schema tạm `phase1`, tạo 8 bảng Phase 2 (khớp DDL Hibernate sinh ra) và partial index |
| `V18__phase2_migration_from_phase1` | Chép dữ liệu Phase 1 sang bảng Phase 2 rồi xóa schema `phase1` |

Một database mới sẽ chạy tuần tự `V1` → `V18` (các bảng Phase 1 rỗng nên `V18` không chép gì). Một database Phase 1 đang ở `V16` sẽ được nâng cấp tại chỗ bằng `V17` và `V18`. Database Phase 2 cũ do Hibernate `update` tạo (không có bảng `flyway_schema_history`) không tương thích với Flyway; cần tạo lại database rỗng.

Quy tắc chuyển dữ liệu trong `V18`:

- **ID:** giữ nguyên ID identity của Phase 1; ID Snowflake mới (epoch 2026) lớn hơn rất nhiều nên không trùng.
- **Thời gian:** đổi sang epoch ms. Các cột `TIMESTAMP` do Hibernate Phase 1 ghi được hiểu là UTC (`hibernate.jdbc.time_zone=UTC`); riêng `trips.created_at` do `DEFAULT` của PostgreSQL sinh theo múi giờ phiên `Asia/Ho_Chi_Minh`. Cột `TIMESTAMPTZ` của `users` chuyển chính xác.
- **Tiền:** `NUMERIC(12,2)` được làm tròn sang `BIGINT` VND.
- **Vai trò:** `users.role_id` được đổi thành chuỗi `role` qua bảng `roles`.
- **Phương tiện và chuyến:** `seat_labels` rỗng, mọi chuyến là `OPEN_SEATING`; `open_seating_booked` = tổng `quantity` của các booking `CONFIRMED`, `total_seats` = `available_seats` + giá trị đó; `booking_cutoff_minutes = 0` (Phase 1 không có hạn chốt).
- **Booking:** giữ trạng thái `CONFIRMED`/`CANCELLED`, `quantity` thành `desired_open_seats_count`; không tạo bản ghi `payment_ledger` (giống booking `legacy`, hủy sẽ không hoàn tiền). Phase 1 không lưu thời điểm hủy nên `invalidated_at` của booking `CANCELLED` lấy theo `booked_at`.
- **Không chuyển:** bảng `email_verifications` (OTP nay lưu trên Redis) và bảng `roles`.

Lưu ý: mật khẩu Phase 1 được băm bằng BCrypt, trong khi Phase 2 chỉ kiểm tra PBKDF2, nên tài khoản chuyển từ Phase 1 hiện chưa đăng nhập được.

Ngoài migration, lúc khởi động `HibernateRuntime` vẫn kiểm tra/cài extension `unaccent` (`CREATE EXTENSION IF NOT EXISTS unaccent`, hoặc chỉ kiểm tra khi `DATABASE_INSTALL_EXTENSIONS=false`).
