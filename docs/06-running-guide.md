# 6. Hướng dẫn chạy

## 6.1. Các thành phần cần chạy

- **Backend Javalin:** REST API, mặc định lắng nghe ở `http://localhost:8080`.
- **PostgreSQL:** lưu tài khoản, danh mục, chuyến xe, booking và sổ giao dịch `payment_ledger`; cần extension `unaccent`.
- **Redis 8.4+:** lưu OTP xác minh email và cache đọc chuyến xe công khai (`TRIP_CACHE_ENABLED=true`).

## 6.2. Yêu cầu môi trường

| Công cụ | Yêu cầu / ghi chú |
|---|---|
| Git | Clone mã nguồn từ GitHub |
| JDK 25 | Bắt buộc để biên dịch và chạy ứng dụng |
| Apache Maven (`mvn`) | Build và đóng gói fat JAR (cài trực tiếp trên máy) |
| Docker Desktop | Khởi chạy nhanh PostgreSQL và Redis 8.4 (hoặc cài trực tiếp trên máy) |

Kiểm tra nhanh trên PowerShell:

```powershell
java -version
mvn -version
docker version
```

## 6.3. Chuẩn bị hạ tầng (PostgreSQL và Redis 8.4)

Khởi chạy hai container PostgreSQL 16 và Redis 8.4:

```powershell
docker run -d --name busbooking-pg `
  -e POSTGRES_DB=busbooking `
  -e POSTGRES_USER=postgres `
  -e POSTGRES_PASSWORD=123 `
  -p 127.0.0.1:5432:5432 `
  postgres:16

docker run -d --name busbooking-redis `
  -p 127.0.0.1:6379:6379 `
  redis:8.4
```

Kiểm tra container đang chạy và phiên bản Redis:

```powershell
docker ps --filter "name=busbooking-"
docker exec busbooking-redis redis-server --version
```

Những lần khởi động lại sau chỉ cần chạy `docker start busbooking-pg busbooking-redis`.

## 6.4. Cấu hình biến môi trường

Ứng dụng đọc trực tiếp biến môi trường qua `System.getenv()`, **không tự đọc file `.env`**. Lưu ý hai điểm quan trọng:

- `DATABASE_URL` chỉ ghi tới host và cổng (ví dụ `jdbc:postgresql://localhost:5432`), **không kèm `/<tên_db>`** vì ứng dụng tự nối `DATABASE_URL + "/" + DATABASE_NAME`.
- `JWT_SECRET`, `EMAIL_OTP_SECRET` và `PSP_WEBHOOK_SECRET` cần ba khóa Base64 độc lập, mỗi khóa giải mã ra ít nhất 32 byte.

### Các biến cốt lõi

| Nhóm | Biến | Mặc định | Ghi chú |
|---|---|---|---|
| Hệ thống | `SERVER_HOST`, `SERVER_PORT` | `0.0.0.0`, `8080` | Địa chỉ và cổng HTTP (`1..65535`) |
| Hệ thống | `INSTANCE_ID` | `1` | Mã node Snowflake (`0..1023`), khác nhau giữa các instance |
| Hệ thống | `DEBUG_MODE`, `VERBOSE_MODE` | `false`, `false` | `VERBOSE_MODE=true` bật log SQL của Hibernate |
| Database | `DATABASE_URL` | `jdbc:postgresql://localhost:5432` | URL JDBC chưa kèm tên database |
| Database | `DATABASE_NAME` | `busbooking` | Tên database |
| Database | `DATABASE_USERNAME`, `DATABASE_PASSWORD` | `postgres`, `123` | Tài khoản kết nối PostgreSQL |
| Database | `DATABASE_SCHEMA_MODE` | `validate` | Giá trị `hibernate.hbm2ddl.auto`: `none`, `validate`, `update`, `create`, `create-drop`. Chỉ `validate` chạy Flyway migration; các chế độ khác để Hibernate tự quản lý schema |
| Database | `DATABASE_INSTALL_EXTENSIONS` | `true` | `true`: tự chạy `CREATE EXTENSION IF NOT EXISTS unaccent`; `false`: chỉ kiểm tra |
| Redis | `REDIS_URL` | `""` | Nếu có giá trị (ví dụ `redis://:pass@host:6379/0`) sẽ ưu tiên dùng thay cho `REDIS_HOST`/`REDIS_PORT` |
| Redis | `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Địa chỉ Redis khi `REDIS_URL` rỗng |
| Auth | `JWT_SECRET` | *(bắt buộc)* | Khóa Base64 tối thiểu 32 byte |
| Auth | `JWT_ISSUER`, `JWT_TTL_SECONDS` | `busbooking`, `3600` | Issuer và thời hạn JWT (giây) |
| Auth | `EMAIL_OTP_SECRET` | *(bắt buộc)* | Khóa Base64 tối thiểu 32 byte, độc lập với `JWT_SECRET` |
| Auth | `PASSWORD_HASH_ITERATIONS` | `210000` | Số vòng lặp PBKDF2-HMAC-SHA256 |
| Bootstrap | `BOOTSTRAP_SUPER_ADMIN_EMAIL` | `""` | Nếu đặt và DB chưa có `SUPER_ADMIN`, tự tạo tài khoản `SUPER_ADMIN` đã xác minh email lúc khởi động |
| Bootstrap | `BOOTSTRAP_SUPER_ADMIN_PASSWORD` | `""` | Mật khẩu từ 8 đến 128 ký tự cho tài khoản quản trị được tạo lúc khởi động |
| Bootstrap | `BOOTSTRAP_SUPER_ADMIN_FULL_NAME`, `BOOTSTRAP_SUPER_ADMIN_PHONE` | `Super Admin`, `0900000000` | Họ tên và số điện thoại Việt Nam |
| PSP | `PSP_STUB_ENABLED` | `true` | `true`: PSP giả lập chạy trong tiến trình backend; `false`: gọi PSP Enrique (`tools/fake_psp.py`) qua HTTP |
| PSP | `PSP_BASE_URL` | `http://localhost:9090` | Địa chỉ PSP Enrique, chỉ dùng khi `PSP_STUB_ENABLED=false` |

### Các biến tinh chỉnh tùy chọn

| Nhóm | Biến và giá trị mặc định |
|---|---|
| HikariCP Pool | `DATABASE_POOL_MINIMUM_IDLE=2`, `DATABASE_POOL_MAXIMUM_SIZE=16`, `DATABASE_CONNECTION_TIMEOUT_MS=10000`, `DATABASE_VALIDATION_TIMEOUT_MS=5000`, `DATABASE_IDLE_TIMEOUT_MS=600000`, `DATABASE_MAX_LIFETIME_MS=1800000` |
| Jedis Pool | `REDIS_CONNECTION_TIMEOUT_MS=5000`, `REDIS_SOCKET_TIMEOUT_MS=5000`, `REDIS_POOL_MINIMUM_IDLE=4`, `REDIS_POOL_MAXIMUM_IDLE=16`, `REDIS_POOL_MAXIMUM_TOTAL=16` |
| Trip Cache | `TRIP_CACHE_ENABLED=true`, `SEARCH_ID_MEM_CACHE_ENABLED=true`, `TRIP_CACHE_TTL_SECONDS=60`, `TRIP_CACHE_LEASE_TTL_MS=2000`, `TRIP_CACHE_WAIT_TIMEOUT_MS=10000`, `TRIP_CACHE_WAIT_POLL_MS=50`, `TRIP_CACHE_FLUSH_WINDOW_MS=500`, `TRIP_CACHE_FLUSH_BATCH_SIZE=1000`, `TRIP_CACHE_PREMIUM_SPIN_MS=500` |
| Ghế và giữ chỗ | `MIN_SELLABLE_SEATS=1`, `MAX_SEATS_PER_BOOKING=6`, `DEFAULT_BOOKING_CUTOFF_MINUTES=15`, `MIN_BOOKING_CUTOFF_MINUTES=10`, `PAYMENT_HOLD_TTL_SECONDS=900` |
| Xác minh email | `VERIFICATION_CODE_TTL_SECONDS=600`, `VERIFICATION_MAX_ATTEMPTS=5`, `VERIFICATION_RESEND_COOLDOWN_SECONDS=60` |

Bật `SMTP_ENABLED` để gửi OTP qua SMTP. `HOLD_SWEEP_INTERVAL_SECONDS` điều khiển quét lượt giữ (mặc định 30 giây), `REFUND_ISSUE_INTERVAL_MS` điều khiển phát lệnh hoàn (60.000 ms).

## 6.5. Build và khởi chạy backend

Mở PowerShell tại thư mục gốc `phase2-bus-booking/`.

**Bước 1.** Build fat JAR bằng Maven:

```powershell
mvn -DskipTests clean package
```

Maven Shade Plugin đóng gói toàn bộ dependency vào `target\busbooking-1.0-SNAPSHOT.jar` (dùng file này để chạy; không chạy `original-busbooking-1.0-SNAPSHOT.jar`).

**Bước 2.** Khai báo biến môi trường cho phiên PowerShell:

```powershell
$env:SERVER_PORT = "8080"
$env:INSTANCE_ID = "1"
$env:DATABASE_URL = "jdbc:postgresql://localhost:5432"
$env:DATABASE_NAME = "busbooking"
$env:DATABASE_USERNAME = "postgres"
$env:DATABASE_PASSWORD = "123"
$env:REDIS_HOST = "localhost"
$env:REDIS_PORT = "6379"
$env:TRIP_CACHE_ENABLED = "true"

# Sinh ba khóa độc lập và giữ lại cho các lần khởi động sau
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$jwtBytes = New-Object byte[] 32
$otpBytes = New-Object byte[] 32
$rng.GetBytes($jwtBytes)
$rng.GetBytes($otpBytes)
$env:JWT_SECRET = [Convert]::ToBase64String($jwtBytes)
$env:EMAIL_OTP_SECRET = [Convert]::ToBase64String($otpBytes)
$rng.GetBytes($otpBytes)
$env:PSP_WEBHOOK_SECRET = [Convert]::ToBase64String($otpBytes)
$rng.Dispose()

# Tùy chọn: tạo tài khoản SUPER_ADMIN đầu tiên cho DB mới
$env:BOOTSTRAP_SUPER_ADMIN_EMAIL = "superadmin@example.com"
$env:BOOTSTRAP_SUPER_ADMIN_PASSWORD = "ChangeMe123!"
$env:BOOTSTRAP_SUPER_ADMIN_FULL_NAME = "Super Admin"
$env:BOOTSTRAP_SUPER_ADMIN_PHONE = "0900000000"
```

**Bước 3.** Khởi chạy server:

```powershell
java -jar target\busbooking-1.0-SNAPSHOT.jar
```

Khi khởi động thành công, console in:

```text
[system] Janitor v1.0.0 - Starting services and subsystems...
[system] Loading configurations...
[system] Javalin server bind port is: 8080
[system] Starting services...
[system] Trip cache is ON
[system] Created the first SUPER_ADMIN: superadmin@example.com
[system] Ready! Subsystem and services started in ...ms
```

Khi khởi động, ứng dụng bỏ qua các biến `BOOTSTRAP_SUPER_ADMIN_*` nếu đã có `SUPER_ADMIN`. Nếu chưa có và đã cấu hình đủ thông tin hợp lệ, ứng dụng tạo tài khoản quản trị với `emailVerified = true` để đăng nhập ngay. Nếu email cấu hình đã thuộc về tài khoản khác, ứng dụng dừng khởi động để tránh cấp nhầm quyền.

Khi chạy từ IDE (IntelliJ / VS Code), đặt các biến môi trường tương tự trong Run Configuration với main class `dev.busbooking.Main`.

## 6.6. Kiểm tra sau khi khởi chạy

| Thành phần | URL |
|---|---|
| Health check | `http://localhost:8080/api/health` |
| Base API | `http://localhost:8080/api` |

Kiểm tra nhanh bằng PowerShell:

```powershell
Invoke-RestMethod http://localhost:8080/api/health
```

**Luồng kiểm tra chức năng cơ bản:**

1. `POST /api/auth/register` - đăng ký email thử nghiệm.
2. Đọc mã OTP 6 chữ số in ra cửa sổ console backend (`[FAKE MAIL] Verification code for ...`) và gọi `POST /api/auth/verify-email` (`204`).
3. `POST /api/auth/login` - lấy Bearer JWT.
4. `GET /api/auth/me`, `GET /api/locations`, `GET /api/trips` - kiểm tra xác thực và tra cứu công khai.
5. Dùng tài khoản `SUPER_ADMIN` (hoặc `ADMIN`) tạo `Location`, `Operator`, `Vehicle`, `Route`, `Trip`.
6. Gọi `POST /api/v2/bookings` để giữ ghế. PSP gửi kết quả tới `POST /api/payments/callback`. Gọi `DELETE /api/bookings/{bookingId}` để hủy trước hạn chốt.

**Thanh toán qua PSP Enrique (tùy chọn).** Mặc định backend dùng PSP giả lập trong tiến trình, `paymentUrl` trả về không mở được. Để thử luồng thanh toán trên trình duyệt, chạy PSP Enrique (PSP giả lập nhưng hoạt động như PSP thật qua HTTP và webhook có chữ ký, không xử lý tiền thật) với cùng `PSP_WEBHOOK_SECRET` của backend, rồi khởi động backend với `PSP_STUB_ENABLED=false`:

```powershell
python tools\fake_psp.py --backend http://localhost:8080 serve --proper-pay
```

Mở `paymentUrl` trong phản hồi giữ ghế và bấm PAY; PSP gửi callback có chữ ký tới backend. Endpoint và tham số của PSP được mô tả trong [`../tools/README.md`](../tools/README.md).

Khi chạy các file mẫu trong `requests/*.http`, đổi `@baseUrl` sang `http://localhost:8080` và thay các ID mẫu bằng Snowflake ID thật trả về từ API.

## 6.7. Kiểm thử và benchmark

```powershell
# Chạy unit test Maven
mvn test

# Build fat JAR
mvn -DskipTests clean package
```

Hướng dẫn chạy kiểm thử tải bằng Locust trên Kaggle CPU (dùng `target\busbooking-1.0-SNAPSHOT.jar`, Java 25, PostgreSQL 15.10 và Redis 8.4) nằm tại [`../load-tests/scripts/load_testing.md`](../load-tests/scripts/load_testing.md); kết quả đã đo nằm tại [`../load-tests/README.md`](../load-tests/README.md).

## 6.8. Xử lý lỗi thường gặp

| Hiện tượng | Nguyên nhân và cách xử lý |
|---|---|
| `This artifact is corrupted; it should have been built with Java 25!!` | Đang chạy bằng JVM cũ hơn bản 24. Kiểm tra `java -version` và đổi `JAVA_HOME`/`PATH` sang JDK 25. |
| `JWT_SECRET` hoặc `EMAIL_OTP_SECRET` báo lỗi Base64 / độ dài | Chưa thiết lập biến hoặc khóa giải mã ngắn hơn 32 byte. Sinh lại bằng `RandomNumberGenerator` hoặc `openssl rand -base64 32`. |
| Lỗi PostgreSQL `database "busbooking/busbooking" does not exist` | Điền nhầm `/<tên_db>` vào cuối `DATABASE_URL`. Bỏ phần tên DB khỏi `DATABASE_URL` và truyền riêng qua `DATABASE_NAME`. |
| Flyway báo `Found non-empty schema(s) "public" but no schema history table` | Database được tạo trước đó bằng Hibernate `update`. Tạo database rỗng mới (hoặc xóa volume Docker) rồi khởi động lại với `DATABASE_SCHEMA_MODE=validate`. |
| Hibernate báo `Schema-validation: missing table/column` | Database chưa được migrate hoặc đang chạy chế độ khác `validate`. Kiểm tra bảng `flyway_schema_history` đã có `V18`. |
| `PostgreSQL extension unaccent is not installed` | `DATABASE_INSTALL_EXTENSIONS=false` hoặc user DB không có quyền cài extension. Chạy `CREATE EXTENSION unaccent;` bằng superuser PostgreSQL. |
| `Cannot connect to Redis service` | Redis chưa khởi động hoặc sai `REDIS_HOST`/`REDIS_PORT`/`REDIS_URL`. |
| Redis báo `ERR syntax error` hoặc `unknown command 'DELEX'` | Đang dùng Redis phiên bản nhỏ hơn 8.4. Chuyển sang image `redis:8.4` hoặc tắt tạm cache bằng `TRIP_CACHE_ENABLED=false`. |
| `INSTANCE_ID is required, between 0 and 1023` | Giá trị `INSTANCE_ID` nằm ngoài đoạn `0..1023`. |
| Không thấy email OTP | Mặc định mã nằm trong log backend với tiền tố `[FAKE MAIL]`. Khi bật SMTP, kiểm tra hộp thư và cấu hình SMTP. |
| HTTP 401 khi gọi API bảo vệ | Kiểm tra Bearer token và thời hạn đăng nhập. Với callback, kiểm tra chữ ký của body gốc. |
| `HTTP 503 Trip data is being rebuilt, try again` | Thời gian chờ cập nhật cache chuyến đã vượt `TRIP_CACHE_WAIT_TIMEOUT_MS` (mặc định 10 giây). Kiểm tra tải PostgreSQL và kết nối Redis 8.4. |
