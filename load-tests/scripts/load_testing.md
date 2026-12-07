# Phase 2 Kaggle CPU load test

The current application is a Java 25/Javalin executable, not the Spring Boot application expected by the legacy Phase 1 notebook. Use [the current Kaggle notebook](../notebook/busbooking-javalin-kaggle-cpu.ipynb). The old notebook and recorded results are historical references only.

## Build and upload

From the repository root in PowerShell, install JDK 25 and Apache Maven. Check `java -version` reports Java 25 and `mvn -version` uses that JDK, then build:

```powershell
mvn -DskipTests clean package
```

This repository currently has no `mvnw.cmd`. Upload `target\busbooking-1.0-SNAPSHOT.jar` as a **Private Kaggle Dataset**; it is the Maven Shade executable JAR. Do not upload `original-busbooking-1.0-SNAPSHOT.jar`, `.env` files, secrets, database backups, or real user data.

## Run

1. Choose **Accelerator: None (CPU)** and leave **Internet off**. Attach the application JAR and version 2 of the [private offline runtime](https://www.kaggle.com/datasets/lordhaden/busbooking-phase-2-offline-runtime/versions/2). Its `busbooking-runtime.bundle` supplies Python 3.13 Linux wheels, a Java 25 runtime, PostgreSQL 15.10 and Redis 8.4. The Phase 2 trip cache uses Redis 8.4 conditional `SET` and `DELEX` operations.
2. Import `busbooking-javalin-kaggle-cpu.ipynb` and run all cells in a fresh Kaggle session. Start a fresh session for each benchmark so a previous backend cannot answer the health check.
3. The notebook installs/starts Java 25, PostgreSQL, and Redis locally in Kaggle; creates an isolated database; and inserts 1,000 synthetic trips using the current schema.
4. It verifies `/api/health`, `/api/trips`, and a trip detail endpoint, then runs the GET workload at 1, 5, 10, and 20 users for 60 seconds each.
5. Two verified users check assigned seat A1 on trip 1000. The first holds it, the second receives HTTP 409, and cancellation makes the seat available to the second user. The notebook checks the public trip detail after each change, allowing up to five seconds for the cache to reflect it.
6. The timed booking test uses 20 verified users for 60 seconds on the 999 open-seating trips. Each user creates a hold and cancels it. Locust reports POST and DELETE separately. The notebook checks PostgreSQL for leftover holds and reservations in both seating modes.
7. When `RUN_LEGACY_POST_BENCHMARK = True` (default), the notebook also inserts 1,000 fresh open-seating trips (`1001..2000`, 4 seats each) and runs a Phase 1-comparable `POST /api/bookings?legacy=1` workload (20 users, 60 seconds, at most 4 one-seat bookings per trip) followed by a PostgreSQL seat-balance consistency check. You can also toggle `TRIP_CACHE_ENABLED = False` in the backend startup cell to benchmark without Redis trip caching.
8. Download `busbooking_javalin_kaggle_results.zip` from Kaggle Output. Use `baseline_summary.csv` for read throughput and p95 latency at each user count, `booking_summary.csv` / `booking_manifest.json` for hold and cancellation metrics, `legacy_booking_summary.csv` / `legacy_booking_manifest.json` for the `?legacy=1` confirmation comparison, and the generated PNG charts (`get_throughput.png`, `get_p95_latency.png`, `cpu_comparison.png`, `ram_comparison.png`) for reporting. The assigned-seat check runs outside the timed booking workload.

The native booking workload measures hold creation and cancellation, not payment settlement (the current app has no public payment-settlement endpoint). Use the `?legacy=1` workload when comparing direct `CONFIRMED` booking throughput against Phase 1.

Do not point the notebook at a database outside the Kaggle session. Results are comparable only when the JAR, fixture size, runtime versions, Kaggle CPU class, workload, and measurement duration are recorded and held consistent.
