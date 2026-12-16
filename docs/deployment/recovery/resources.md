# Tài nguyên của từng container

| Giai đoạn | Dịch vụ | CPU (%) | RAM (MiB) | PID |
|---|---|---:|---:|---:|
| ready | backend | 0.67 | 244.2 | 45 |
| ready | mailpit | 3.69 | 6.445 | 9 |
| ready | nginx | 0 | 7.422 | 9 |
| ready | postgres | 0.03 | 40.59 | 8 |
| ready | redis | 0.43 | 4.324 | 6 |
| after-requests | backend | 0.36 | 262.7 | 46 |
| after-requests | mailpit | 0 | 9.551 | 12 |
| after-requests | nginx | 0 | 7.242 | 9 |
| after-requests | postgres | 0.06 | 41.48 | 8 |
| after-requests | redis | 0.69 | 4.066 | 6 |
| database-recovered | backend | 0.53 | 263.5 | 47 |
| database-recovered | mailpit | 3.37 | 10.2 | 12 |
| database-recovered | nginx | 0 | 7.23 | 9 |
| database-recovered | postgres | 0.06 | 22.21 | 8 |
| database-recovered | redis | 0.85 | 3.684 | 6 |
| all-recovered | backend | 0.63 | 250.8 | 45 |
| all-recovered | mailpit | 0 | 10.95 | 13 |
| all-recovered | nginx | 0 | 8.059 | 9 |
| all-recovered | postgres | 0.07 | 28.47 | 8 |
| all-recovered | redis | 1.15 | 4.793 | 6 |

Mỗi giai đoạn lấy một mẫu bằng Docker stats. CPU có thể vượt 100% khi dùng nhiều lõi. Giới hạn RAM của các container có thể cùng trỏ tới bộ nhớ máy ảo, không cộng các giới hạn này.
