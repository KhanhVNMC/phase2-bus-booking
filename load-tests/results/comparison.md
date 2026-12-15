# Phase 1 and Phase 2 on Kaggle CPU

[Phase 1 v7](https://www.kaggle.com/code/lordhaden/busbooking-phase1-regression?scriptVersionId=383116574) ran the matched benchmark using the JAR verified against Bus-booking-1. [Phase 2 v11](https://www.kaggle.com/code/lordhaden/busbooking-phase2-regression?scriptVersionId=383112230) ran the kaggle-test build from main commit `eaff6f5`. The Java source and Maven configuration match main. The JAR SHA-256 is `9ae8bf4213d34901e2b9f89e982f91cb25ce1cf3d4e34ebba5d5707bef5e1e49`.

Each session had four logical CPUs. Locust ran a 10-second warm-up with five users, then 60 seconds per level. Users paused 0.2–0.6 seconds between tasks. Reads selected list and detail requests with weights of 3 and 1. Immediate bookings used 1,000 fresh trips with four seats each. All stages passed. The totals below come from final Locust console logs. CSV snapshots end slightly earlier. The booking totals match database confirmations.

| Workload | P1 requests | P2 requests | P1 req/s | P2 req/s | P1 p50 / p95 / p99 ms | P2 p50 / p95 / p99 ms |
|---|---:|---:|---:|---:|---:|---:|
| Reads · 1 users | 147 | 146 | 2.48 | 2.46 | 15 / 20 / 25 | 4 / 14 / 16 |
| Reads · 5 users | 713 | 742 | 11.96 | 12.48 | 14 / 19 / 26 | 4 / 10 / 12 |
| Reads · 10 users | 1,436 | 1,471 | 24.10 | 24.74 | 14 / 20 / 26 | 3 / 7 / 10 |
| Reads · 20 users | 2,880 | 2,943 | 48.37 | 49.49 | 14 / 21 / 28 | 3 / 4 / 8 |
| Reads · 50 users | 6,963 | 7,187 | 116.81 | 120.91 | 15 / 28 / 46 | 3 / 4 / 8 |
| Reads · 100 users | 12,608 | 13,660 | 211.02 | 229.52 | 31 / 88 / 120 | 3 / 5 / 8 |
| Immediate booking · 20 users | 2,817 | 2,862 | 47.22 | 48.18 | 10 / 16 / 26 | 7 / 9 / 11 |

## Interpretation

At 100 users the change in read throughput was +8.8%. The same list request returned all 1,000 trips on Phase 1 and a page on Phase 2. Average list response sizes were 490,894 and 11,999 bytes respectively. Phase 2 used trip caching. These measurements reflect user experience under paced load. They cannot isolate the framework or establish maximum throughput.

Immediate booking throughput changed by +2.0%. Phase 1 required passenger information. Phase 2 exercised its write paths in the mixed test first. Synthetic schedules differed. One run per phase gives limited evidence for small differences. Both phases had zero seat mismatches and zero overbooked trips.

## Phase 2 only

The separate 20-user mixed stage recorded 3,800 requests at 63.90 req/s with p95 of 15 ms. Assigned-seat conflict, release and rebooking passed. No active holds remained. The instant booking test accepts HTTP 409 conflicts. It bypasses payment settlement. This stage is excluded from the shared results.
