# Kiểm tra triển khai PASS

Bắt đầu lúc 2026-12-16T15:07:04.895Z. Commit gốc `dfbff021fe81685b5af0003cd0f5579b7a000503`.
Bản chạy dùng mã nguồn local. SHA-256 của đặc tả và ID image nằm trong report.json.

| Bước | Kết quả | Thời gian (ms) |
|---|---|---:|
| Docker and Compose | PASS | 385 |
| Linux entrypoint format | PASS | 1 |
| Validate Compose settings and host ports | PASS | 176 |
| Pull SHA tag from GHCR | PASS | 2530 |
| Start isolated stack | PASS | 8026 |
| GHCR digest deployed on two replicas | PASS | 497 |
| nginx routes traffic to both replicas | PASS | 6114 |
| Public trip query on published image | PASS | 520 |
| nginx burst register | PASS | 107 |
| nginx burst login | PASS | 63 |
| nginx burst verify-email | PASS | 112 |
| nginx burst resend-verification | PASS | 34 |
| Health remains available after auth bursts | PASS | 5 |
| Login quota refills after 6 seconds | PASS | 6227 |
| Remove test stack | PASS | 2268 |

Thời gian bao gồm cả chờ dịch vụ và thử lại nếu có. Mỗi bước chạy một lần.

Image: `ghcr.io/khanhvnmc/phase2-bus-booking:sha-d5ed0684107de54540eb3d733e916439f3019cc0`

Digest: `ghcr.io/khanhvnmc/phase2-bus-booking@sha256:bd5347a488dcab5d2f4106aa0659371510ab4e7f4cc5f9bcfae442449f5237ce`

| Endpoint | Qua nginx | Mã cuối | Thời gian (ms) |
|---|---:|---:|---:|
| register | 5 | 429 | 107 |
| login | 10 | 429 | 63 |
| verify-email | 20 | 429 | 112 |
| resend-verification | 5 | 429 | 34 |
