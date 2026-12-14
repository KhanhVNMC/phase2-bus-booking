# 1. Tổng quan và yêu cầu hệ thống

## 1.1. Mục tiêu hệ thống

**BusBooking** là hệ thống backend phục vụ tra cứu chuyến xe khách và đặt vé qua REST API. Hệ thống tập trung vào các mục tiêu sau:

- Cho phép người dùng đăng ký tài khoản, xác minh email bằng mã OTP 6 chữ số và đăng nhập bằng JWT.
- Tra cứu địa điểm (hỗ trợ tìm tiếng Việt không dấu), tìm kiếm chuyến xe theo điểm đi, điểm đến, ngày khởi hành và xem chi tiết giá vé, tình trạng ghế.
- Với `OPEN_SEATING`, khách chọn số lượng ghế. Với `ASSIGNED_SEATING`, khách chọn ghế cụ thể. Khi đặt qua API v2, vé ở trạng thái `PAYMENT_HOLDING` trong lúc chờ thanh toán. Mỗi chuyến có hạn chót đặt và hủy vé.
- Khi nhiều khách cùng đặt hoặc hủy vé, hệ thống phải cập nhật số ghế trống sau mỗi giao dịch và không bán quá sức chứa của xe. Với chuyến cho chọn ghế, mỗi ghế chỉ được giữ hoặc bán cho một khách tại một thời điểm.
- Cho phép quản trị viên quản lý nhà xe, địa điểm, phương tiện (kèm sơ đồ ghế), tuyến đường, chuyến xe và tra cứu booking.
- Phân quyền theo vai trò (`USER`, `ADMIN`, `SUPER_ADMIN`) và kiểm tra quyền sở hữu trên từng booking.

## 1.2. Phạm vi hệ thống

### 1.2.1. Trong phạm vi

- Tài khoản và bảo mật: đăng ký, xác minh/gửi lại OTP email, đăng nhập JWT, xem/cập nhật hồ sơ, bootstrap tài khoản `SUPER_ADMIN` đầu tiên, phân quyền `USER` / `ADMIN` / `SUPER_ADMIN`.
- Tra cứu công khai: kiểm tra trạng thái hệ thống (`/api/health`), tìm địa điểm, tìm chuyến xe và xem chi tiết chuyến (kèm danh sách ghế trống/ghế đã đặt với chuyến chọn ghế).
- Đặt vé: giữ ghế qua `POST /api/v2/bookings` hoặc xác nhận trực tiếp qua `POST /api/bookings`. Khách xem lịch sử và hủy trước giờ chốt.
- Quản trị danh mục: xem, tạo và cập nhật nhà xe, địa điểm, phương tiện (có tùy chọn sơ đồ ghế `seatLabels`), tuyến đường cùng các ràng buộc trạng thái.
- Quản trị vận hành: xem, tạo, cập nhật chuyến xe (hỗ trợ đổi phương tiện, khóa ghế không bán `maskedSeatNames`, đặt hạn chốt `bookingCutoffMinutes`), hủy chuyến kèm tự động xử lý booking liên quan và tra cứu booking toàn hệ thống.
- Quản lý vai trò: chỉ `SUPER_ADMIN` được nâng/hạ vai trò giữa `USER` và `ADMIN`.

### 1.2.2. Ngoài phạm vi

- Xử lý tiền thật qua nhà cung cấp thanh toán bên ngoài.
- Ứng dụng frontend/mobile hoàn chỉnh.
- Hệ thống nhân viên nhà xe riêng (`STAFF`), đánh giá, khuyến mãi, trò chuyện và thông báo thời gian thực.
- Xóa vật lý dữ liệu nền tảng (nhà xe, địa điểm, phương tiện, tuyến đường, chuyến xe) và API quản trị danh sách hoặc khóa/mở tài khoản người dùng.
- Giới hạn tần suất HTTP theo địa chỉ IP.

## 1.3. Tác nhân (Actors)

| Actor | Phạm vi sử dụng |
|---|---|
| **Khách (Guest)** | Kiểm tra `/api/health`, xem địa điểm, tìm kiếm và xem chi tiết chuyến xe, đăng ký, xác minh/gửi lại OTP, đăng nhập. Đây là trạng thái chưa đăng nhập, không phải role lưu trong database. |
| **USER** | Các chức năng công khai; xem/cập nhật hồ sơ; tạo booking, xem lịch sử, xem chi tiết và hủy booking của chính mình. |
| **ADMIN** | Quyền của tài khoản đã đăng nhập cùng toàn bộ API quản trị nhà xe, địa điểm, phương tiện, tuyến đường, chuyến xe, tra cứu booking toàn hệ thống và xem/hủy booking của người dùng khác. Không có quyền đổi role. |
| **SUPER_ADMIN** | Toàn bộ quyền của `ADMIN` và quyền nâng/hạ vai trò giữa `USER` và `ADMIN`. |

Đăng ký công khai luôn tạo tài khoản `USER`. Tài khoản `SUPER_ADMIN` đầu tiên được khởi tạo khi ứng dụng khởi động nếu cấu hình `BOOTSTRAP_SUPER_ADMIN_EMAIL` và database chưa có `SUPER_ADMIN` nào.

## 1.4. Yêu cầu chức năng

Các mã **FR** mô tả khả năng nghiệp vụ, không tương ứng một-một với số endpoint API.

### 1.4.1. Tài khoản, xác thực và phân quyền

**FR-01 - Đăng ký tài khoản.** Người dùng cung cấp họ tên, email, số điện thoại và mật khẩu. Hệ thống kiểm tra dữ liệu hợp lệ và email chưa tồn tại; tài khoản mới có vai trò `USER`, trạng thái `ACTIVE` và chưa xác minh email.

**FR-02 - Xác minh email bằng OTP.** Sau đăng ký, hệ thống sinh mã OTP 6 chữ số, lưu mã băm HMAC trên Redis và gửi qua mailer. Người dùng gửi email kèm mã OTP để kích hoạt tài khoản; vượt quá số lần thử sai sẽ hủy mã và yêu cầu xin mã mới.

**FR-03 - Gửi lại OTP.** Tài khoản chưa xác minh có thể yêu cầu mã mới sau khoảng thời gian chờ tối thiểu (mặc định 60 giây). Mã mới thay thế mã cũ và đặt lại bộ đếm thử sai; phản hồi trả về giống nhau cho email không tồn tại hoặc đã xác minh để tránh dò tài khoản.

**FR-04 - Đăng nhập và cấp JWT.** Chỉ tài khoản `ACTIVE` và đã xác minh email mới được cấp JWT HS256 để truy cập các endpoint cần xác thực.

**FR-05 - Xem và cập nhật hồ sơ.** Người dùng đã đăng nhập xem thông tin cá nhân và chỉ được sửa họ tên, số điện thoại. Không được tự sửa email, vai trò, trạng thái hay cờ xác minh email qua API hồ sơ.

**FR-06 - Kiểm soát truy cập.** Middleware xác thực kiểm tra JWT stateless cho các request gửi kèm `Authorization`. Các endpoint quản trị yêu cầu vai trò `ADMIN` hoặc `SUPER_ADMIN`; quyền sở hữu booking được kiểm tra trong tầng nghiệp vụ.

**FR-07 - Quản lý vai trò.** Chỉ `SUPER_ADMIN` đang `ACTIVE` (kiểm tra lại từ database) được nâng/hạ tài khoản khác giữa `USER` và `ADMIN`. Không thể thay đổi vai trò của một `SUPER_ADMIN`.

### 1.4.2. Địa điểm và tra cứu chuyến xe

**FR-08 - Tra cứu địa điểm công khai.** Khách truy cập lấy danh sách địa điểm và lọc theo từ khóa không phân biệt hoa thường hay dấu tiếng Việt trên tên, tỉnh/thành và địa chỉ.

**FR-09 - Tìm kiếm chuyến xe.** Khách truy cập lọc chuyến theo điểm đi, điểm đến và ngày khởi hành (theo múi giờ Việt Nam); tất cả bộ lọc đều tùy chọn.

**FR-10 - Xem chi tiết chuyến.** Trả về thông tin tuyến đường, phương tiện, nhà xe, giờ đi/đến, giá vé (VND), trạng thái, kiểu ghế (`OPEN_SEATING` hoặc `ASSIGNED_SEATING`), tổng số ghế mở bán, số ghế còn trống và danh sách ghế đã đặt (nếu chọn ghế).

### 1.4.3. Đặt vé, giữ chỗ và hủy vé

**FR-11 - Tạo booking giữ chỗ.** Tài khoản `USER` chọn số lượng hoặc tên ghế theo kiểu bán của chuyến. Nếu bỏ trống thông tin hành khách, hệ thống dùng hồ sơ người mua. Booking mới có trạng thái `PAYMENT_HOLDING`, API trả đường dẫn thanh toán `paymentUrl`.

**FR-12 - Đặt vé trực tiếp.** Khi bật `LEGACY_ENABLE_PHASE_1_API`, `POST /api/bookings` tạo vé `CONFIRMED` theo cách của Phase 1.

**FR-13 - Kiểm soát ghế đồng thời và giới hạn giữ chỗ.** Hệ thống đảm bảo không bán vượt số ghế trống hoặc bán trùng một ghế chỉ định khi có nhiều yêu cầu đồng thời. Mỗi người dùng chỉ được giữ tối đa một booking `PAYMENT_HOLDING` cùng lúc.

**FR-14 - Xem booking.** Người dùng xem lịch sử và chi tiết booking của chính mình. `ADMIN` và `SUPER_ADMIN` được tra cứu booking toàn hệ thống theo người dùng, chuyến xe hoặc trạng thái.

**FR-15 - Hủy booking.** Chủ vé hoặc quản trị viên có thể hủy trước giờ chốt. Hệ thống trả ghế ngay. Nếu đã thu tiền, hệ thống lập yêu cầu hoàn toàn bộ số tiền trong cùng giao dịch.

### 1.4.4. Quản trị danh mục và vận hành

**FR-16 - Quản lý địa điểm.** `ADMIN`/`SUPER_ADMIN` xem, tìm, tạo và cập nhật địa điểm; đảm bảo bộ ba `(name, province, address)` không trùng.

**FR-17 - Quản lý nhà xe.** `ADMIN`/`SUPER_ADMIN` xem, tìm, tạo và cập nhật nhà xe; không cho vô hiệu hóa nhà xe đang sở hữu phương tiện ở trạng thái `ACTIVE` hoặc `MAINTENANCE`.

**FR-18 - Quản lý phương tiện.** `ADMIN`/`SUPER_ADMIN` xem, tìm, tạo (có thể kèm sơ đồ nhãn ghế `seatLabels`) và cập nhật nhà xe/trạng thái phương tiện. Biển số, loại xe, sức chứa và sơ đồ ghế cố định sau khi tạo; không đổi nhà xe hoặc đưa xe khỏi `ACTIVE` khi xe còn chuyến `SCHEDULED`/`IN_PROGRESS`.

**FR-19 - Quản lý tuyến đường.** `ADMIN`/`SUPER_ADMIN` xem, tạo và cập nhật tuyến có hướng `(originId, destinationId)` với thời gian dự kiến. Điểm đầu/cuối bị khóa khi tuyến đã từng có chuyến; không cho chuyển sang `INACTIVE` khi còn chuyến đang chạy hoặc đã lên lịch.

**FR-20 - Quản lý chuyến xe.** `ADMIN`/`SUPER_ADMIN` xem, tạo, cập nhật (chỉ khi `SCHEDULED` và chưa khởi hành) và hủy chuyến (`SCHEDULED` hoặc `IN_PROGRESS`). Khi hủy chuyến, hệ thống tự động hủy giữ chỗ/booking liên quan và tạo yêu cầu hoàn tiền cho các booking đã thanh toán.

**FR-21 - Xử lý kết quả thanh toán.** Hệ thống kiểm tra chữ ký webhook của cổng thanh toán mô phỏng. Nếu thanh toán thành công khi lượt giữ còn hiệu lực, vé chuyển sang `CONFIRMED`. Nếu tiền đến sau khi lượt giữ hết hiệu lực, hệ thống lập yêu cầu hoàn tiền. Mỗi giao dịch chỉ được chốt một lần.

**FR-22 - Thu hồi ghế quá hạn.** Mặc định, cứ 30 giây hệ thống kiểm tra các lượt giữ. Lượt giữ quá 15 phút mà vẫn chờ thanh toán chuyển sang `ABANDONED_PAYMENT`. Khách khác có thể đặt lại ghế nếu chuyến còn mở bán.

**FR-23 - Cập nhật trạng thái chuyến.** Mặc định, mỗi phút hệ thống đối chiếu giờ hiện tại với lịch chạy. Chuyến chuyển từ `SCHEDULED` sang `IN_PROGRESS` khi đến giờ khởi hành và sang `COMPLETED` khi đến giờ kết thúc theo lịch.

## 1.5. Quy tắc nghiệp vụ (Business Rules)

| Mã | Quy tắc |
|---|---|
| **BR-01** | Email đăng ký và email nhà xe được trim, chuyển chữ thường, tối đa 100 ký tự và duy nhất. Mật khẩu dài 8-128 ký tự, lưu dạng băm PBKDF2-HMAC-SHA256. |
| **BR-02** | Chỉ tài khoản `ACTIVE` và đã xác minh email mới được đăng nhập. Tài khoản `SUPER_ADMIN` tạo từ cấu hình bootstrap mặc định đã xác minh email. |
| **BR-03** | OTP gồm 6 chữ số, hạn 10 phút, dùng một lần, tối đa 5 lần nhập sai và gửi lại cách nhau ít nhất 60 giây. Bản gốc OTP không lưu trong database hay Redis. |
| **BR-04** | Số điện thoại Việt Nam sau khi bỏ khoảng trắng, dấu chấm, dấu gạch ngang và đổi `+84` sang `0` phải gồm 10 hoặc 11 chữ số bắt đầu bằng `0`. |
| **BR-05** | Chỉ `SUPER_ADMIN` được đổi role `USER` <-> `ADMIN`. Tài khoản được nâng lên `ADMIN` phải `ACTIVE` và đã xác minh email; không được sửa role của `SUPER_ADMIN`. |
| **BR-06** | Phương tiện có sức chứa tối đa 128 ghế. Chỉ xe có `seatLabels` mới chạy được chuyến `ASSIGNED_SEATING`; xe không có sơ đồ ghế chỉ chạy `OPEN_SEATING`. |
| **BR-07** | Biển số, loại xe, sức chứa và `seatLabels` của phương tiện bất biến sau khi tạo. Không đổi nhà xe hoặc rời trạng thái `ACTIVE` khi xe đang có chuyến `SCHEDULED`/`IN_PROGRESS`. |
| **BR-08** | Tuyến đường có điểm đi khác điểm đến và cặp có hướng `(originId, destinationId)` duy nhất. Không sửa điểm đi/đến khi tuyến đã có chuyến; không đặt `INACTIVE` khi còn chuyến `SCHEDULED`/`IN_PROGRESS`. |
| **BR-09** | Booking chỉ tạo được cho chuyến `SCHEDULED`, trước hạn chốt `bookingCutoffMinutes` (mặc định 15 phút, tối thiểu 10 phút, tối đa 24 giờ trước giờ đi) và tối đa 6 ghế mỗi đơn (theo cấu hình). |
| **BR-10** | Mỗi tài khoản chỉ được có tối đa một booking ở trạng thái `PAYMENT_HOLDING` tại cùng một lúc. |
| **BR-11** | Booking giữ cố định `unitPrice` và `totalAmount` lúc đặt; đổi giá chuyến sau đó không làm đổi giá trị booking cũ. |
| **BR-12** | Hủy trước giờ chốt. Lượt giữ chuyển sang `ABANDONED_PAYMENT`. Vé đã xác nhận chuyển sang `CANCELLED` và được lập khoản hoàn nếu có giao dịch thu thành công. Hủy vé đã hủy trả `400`. |
| **BR-13** | Cập nhật chuyến chỉ áp dụng khi `SCHEDULED` và chưa khởi hành; `seatsType` và `bookingCutoffMinutes` bất biến. Đổi xe trên `ASSIGNED_SEATING` không được làm giảm tổng số ghế mở bán; đổi `totalSeats` trên `OPEN_SEATING` không được nhỏ hơn số ghế đã đặt. |
| **BR-14** | Hủy chuyến áp dụng cho chuyến `SCHEDULED` hoặc `IN_PROGRESS`: chuyển chuyến sang `CANCELLED`, bỏ các booking `PAYMENT_HOLDING` sang `ABANDONED_PAYMENT`, hủy các booking `CONFIRMED` sang `CANCELLED` và tạo bản ghi hoàn tiền cho từng đơn đã thanh toán. |
| **BR-15** | Tất cả ID thực thể là Snowflake 64-bit, trả về dạng chuỗi trong JSON để tránh sai số trên client JavaScript. |

## 1.6. Luồng nghiệp vụ chính (Business Flows)

### BF-01 - Đăng ký, xác minh email và đăng nhập

```mermaid
flowchart TD
    A["Nhập thông tin đăng ký"] --> B{"Dữ liệu hợp lệ, email chưa tồn tại?"}
    B -- Không --> X["Trả lỗi 400 hoặc 409"]
    B -- Có --> C["Tạo USER chưa xác minh"]
    C --> D["Lưu HMAC OTP vào Redis, gửi mã qua console hoặc SMTP"]
    D --> E["Nhập OTP hoặc yêu cầu gửi lại"]
    E --> F{"Số lần thử <= 5 và OTP khớp?"}
    F -- Không --> G["Trả 400 hoặc 429 (hủy mã nếu quá 5 lần)"]
    F -- Có --> H["Đánh dấu email đã xác minh, trả 204"]
    H --> I["Đăng nhập bằng email và mật khẩu"]
    I --> J{"Tài khoản ACTIVE và đã xác minh?"}
    J -- Không --> Y["Từ chối đăng nhập (401 hoặc 403)"]
    J -- Có --> K["Cấp JWT HS256"]
```

Nếu quá trình gửi OTP gặp lỗi, tài khoản và mã xác minh vẫn đã được lưu; người dùng có thể dùng chức năng gửi lại OTP sau khi hết thời gian chờ.

### BF-02 - Tìm kiếm chuyến xe

```mermaid
flowchart TD
    A(["Khách truy cập"]) --> B["Chọn điểm đi, điểm đến, ngày khởi hành"]
    B --> C["Gửi GET /api/trips"]
    C --> D["Truy vấn danh sách tripId khớp từ PostgreSQL"]
    D --> E["Đọc chi tiết chuyến qua Redis Trip Cache (miss thì nạp từ DB)"]
    E --> F["Xem danh sách chuyến phù hợp"]
    F --> G{"Xem chi tiết một chuyến?"}
    G -->|Có| H["Gửi GET /api/trips/{tripId}"]
    G -->|Không| I(["Kết thúc"])
    H --> I
```

### BF-03 - Tạo booking

```mermaid
flowchart TD
    A["Người dùng đã đăng nhập bằng JWT"] --> B["Chọn chuyến và nhập số vé hoặc danh sách ghế"]
    B --> C["Kiểm tra chuyến SCHEDULED và trước hạn cutoff"]
    C --> D{"Đủ ghế và chưa có hold khác?"}
    D -- Không --> E["Từ chối booking (409)"]
    D -- Có --> F["Giữ ghế và lưu booking trong cùng giao dịch"]
    F --> G{"Dùng API đặt vé Phase 1?"}
    G -- Có --> H["Trả 201 BookingResponse (CONFIRMED)"]
    G -- Không --> I["Ghi khoản thu chờ xử lý, trả 201 và paymentUrl"]
```

### BF-04 - Hủy booking

```mermaid
flowchart TD
    A(["Chủ booking / ADMIN / SUPER_ADMIN"]) --> B["Gửi DELETE /api/bookings/{bookingId}"]
    B --> C{"Có quyền hủy và trước hạn cutoff?"}
    C -- Không --> X["Trả 403 hoặc 409"]
    C -- Có --> D{"Trạng thái booking?"}
    D -- PAYMENT_HOLDING --> E["Đổi ABANDONED_PAYMENT và nhả ghế"]
    D -- CONFIRMED --> F["Đổi CANCELLED, nhả ghế và lập khoản hoàn nếu đã thu tiền"]
    D -- Khác --> Y["Vé đã hủy hoặc đã bỏ giữ, trả 400"]
    E --> G["Đưa tripId vào hàng đợi xóa cache, trả 200"]
    F --> G
```

### BF-05 - Quản trị chuyến xe

```mermaid
flowchart TD
    A(["ADMIN / SUPER_ADMIN"]) --> B{"Thao tác Trip"}
    B -->|Tạo mới| C["Kiểm tra Route/Vehicle ACTIVE, lịch, giá, sơ đồ ghế"]
    C --> D["Tạo Trip SCHEDULED, trả 201"]
    B -->|Cập nhật| E["Kiểm tra SCHEDULED, chưa khởi hành, sức chứa hợp lệ"]
    E --> F["Cập nhật Trip và xóa cache ngay, trả 200"]
    B -->|Hủy chuyến| G["Kiểm tra Trip SCHEDULED hoặc IN_PROGRESS"]
    G --> H["Transaction: Trip -> CANCELLED, bỏ hold, hủy vé đã xác nhận và ghi khoản hoàn"]
    H --> I["Xóa cache ngay, trả 200"]
```

## 1.7. Yêu cầu chất lượng

- Bảo mật: xác thực JWT HS256 stateless, băm mật khẩu PBKDF2-HMAC-SHA256 kèm so sánh giả chống timing attack, OTP lưu bằng HMAC-SHA256 trên Redis và đếm số lần thử nguyên tử trước khi so khớp.
- PostgreSQL giữ ghế trong giao dịch, giới hạn một lượt giữ mỗi người và chống hoàn trùng bằng khóa duy nhất `refunding_for_txn_id`.
- Hiệu năng đọc: dùng Redis Trip Cache với distributed lease để gom truy vấn rebuild khi cache miss, tránh đọc lặp trên PostgreSQL.
- Đo lường tải: bộ kịch bản và kết quả chạy Locust trên Kaggle CPU được lưu tại [`../load-tests/README.md`](../load-tests/README.md).
