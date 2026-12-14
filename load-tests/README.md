# Kiểm thử tải cao · Pha 2

## Kết quả trên Kaggle ngày 15/12/2026

[Pha 1, phiên bản 5](https://www.kaggle.com/code/lordhaden/busbooking-phase1-regression/output?scriptVersionId=382880734) và Pha 2 chạy đủ 25 lượt trong hai phiên CPU riêng. Cả hai dùng 4 CPU, Java 25, PostgreSQL 15.10, Python 3.13.18, hai tiến trình tạo tải và cùng trình đọc C++. Mỗi pha làm nóng 20 giây, đo 60 giây mỗi mức và chạy soak 300 giây. Tất cả người dùng dự kiến đều tham gia. Hai pha lần lượt ghi nhận 2.910.584 và 9.185.294 yêu cầu, tính cả làm nóng. Không có lỗi yêu cầu hay sai lệch đối soát dữ liệu.

| Kịch bản | Người dùng | RPS Pha 1 | RPS Pha 2 | P95 Pha 1 (ms) | P95 Pha 2 (ms) |
|---|---:|---:|---:|---:|---:|
| Đọc chuyến | 20 | 2.615 | 11.778 | 14,93 | 2,90 |
| Đọc chuyến | 100 | 2.583 | 11.513 | 135,17 | 19,08 |
| Đọc chuyến | 200 | 2.554 | 11.239 | 288,48 | 45,31 |
| Tìm kiếm đổi ngày | 100 | 2.549 | 11.585 | 134,55 | 18,72 |
| Hồ sơ cá nhân | 100 | 1.867 | 4.600 | 132,07 | 51,31 |

Ở 200 người dùng, Pha 2 xử lý lượng yêu cầu đọc mỗi giây gấp 4,40 lần Pha 1 và giảm P95 khoảng 84,3%. Cả hai phiên đều bị giới hạn CPU ở mức này. Kết quả phản ánh một lượt chạy trên mỗi pha. Chưa thể tách riêng đóng góp của Redis hay suy ra giới hạn của máy chủ thực tế.

**Sự cố Redis.** Redis thoát với mã `-11` trong lượt soak Pha 2. Backend chuyển sang PostgreSQL và hoàn thành 497.405 yêu cầu trong lượt đó. Ba lượt legacy chạy sau sự cố nên được đánh dấu `degraded` trong [bảng chi tiết](./results/comparison.csv). Không dùng chúng để kết luận về hiệu năng khi Redis hoạt động bình thường. Không so trực tiếp hold, mixed hoặc soak do quy trình thanh toán khác nhau.

**Tính năng riêng.** [Lượt kiểm tra độc lập](./results/features_p2_busbooking/phase2_only/summary.csv) dùng 3 người trong 5 giây mỗi bài. Cả 17.430 yêu cầu đều thành công. Các kiểm tra chuyển đổi dữ liệu, phân quyền, hạn bán và thanh toán đều đạt. Lượt này dùng cùng JAR Pha 2 và được thống kê riêng.

Xem [số liệu Pha 1](./results/busbooking_phase1_stress/summary.csv) và [số liệu Pha 2](./results/busbooking_phase2/summary.csv). Kho mã lưu cấu hình, kết quả tổng hợp, mẫu tài nguyên và số liệu theo khoảng thời gian. Các tệp `requests.csv` đầy đủ nằm trong ZIP gốc của từng lượt chạy.

## Cách chạy

**Nếu đã có kết quả phần chung**, giữ nguyên ZIP cũ và mở [notebook riêng cho tính năng Pha 2](./notebook/busbooking-phase2-features.ipynb) trong phiên Kaggle CPU mới. Đính kèm `busbooking-runtime.bundle` và `busbooking-1.0-SNAPSHOT.jar`, rồi chọn **Run All**. Notebook bỏ qua 25 lượt chung, kể cả soak. Ba bài phân trang chạy với 3 người dùng trong 5 giây mỗi bài. Tải riêng `features_p2_busbooking_*.zip` và xem `manifest.json`. Không gộp các số liệu này vào bảng so sánh hai pha.

Để so sánh hai pha, chạy [notebook stress Pha 1](./notebook/busbooking-phase1-stress.ipynb) với `busbooking-0.0.1-SNAPSHOT.jar` và `busbooking-runtime.bundle` trước. Dùng `QUICK=False` và **Save & Run All**. Lưu ZIP đầu ra riêng cho mỗi pha.

Import [notebook stress Pha 2](./notebook/busbooking-phase2-stress.ipynb) vào phiên Kaggle CPU mới. **Thay JAR Pha 2 cũ** bằng `target/kaggle-phase2/busbooking-1.0-SNAPSHOT.jar`. Bản này có Flyway, giao diện web và bản sửa truy vấn đếm khi phân trang booking. Nếu tự build từ mã nguồn hiện tại, dùng JDK 25 và `mvn package`, lấy `target/busbooking-1.0-SNAPSHOT.jar`. Chỉ đính kèm một bản JAR Pha 2. Giữ nguyên JAR Pha 1 và `busbooking-runtime.bundle`. Không cần tải thêm script thanh toán.

Giữ `RUN_SHARED=True`, `RUN_FEATURES=True`, `QUICK=False` và chọn **Run All**. Để kiểm tra nhanh, đổi `QUICK=True`. Để chỉ chạy phần tính năng mới, chọn `RUN_SHARED=False`. Hai pha cần phiên riêng, cùng số CPU, cùng cấu hình thời lượng và cùng loại trình đọc. Kiểm tra `effective_cpus`, `native_reader`, `quick` và `jar_sha256` trong manifest trước khi đối chiếu.

| Lượt | Người dùng đồng thời | Mục đích |
|---|---|---|
| contention | 100 | Tranh 4 ghế với đơn 1 vé hoặc 2 vé. Lần lượt kỳ vọng 4 và 2 đơn thành công |
| warmup | 20 | Làm nóng JVM trong 20 giây, tách riêng số liệu |
| read | 1, 5, 10, 20, 50, 100, 200 | Đo thông lượng và p95 khi tăng tải |
| recovery | 20 | Đối chiếu với read ở 20 người sau đỉnh tải và khoảng nghỉ xuất CSV |
| varied | 20, 50, 100 | Đổi ngẫu nhiên ngày trong 200 ngày của cùng tuyến. Cùng tỷ lệ tìm kiếm và chi tiết 3 trên 1 như read |
| profile | 20, 50, 100 | Kiểm tra JWT, điện thoại và quyền của từng tài khoản qua GET /api/users/me |
| create_cancel hoặc hold | 20, 50, 100 | Tạo vé xác nhận ở Pha 1 hoặc giữ chỗ ở Pha 2, sau đó hủy |
| mixed | 20, 50, 100 | Mỗi vòng 5 yêu cầu, gồm đọc số ghế ở Pha 1 hoặc duyệt thanh toán ở Pha 2 |
| soak | 100 | Duy trì luồng mixed trong 5 phút, so sánh độ trễ đầu và cuối lượt |
| legacy | 20, 50, 100 | Xác nhận ngay, dùng dải chuyến mới ở mỗi mức |

Mỗi lượt thông thường kéo dài 60 giây. Tổng thời gian tạo tải của 25 lượt chung khoảng 28 phút 20 giây mỗi pha, chưa gồm khởi tạo, kiểm tra nghiệp vụ, ghi và nén CSV. Công cụ vẫn là Python với trình đọc C++ như bài unpaced. Không đặt trần RPS. Xem `active_users` và `warnings` trong `summary.csv`. Dùng `windows.csv` để kiểm tra từng khoảng 10 giây theo thời điểm bắt đầu yêu cầu. Khoảng cuối có thể không đủ 10 giây. Các lỗi 409 dự kiến khi tranh ghế nằm riêng trong `manifest.json`.

Đối chiếu trực tiếp **read, varied, profile và legacy** ở cùng số người dùng. Các lượt đọc chung không gửi page hay size. Hai pha gửi cùng thông tin hành khách cho legacy, với ID số ở Pha 1 và ID chuỗi ở Pha 2. Hãy báo cáo riêng hold, mixed và soak vì vòng đời thanh toán khác nhau. Không cộng warmup hoặc kết quả tính năng riêng vào thông lượng so sánh. Đo nhiều lần nếu cần đánh giá độ ổn định. CPU Kaggle dùng chung có thể bão hòa, còn RAM trong CSV chỉ tính JVM.

Kaggle có thể lưu ZIP thành công dù bài đo có lỗi. Trong `manifest.json`, `completed` cho biết đã chạy hết các lượt đã chọn, còn `passed` chỉ đúng nếu mọi kiểm tra đều đạt. Khi có yêu cầu lỗi, xem `failures.csv` ở thư mục gốc hoặc trong `phase2_only/` để biết thao tác, mã HTTP, loại lỗi, số lần và thời điểm đầu tiên. Đối với ZIP cũ, lọc cột `error` khác rỗng trong `requests.csv`. Công cụ từ chối so sánh nếu phần chung có lỗi.

### Khi Redis gặp sự cố trong lúc đo

Sau khi ứng dụng đã khởi động, nếu Jedis báo lỗi khi đọc hoặc cập nhật cache chuyến xe, backend đọc trực tiếp PostgreSQL. Trong thời gian lỗi, mỗi 5 giây một yêu cầu được thử lại với Redis. Nhật ký ghi nhận khi kết nối đọc phục hồi. Các yêu cầu của công cụ tạo tải vẫn chạy một lần và giữ nguyên điều kiện kiểm tra.

Kiểm tra cột `warnings` của từng lượt trong `summary.csv`. `cache fallback` đếm số lần backend ghi nhận chuyển sang PostgreSQL hoặc thử kết nối lại thất bại. `cache invalidation error` đếm lỗi xóa cache. `Redis exited` kèm mã thoát của tiến trình. Số lần ghi nhật ký có thể khác số yêu cầu bị ảnh hưởng. Nếu một lượt có các cảnh báo này, hãy báo cáo riêng kết quả khi mất cache và chạy lại với Redis ổn định để so sánh hiệu năng.

### Đối chiếu hai lượt stress

Chạy từ thư mục dự án với Python 3, thay tên hai tệp theo kết quả Kaggle. Công cụ nhận ZIP gốc hoặc thư mục đã giải nén, kiểm tra cấu hình, thứ tự tải và số người dùng thực tế. Nếu một lượt chạy nhanh và lượt kia chạy đầy đủ, công cụ từ chối so sánh.

```powershell
python load-tests/scripts/compare_stress.py load-tests/results/busbooking_phase1_stress load-tests/results/busbooking_phase2 > comparison.csv
```

CSV có 16 dòng cho bốn loại tải. Tách riêng những dòng có `p2_cache_status=degraded` khi đánh giá hiệu năng bình thường. `rps_ratio` lớn hơn 1 nghĩa là Pha 2 xử lý nhiều yêu cầu hơn mỗi giây. `p95_change_pct` âm nghĩa là p95 giảm. Đọc cả hai cột cảnh báo CPU trước khi diễn giải. Cùng cấu hình không đảm bảo hai phiên Kaggle dùng phần cứng vật lý giống nhau.

## Kiểm tra riêng Pha 2

Sau phần chung, notebook dừng backend và Redis, tạo cơ sở dữ liệu mới, khởi động lại Redis không lưu dữ liệu và chạy Enrique qua HTTP cục bộ. Phần chung dùng PSP giả lập trong JVM. Các CSV chung nằm ở thư mục gốc của ZIP. Ba bài tải riêng nằm trong `phase2_only/`, mặc định 3 người dùng đồng thời trong 5 giây mỗi bài (2 giây nếu bật `QUICK`). Không giới hạn RPS. Lượt soak 100 người của phần chung vẫn giữ nguyên.

| Bài | Nội dung |
|---|---|
| p2_trips | Đổi giữa hai trang tìm kiếm, kiểm tra thứ tự ID và X-Total-Items |
| p2_history | Kiểm tra từng tài khoản chỉ thấy vé của mình, mới nhất trước |
| p2_admin | Đọc hai trang booking đã xác nhận bằng tài khoản quản trị thử nghiệm |

Xem `shared_passed`, `phase2_only` và `passed` trong `manifest.json`. Notebook kiểm tra cả quyền truy cập, bộ lọc quản trị kết hợp, trang ngoài phạm vi, hạn bán vé, tài nguyên HTML/CSS/JS, thanh toán thành công, gửi lại, từ chối, hết hạn và hoàn tiền. Phần giao diện chỉ kiểm tra HTTP. Script Enrique trong notebook là bản chụp của `tools/fake_psp.py`, cần cập nhật khi giao thức thay đổi.

Flyway chạy trên cơ sở dữ liệu trống với `DATABASE_SCHEMA_MODE=validate`. Một cơ sở dữ liệu tạm khác chạy lại SQL V1–V16 từ JAR, chèn dữ liệu mẫu rồi chạy V17–V18 để kiểm tra chuyển đổi người dùng, ghế, tiền và vé. Bài này không sử dụng dữ liệu cá nhân hay nâng cấp cơ sở dữ liệu thật.

---

## Các thử nghiệm trước đây

Các notebook cũ đo tối đa 20 người dùng và không có bước làm nóng riêng. [Phiên bản trước của bộ kiểm thử](https://github.com/KhanhVNMC/phase2-bus-booking/tree/cf5bad02747ca30c4534cc6bde304691dda2b13c/load-tests) lưu hướng dẫn và dữ liệu tương ứng. Chỉ dùng hai notebook stress để đối chiếu đủ 25 lượt.

## Kết quả đã lưu của Pha 1

> Số liệu lịch sử bên dưới thuộc Spring Boot/Java 21. Kịch bản và công cụ tạo tải đã thay đổi nên không so sánh trực tiếp với notebook hiện tại. Các liên kết đến kết quả cũ chỉ hoạt động trên phiên bản còn lưu các tệp đó.

**Ngày kiểm thử:** 27/10/2026  
**Môi trường:** Kaggle Notebook - CPU, không sử dụng GPU  
**Hệ thống:** BusBooking (Java/Spring Boot, PostgreSQL)  
**Công cụ:** Locust (Python), `psutil`; output notebook ghi `psutil 5.9.5` dù cell cài yêu cầu `>=6,<9` — nguyên nhân khác biệt phiên bản chưa xác minh.  
**Mục đích:** ghi nhận hiệu năng gốc (*baseline*) để nhóm Pha 2 đối chiếu sau khi cải tiến kiến trúc.

> Các số liệu dưới đây đến từ [notebook Pha 1](./notebook/busbooking-kaggle-cpu-test.ipynb) và mô tả các lượt chạy trên artifact Spring Boot.

## 1. Thiết lập kiểm thử

| Hạng mục | Thiết lập |
|---|---|
| Máy chạy | Một phiên Kaggle CPU; backend, PostgreSQL và Locust dùng chung tài nguyên |
| Backend | Spring Boot chạy từ JAR trên Kaggle |
| Database | PostgreSQL riêng trên Kaggle; fixture GET gồm 5 Trip, 2 Route, 3 Vehicle, 2 Operator, 4 Location; dữ liệu giả lập |
| Workload đọc | `GET /api/trips` và `GET /api/trips/{id}` với trọng số 3:1; detail cố định Trip ID 3, trạng thái `CANCELLED` |
| Tải GET | 1, 5, 10, 20 virtual users; 60 giây mỗi mức |
| Workload ghi | `POST /api/bookings`, đặt một vé/request với JWT của một USER test |
| Tải POST chính thức | 20 virtual users; 60 giây; 1.000 Trip mới, mỗi Trip 4 ghế |
| Ramp-up | Tối đa 5 users/giây |
| Wait time | Ngẫu nhiên 0,2–0,6 giây giữa các request |
| Theo dõi tài nguyên | `psutil.Process` của Java, lấy mẫu khoảng 1 giây khi Locust còn chạy; CPU = trung bình `cpu_percent(interval=None)` chưa chia số CPU logic; RAM = max(RSS/1024²), đơn vị MiB |

[`manifest.json`](results/busbooking_baseline/manifest.json) ghi Intel Xeon @ 2,20 GHz, 4 CPU logic, Java 21.0.13, PostgreSQL client 16.15 và Locust 2.47.0. SHA-256 JAR được đối chiếu khớp artifact hiện có trong `target/`; Git commit tạo JAR, trạng thái source lúc build và hash fixture/script chưa được ghi nhận, nên liên hệ với commit source hiện tại **chưa xác minh**.


## 2. Kết quả GET Trip

| Users | Requests (CSV) | Failures | RPS (CSV) | Avg (ms) | p50 (ms) | p95 (ms) | p99 (ms) | Java CPU TB | Java RAM tối đa |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 1 | 142 | 0 | 2,42 | 11,03 | 10 | 16 | 21 | 4,92% | 522,21 MiB |
| 5 | 705 | 0 | 11,94 | 7,44 | 7 | 10 | 13 | 11,86% | 532,97 MiB |
| 10 | 1.459 | 0 | 24,70 | 5,94 | 6 | 8 | 11 | 19,11% | 543,71 MiB |
| 20 | 2.834 | 0 | 48,01 | 5,09 | 5 | 6 | 9 | 19,44% | 543,86 MiB |

**Tổng snapshot CSV GET: 5.140 request, 0 lỗi Locust.** Bảng và biểu đồ dùng CSV/history; console cuối lượt lần lượt ghi **143, 714, 1.472, 2.864 request** (tổng **5.193**) và **2,41; 11,97; 24,71; 48,05 RPS** cho 1/5/10/20 users. Nguyên nhân chênh lệch và mốc thống kê chuẩn **chưa xác minh**; không coi snapshot CSV là tổng cuối toàn lượt. Trong CSV, thông lượng tăng ở khoảng 1–20 users; độ trễ giảm có thể liên quan JVM warm-up/JIT và cache, không chứng minh nhiều users làm hệ thống nhanh hơn.

### Biểu đồ GET

![RPS theo số người dùng](results/busbooking_baseline/get_throughput.png)

![p95 theo số người dùng](results/busbooking_baseline/get_p95_latency.png)

## 3. Kết quả POST Booking

### 3.1. Lượt kiểm tra giới hạn ghế

Kịch bản cũ có code tạo 200 Trip và POST ngẫu nhiên; mô tả trước đây ghi **200 Trip × 4 ghế = 800 ghế** và các số dưới đây. **CHƯA XÁC MINH:** không tìm thấy CSV/log hoặc output notebook của lượt cũ để xác nhận kết quả bảng:

| Requests | Booking thành công | HTTP 409 | Ghế còn lại |
|---:|---:|---:|---:|
| 2.832 | 800 | 2.032 | 0 |

Thông tin cả 200 Trip hết ghế và số HTTP 409 ở bảng trên **chưa xác minh**. Với `409 INSUFFICIENT_SEATS`, hệ thống từ chối do thiếu ghế, **không nên tính như sự cố hạ tầng**; không suy ra mọi HTTP 409 đều do hết ghế. Lượt cũ **không dùng làm baseline throughput POST chính thức**.

### 3.2. Lượt benchmark POST chính thức

Notebook ghi đã tạo fixture mới **1.000 Trip × 4 ghế = 4.000 ghế**. Locust phân phối tối đa bốn yêu cầu đặt một vé tới mỗi Trip. Bảng dùng snapshot CSV **2.789 request / 47,21 RPS**; console cuối lượt ghi **2.816 / 47,16 RPS**, cũng 0 lỗi. Nguyên nhân chênh lệch và mốc thống kê chuẩn **chưa xác minh**.


| Users | Thời gian | Requests (CSV) | Failures | RPS (CSV) | Avg (ms) | p50 (ms) | p95 (ms) | p99 (ms) | Java CPU TB | Java RAM tối đa |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 20 | 60s | 2.789 | 0 | 47,21 | 16,09 | 15 | 25 | 40 | 83,02% | 643,30 MiB |


**Kiểm tra tính nhất quán dữ liệu:** `Trips with incorrect seat balance: 0`. Trong 1.000 Trip thử nghiệm, không phát hiện trường hợp `available_seats + tổng vé CONFIRMED` khác sức chứa xe. Đây là kiểm chứng của workload đã chạy, không phải bằng chứng tuyệt đối rằng không có race condition trong mọi kịch bản.


## 4. So sánh hai workload tại 20 virtual users

| Chỉ số | GET Trip | POST Booking |
|---|---:|---:|
| Requests (snapshot CSV) | 2.834 | 2.789 |
| Throughput (CSV) | 48,01 RPS | 47,21 RPS |
| Thời gian phản hồi trung bình | 5,09 ms | 16,09 ms |
| p95 | 6 ms | 25 ms |
| Tỷ lệ lỗi | 0% | 0% |
| Java CPU trung bình | 19,44% | 83,02% |
| Java RAM RSS tối đa | 543,86 MiB | 643,30 MiB |


Bảng so sánh dùng snapshot CSV, chưa chốt là thống kê cuối lượt do khác console. POST Booking có JWT, transaction và ghi dữ liệu; đây có thể là các yếu tố liên quan đến độ trễ/CPU cao hơn, chưa có profiling để xác nhận nguyên nhân. Hai workload khác nhau, nên bảng này **không phải phép so sánh hai kiến trúc**.

### Biểu đồ tài nguyên

![So sánh CPU](results/busbooking_baseline/cpu_comparison.png)

![So sánh RAM](results/busbooking_baseline/ram_comparison.png)

## 5. Giới hạn và ý nghĩa của kết quả

- Đây là **baseline ở những mức tải đã thử**, không phải số người dùng tối đa mà hệ thống chịu được.
- Java, PostgreSQL và Locust cùng chạy trong một phiên Kaggle; số CPU/RAM chỉ phản ánh **tiến trình Java**. RAM chia 1024² nên là **MiB**, kể cả các PNG còn ghi nhãn MB. Mẫu CPU/RAM từng thời điểm không được lưu thành artifact, nên chỉ đối chiếu được summary/output notebook, chưa tính lại độc lập các giá trị tổng hợp.
- Mỗi mức tải đo một lần, thời lượng 60 giây có bao gồm ramp-up; chưa tách warm-up hoặc đo độ tin cậy thống kê qua nhiều lượt.
- Kịch bản POST sử dụng **một tài khoản USER test** dùng chung JWT cho các virtual user; không mô phỏng 20 tài khoản độc lập.
- POST phân phối trên nhiều Trip nhằm hạn chế hết ghế; không phải stress test dành riêng cho tranh chấp ghế cuối cùng.
- Không sử dụng POST fixture đã tiêu thụ ghế để chạy lại benchmark; cần tạo fixture mới hoặc khôi phục dữ liệu sạch.

**Kết luận:** CSV và console của GET/POST chính thức đều ghi **0 lỗi Locust**; output notebook/booking manifest ghi 0 Trip sai cân bằng ghế trong fixture sau tải. Bộ số liệu là **baseline Pha 1 tham khảo**; trước khi chốt so sánh Pha 2 cần làm rõ mốc CSV–console, phiên bản psutil, nguồn commit và giới hạn bằng chứng tài nguyên nêu trên.


