# Phase 2 Kaggle CPU Full Performance & Stress Test

The current application is a Java 25/Javalin executable backed by PostgreSQL 15.10 and Redis 8.4, not the Spring Boot application expected by the legacy Phase 1 notebook. Use [the Phase 2 Kaggle notebook](../notebook/busbooking-javalin-kaggle-cpu.ipynb). The old notebook and recorded results are historical references only.

## Build and upload

From the repository root in PowerShell, install JDK 25 and Apache Maven. Check `java -version` reports Java 25 and `mvn -version` uses that JDK, then build:

```powershell
mvn -DskipTests clean package
```

Upload `target\busbooking-1.0-SNAPSHOT.jar` (the shaded executable JAR — not `original-busbooking-1.0-SNAPSHOT.jar`) as a **Private Kaggle Dataset**. Do not upload `.env` files, secrets, database backups, or real user data.

## Run on Kaggle

1. Choose **Accelerator: None (CPU)** and leave **Internet: Off**.
2. Attach your private application JAR dataset and your private offline runtime dataset (`busbooking-runtime.bundle`, supplying Python 3.13 wheels, JRE 25, PostgreSQL 15.10, and Redis 8.4.0).
3. Import [busbooking-javalin-kaggle-cpu.ipynb](../notebook/busbooking-javalin-kaggle-cpu.ipynb) into a fresh Kaggle session and click **Run All** (~8–10 minutes total).
4. Download `busbooking_javalin_kaggle_results.zip` from Kaggle **Output**.

## What is tested (7 suites, unthrottled `wait_time = constant(0)`)

| Suite | Workload & Endpoints | Concurrency / Duration | What it verifies / outputs |
|---|---|---|---|
| **Preflight** | `GET /api/health`, `GET /api/trips`, `GET /api/trips/1`, `GET /api/trips?originId=1&destinationId=2&departureDate=...` | Smoke check | Backend health, 1,000-trip fixture, filtered date query |
| **Suite 1 — Read Stress (Cache ON)** | Weight 5: `GET /api/trips/{id}` (random `1..1000`); Weight 3: filtered day search (~24 trips); Weight 1: full 1,000-trip `GET /api/trips` (~580 KB) | 10, 25, 50, 100 users × 30s (`wait_time=0`) | Max read RPS, p50/p95/p99 scaling, per-endpoint breakdown (`read_stress_summary.csv`, `read_stress_by_endpoint.csv`) |
| **Suite 2 — Redis Cache ON vs. OFF A/B** | Same read workload restarted with `TRIP_CACHE_ENABLED=false` (DB-only, `DATABASE_SCHEMA_MODE=none`), then restored to `true` | 50 users × 30s (`wait_time=0`) | Direct same-session speedup from Redis 8.4 caching (`cache_ab_summary.csv`) |
| **Suite 3 — Auth Pipeline** | `POST /api/auth/register` → console OTP → `POST /api/auth/verify-email` → `POST /api/auth/login` | 50 users (8 concurrent workers) | PBKDF2 + Redis OTP + HMAC JWT throughput (`manifest.json`) |
| **Suite 4 — Assigned-Seat & Race Contention** | (a) Trip 1000 seat `A1` hold → cache check → `409` → cancel → rebook; (b) 50 threads at a barrier fighting for 4 assigned seats (`A1, A2, B1, B2`); (c) 50 threads fighting for 10 open seats | 50 simultaneous threads (`threading.Barrier`) | Exact `201` vs. `409` counts, 0 `5xx`, exact PostgreSQL bitset & open-seat counters, Redis invalidation |
| **Suite 5 — Native Write Stress (Hold + Cancel)** | `POST /api/bookings` (`PAYMENT_HOLDING`) → `DELETE /api/bookings/{id}` (`ABANDONED_PAYMENT`) on trips `1..999` | 10, 25, 50 users × 30s (`wait_time=0`) | Max hold/cancel RPS & latency, 0 leftover active holds/reserved seats (`hold_cancel_stress_summary.csv`) |
| **Suite 6 — Legacy One-Shot Write Stress** | `POST /api/bookings?legacy=1` (`CONFIRMED` directly) on 10,000 fresh 4-seat trips (40,000 seats) | 20, 50 users × 30s (`wait_time=0`) | Max direct booking write RPS + PostgreSQL seat-balance & zero-overbooking check (`legacy_post_stress_summary.csv`, `legacy_post_manifest.json`) |
| **Suite 7 — Mixed Production Traffic** | Weight 6: `GET /api/trips/{id}`; Weight 2: filtered search; Weight 1: `POST /api/bookings` + `DELETE /api/bookings/{id}` (triggers Redis invalidation); Weight 1: `GET /api/users/me/bookings` | 50 users × 45s (`wait_time=0`) | Full-system behavior under simultaneous reads, writes, cache invalidation, and DB history queries (`mixed_workload_summary.csv`) |
| **Resource Profiling & Charts** | 1-second `psutil` sampling of **Java CPU/RSS**, **PostgreSQL CPU**, and **Redis CPU** across all stages | Every stage | `*_resource_samples.csv`, `read_stress_scaling.png`, `cache_on_vs_off.png`, `write_stress_scaling.png`, `resource_breakdown.png`, `manifest.json` |

Do not point the notebook at a database outside the Kaggle session.
