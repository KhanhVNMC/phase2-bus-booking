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
| `refunds` | Danh sách yêu cầu hoàn tiền cho booking đã thanh toán bị hủy hoặc thanh toán trễ |

**Quy ước dữ liệu:**

- Khóa chính toàn hệ thống là `BIGINT` 64-bit sinh bằng Snowflake (`dev.busbooking.utils.Snowflake`, epoch `2026-01-01T00:00:00Z`).
- Mọi mốc thời gian lưu dạng `BIGINT` (epoch milliseconds, UTC); giá trị `0` biểu thị chưa có mốc thời gian (`booked_at`, `invalidated_at`, `issued_at`).
- Giá vé và tổng tiền lưu dạng `BIGINT` theo đơn vị VND.
- Quan hệ giữa các bảng lưu bằng cột ID tham chiếu (`BIGINT NOT NULL`), không khai báo `FOREIGN KEY` vật lý trong entity JPA; tính toàn vẹn tham chiếu được kiểm tra ở tầng service.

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
    BOOKINGS ||--o| REFUNDS : refunds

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
    REFUNDS {
        bigint refund_id PK
        bigint booking_id UK
        bigint amount
        varchar status
        int attempts
        bigint created_at
        bigint next_attempt_at
        bigint issued_at
    }
```

Quan hệ `BOOKINGS` - `REFUNDS` là **1 - 0..1** nhờ ràng buộc duy nhất trên `refunds.booking_id`, đảm bảo mỗi booking chỉ được tạo tối đa một yêu cầu hoàn tiền.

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
| `booking_cutoff_minutes` | INT | Số phút đóng đặt/hủy trước giờ khởi hành |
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

**`refunds`**

| Trường | Kiểu | Ý nghĩa |
|---|---|---|
| `refund_id` | BIGINT | PK |
| `booking_id` | BIGINT | ID booking, duy nhất (chống hoàn tiền lặp) |
| `amount` | BIGINT | Số tiền hoàn toàn phần theo `bookings.total_amount` (VND) |
| `status` | VARCHAR | `PENDING`, `ISSUED`, `FAILED` |
| `attempts` | INT | Số lần thử hoàn tiền |
| `created_at` | BIGINT | Mốc tạo yêu cầu (epoch ms) |
| `next_attempt_at` | BIGINT | Mốc cho phép thử lại tiếp theo (epoch ms) |
| `issued_at` | BIGINT | Mốc hoàn tiền xong (`0` nếu chưa `ISSUED`) |

## 2.4. Ràng buộc toàn vẹn và xử lý đặt ghế đồng thời

| Nhóm | Quy tắc |
|---|---|
| Duy nhất ở mức DB | `users.email`, `vehicles.license_plate`, `bookings.booking_code`, `refunds.booking_id` |
| Tối đa 1 hold mỗi user | Partial unique index `uq_bookings_one_hold_per_user` trên `bookings (user_id) WHERE status = 'PAYMENT_HOLDING'` |
| Duy nhất ở tầng nghiệp vụ | Bộ ba `(name, province, address)` không phân biệt hoa thường ở `locations`; `name`/`email` ở `operators`; cặp có hướng `(origin_id, destination_id)` ở `routes` |

Khi giữ ghế (`JPABookingRepository.reserve`), hệ thống chạy câu `UPDATE` có điều kiện trực tiếp trên `trips` rồi chèn `bookings` trong cùng transaction:

- `OPEN_SEATING`: tăng `open_seating_booked` chỉ khi `status = 'SCHEDULED'` và `open_seating_booked + :seat_count <= total_seats`.
- `ASSIGNED_SEATING`: đặt bit bằng phép OR (`|`) chỉ khi `(assigned_seating_booked_lo & :seats_lo) = 0` và `(assigned_seating_booked_hi & :seats_hi) = 0`.
- Nếu người dùng gửi hai request giữ chỗ cùng lúc, lệnh `INSERT` thứ hai vi phạm `uq_bookings_one_hold_per_user`, làm rollback cả phần giữ ghế trước đó và trả `409 Conflict`.

Khi hủy hoặc bỏ giữ chỗ (`release`), câu `UPDATE bookings ... WHERE booking_id = :id AND status = :from_status` đóng vai trò chốt chặn: chỉ luồng đổi trạng thái thành công (`1 row`) mới nhả ghế trên `trips` và chèn bản ghi `refunds` (nếu hủy đơn `CONFIRMED`), tránh hoàn ghế hoặc hoàn tiền hai lần.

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
| `refunds` | `idx_refunds_status_next_attempt` | `(status, next_attempt_at)` | Chọn các yêu cầu hoàn tiền đến hạn xử lý |

Ngoài ra các cột PK và `UNIQUE` tự tạo index tương ứng trong PostgreSQL.

## 2.6. Lưu trữ tạm và cache trên Redis

Toàn bộ key dùng tiền tố `janitor:`:

| Key pattern | Giá trị lưu | TTL mặc định | Biến cấu hình TTL |
|---|---|---|---|
| `janitor:tripview:{tripId}` | JSON của `TripPublicView` | 60 giây | `TRIP_CACHE_TTL_SECONDS` |
| `janitor:tripview:lease:{tripId}` | UUID token giữ quyền rebuild/xóa cache | 2.000 ms | `TRIP_CACHE_LEASE_TTL_MS` |
| `janitor:payment:token:{token}` | `bookingId` (`Long`) | 600 giây | `PAYMENT_HOLD_TTL_SECONDS` |
| `janitor:verify:pending:{email}` | JSON `PendingEmailVerification(userId, codeDigest)` | 600 giây | `VERIFICATION_CODE_TTL_SECONDS` |
| `janitor:verify:attempts:{email}` | Bộ đếm số lần nhập sai OTP (`INCR`) | 600 giây | `VERIFICATION_CODE_TTL_SECONDS` |
| `janitor:verify:cooldown:{email}` | Cờ cooldown gửi lại OTP (`SET NX PX`) | 60 giây | `VERIFICATION_RESEND_COOLDOWN_SECONDS` |

Cơ chế lease trên Redis sử dụng lệnh có điều kiện `SET ... IFEQ` (gia hạn lease) và `DELEX ... IFEQ` (nhả lease đúng chủ sở hữu), nên cần **Redis 8.4 trở lên** khi bật trip cache.

## 2.7. Khởi tạo và quản lý schema

Schema PostgreSQL được Hibernate tạo/cập nhật tự động theo `DATABASE_SCHEMA_MODE` (`hibernate.hbm2ddl.auto`, mặc định `update`; nhận `none`, `validate`, `update`, `create`, `create-drop`).

Lúc khởi động, `HibernateRuntime` thực hiện thêm hai câu lệnh DDL:

1. Cài extension `unaccent` (`CREATE EXTENSION IF NOT EXISTS unaccent`) phục vụ tìm kiếm tiếng Việt không dấu (hoặc kiểm tra đã cài chưa khi `DATABASE_INSTALL_EXTENSIONS=false`).
2. Tạo partial unique index `uq_bookings_one_hold_per_user` trên bảng `bookings` (Hibernate annotation không khai báo được partial index).
