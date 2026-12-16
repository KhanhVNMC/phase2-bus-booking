# Kiểm tra triển khai PASS

Bắt đầu lúc 2026-12-16T14:35:06.324Z. Commit gốc `0da9d454834cc037d33f56a14a29ac3062e09012`.
Bản chạy dùng mã nguồn local. SHA-256 của đặc tả và ID image nằm trong report.json.

| Bước | Kết quả | Thời gian (ms) |
|---|---|---:|
| Docker and Compose | PASS | 381 |
| Build local image | PASS | 2347 |
| Start isolated stack | PASS | 7345 |
| nginx to Javalin readiness | PASS | 4208 |
| Five running services | PASS | 252 |
| Redis PING | PASS | 227 |
| PostgreSQL migrations | PASS | 259 |
| Spec parity /v3/api-docs | PASS | 11 |
| Spec parity /openapi.json | PASS | 8 |
| Swagger HTML and assets | PASS | 53 |
| Three public Postman requests | PASS | 443 |
| Anonymous profile denied | PASS | 18 |
| Malformed registration | PASS | 19 |
| Register USER | PASS | 255 |
| Duplicate email | PASS | 13 |
| Mailpit receives OTP | PASS | 1021 |
| Verify OTP | PASS | 115 |
| Login verified account | PASS | 186 |
| Profile after login | PASS | 16 |
| USER cannot list admin trips | PASS | 5 |
| Empty booking history | PASS | 23 |
| Invalid trip pagination | PASS | 5 |
| Public trip search | PASS | 5 |
| Reject unsigned payment | PASS | 5 |
| Backend restart and repeat login | PASS | 5604 |
| Remove test stack | PASS | 2223 |

Thời gian bao gồm cả chờ dịch vụ và thử lại nếu có. Mỗi bước chạy một lần.
