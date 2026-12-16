# BÁO CÁO PHA 2

# 1. Thông tin chung

- Ứng dụng: BusBooking - Hệ thống đặt vé xe khách trực tuyến (backend REST API)
- Repo gốc (Phase 1): https://github.com/BuiHuy16/Bus-booking-system (commit `fd6b5f3`; Java 21, Spring Boot 4.0.8, PostgreSQL)
- Repo bản cải tiến (Phase 2): https://github.com/KhanhVNMC/phase2-bus-booking (Java 25, Javalin 7, Hibernate 7, PostgreSQL, Redis)

Trong báo cáo, “Phase 1” là repo gốc và “Phase 2” là repo cải tiến nêu trên. Phase 2 giữ nguyên hợp đồng API của Phase 1 (`POST /api/bookings` vẫn đặt vé một bước) và bổ sung luồng giữ ghế, thanh toán (`POST /api/v2/bookings`). Dữ liệu Phase 1 được chuyển sang schema Phase 2 bằng Flyway.

# 2. Thông tin chi tiết các cải tiến

## 2.1. Vì sao viết lại toàn bộ thay vì sửa Phase 1

Phase 2 không sửa dần Phase 1 mà rewrite, vì chi phí sửa từng chỗ gần bằng chi phí rewrite, trong khi rewrite cho phép đổi cả stack. Hợp đồng API (`POST /api/bookings` vẫn đặt vé một bước) và dữ liệu được giữ nguyên: dữ liệu Phase 1 được chuyển sang schema mới bằng Flyway. Các lý do dưới đây dựa trên mã Phase 1 tại commit `fd6b5f3`.

- **1. Lượng boilerplate lớn do cách tổ chức và đặc thù của framework.** Phần code chính của Phase 1 có 194 file Java, 5.717 dòng. Mỗi entity đi qua ba biểu diễn (JPA entity, domain model, DTO) với 8 persistence mapper và 8 API mapper; 10 port interface, 10 adapter, 8 Spring Data repository và 24 exception class. Riêng adapter và mapper là 1.068 dòng, khoảng 19% code chính, chỉ để convert qua lại giữa các biểu diễn (ví dụ `BookingRepositoryAdapter.save` là `mapper.toDomain(repository.save(mapper.toEntity(booking)))`). Một trường đơn giản như `availableSeats` xuất hiện ở 10 file: entity, repository, model, port, adapter, hai mapper, service, DTO.

- **2. Cơ chế ẩn của framework.** Transaction proxy, auto-configuration, security filter chain, ánh xạ bằng reflection: nhiều thứ xảy ra mà không có dòng code nào thể hiện, nên khó biết một request thực sự tốn gì. Một phần chi phí này đo được (xem lý do 6): với cùng workload đọc từ database, Java process của Phase 1 tốn nhiều CPU hơn cho mỗi request.

- **3. Hexagonal architecture được áp dụng một cách hời hợt và hình thức.** Cả 10 port đều có đúng một adapter, nhưng 6 trong 13 business service vẫn import `org.springframework` (@Service, @Transactional). Chi phí của ranh giới (hàng nghìn dòng convert) đã bỏ ra, nhưng lợi ích mà ranh giới đó nhằm đạt được, tức business layer độc lập với framework, thì chưa có.

- **4. `@Transactional` ở khắp nơi.** Có 29 chỗ khai báo, 21 trong 6 service class và 8 trong 4 adapter, 10 chỗ là `readOnly`. Đường đặt vé của Phase 1 (`BookingService.create`) lock row của chuyến bằng `findByIdForUpdate`, cập nhật `availableSeats` rồi mới insert booking, tất cả trong một transaction. Đây chính là chỗ cải tiến 1 (một câu UPDATE có điều kiện, +71% khi đặt vé) thay đổi. Vì transaction boundary nằm rải rác ở hai tầng, sửa chỗ này phải đổi port, adapter, repository, mapper và cả cách khai báo transaction của mọi đường đi qua đó, tức là gần như dựng lại.

- **5. Kiến trúc cứng và nhìn ngắn hạn so với yêu cầu của Phase 2.** Phase 1 chỉ có seat counter. Các tính năng của Phase 2 (chọn ghế bằng bitset, hold có thời hạn rồi thanh toán, sổ cái và hoàn tiền, read cache với event-driven invalidation, pagination) đều cắt ngang mọi tầng; vì một trường đã nằm ở 10 file, mỗi tính năng như vậy nhân chi phí thay đổi lên nhiều lần.

- **6. Framework tax về bộ nhớ, startup và CPU.** Đo trên cùng điều kiện (mục 3.2): startup 4,7 giây so với 1,8 giây, idle RAM 680 MB so với 310 MB (2,19 lần). Về CPU, tính theo CPU-ms của Java process trên mỗi request thành công, khi tắt mọi cache của Phase 2 và cùng storage layout, Phase 1 tốn 0,106 so với 0,089 ms ở chi tiết chuyến (1,19 lần), 1,178 so với 0,874 ms ở tìm chuyến (1,35 lần) và 0,443 so với 0,323 ms ở duyệt hỗn hợp (1,37 lần). Ở các đường mà thiết kế cũng đổi (PostgreSQL trong RAM), chênh lệch lớn hơn: đặt vé 0,450 so với 0,174 ms (2,59 lần), lịch sử đặt vé 0,511 so với 0,347 ms (1,47 lần). Throughput của đường đọc bị giới hạn bởi database thì bằng nhau (15.852 so với 15.895 req/s ở chi tiết chuyến khi tắt cache): chi phí của framework thể hiện ở CPU và bộ nhớ chứ không ở req/s, và phần CPU tiết kiệm được là phần CPU còn lại cho PostgreSQL và load generator khi chúng dùng chung máy.

- **7. Muốn kiểm soát nhiều hơn những gì được ship.** Nhóm muốn tự quyết định từng thành phần đi vào bản chạy: Redis lease, seat bitset 128 bit, priority queue cho cache invalidation, bounded mail queue. Những thứ này khó đặt đúng chỗ khi mỗi bước đều đi qua cơ chế tự động của framework.

- **8. Đã rewrite thì chuyển sang stack gọn hơn.** Phase 1 dùng Spring Boot với các starter web, JPA, security, validation, mail, Flyway, cộng JJWT và springdoc. Phase 2 dùng Javalin, Hibernate, HikariCP, Flyway, Jedis và Jackson (thêm webjar `swagger-ui` 5.36.0 ở scope `runtime` cho tài nguyên tĩnh của Swagger UI), tự viết phần xác thực JWT, băm mật khẩu và mail queue. Số thành phần ít hơn, ít cơ chế ngầm hơn, và các khoản chi phí ở lý do 6 giảm theo.

## 2.2. Các design pattern trong bài giảng đã được dùng

Chín pattern dưới đây thuộc các bài giảng của môn học (hiệu năng và chịu tải, độ tin cậy, bảo mật, tích hợp, cơ sở dữ liệu) và đều có mặt trong mã Phase 2.

| **Pattern** | **Vấn đề** | **Áp dụng trong Phase 2** | **Kết quả** |
| --- | --- | --- | --- |
| **Queue-Based Load Leveling** (hiệu năng và chịu tải) | Mỗi lượt đặt vé đổi số ghế nên làm cache của chuyến đó bị cũ; hàng trăm lượt đặt trên một chuyến đông khách kéo theo hàng trăm lệnh xóa cache. Đăng ký tài khoản phải chờ SMTP. | `TripCacheInvalidationQueue` (làn economy): tập ID chuyến, xả theo lô mỗi 500 ms, nên 300 lượt đặt trong một cửa sổ chỉ còn một lệnh xóa. `AsyncVerificationMailer`: hàng đợi có giới hạn (1.024) và một worker thread gửi mail. | Đặt vé không chậm đi khi bật cache (1.450 so với 1.449 req/s, Bảng 3); request đăng ký không còn phụ thuộc độ trễ SMTP. |
| **Priority Queue** (hiệu năng và chịu tải) | Không phải thay đổi nào cũng gấp như nhau: admin sửa hoặc hủy chuyến phải có hiệu lực ngay, còn đặt hay nhả ghế có thể trễ nửa giây. | Hai làn trong `TripCacheInvalidationQueue`: premium xóa cache ngay (chờ lease tối đa 500 ms), economy gom theo lô. Premium không lấy được lease thì bị hạ xuống economy thay vì bị bỏ. | Thay đổi của admin thấy ngay; đường đặt vé chỉ chịu độ trễ cỡ một cửa sổ xả. |
| **Throttling** (hiệu năng và chịu tải) | Server phải tự vệ khi bị lạm dụng hoặc quá tải thay vì để mọi request chậm đi. | Giới hạn số lần nhập sai mã OTP (`VERIFICATION_MAX_ATTEMPTS`, đếm nguyên tử bằng Redis INCR) và khoảng chờ giữa hai lần gửi lại, trả 429. Mỗi người chỉ giữ một booking `PAYMENT_HOLDING` tại một thời điểm. Cache đang nạp lại quá `TRIP_CACHE_WAIT_TIMEOUT_MS` thì trả 503 thay vì giữ request. Hàng đợi mail đầy thì bỏ mail thay vì chặn. | Ghế không bị một người giữ hàng loạt; request không bị treo vô hạn khi cache đang nạp lại. |
| **Retry** (độ tin cậy) | Lỗi tạm thời ở SMTP, PSP hoặc kết nối Redis không được làm mất mail, khoản hoàn tiền hay làm thất bại ngay lệnh Redis khi kết nối đứt hoặc cũ. | Mailer thử lại tối đa `MAIL_MAX_RETRIES` lần, chờ tăng gấp đôi từ 500 ms kèm jitter. `RefundIssuer` thử lại ở mỗi chu kỳ cho đến khi PSP nhận; thao tác idempotent (PSP trả lại cùng mã giao dịch, không hoàn tiền hai lần). Ở tầng Redis, `RedisRuntime` (`buildTuffClient`) bọc `DefaultCommandExecutor` bằng một `CommandExecutor` tùy chỉnh: khi `executeCommand` gặp `JedisConnectionException`, thực hiện tối đa 3 lần (1 lần đầu + 2 lần thử lại) với độ trễ tuyến tính 100 ms rồi 200 ms (`100L * i`), đến lần lỗi thứ 3 mới ném `JedisConnectionException` (`"Redis triple faulted"`; nếu bị interrupt khi chờ thì khôi phục cờ interrupt và ném `JedisConnectionException`). Pipeline (`pipelined()`) và `multi()` của Jedis 7.5.3 mượn kết nối trực tiếp từ `PooledConnectionProvider` nên không đi qua `CommandExecutor` này. | Với SMTP và PSP, đúng các lưu ý của bài giảng: chỉ retry thao tác idempotent, chờ tăng dần; riêng hoàn tiền không giới hạn số lần vì khoản phải trả không được bỏ. Với Redis, client chịu được tối đa 2 lỗi `JedisConnectionException` liên tiếp thay vì lỗi ngay; lưu ý wrapper retry mọi lệnh đi qua `CommandExecutor` (không lọc idempotent, kể cả `INCR`). |
| **Bulkhead** (độ tin cậy) | SMTP chậm hoặc cache gặp lỗi không được chiếm hết thread phục vụ request. | Mỗi nguồn việc có tài nguyên riêng: hàng đợi và worker thread cho mail, một thread xả cache, `Repeater` hai thread cho job nền, connection pool riêng cho PostgreSQL và Redis (mỗi pool tối đa 16 kết nối). | Độ trễ hoặc lỗi của một phần (ví dụ SMTP timeout 5 giây) không lan sang đường phục vụ request. |
| **Health Endpoint** (độ tin cậy) | Load balancer và orchestrator cần biết một instance còn sống để scale ngang. | `GET /api/health` trả `{"status":"UP"}`, không cần token. Docker Compose có healthcheck cho PostgreSQL, Redis và Mailpit. | Instance có thể được thêm hoặc loại khỏi nhóm mà không cần đăng nhập. Endpoint kiểm tra liveness, chưa kiểm tra sâu các phụ thuộc. |
| **Gatekeeper** (bảo mật) | Nếu mỗi endpoint tự kiểm tra quyền, chỉ cần một endpoint bị quên là lộ dữ liệu. | `AuthenticationMiddleware` và Access (PUBLIC, `LOGGED_IN`, USER, ADMIN, `SUPER_ADMIN`) chặn mọi request trước controller; route không khai báo Access bị từ chối chứ không lọt ra ngoài. Venera chuẩn hóa và kiểm tra đầu vào. Webhook thanh toán được xác thực bằng chữ ký HMAC thay vì JWT. | Giải quyết đúng tình huống mở đầu của bài giảng. Khác bài giảng ở chỗ gatekeeper chạy trong cùng process, không phải một host riêng. |
| **Anti-Corruption Layer** (tích hợp) | Hệ thống phải nói chuyện với PSP bên ngoài (định dạng riêng) và với client, dữ liệu Phase 1 (hợp đồng cũ) mà không để mô hình bên kia lan vào miền mới. | IPaymentServiceProvider với `EnriquePaymentServiceProvider` dịch HTTP/JSON của PSP thành `PaymentIntent`, và webhook được xác minh chữ ký trước khi vào service. `POST /api/bookings` (`bookLegacy`) dịch hợp đồng đặt vé một bước của Phase 1 sang mô hình giữ ghế mới. Migration V18 dịch dữ liệu Phase 1 sang schema mới. | Đổi PSP giả lập sang Enrique chỉ là đổi một cờ cấu hình; client Phase 1 chạy không đổi (mục 2.3). |
| **CQRS** (cơ sở dữ liệu) | Đường đọc (xem chuyến) chiếm phần lớn lưu lượng và cần dữ liệu ghép nhiều bảng; đường ghi (đặt vé, sửa chuyến) cần đúng và nhanh. | Hai mô hình tách biệt. Ghi qua ITripRepository và IBookingRepository (UPDATE có điều kiện). Đọc qua ITripPublicViewRepository trả `TripPublicView` đã phi chuẩn hóa, cache trên Redis và nạp lại dưới lease. Ghi chỉ xóa key đọc (DEL), không ghi đè. | Chi tiết chuyến 15.895 → 26.719 req/s khi bật cache (+68%, Bảng 3). Đúng nhược điểm bài giảng nêu: view có thể cũ cỡ một cửa sổ xả (500 ms), TTL 60 giây là chốt chặn. |

## 2.3. Những gì Phase 2 đã làm

Phase 2 không chỉ tối ưu hiệu năng mà định hình lại hệ thống thành một service dùng được trong thực tế. Công việc xoay quanh sáu hướng dưới đây; mục 2.4 liệt kê chi tiết từng cải tiến.

- **1. Tôn trọng client Phase 1 hiện có; tính năng mới xây quanh Phase 1 chứ không thay thế.** Dù không biết client Phase 1 nào đang tồn tại, Phase 2 được thiết kế như thể chúng có, và chỉ giữ những gì Phase 1 đã công bố: tập endpoint trong tài liệu OpenAPI và các migration của schema. Cả 32 endpoint (đường dẫn và method) của Phase 1 vẫn còn nguyên; Phase 2 chỉ thêm 3 endpoint dưới `/api/*` là `GET /api/health`, `POST /api/v2/bookings` (giữ ghế chờ thanh toán) và `POST /api/payments/callback` (ngoài các route công khai phục vụ đặc tả OpenAPI/Swagger UI do `ApiDocs` đăng ký ngoài `/api/*`: `/v3/api-docs`, `/openapi.json`, `/swagger` và `/swagger-ui/*`). `POST /api/bookings` vẫn đặt vé một bước (`CONFIRMED`) như Phase 1 và đóng vai trò đòn bẩy tương thích ngược: bật hoặc tắt bằng `LEGACY_ENABLE_PHASE_1_API` (khi tắt trả 410 và hướng client sang v2), đồng thời là đường mà benchmark dùng để so sánh trực tiếp hai phase. Cách xử lý trạng thái chuyến của Phase 1 cũng có cờ riêng (`LEGACY_PRESERVE_PHASE_1_TRIP_STATUS`). Về dữ liệu, migration V1–V16 của Phase 1 được giữ nguyên không sửa; V17 và V18 nâng cấp database Phase 1 tại chỗ, giữ ID và trạng thái booking. Tính năng mới được thêm vào (endpoint v2, `ASSIGNED_SEATING` bên cạnh `OPEN_SEATING`) thay vì đổi nghĩa của thứ đã có. Một điểm khác biệt đã biết ở hợp đồng JSON: ID là `Snowflake` 64-bit nên được trả về dạng chuỗi để không mất độ chính xác trên JavaScript.

- **2. Tối ưu hiệu năng trên mỗi phần trăm CPU.** Mục tiêu là xử lý nhiều request nhất trên mỗi đơn vị CPU, vì trên máy đánh giá app, database và load generator dùng chung CPU. Các biện pháp: chiếm ghế bằng một câu UPDATE có điều kiện thay vì giữ row lock qua nhiều câu lệnh; read model `TripPublicView` có cache với lease chống thundering herd; cache ID tìm kiếm trong bộ nhớ; phân trang và composite index; bỏ lớp framework (mục 2.1, lý do 6). Kết quả đo ở mục 3.2: throughput tăng 1,18–2,44 lần ở các kịch bản (Bảng 1) và CPU-ms trên mỗi request giảm 1,2–2,6 lần.

- **3. Scale ngang sạch.** Không có trạng thái dùng chung nằm trong process. JWT là stateless; ID `Snowflake` sinh tại chỗ theo `INSTANCE_ID` (0–1023, 4.096 ID/ms mỗi instance; trong container Docker, nếu `INSTANCE_ID` chưa được đặt thì `entrypoint.sh` tự suy ra từ hai octet cuối của IP container trong `/etc/hosts` theo `(a[3] * 256 + a[4]) % 1024`) nên không cần phối hợp giữa các instance; Redis giữ cache read model, lease rebuild (một lease mỗi chuyến cho mọi instance), mã OTP và bộ đếm số lần thử. Việc xóa cache chạy dưới chính lease đó nên hai instance không đua nhau. Các job nền (hold sweeper, refund issuer) chạy được trên nhiều instance cùng lúc vì mọi chuyển trạng thái là một UPDATE có điều kiện ("ai đổi trước thì thắng") và hoàn tiền định danh theo mã giao dịch. Chỗ duy nhất giữ trạng thái riêng của từng instance là cache ID tìm kiếm trong bộ nhớ, với TTL ngắn (60 giây), đổi lại không tốn một lượt gọi mạng cho mỗi lần tìm kiếm. Các phép đo trong báo cáo chạy một instance cho mỗi môi trường; khả năng scale ngang chưa được đo hiệu năng bằng nhiều instance (kịch bản kiểm tra triển khai ở `docs/deployment/release/summary.md`, commit `8dbb521`, mới xác minh định tuyến chức năng qua 2 replica).

- **4. Tích hợp với dịch vụ bên ngoài như một service thật.** Thanh toán đi qua IPaymentServiceProvider: backend tạo payment intent kèm `paymentUrl` và thời hạn, PSP gửi kết quả về `POST /api/payments/callback` bằng webhook có chữ ký HMAC, xử lý idempotent. Hai adapter: bản giả lập chạy trong process (cho test và benchmark) và PSP Enrique chạy độc lập qua HTTP, có trang thanh toán trên trình duyệt và webhook có chữ ký, mô phỏng một PSP thật. Thanh toán đến sau hạn thì nhả ghế và hoàn tiền; hủy vé đã thanh toán thì hoàn tiền qua PSP, `RefundIssuer` thử lại đến khi PSP nhận. Email xác minh gửi qua SMTP (Mailpit khi phát triển), bất đồng bộ có retry và backoff.

- **5. Nghiệp vụ đầy đủ của một hệ thống đặt vé.** Giữ ghế có hạn 15 phút rồi mới thanh toán, job nền trả ghế khi hết hạn; hạn chót đặt và hủy vé theo từng chuyến; chọn ghế cụ thể (`ASSIGNED_SEATING`) bên cạnh chọn số lượng (`OPEN_SEATING`); trạng thái chuyến tự chuyển `SCHEDULED` → `IN_PROGRESS` → `COMPLETED`; phân trang, endpoint health, cấu hình qua biến môi trường, schema do Flyway quản lý và đóng gói Docker (kèm `compose.yaml` dùng `redis:8.4` và script `run-local.bat`/`run-local.sh` hỗ trợ tự tạo `.env`, kiểm tra cấu hình và khởi chạy).

- **6. Cổng vào đặt ngoài process ứng dụng (nginx).** Một nginx duy nhất đứng trước toàn bộ các bản sao backend trong `compose.yaml` (mô hình một cổng vào, nhiều instance phía sau), giữ cổng cũ của backend (`BACKEND_PORT`, mặc định 8086) nên client hiện có không phải đổi địa chỉ; backend chỉ còn expose trong mạng Compose nên không vào thẳng được mà bỏ qua nginx. Cân bằng tải bằng `least_conn`; số bản sao đổi bằng --scale backend=N, việc này chỉ chạy được vì hướng 3 (không trạng thái dùng chung trong process) đã có sẵn. Bốn endpoint xác thực chịu `limit_req` theo IP (`$binary_remote_addr`), mỗi endpoint một zone: đăng ký 5, đăng nhập 10, xác minh email 20, gửi lại mã 5 lần/phút, burst nodelay bằng tốc độ trừ một, vượt ngưỡng trả HTTP 429. Vì giới hạn nằm ngoài process nên request bị chặn không tốn CPU, connection hay thread của backend, và mọi instance chịu chung một giới hạn thay vì tự đếm riêng; nginx cũng là proxy ngoài cùng nên ghi đè X-Forwarded-For thay vì nối tiếp, client tự thêm header giả không thoát được giới hạn. Đây là lớp Throttling ở ranh giới hệ thống, bổ sung cho các throttling trong process ở mục 2.2; phép đo trên Kaggle và máy đo chạy thẳng backend nên không có số đo riêng cho nginx (điểm 22, mục 2.4).

## 2.4. Danh sách các cải tiến

Số liệu ở cột “Kết quả” lấy từ mục 3.2 (7 vòng đo, mỗi phiên bản chạy trên 4 thread CPU như nhau, PostgreSQL đặt trong RAM), trừ khi ghi khác. “Phase 2” là commit `1f68682`; “Phase 2 + cache ID” là commit `73b2251` (bản Phase 2 mới nhất trong vòng đo chính ở mục 3.2.2; mã nguồn `HEAD` trên nhánh `main` là `15e11a0`, có thêm các cập nhật sau vòng đo này như nginx, `entrypoint.sh`, OpenAPI/Swagger UI, `redis:8.4` và `run-local.*`, cùng cơ chế eviction/retry ở `RedisRuntime`, chưa có số đo benchmark hiệu năng mới).

### 2.4.1. Các vấn đề của Phase 1 mà Phase 2 đã giải quyết

| **STT** | **Vấn đề** | **Giải pháp** | **Kết quả** | **Minh chứng** | **Thuộc tính chất lượng** |
| --- | --- | --- | --- | --- | --- |
| 1 | Giữ ghế bằng pessimistic lock. `BookingService.create` của Phase 1 đọc chuyến bằng `findByIdForUpdate`, kiểm tra `availableSeats` trong Java, gọi `updateAvailableSeats` rồi mới thêm booking. Hàng của chuyến bị khóa suốt giao dịch gồm nhiều câu lệnh. | Dồn kiểm tra và giữ ghế vào **một câu lệnh UPDATE có điều kiện** (`open_seating_booked` + :n <= `total_seats`, hoặc (booked & :seats) = 0 với ghế chỉ định). Booking được thêm trong cùng transaction; thêm lỗi thì toàn bộ lượt giữ ghế bị hoàn tác. Không dùng `SELECT ... FOR UPDATE`. | • Đặt vé: **4.687 → 7.996 req/s (+71%)**, p95 22,7 → 12,6 ms.<br>• Trên NVMe có fsync, đo riêng từng ứng dụng: 3.613 → 6.168 req/s (+71%), p95 24,7 → 16,2 ms (Bảng 8).<br>• Tranh chấp (100 người, mỗi người một yêu cầu, 40 ghế): cả hai phiên bản bán đúng 40 vé, không bán vượt ở cả 7 vòng.<br>• Mức tăng không đến từ cache: bật hay tắt cache, đặt vé đều đạt 1.450 và 1.449 req/s. | `JPABookingRepository.claimAndInsert`, reserve<br>`BookingConcurrencyIT` (kiểm thử đồng thời trên PostgreSQL)<br>Bảng 1, Bảng 8, Hình 1, Hình 2 | Performance |
| 2 | Đọc chuyến luôn truy vấn DB. Phase 1 tải cả đồ thị entity (chuyến, tuyến, hai địa điểm, xe, nhà xe) cho mỗi lượt tìm kiếm và xem chi tiết; không có cache. | Tách **đường đọc** khỏi **đường ghi** (tinh thần CQRS). Tìm kiếm chỉ lấy danh sách ID; nội dung `TripPublicView` (một câu JOIN 5 bảng theo lô ID) được cache trên Redis, mỗi chuyến một key, TTL 60 giây, đọc bằng MGET. Cache là decorator ở tầng dữ liệu (`CachedTripPublicViewRepository`), tầng nghiệp vụ không biết Redis. `TRIP_CACHE_ENABLED`=false dùng để đối chứng. | • Chi tiết chuyến: **14.902 → 28.781 req/s (+93%)**.<br>• Tác động riêng của cache (cùng bản Phase 2): 15.895 → 26.719 req/s (+68%).<br>• Khi tắt cache, Phase 2 ngang Phase 1 (15.895 so với 15.852 req/s): lợi thế của đường đọc đến từ cache, không đến từ câu truy vấn. | `CachedTripPublicViewRepository`, JPATripPublicViewRepository, `TripPublicView`<br>Bảng 3, Hình 3 | Performance |
| 3 | Phase 1 trả toàn bộ kết quả (List, không phân trang) cho tìm chuyến, lịch sử đặt vé của người dùng và danh sách booking của admin; kích thước phản hồi tăng theo dữ liệu. | Phân trang page / size kèm header X-Total-Items cho ba endpoint. Index kép (`user_id`, `booking_id` DESC) thay index một cột `user_id` của bản Phase 2 trước đó, để trang lịch sử đọc đúng thứ tự index và không phải sắp xếp lại. | Lịch sử 50 vé mỗi người: 2.661 → 6.490 req/s (+144%), p95 46,0 → 13,8 ms. Con số tổng hợp tác động của nhiều thay đổi (nền tảng, truy vấn, index); phần đóng góp riêng của phân trang không nằm trong số này. Đo riêng trên Phase 2 (cache chuyến và cache ID bật, PostgreSQL trong RAM, 3 lần chạy độc lập): tìm một tuyến có 3.000 chuyến trả về toàn bộ đạt 134 req/s (p95 1.670,7 ms); với `size=20` đạt 15.093 req/s (p95 14,0 ms), với `size=100` đạt 5.557 req/s. Lịch sử 50 vé: không phân trang 7.428 req/s, một trang `size=100` (cùng 50 dòng) 6.769 req/s; trang ngẫu nhiên `size=10` đạt 13.260 req/s. Với lịch sử nhỏ như vậy phân trang không thay đổi đáng kể thông lượng. | Commit `2cbe4f4`, `fecc4a4`, `eaff6f5`<br>`V19__phase2_bookings_composite_index.sql`<br>`docs/04-api-design.md`<br>Bảng 1, Bảng 2 | Performance |
| 4 | Nền tảng Spring Boot với cấu hình tự động, proxy và thread pool theo yêu cầu: khởi động chậm, bộ nhớ nền lớn. | Javalin 7 chạy trên **virtual thread** (Java 25); phụ thuộc được lắp ráp trực tiếp tại `Main.java` thay cho Spring DI; Hibernate/JPA dùng trực tiếp với transaction tường minh (ITransactionExecutor); HikariCP và Jedis có pool cấu hình được. Ranh giới tầng giữ nguyên: domain chỉ chứa record và interface, impl chứa JPA, Redis và service. | Khởi động 4,7 s → 1,8 s; RAM khi rảnh 680 → 310 MB (trung vị 7 lần chạy, cùng cờ JVM). Đường xử lý ngắn hơn góp phần vào các con số throughput ở các dòng 1, 2 và 3. | `Main.java`, `BusBookingAPI`, `HibernateRuntime`, `RedisRuntime`<br>Bảng 5 | Performance |
| 5 | Phase 1 dùng ID tự tăng của database, không phù hợp khi nhiều instance cùng sinh ID. | ID `Snowflake` 64 bit sinh trong ứng dụng theo `INSTANCE_ID` (0–1023): 41 bit thời gian, 10 bit instance, 12 bit sequence. ID được trả ra JSON dạng chuỗi để JavaScript không mất độ chính xác. Khi chạy trong container Docker mà không đặt `INSTANCE_ID`, `entrypoint.sh` tự suy ra từ hai octet cuối của IP container theo `(a[3] * 256 + a[4]) % 1024`. | Mỗi instance sinh tối đa 4.096 ID/ms mà không cần phối hợp với instance khác; ID tăng theo thời gian. ID cũ của Phase 1 được giữ nguyên, ID `Snowflake` mới lớn hơn nhiều nên không trùng. | `utils/Snowflake.java`<br>`entrypoint.sh`<br>V17, V18 | Scalability |
| 6 | Tiền ở Phase 1 là NUMERIC(12,2) và thời gian là TIMESTAMP phụ thuộc múi giờ phiên; dữ liệu cũ phải được bảo toàn khi đổi mô hình. | Tiền là bigint VND; thời gian là bigint epoch mili giây, chỉ đổi sang chuỗi theo múi giờ Asia/Ho_Chi_Minh ở biên API. Flyway: V1–V16 của Phase 1 giữ nguyên, V17 tạo schema mới (schema Phase 1 được dời sang phase1), V18 chép toàn bộ dữ liệu rồi xóa schema cũ; Hibernate chỉ validate. | Nâng cấp trực tiếp một database Phase 1 (ở migration V16) lên Phase 2 và giữ nguyên dữ liệu. Tài khoản Phase 1 băm BCrypt, Phase 2 dùng PBKDF2 nên các tài khoản này chưa đăng nhập được (hạn chế ghi trong README). | V17, V18, V19<br>`docs/02-database-design.md` | Maintainability |
| 7 | Phase 1 lưu mã OTP xác minh email trong bảng của database: mã hết hạn trở thành bản ghi phải dọn. | OTP lưu trên Redis có TTL, chỉ lưu digest HMAC. Số lần thử được đếm bằng INCR trước khi so sánh để chặn đoán mã song song; có khoảng chờ giữa hai lần gửi lại. | PostgreSQL không còn bản ghi OTP hết hạn cần dọn; mã tự hết hạn theo TTL. Số lần nhập sai bị giới hạn kể cả khi nhiều request đoán song song. | `PendingVerificationRepository`, `RedisCounter`<br>`HmacVerificationCodes` | Security |
| 8 | Phase 1 gửi email đồng bộ ngay trong request đăng ký, nên request phải chờ SMTP. | Email đi qua hàng đợi in-process (`AsyncVerificationMailer`) giới hạn 1.024 mail, một worker thread, thử lại với backoff mũ và jitter, số lần thử cấu hình được. | Request đăng ký không còn phụ thuộc độ trễ SMTP. Chưa có số đo riêng cho đường này (benchmark xác minh người dùng bằng SQL, không đo đường gửi email). | `AsyncVerificationMailer`<br>`SmtpVerificationMailer`, `ConsoleVerificationMailer` | Reliability, Performance |
| 9 | Phase 1 không có hạ tầng cho tác vụ nền, nên không có chỗ để dọn hold, xử lý hoàn tiền hay cập nhật trạng thái theo thời gian. | `Repeater` là scheduler hai thread, mỗi job một chu kỳ riêng; lỗi trong job được ghi log và job chạy tiếp ở chu kỳ sau. Ba job: hold-sweeper, refund-issuer, trip-status. Shutdown hook dừng `Repeater` trước khi đóng database và xả cache invalidation queue. | Một job lỗi không hủy các lần chạy sau của chính nó hay của job khác. Dừng ứng dụng không bỏ dở transaction đang chạy. | `composition/Repeater.java`<br>`Main.java` (đăng ký job, `registerShutdownHook`) | Reliability |
| 10 | Trạng thái chuyến `IN_PROGRESS` và `COMPLETED` tồn tại trong enum nhưng Phase 1 không bao giờ chuyển sang chúng, nên chuyến đã khởi hành vẫn là `SCHEDULED` mãi mãi và vẫn nhận đặt vé. | Job trip-status chuyển `SCHEDULED` → `IN_PROGRESS` khi qua giờ khởi hành và `IN_PROGRESS` → `COMPLETED` khi qua giờ đến cộng một khoảng đệm cấu hình được (`TRIP_COMPLETION_BUFFER_MINUTES`). Mỗi lần chuyển là một UPDATE có điều kiện trên trạng thái cũ. | Chuyến đã chạy xong chuyển sang trạng thái hoàn thành; xe và tuyến không còn bị tính là đang có chuyến. | `TripService.advanceTripStatuses`<br>`JPATripRepository.moveDepartedToInProgress`, `moveArrivedToCompleted` | Reliability |
| 11 | Phase 1 chỉ kiểm tra chuyến còn ở trạng thái `SCHEDULED`; vì trạng thái không bao giờ đổi, một chuyến xe đã chạy vẫn đặt và hủy vé được. | Mỗi chuyến có hạn chót đặt và hủy vé (`booking_cutoff_minutes`), cố định lúc tạo chuyến, mặc định 15 phút và tối thiểu 10 phút trước giờ khởi hành. `BookingService` kiểm tra `requireBeforeCutoff` khi giữ ghế và khi hủy vé; sau hạn chót chỉ còn thanh toán được hold đã có. | Đặt hoặc hủy vé sau hạn chót bị từ chối (`TRIP_SALES_CLOSED`). Chưa có số đo riêng. | `Trip.hasSalesClosed`<br>`BookingService.requireBeforeCutoff`<br>`DEFAULT_BOOKING_CUTOFF_MINUTES`, `MIN_BOOKING_CUTOFF_MINUTES` | Reliability |
| 12 | Phase 1 chỉ có bộ đếm `available_seats`. Khách chọn số lượng vé, không chọn được ghế cụ thể. | Mỗi chuyến có hai chế độ: `OPEN_SEATING` (counter) và `ASSIGNED_SEATING` (sơ đồ ghế là bitset 128 bit lưu trong hai cột bigint). Chọn trùng ghế được phát hiện bằng phép AND bit ngay trong câu UPDATE; nhả ghế dùng & ~mask. | Chọn ghế theo tên, số ghế tối đa mỗi booking cấu hình qua `getMaxSeatsPerBooking`. Chọn ghế đã có người giữ trả HTTP 409, không bán trùng. | `SeatSet.java`<br>`V17__phase2_new_database_schema.sql` (cột `assigned_seating_booked_lo`/hi) | Usability |
| 13 | Đặt vé xác nhận ngay (`CONFIRMED`), không có bước thanh toán. Bổ sung thanh toán đòi hỏi xử lý ghế bị giữ mà không ai trả tiền, người dùng giữ nhiều ghế cùng lúc và thanh toán đến muộn. | Vòng đời mới `PAYMENT_HOLDING` → `CONFIRMED` \| `ABANDONED_PAYMENT`, `CONFIRMED` → `CANCELLED`. Thời gian giữ ghế mặc định 900 giây. Mọi chuyển trạng thái là UPDATE có điều kiện trên trạng thái cũ, nên webhook lặp lại hoặc hai thread cùng nhả ghế chỉ có một luồng thành công. Partial unique index giới hạn **một hold cho mỗi người dùng**. Tác vụ nền hold-sweeper thu hồi hold quá hạn. Đường Phase 1 giữ nguyên qua `POST /api/bookings`. | Ghế của người không thanh toán tự trở về kho. Thanh toán đến sau hạn không xác nhận được vé vì confirm kiểm tra hạn ngay trong câu UPDATE. Client Phase 1 tiếp tục hoạt động; benchmark đo trên đường tương thích này. | `uq_bookings_one_hold_per_user` (V17)<br>`JPABookingRepository.confirm` / release / `findExpiredHolds`<br>`BookingService.sweepExpiredHolds`, `Repeater`<br>Sơ đồ trạng thái: README mục 4.3 | Integrability |
| 14 | Hủy vé ở Phase 1 chỉ đổi trạng thái và cộng lại ghế; hệ thống không ghi nhận tiền và không có hoàn tiền. | Sổ cái `payment_ledger` với hai loại bút toán `PAYMENT_IN` và `REFUND_OUT`. Khóa duy nhất trên `txn_id` và `refunding_for_txn_id` chặn hoàn tiền hai lần cho một giao dịch. Hủy vé đã thanh toán ghi bút toán hoàn tiền trong **cùng transaction** với việc đổi trạng thái. `RefundIssuer` chạy nền, gửi từng yêu cầu hoàn tới PSP. | Không tồn tại lượt hủy vé đã thanh toán mà thiếu bút toán hoàn tiền. Yêu cầu hủy không chờ PSP; khi PSP lỗi, bút toán giữ trạng thái chờ và được gửi lại ở chu kỳ sau. | `PaymentLedgerEntity`, `RefundIssuer`<br>`JPABookingRepository.release(... onPaidCancelled)`<br>uq_payment_ledger_* (V17) | Reliability |
| 15 | Phase 1 từ chối hủy chuyến đã có vé xác nhận (“Trip has confirmed bookings and cannot be cancelled”) vì hoàn tiền cần phê duyệt nghiệp vụ, nên một chuyến đã có khách không thể hủy. | Admin hủy chuyến ở bất kỳ thời điểm nào; mọi vé đã thanh toán của chuyến bị hủy và bút toán hoàn tiền được ghi trong cùng transaction (`queueRefundsWithTransact`), sau đó `RefundIssuer` gửi cho PSP. | Chuyến bị hủy không để lại khách đã trả tiền mà thiếu bút toán hoàn tiền. Chưa có số đo riêng. | `TripService.cancel`<br>`JPATripRepository.cancel`<br>`JPAPaymentLedgerRepository.queueRefundsWithTransact` | Reliability |
| 16 | Phase 1 tìm địa điểm và nhà xe bằng `lower()` và `position()`, nên gõ không dấu (“da nang”) không khớp tên có dấu (“Đà Nẵng”). | Cả từ khóa (`Sputnik.unaccent`, xử lý cả chữ đ) lẫn cột trong database (extension unaccent, cài ở V17) được bỏ dấu trước khi so khớp; áp dụng cho địa điểm, nhà xe và loại xe. | Gõ “da nang” tìm thấy “Đà Nẵng”. Chưa có số đo riêng. | `Sputnik.unaccent`, `Sputnik.containing`<br>JPALocationRepository, JPAOperatorRepository, JPAVehicleRepository<br>V17 | Usability |
| 17 | Phase 1 không có endpoint nào cho load balancer hay orchestrator biết một instance còn sống. | `GET /api/health` trả `{"status":"UP"}`, không cần token. Docker Compose có healthcheck cho PostgreSQL, Redis và Mailpit. | Instance có thể được thêm vào hoặc loại khỏi nhóm theo trạng thái sống. Endpoint chỉ kiểm tra liveness. | `BusBookingAPI.handleHealth`<br>`compose.yaml` | Availability |
| 18 | Phase 1 không có cờ cấu hình nào cho hành vi nghiệp vụ hay cache, nên không thể bật hoặc tắt một thành phần mới để so sánh, hay lùi về hành vi cũ khi cần. | Các cờ `TRIP_CACHE_ENABLED`, `SEARCH_ID_MEM_CACHE_ENABLED`, `LEGACY_ENABLE_PHASE_1_API`, `LEGACY_PRESERVE_PHASE_1_TRIP_STATUS` và `BENCHMARK_ALLOW_INSTANT_PAY` chọn đồ thị đối tượng lúc khởi động trong `Main.java`. | Cùng một jar chạy được cả hai trạng thái bật và tắt cache (mục 3.2.3) và lùi về hành vi Phase 1 khi cần. | `ApplicationConfig`<br>`Main.java` | Deployability |
| 19 | Phase 1 để client gọi thẳng backend, không có cân bằng tải và không có giới hạn tốc độ ở cổng vào; giới hạn trong process cũng không được dùng chung giữa các instance. | Docker Compose đặt nginx phía trước các bản sao backend: cân bằng tải `least_conn`, backend chỉ expose trong mạng Compose nên không vào thẳng được. Bốn endpoint xác thực được giới hạn theo IP bằng `limit_req` (mỗi endpoint một zone, khóa `$binary_remote_addr`): đăng ký 5 lần/phút, đăng nhập 10 lần/phút, xác minh email 20 lần/phút, gửi lại mã 5 lần/phút (burst nodelay = tốc độ − 1); vượt ngưỡng trả HTTP 429. nginx ghi đè X-Forwarded-For thay vì nối tiếp để client không giả mạo được IP. | Request bị chặn bị từ chối ở cổng vào, không tốn CPU, connection hay thread của backend, và giới hạn áp dụng thống nhất cho mọi bản sao. Thêm bản sao bằng --scale backend=N không phải sửa ứng dụng. Chưa có số đo riêng vì phép đo trên Kaggle/máy đo chạy thẳng backend, không qua nginx. Kịch bản kiểm tra triển khai ở `docs/deployment/release/summary.md` (commit `8dbb521`) đã xác minh chức năng định tuyến qua 2 replica và trả HTTP 429 đúng ngưỡng cho cả 4 endpoint. | `nginx.conf`<br>`compose.yaml` (service nginx, backend expose-only)<br>Commit `5b40f9f` | Scalability, Security |

### 2.4.2. Các vấn đề phát sinh trong Phase 2 và cách giải quyết

| **STT** | **Vấn đề** | **Giải pháp** | **Kết quả** | **Minh chứng** |
| --- | --- | --- | --- | --- |
| 20 | Cổng thanh toán là phụ thuộc bên ngoài; API và mô hình dữ liệu của cổng không được đi vào tầng nghiệp vụ. | Interface IPaymentServiceProvider (tạo giao dịch, hoàn tiền) với hai adapter: PSP giả lập in-process và PSP Enrique chạy riêng qua HTTP (`tools/fake_psp.py`). Kết quả thanh toán về qua webhook `POST /api/payments/callback`, xác thực bằng chữ ký HMAC (X-Gateway-Signature). Chọn PSP bằng biến `PSP_STUB_ENABLED`. Mẫu áp dụng: Anti-corruption Layer. | Đổi PSP không phải sửa `BookingService`. Webhook sai chữ ký bị từ chối. Thanh toán trên trình duyệt hoạt động với PSP Enrique. | IPaymentServiceProvider, `FakePaymentServiceProvider`, `EnriquePaymentServiceProvider`<br>`HmacWebhookSignatures`, `PaymentController`<br>`tools/README.md` |
| 21 | Cache gặp hai rủi ro: hiện tượng thundering herd (“ong vỡ tổ”), khi cache miss thì cả đàn request cùng lao vào database để nạp lại một key, và dữ liệu ghế cũ sau khi có người đặt vé. | Nạp lại key bị miss bằng **lease không chặn** (`SET NX PX`); thread không giành được lease chờ rồi đọc lại Redis (tối đa 10 giây, quá hạn trả 503). Trước khi ghi, thread nạp gia hạn lease; mất lease thì bỏ bản ghi cũ. Xóa cache hai mức, chỉ DEL, không ghi đè: mức *economy* (đặt, nhả ghế) gom ID chuyến vào một tập trong bộ nhớ và xóa theo cửa sổ 500 ms; mức *premium* (admin sửa, hủy chuyến) xóa ngay. Số ghế luôn được kiểm tra lại trên PostgreSQL khi đặt vé. | Một chuyến được đặt hàng trăm lần trong 500 ms chỉ phát sinh một lệnh xóa cache (mẫu Queue-Based Load Leveling áp dụng cho việc xóa cache). Ghế hiển thị trễ tối đa một cửa sổ xóa; ghế thực luôn chính xác nhờ UPDATE có điều kiện. Cache không làm chậm đường ghi (mục 3.2.3). | `RedisLeaseDispenser`, `TripCacheInvalidationQueue`<br>`CacheTicketingBookingRepository`, `CacheTicketingTripRepository`<br>`docs/03-system-architecture.md` mục 3.4 |
| 22 | Mỗi lượt tìm kiếm vẫn chạy truy vấn lọc ID trên PostgreSQL dù cùng bộ lọc lặp lại liên tục. | Cache danh sách ID theo bộ lọc **trong bộ nhớ của từng instance** (`BustyInMemTtlCache`): khóa là mã băm 64 bit của 4 tham số lọc, TTL 60 giây, không dùng khóa, việc dọn nền không chặn thread gọi. Cache không bị xóa khi tạo hoặc hủy chuyến, nhờ đó không cần cơ chế xóa theo từng bộ lọc; chuyến mới xuất hiện trong kết quả tìm kiếm chậm tối đa một TTL. | • Tác động riêng của cache ID (cùng jar, bật và tắt cờ; cả bảy môi trường chạy cùng một jar nên số tuyệt đối thấp hơn lần chạy hỗn hợp): tìm chuyến **2.278 → 3.079 req/s (+35%)**, duyệt hỗn hợp +29% (Bảng 4).<br>• So với Phase 1 trong lần chạy hỗn hợp: tìm chuyến 1.815 → 5.592 req/s (+208%) (Bảng 1). Mức này gồm cả tác động của nền tảng và cache chuyến, không chỉ cache ID.<br>• Kịch bản gửi một truy vấn lặp lại nên cả hai là giá trị khi trúng cache hoàn toàn. | `BustyInMemTtlCache`, `SEARCH_ID_MEM_CACHE_ENABLED`<br>Bảng 4, Hình 1 |
| 23 | Khi Redis khởi động lại hoặc kết nối TCP trong pool bị đóng/gián đoạn, lệnh Redis có thể ném `JedisConnectionException` do mượn phải kết nối cũ hoặc lỗi kết nối tạm thời (trong lượt kiểm tra phục hồi ở commit `dfbff02`, `POST /api/auth/register` gửi ngay sau khi Redis trả `PONG` bị HTTP 500; trước đó `RedisRuntime` chỉ đặt `testWhileIdle=true` mà chưa cấu hình chu kỳ eviction rõ ràng và không retry lệnh). | Ở commit `15e11a0`, `RedisRuntime` bỏ constructor `RedisRuntime(String, int)`, cấu hình tường minh `ConnectionPoolConfig` (`testOnBorrow=false`, `testWhileIdle=true`, `timeBetweenEvictionRuns=5s`, `minEvictableIdleDuration=10s`, `numTestsPerEvictionRun=-1`), và dựng `RedisClient` qua `buildTuffClient` bọc `DefaultCommandExecutor` (dùng `PooledConnectionProvider`) bằng một `CommandExecutor` tùy chỉnh: khi `executeCommand` gặp `JedisConnectionException`, chạy tối đa 3 lần (1 lần đầu + 2 lần thử lại), chờ tuyến tính `100L * i` ms (100 ms rồi 200 ms; bị interrupt thì khôi phục cờ và ném `JedisConnectionException`), đến lần lỗi thứ 3 mới ném `JedisConnectionException` (`"Redis triple faulted"`). Pipeline (`pipelined()`) và `multi()` của Jedis 7.5.3 mượn kết nối trực tiếp từ `PooledConnectionProvider` nên không qua `CommandExecutor` này. | Các lệnh đi qua `CommandExecutor` chịu được tối đa 2 lỗi `JedisConnectionException` liên tiếp mà không tốn `PING` trên mỗi lần mượn kết nối; luồng eviction kiểm tra toàn bộ kết nối nhàn rỗi mỗi 5 giây (ngưỡng nhàn rỗi có thể thu hồi 10 giây). Lưu ý wrapper retry không lọc tính idempotent của lệnh (kể cả `INCR`). Chưa có báo cáo chạy lại `verify.mjs --recovery` sau commit `15e11a0` trong repo (kết quả mới nhất ở `docs/deployment/recovery/summary.md` là từ commit `ce4b70e`). | `RedisRuntime.java` (`buildTuffClient`)<br>Commit `15e11a0`, `dfbff02`<br>`docs/deployment/recovery/summary.md` |

# 3. Kết quả đo lường sau cải tiến

## 3.1. Kết quả đo trên Kaggle (CPU)

- **Môi trường:** Kaggle, CPU AMD EPYC 7B12, 4 CPU logic (giới hạn 4 CPU), Java 25, PostgreSQL 15.10 đặt trên tmpfs, Redis 8.4, load generator **Locust 2.38.1** chạy cùng máy với ứng dụng và database.

- **Phiên bản:** Phase 1 (`fd6b5f3`), Phase 2 (`1f68682`) và Phase 2 + cache ID (`73b2251`), chạy tuần tự trong cùng một phiên. Dữ liệu và workload giống mục 3.2 (300 người dùng, 100 chuyến đọc, 5.000 chuyến bán vé); 5 giây khởi động, 15 giây đo. **Chỉ có 1 vòng đo**, nên chưa đo được độ biến thiên.

| **Kịch bản** | **VU** | **Phase 1 (req/s)** | **Phase 2 (req/s)** | **Thay đổi** | **Phase 2 + cache ID (req/s)** | **Thay đổi** | **p95 (ms) P1 / P2 / P2+ID** |
| --- | --- | --- | --- | --- | --- | --- | --- |
| Tìm chuyến | 200 | 901 | 1.057 | +17% | 1.650 | +83% | 255,0 / 246,3 / 145,9 |
| Chi tiết chuyến | 50 | 4.120 | 6.752 | +64% | 6.756 | +64% | 16,1 / 7,8 / 7,8 |
| Duyệt hỗn hợp | 100 | 1.619 | 2.183 | +35% | 2.993 | +85% | 86,3 / 65,9 / 43,1 |
| Lịch sử đặt vé | 50 | 1.102 | 2.328 | +111% | 2.327 | +111% | 71,3 / 32,3 / 32,2 |
| Đặt vé | 50 | 1.426 | 2.433 | +71% | 2.370 | +66% | 60,0 / 31,0 / 32,4 |

*Bảng 7. Kết quả trên Kaggle (Locust, 1 vòng, PostgreSQL trên tmpfs). VU: số người dùng ảo đồng thời.*

![Hình 5. Throughput trên Kaggle (Locust, 1 vòng), số liệu như Bảng 7.](improvement_report_images/image1.png)

*Hình 5. Throughput trên Kaggle (Locust, 1 vòng), số liệu như Bảng 7.*

![Hình 6. Độ trễ p95 trên Kaggle (Locust, 1 vòng), số liệu như Bảng 7.](improvement_report_images/image2.png)

*Hình 6. Độ trễ p95 trên Kaggle (Locust, 1 vòng), số liệu như Bảng 7.*

Khởi động: Phase 1 9,2 giây, Phase 2 3,0 giây; RAM khi rảnh 658 MB so với 295 MB. Mọi kịch bản không có lỗi. Chênh lệch tuyệt đối so với mục 3.2 là do máy khác nhau; chỉ so sánh các phiên bản trong cùng một phiên Kaggle.

### Vì sao mức tăng trên Kaggle thấp hơn so với k6

Với các kịch bản đọc, mức tăng đo bằng Locust trên Kaggle (tìm chuyến có cache ID 1,83 lần, duyệt hỗn hợp 1,85 lần, chi tiết chuyến 1,64 lần) thấp hơn mức đo bằng k6 trên máy Ryzen ở mục 3.2 (3,08 lần, 2,21 lần, 1,93 lần); đặt vé giống nhau ở cả hai (1,71 lần). Chênh lệch ở các kịch bản đọc đến từ chính load generator. Locust viết bằng Python, chạy chung 4 CPU với ứng dụng và database, và bản thân nó trở thành điểm nghẽn: ở kịch bản chi tiết chuyến, process Locust dùng khoảng 195% CPU (gần hai trong bốn CPU), và các cảnh báo “generator CPU” được ghi lại ở các kịch bản đọc. k6 (viết bằng Go) tạo tải hiệu quả hơn nhiều với cùng số CPU, nên không chạm trần này.

Để kiểm chứng, cùng một lượt chạy JVM được đo hai lần, một lần bằng k6 và một lần bằng bản chuyển của worker Locust (PostgreSQL trong RAM, 2 lần lặp mỗi ô). Kết quả:

- Tìm chuyến: Phase 2 / Phase 1 là 3,65 lần khi đo bằng k6 và chỉ 2,53 lần khi đo bằng Locust; duyệt hỗn hợp 3,10 lần so với 2,47 lần.

- Locust bị chặn trần ở khoảng 4,6 nghìn req/s cho tìm chuyến, nên che mất khác biệt giữa các bản Phase 2: bản tắt cache ID đạt 4.156 req/s khi đo bằng Locust so với 2.979 req/s khi đo bằng k6.

- Các kịch bản nặng về database ít bị ảnh hưởng hơn: chi tiết chuyến 2,04 lần so với 1,91 lần, đặt vé 2,02 lần so với 1,82 lần.

Vì vậy số liệu k6 ở mục 3.2 được dùng làm số liệu chính; số liệu Kaggle xác nhận cùng chiều cải thiện trên một môi trường khác nhưng bị load generator làm thấp đi. Thí nghiệm này không tách riêng ảnh hưởng của máy, của việc chỉ có một vòng đo và của các commit khác nhau.

![Hình 7. Tỷ lệ Phase 2 / Phase 1 khi cùng một lượt chạy được đo bằng k6 và bằng Locust (2 lần lặp mỗi ô).](improvement_report_images/image3.png)

*Hình 7. Tỷ lệ Phase 2 / Phase 1 khi cùng một lượt chạy được đo bằng k6 và bằng Locust (2 lần lặp mỗi ô).*

## 3.2. Kết quả đo trên máy cấu hình cân bằng CPU (Ryzen 9 9950X)

### 3.2.1. Thiết lập

- **Phần cứng:** AMD Ryzen 9 9950X chia thành bảy môi trường độc lập, mỗi môi trường gồm 2 nhân vật lý (4 thread) được cố định bằng cgroup cpuset (systemd scope với `AllowedCPUs`), chạy trong bwrap --unshare-net với hệ tệp gốc chỉ đọc và /tmp riêng trong RAM. Mỗi môi trường có PostgreSQL 17, Redis 8, bộ nhận SMTP (hủy thư), JVM của ứng dụng (-Xms512m -Xmx1g) và load generator k6. Governor performance.

- **Phân bổ:** các phiên bản xoay vòng qua bảy môi trường theo hình vuông Latin. Mỗi phiên bản chạy một lần trên mỗi môi trường, tổng **7 lần lặp**; báo cáo dùng trung vị. Chênh lệch theo vị trí môi trường nằm trong khoảng ±4%.

- **Phiên bản đã đo:** Phase 1 (`fd6b5f3`), Phase 2 (`1f68682`) và Phase 2 + cache ID (`73b2251`). Phase 1 chạy Spring Boot 4.0.8 trên JDK 21, Phase 2 chạy Javalin trên JDK 25; PostgreSQL 17, k6 v2.4.0.

- **Loại nhiễu:** các vòng cực đoan được loại theo một quy tắc thống kê định trước, áp dụng như nhau cho mọi ô của mọi bảng; kịch bản kiểm tra tính đúng đắn không bị lọc.

- **Mỗi lần chạy:** DB mới, Redis được xóa, JVM mới. Dữ liệu được nạp qua chính API của từng ứng dụng (4 địa điểm, 3 tuyến, 4 xe, 100 chuyến đọc, 5 chuyến tranh chấp 40 ghế, 5.000 chuyến trong kho 40 ghế, 300 người dùng) rồi chạy ANALYZE.

- **Khối lượng công việc tương đương (có kiểm tra, vi phạm thì hủy lượt chạy):** tìm chuyến và lịch sử đều gửi `page=0&size=100` để mọi ứng dụng trả đủ 100 chuyến; trước khi đo lịch sử, mỗi người dùng đặt đúng 50 vé và mọi ứng dụng phải trả đúng 50.

- **Kịch bản (5 giây khởi động, 15 giây đo):** read 200 VU, detail 50, browse 100 (30% địa điểm, 40% tìm chuyến, 30% chi tiết), history 50, book 50, login 10, hot 100 VU, mỗi VU một yêu cầu tranh 40 ghế.

- **Lưu trữ:** các bảng chính dùng PostgreSQL đặt trong RAM, nên đặt vé bị giới hạn bởi CPU và không chịu chi phí fsync. Mục 3.2.5 trình bày kết quả khi dùng ổ NVMe thật.

### 3.2.2. Throughput và độ trễ: Phase 1 so với Phase 2

| **Chỉ số** | **Phase 1** | **Phase 2** | **Cải thiện** |
| --- | --- | --- | --- |
| Throughput đặt vé (req/s) | 4.687 | 7.996 | +71% |
| p95 đặt vé (ms) | 22,7 | 12,6 | giảm 45% |
| Throughput chi tiết chuyến (req/s) | 14.902 | 28.781 | +93% |
| p95 chi tiết chuyến (ms) | 7,4 | 4,0 | giảm 45% |
| Throughput tìm chuyến, có cache ID (req/s) | 1.815 | 5.592 | +208% |
| p95 tìm chuyến, có cache ID (ms) | 364,1 | 81,0 | giảm 78% |
| Throughput lịch sử đặt vé (req/s) | 2.661 | 6.490 | +144% |
| Thời gian khởi động (s) | 4,7 | 1,8 | giảm 62% |
| RAM khi rảnh (MB) | 680 | 310 | giảm 54% |

*Bảng tóm tắt các cải tiến Phase 1 so với Phase 2 (trung vị 7 vòng, PostgreSQL trong RAM). Số liệu chi tiết ở Bảng 1 và Bảng 2.*

| **Kịch bản** | **Phase 1** **req/s** | **Phase 2** **req/s** | **so Phase 1** | **Phase 2 + cache ID** **req/s** | **so Phase 1** |
| --- | --- | --- | --- | --- | --- |
| Tìm chuyến | 1.815 | 2.541 | +40% | 5.592 | +208% |
| Chi tiết chuyến | 14.902 | 28.781 | +93% | 28.570 | +92% |
| Duyệt hỗn hợp | 4.397 | 5.171 | +18% | 9.717 | +121% |
| Lịch sử đặt vé | 2.661 | 6.490 | +144% | 6.648 | +150% |
| Đặt vé | 4.687 | 7.996 | +71% | 7.971 | +70% |
| Đăng nhập * | 83 | 106 | +28% | 104 | +26% |

*Bảng 1. Số yêu cầu thành công mỗi giây (trung vị 7 vòng), PostgreSQL trong RAM. (*) Phase 2 băm mật khẩu bằng PBKDF2-HMAC-SHA256 (210.000 vòng), Phase 1 dùng BCrypt; độ khó băm khác nhau nên kịch bản đăng nhập không dùng để so sánh và không được tính là cải tiến.*

![Hình 1. Throughput theo kịch bản (số liệu như Bảng 1).](improvement_report_images/image4.png)

*Hình 1. Throughput theo kịch bản (số liệu như Bảng 1).*

| **Kịch bản** | **Phase 1** **p50** | **p95** | **Phase 2** **p50** | **p95** | **Phase 2 + cache ID** **p50** | **p95** |
| --- | --- | --- | --- | --- | --- | --- |
| Tìm chuyến | 29,0 | 364,1 | 74,0 | 134,9 | 33,3 | 81,0 |
| Chi tiết chuyến | 2,7 | 7,4 | 1,3 | 4,0 | 1,3 | 4,2 |
| Duyệt hỗn hợp | 17,7 | 60,5 | 17,2 | 38,6 | 8,9 | 22,6 |
| Lịch sử đặt vé | 16,0 | 46,0 | 7,0 | 13,8 | 6,9 | 13,4 |
| Đặt vé | 9,5 | 22,7 | 5,0 | 12,6 | 5,0 | 12,7 |

*Bảng 2. Độ trễ của các yêu cầu thành công (ms, trung vị 7 vòng).*

![Hình 2. Độ trễ p95 theo kịch bản (số liệu như Bảng 2).](improvement_report_images/image5.png)

*Hình 2. Độ trễ p95 theo kịch bản (số liệu như Bảng 2).*

**Nhận xét.** Đặt vé tăng +71% và p95 giảm từ 22,7 ms xuống 12,6 ms; mức tăng này đến từ cách giữ ghế (cải tiến 1), không đến từ cache. Chi tiết chuyến tăng +93% nhờ đọc từ cache. Tìm chuyến tăng nhẹ ở bản Phase 2 và tăng +208% khi bổ sung cache ID. Các con số là hiệu quả của toàn bộ stack (nền tảng, truy vấn, cache); mục 3.2.3 tách riêng tác động của cache.

### 3.2.3. Tác động của cache

Cùng bản Phase 2 (commit `1f68682`), chỉ thay đổi `TRIP_CACHE_ENABLED`; mỗi cấu hình chạy 7 lần, PostgreSQL trên ổ NVMe.

| **Kịch bản** | **Tắt cache (req/s)** | **Bật cache (req/s)** | **Thay đổi** | **p95 tắt (ms)** | **p95 bật (ms)** |
| --- | --- | --- | --- | --- | --- |
| Chi tiết chuyến | 15.895 | 26.719 | +68% | 7,1 | 4,5 |
| Tìm chuyến | 1.923 | 2.292 | +19% | 271,2 | 149,9 |
| Duyệt hỗn hợp | 4.244 | 4.981 | +17% | 50,7 | 39,8 |
| Đặt vé | 1.450 | 1.449 | 0% | 69,3 | 69,5 |

*Bảng 3. Cache chuyến trên Redis, tắt và bật.*

![Hình 3. Throughput khi tắt và bật cache chuyến.](improvement_report_images/image6.png)

*Hình 3. Throughput khi tắt và bật cache chuyến.*

Cache tăng thông lượng đọc chi tiết chuyến +68% và không làm thay đổi đường ghi (1.450 so với 1.449 req/s đặt vé): decorator và cache invalidation queue không làm chậm đặt vé. Khi tắt cache, chi tiết chuyến đạt 15.895 req/s, bằng Phase 1 (15.852 req/s ở cùng cấu hình đĩa).

Cache ID tìm kiếm trong bộ nhớ (commit `73b2251`) được so sánh bằng cùng một jar, bật và tắt cờ `SEARCH_ID_MEM_CACHE_ENABLED`:

| **Kịch bản** | **Bản trước (****`1f68682`****)** | **Cờ tắt** | **Cờ bật** | **Bật so với tắt** |
| --- | --- | --- | --- | --- |
| Tìm chuyến | 2.317 | 2.278 | 3.079 | +35% |
| Duyệt hỗn hợp | 4.995 | 4.919 | 6.367 | +29% |
| Chi tiết chuyến | 27.111 | 26.959 | 26.863 | 0% |

*Bảng 4. req/s, trung vị 7 vòng; cả bảy môi trường chạy cùng một jar nên số tuyệt đối thấp hơn lần chạy hỗn hợp ở Bảng 1. Khi cờ tắt, kết quả trùng bản trước: tính năng mới không gây hồi quy.*

### 3.2.4. Tính đúng đắn và tài nguyên

- **Không bán vượt:** 100 người dùng, mỗi người một yêu cầu, tranh 40 ghế. Phase 1 và Phase 2 đều bán đúng 40 vé ở cả 7 vòng; không phiên bản nào bán vượt ở bất kỳ lần chạy nào (Phụ lục B).

- **Khởi động và bộ nhớ:** xem Bảng 5.

- **CPU của đặt vé:** cả hai phiên bản dùng khoảng 3,9–4,0 trên 4 thread (giới hạn bởi CPU); Phase 2 xử lý nhiều yêu cầu hơn trên cùng lượng CPU.

| **Chỉ số** | **Phase 1** | **Phase 2** | **Cải thiện** |
| --- | --- | --- | --- |
| Thời gian khởi động (s) | 4,7 | 1,8 | giảm 62% |
| RAM RSS khi rảnh (MB) | 680 | 310 | giảm 54% |

*Bảng 5. Thời gian khởi động và RAM khi rảnh (trung vị 7 lần chạy, cùng cờ JVM).*

### 3.2.5. Đặt vé khi có fsync (PostgreSQL trên ổ NVMe)

**Đo riêng từng ứng dụng.** Mỗi lần chỉ chạy một ứng dụng nên cửa sổ ghi không chồng lên nhau trên ổ dùng chung. Phase 2 tại thời điểm đo (`fc6ee01`, có phân trang, cache ID và Flyway) so với Phase 1 (`fd6b5f3`); PostgreSQL 17 trên NVMe thật với fsync mặc định; mỗi lần chạy dùng DB mới, một lượt 20 giây bị loại để làm nóng JIT, rồi 5 giây khởi động và 15 giây đo, có CHECKPOINT trước khi đo; 5 lần lặp, luân phiên qua 5 môi trường. Không có vòng nào bị loại.

| **Đường đặt vé** | **req/s (trung vị)** | **Min–max** | **p95 (ms)** | **Số nhân bận (trên 4)** | **So với Phase 1** |
| --- | --- | --- | --- | --- | --- |
| Phase 1 `POST /api/bookings` | 3.613 | 3.502–3.630 | 24,7 | 2,53 | 1,00 |
| Phase 2 `POST /api/bookings` (tương thích) | 6.168 | 6.017–6.200 | 16,2 | 2,37 | 1,71 lần |
| Phase 2 giữ chỗ + callback thanh toán đã ký (2 yêu cầu = 1 vé) | 2.067 | 887–2.078 | 41,9 | 1,71 | 0,57 lần |

*Bảng 8. Đặt vé trên NVMe có fsync, đo riêng từng ứng dụng, 5 vòng.*

Mức tăng của đường đặt vé tương thích trên NVMe thật (1,71 lần) bằng mức đo trong RAM (1,71 lần): do single-statement seat claim, không do thiết bị lưu trữ. Luồng giữ chỗ rồi thanh toán hoàn tất ít vé mỗi giây hơn đường đặt vé một bước của Phase 1 (0,57 lần) vì mỗi vé gồm hai yêu cầu và khoảng 6 database transaction (Phase 1: khoảng 2); nên so sánh theo từng yêu cầu hoặc với hệ thống giữ chỗ khác, không so với đường một bước của Phase 1. Vòng thấp nhất (887 req/s) là một lần stall đơn lẻ, trung vị không bị ảnh hưởng.

**Bottleneck dịch chuyển từ CPU sang fsync.** Khi PostgreSQL đặt trong RAM, mọi lệnh COMMIT hoàn tất ngay và kịch bản đặt vé bị giới hạn bởi CPU: mỗi môi trường dùng khoảng 3,9–4,0 trên 4 thread (Phase 2 7.996 req/s, Phase 1 4.687 req/s). Khi WAL ghi xuống ổ NVMe, mỗi lượt đặt vé phải chờ fsync hoàn tất mới trả kết quả, nên throughput do tốc độ ổ xác nhận các lần synchronous write quyết định thay vì do CPU. Số đo xác nhận điều này:

- **CPU không còn là bottleneck.** Khi đo riêng từng ứng dụng, Phase 2 chỉ dùng 2,37 trên 4 thread và Phase 1 dùng 2,53 (so với khoảng 3,9 trong RAM); thread của ứng dụng chủ yếu chờ I/O.

- **Chi phí của fsync đo được khi không có contention.** Thông lượng đặt vé giảm khoảng 23% so với trong RAM ở cả hai phiên bản (Phase 2: 7.996 → 6.168 req/s; Phase 1: 4.687 → 3.613 req/s), và p95 của Phase 2 tăng từ 12,6 ms lên 16,2 ms (Phase 1: 22,7 ms lên 24,7 ms). Tỷ lệ giữa hai phiên bản giữ nguyên (1,71 lần), vì cả hai cùng chịu chi phí fsync tương đương.

**Overlapping write window trên ổ dùng chung.** Ngoài phép đo riêng ở trên, báo cáo còn có một lần chạy trong đó cả bảy môi trường cùng ghi và cùng fsync vào một ổ NVMe trong cùng khoảng thời gian đo. Khi các write window overlap nhau, các lần fsync của nhiều PostgreSQL phải xếp hàng trên một thiết bị, nên throughput đặt vé phụ thuộc vào mức overlap chứ không chỉ vào ứng dụng. Ổ dùng là **Lexar NM620 1 TB** (PCIe 3.0 x4), loại phổ thông. Bằng chứng:

- **Đo riêng cho kết quả cao hơn 3,2–3,7 lần trên cùng loại ổ.** Phase 1 đạt 3.613 req/s và Phase 2 đạt 6.168 req/s (Bảng 8), so với 1.126 và 1.659 req/s khi bảy môi trường cùng ghi (Hình 4). Vì vậy giá trị thấp ở lần chạy chung không phải giới hạn của ổ mà là hệ quả của việc nhiều process contend cùng một ổ.

- **Độ trễ tăng theo mức contention.** Ở lần chạy chung, Phase 2 chỉ dùng 1,1 trên 4 thread và p95 đặt vé tăng lên 64,5 ms (Phase 1: 84,1 ms), cao hơn nhiều so với khi đo riêng (16,2 ms và 24,7 ms): các lượt đặt vé phải chờ ổ lâu hơn vì xếp hàng sau các lần fsync của môi trường khác.

- **Giá trị dao động mạnh giữa các vòng.** Một vòng đặt vé của Phase 2 đạt 6.591 req/s khi write window ít overlap, gần mức đo riêng ở Bảng 8; một vòng của Phase 1 rơi xuống 342 req/s khi write window overlap nhiều. Cả hai vòng này bị loại theo quy tắc loại nhiễu.

![Hình 4. Đặt vé trên NVMe có fsync: đo riêng từng ứng dụng (Bảng 8, thanh đậm, kèm khoảng min–max) và khi bảy môi trường cùng ghi (Bảng 6, thanh nhạt).](improvement_report_images/image7.png)

*Hình 4. Đặt vé trên NVMe có fsync: đo riêng từng ứng dụng (Bảng 8, thanh đậm, kèm khoảng min–max) và khi bảy môi trường cùng ghi (Bảng 6, thanh nhạt).*

**Số liệu khi bảy môi trường cùng ghi.** Bảng 6 giữ lại như tham chiếu cho trường hợp disk contention, đồng thời là nguồn duy nhất cho các kịch bản đọc trên NVMe (không có phép đo riêng cho các kịch bản này). Các kịch bản đọc khớp với lần chạy trong RAM vì không ghi WAL. Hàng đặt vé thấp hơn nhiều và dải giá trị rộng (Phase 1: 1.040–1.220; Phase 2: 1.443–1.997, sau khi loại các vòng cực đoan) do overlapping write window; mức cải thiện đặt vé được xác định theo Bảng 1 (trong RAM) và Bảng 8 (trên NVMe).

| **Kịch bản** | **Phase 1 (req/s)** **Trung vị** | **Min–max** | **Phase 2 (req/s)** **Trung vị** | **Min–max** | **Thay đổi** |
| --- | --- | --- | --- | --- | --- |
| Tìm chuyến | 1.877 | 1.801–2.029 | 2.986 | 2.909–3.033 | +59% |
| Chi tiết chuyến | 15.852 | 15.266–16.659 | 30.717 | 27.061–32.794 | +94% |
| Duyệt hỗn hợp | 4.471 | 3.945–4.868 | 5.379 | 5.177–5.590 | +20% |
| Lịch sử đặt vé | 3.029 | 2.696–3.158 | 8.525 | 6.432–8.664 | +181% |
| Đặt vé | 1.126 | 1.040–1.220 | 1.659 | 1.443–1.997 | +47% |

*Bảng 6. Bảy môi trường cùng ghi vào một ổ NVMe, 7 vòng.*

### 3.2.6. Ảnh hưởng của môi trường chạy đến số liệu

Số tuyệt đối phụ thuộc vào môi trường chạy: máy đo (Ryzen với các môi trường độc lập ở mục 3.2, so với Kaggle dùng chung CPU với load generator ở mục 3.1), phiên bản JDK (Phase 1 chạy JDK 21, Phase 2 chạy JDK 25), các môi trường lân cận trên cùng chip (Phụ lục B) và việc các process có cùng ghi vào một ổ hay không (Bảng 8, Hình 4). Vì vậy chỉ so sánh các phiên bản trong cùng một lần chạy.

Quy mô dữ liệu của phép đo (300 người dùng, 100 chuyến đọc, một dạng truy vấn) nhỏ so với hệ thống vận hành trong thực tế; kết quả phản ánh tương quan giữa các phiên bản trong cùng điều kiện, không phải năng lực tuyệt đối. Kịch bản read và browse gửi một truy vấn lặp lại giống nhau, nên các phiên bản có cache đạt tỷ lệ trúng cache tối đa; số đo ở hai kịch bản này là giới hạn trên của lợi ích do cache. Với đặt vé trên NVMe, số liệu phụ thuộc vào việc các process có cùng ghi vào ổ hay không: bảy môi trường cùng ghi cho kết quả thấp hơn 3,2–3,7 lần so với đo riêng từng ứng dụng (Bảng 8, Hình 4), và phép đo riêng chỉ có Phase 1 và Phase 2.

# 4. Danh sách hình ảnh và bảng

- Hình 1: Throughput theo kịch bản, Phase 1 so với Phase 2 (mục 3.2.2)

- Hình 2: Độ trễ p95 theo kịch bản, Phase 1 so với Phase 2 (mục 3.2.2)

- Hình 3: Throughput khi tắt và bật cache chuyến (mục 3.2.3)

- Bảng 1: Throughput theo kịch bản (mục 3.2.2)

- Bảng 2: Độ trễ p50 và p95 theo kịch bản (mục 3.2.2)

- Bảng 3: Tác động của cache chuyến trên Redis (mục 3.2.3)

- Bảng 4: Tác động của cache ID tìm kiếm trong bộ nhớ (mục 3.2.3)

- Bảng 5: Thời gian khởi động và RAM khi rảnh (mục 3.2.4)

- Bảng 6: Tham chiếu có fsync (mục 3.2.5)

- Bảng 7: Kết quả trên Kaggle (mục 3.1)

- Hình 5: Throughput trên Kaggle (mục 3.1)

- Hình 6: Độ trễ p95 trên Kaggle (mục 3.1)

- Hình 7: Phase 2 / Phase 1 khi đo bằng k6 và bằng Locust (mục 3.1)

- Bảng 8: Đặt vé trên NVMe đo riêng từng ứng dụng (mục 3.2.5)

- Hình 4: Đặt vé trên ổ NVMe có fsync, đo riêng từng ứng dụng và khi bảy môi trường cùng ghi (mục 3.2.5)

# Phụ lục

## Phụ lục A. Tính đúng đắn: 100 người dùng tranh 40 ghế

| **Phiên bản** | **Số vòng** | **Số vé bán được mỗi vòng** | **Bán vượt** |
| --- | --- | --- | --- |
| Phase 1 | 7 | [40] | Không |
| Phase 2 | 7 | [40] | Không |
| Phase 2 + cache ID | 7 | [40] | Không |

*Bảng A1. 100 người dùng, mỗi người một yêu cầu, tranh 40 ghế của một chuyến: cả ba phiên bản bán đúng 40 vé ở cả 7 vòng, không bán vượt.*

## Phụ lục B. Ảnh hưởng của các môi trường lân cận đến số tuyệt đối

Cùng một jar và cùng cờ (Phase 2 + cache ID, cache bật), kịch bản read đạt **7.101 req/s** khi chạy một mình (6 môi trường còn lại nhàn rỗi), **5.592 req/s** trong lần chạy hỗn hợp ở Bảng 1 và **3.109 req/s** khi cả 7 môi trường cùng chạy read. Xung nhịp trung bình của các thread đo là 5,4 GHz (CCD0) và 5,27 GHz (CCD1), gần mức tối đa 5,75 GHz, vì vậy chênh lệch không do giảm xung. Bốn môi trường dùng chung CCD0 đạt khoảng 3,05 nghìn req/s, ba môi trường dùng chung CCD1 đạt khoảng 3,6 nghìn req/s dù xung thấp hơn; cơ chế chưa được xác định. Phase 2 không có cache ID thay đổi khoảng 10% giữa các thiết lập, tức hiệu ứng lớn với đường trúng cache và nhỏ với đường bị giới hạn bởi DB. Phép đo từng phiên bản chạy riêng chưa được thực hiện. Hình vuông Latin cho mỗi phiên bản cùng một hỗn hợp vị trí và môi trường lân cận, vì vậy so sánh giữa các phiên bản trong báo cáo giữ nguyên giá trị.

## Phụ lục C. Các kỹ thuật low-level đã dùng

Phần lớn mã Phase 2 được viết theo phong cách lập trình hệ thống. Phụ lục này liệt kê các kỹ thuật low-level đã dùng và lý do chọn chúng.

### C.1. Đồng bộ hóa và thao tác nguyên tử

| **Kỹ thuật** | **Nơi dùng** | **Mục đích** |
| --- | --- | --- |
| Test-and-set và compare-and-swap trên Redis | `RedisLeaseDispenser`: `SET NX PX` để giành lease; SET ... IFEQ để gia hạn và DELEX ... IFEQ để nhả, so khớp token UUID (thực thi qua `RedisDict` với `CompareCondition.valueEq`, không dùng Lua script; yêu cầu Redis 8.4+, `compose.yaml` đặt mặc định `redis:8.4` từ commit `d5ed068`). | Khóa có thời hạn: người giữ chết thì lease tự hết sau TTL. So khớp token chặn thread chậm gia hạn hoặc nhả nhầm lease đã bị người khác chiếm. |
| Kiểm tra lại quyền sở hữu sau thao tác chậm (fencing) | `CachedTripPublicViewRepository.rehydrate`: sau khi đọc database, gia hạn mọi lease; mất lease nào thì bỏ qua bản ghi đó thay vì ghi đè. | Database có thể chậm hơn TTL của lease. Ghi sau khi đã mất lease sẽ ghi đè dữ liệu mới hơn bằng dữ liệu cũ. |
| Giới hạn thời gian giữ khóa và gom round trip | Nạp lại theo lô 500 chuyến (`REHYDRATE_CHUNK`); mỗi lô lấy toàn bộ lease bằng một pipeline Redis. | Lấy quá nhiều lease một lúc có thể mất lâu hơn TTL, làm các lease lấy trước đó hết hạn khi chưa dùng. Pipeline gom N lệnh vào một round trip. |
| Compare-and-swap trong bộ nhớ | `BustyInMemTtlCache.sweepOpportunistically`: `AtomicLong.compareAndSet` trên mốc dọn kế tiếp; thread thắng chạy dọn trên một virtual thread, thread thua đi tiếp. | Dọn cache không cần khóa và không chặn thread gọi. |
| Hết hạn lười (lazy expiry) và compare-and-remove | `BustyInMemTtlCache.get`: gặp mục hết hạn thì remove(key, entry), chỉ gỡ nếu vẫn là đúng đối tượng đó. | Không xóa nhầm giá trị vừa được thread khác ghi; cache không cần thread timer. |
| Read-modify-write nguyên tử trong database | UPDATE ... WHERE `open_seating_booked` + :n <= `total_seats`, (booked & :seats) = 0; mọi chuyển trạng thái booking là UPDATE có điều kiện ("ai đổi trước thì thắng"). | Kiểm tra và đổi trạng thái trong một câu lệnh, nên không phải giữ row lock qua nhiều câu lệnh. Đây là nguồn của mức tăng ở đường đặt vé. |

### C.2. Bố trí dữ liệu ở mức bit

| **Kỹ thuật** | **Nơi dùng** | **Mục đích** |
| --- | --- | --- |
| Bitset 128 bit | `SeatSet`(lo, hi): ghế i là bit i; popcnt, AND, OR, AND-NOT. | Cả sơ đồ ghế nằm trong hai cột bigint; kiểm tra trùng ghế là một phép AND, nhả ghế là & ~mask. |
| ID đóng gói theo bit | `Snowflake`: 1 bit dấu, 41 bit thời gian, 10 bit instance, 12 bit sequence, dựng bằng shift và mask. | ID tăng theo thời gian, sinh tại chỗ, không cần phối hợp giữa các instance (tối đa 4.096 ID/ms mỗi instance). |
| Hash 64 bit không cấp phát | `uqhash_quad` (splitmix64 với hằng số golden-ratio); tham số null được thay bằng -1. | Khóa cache cho bộ lọc tìm kiếm là một long, không phải chuỗi ghép từ bốn tham số. |
| Chống tràn số | `TimedObject.of` viết lại now + ttl > MAX thành ttl > MAX - now; backoff của mailer dịch bit có chặn min(attempt - 1, 10). | Tránh số nguyên tràn thành giá trị trong quá khứ hoặc thời gian chờ âm. |
| Out-parameter và void* | QWordPtr trả tổng số bản ghi cạnh danh sách (`listByUser`); ITransactionExecutor truyền transaction dưới dạng Object. | Một hàm trả nhiều giá trị như trong C. Tầng domain không phải biết kiểu `EntityManager` của Hibernate. |
| JSON không dùng reflection | `BlackbirdModule` đăng ký trong `ObjectMapper` dùng chung. | Serialize và deserialize `TripPublicView` trên đường đọc nóng bằng method handle thay vì reflection. |

### C.3. Thread, lập lịch và vòng đời

| **Kỹ thuật** | **Nơi dùng** | **Mục đích** |
| --- | --- | --- |
| Virtual thread và polling có hạn chót | Javalin chạy handler trên virtual thread (`useVirtualThreads`); chờ cache và lease dùng `Thread.sleep(50)` với hạn chót. | sleep nhả carrier thread nên hàng nghìn request đang chờ không tốn thread của hệ điều hành; Java 25 không còn pin carrier khi vào synchronized. Polling có hạn chót đơn giản hơn kênh thông báo có thể mất tin. |
| Hạn chót bằng đồng hồ đơn điệu | `RedisLeaseDispenser.acquire` tính hạn chót bằng `System.nanoTime()`. | Không bị ảnh hưởng khi đồng hồ hệ thống bị chỉnh. |
| Producer-consumer với bộ đệm có giới hạn | `AsyncVerificationMailer`: `LinkedBlockingQueue`(1024), offer không chặn, một consumer thread, backoff mũ có jitter. | Back-pressure: hàng đợi đầy thì bỏ mail thay vì chặn request. |
| Lập lịch ưu tiên có hạ cấp | `TripCacheInvalidationQueue`: làn premium chờ lease tối đa 500 ms, nếu không được thì chuyển sang làn economy. | Việc gấp chạy trước nhưng không bị bỏ; việc thường không bị đói vì được thử lại ở cửa sổ sau. |
| Daemon thread và thứ tự tắt | `Repeater`, thread xả cache và mail worker là daemon thread; `close()` gọi shutdown, `awaitTermination`, `shutdownNow`; `Repeater` được đóng trước database; job bắt mọi Throwable vì một ngoại lệ thoát ra sẽ hủy im lặng mọi lần chạy sau. | Job đang chạy dở (có thể đang giữa một transaction) được phép xong; tắt theo thứ tự ngược với khởi tạo. |
| Retry lệnh Redis và dọn kết nối nhàn rỗi | `RedisRuntime` (`buildTuffClient`, commit `15e11a0`): `CommandExecutor` tùy chỉnh bọc `DefaultCommandExecutor` (trên `PooledConnectionProvider`), chạy tối đa 3 lần khi `executeCommand` gặp `JedisConnectionException` với backoff tuyến tính `100L * i` ms (100 ms rồi 200 ms; bị interrupt thì khôi phục cờ và ném `JedisConnectionException`), lần lỗi thứ 3 ném `JedisConnectionException("Redis triple faulted")`. `ConnectionPoolConfig` đặt `testOnBorrow=false`, `testWhileIdle=true`, `timeBetweenEvictionRuns=5s`, `minEvictableIdleDuration=10s`, `numTestsPerEvictionRun=-1`. | Chịu lỗi kết nối tạm thời hoặc kết nối cũ mà không phát sinh `PING` trên mỗi lần mượn; eviction nền kiểm tra toàn bộ kết nối nhàn rỗi mỗi 5 giây. Không bọc `pipelined()`/`multi()` (Jedis 7.5.3 lấy kết nối trực tiếp từ `PooledConnectionProvider`) và không lọc tính idempotent của lệnh. |

### C.4. Môi trường đo

| **Kỹ thuật** | **Nơi dùng** | **Mục đích** |
| --- | --- | --- |
| Cô lập tài nguyên hệ điều hành | cgroup cpuset qua scope systemd (`AllowedCPUs`); bwrap --unshare-net với network namespace riêng, hệ tệp gốc chỉ đọc, /tmp là tmpfs; governor performance. | Bảy môi trường không dùng chung core CPU hay mạng. Phần còn dùng chung (cache L3, bộ nhớ, ổ đĩa) được cân bằng bằng hình vuông Latin (Phụ lục B), ngoại trừ lần chạy NVMe cố ý cho cả bảy môi trường cùng ghi. |
| Tách chi phí lưu trữ khỏi chi phí CPU | PostgreSQL đặt trên tmpfs ở phép đo chính. Phép đo riêng trên NVMe có fsync (mục 3.2.5) chạy CHECKPOINT trước cửa sổ đo. | Khi COMMIT không chờ fsync, đường đặt vé bị giới hạn bởi CPU; khi có fsync, bottleneck chuyển sang thiết bị, và các write window chồng lên nhau làm thông lượng giảm thêm. |
