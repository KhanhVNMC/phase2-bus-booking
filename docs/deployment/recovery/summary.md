# Kiểm tra triển khai FAIL

Bắt đầu lúc 2026-12-16T14:48:55.169Z. Commit gốc `ce4b70e460d7cb0816b768d4519f15b2ece14ac6`.
Bản chạy dùng mã nguồn local. SHA-256 của đặc tả và ID image nằm trong report.json.

| Bước | Kết quả | Thời gian (ms) |
|---|---|---:|
| Docker and Compose | PASS | 482 |
| Linux entrypoint format | PASS | 1 |
| Validate Compose settings and host ports | PASS | 176 |
| Build local image | PASS | 2488 |
| Start isolated stack | PASS | 7582 |
| nginx to Javalin readiness | PASS | 4261 |
| Docker stats ready | PASS | 2383 |
| Five running services | PASS | 213 |
| Redis PING | PASS | 212 |
| PostgreSQL migrations | PASS | 241 |
| Spec parity /v3/api-docs | PASS | 15 |
| Spec parity /openapi.json | PASS | 9 |
| Swagger HTML and assets | PASS | 55 |
| Three public Postman requests | PASS | 343 |
| Anonymous profile denied | PASS | 28 |
| Malformed registration | PASS | 26 |
| Register USER | PASS | 246 |
| Duplicate email | PASS | 10 |
| Mailpit receives OTP | PASS | 1024 |
| Verify OTP | PASS | 88 |
| Login verified account | PASS | 189 |
| Profile after login | PASS | 19 |
| USER cannot list admin trips | PASS | 8 |
| Empty booking history | PASS | 30 |
| Invalid trip pagination | PASS | 5 |
| Public trip search | PASS | 5 |
| Reject unsigned payment | PASS | 5 |
| Docker stats after-requests | PASS | 2297 |
| Read verified account from PostgreSQL | PASS | 490 |
| Stop database and probe process health | PASS | 822 |
| Restart PostgreSQL and read profile through nginx | PASS | 761 |
| Compare account and migrations after database restart | PASS | 750 |
| Authenticate again after database restart | PASS | 184 |
| Docker stats database-recovered | PASS | 2330 |
| Stop backend and observe nginx gateway failure | PASS | 61039 |
| Start backend and reuse original JWT | PASS | 5134 |
| Stop Redis and check independent health endpoint | PASS | 690 |
| Start Redis and verify PONG | PASS | 639 |
| Register immediately after Redis PONG | FAIL | 495 |
| Inspect unverified account after Redis PONG | PASS | 250 |
| Recover unverified account via resend | PASS | 16 |
| Complete OTP verification and login after Redis restart | PASS | 1332 |
| Docker stats all-recovered | PASS | 1745 |
| Backend restart and repeat login | PASS | 5542 |
| Remove test stack | PASS | 2252 |

Thời gian bao gồm cả chờ dịch vụ và thử lại nếu có. Mỗi bước chạy một lần.

Khi backend dừng, nginx trả HTTP 504.

Đăng ký sau Redis PONG trả HTTP 500. Số tài khoản chưa xác minh ghi vào PostgreSQL cho email thử là 1.

Từ lúc gọi Compose up đến khi API trả UP mất 11720 ms.

## Thời gian phục hồi

| Dịch vụ | Lần kiểm tra | Thời gian từ lệnh start (ms) |
|---|---:|---:|
| postgres | 1 | 760 |
| backend | 5 | 5133 |
| redis | 1 | 639 |

[Số liệu CPU và RAM](resources.md)
