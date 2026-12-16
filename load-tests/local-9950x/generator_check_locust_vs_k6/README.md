# Load-generator check: Locust vs k6 on the same box (one extra experiment, not part of the main tables)

Question: do the Kaggle numbers (Locust, 4 shared vCPUs) differ from ours partly because of the load generator?
Method: the same JVM run measures each workload twice, first with k6 (our harness) then with a Locust 2.38.1 port of the Kaggle worker (`lc_worker.py`: FastHttpUser, wait_time=0, 2 worker processes, r.json() + validation of every response). Postgres in memory, 3 groups at once (Phase 1 `fd6b5f3`, Phase 2 `fc6ee01` default, Phase 2 with `SEARCH_ID_MEM_CACHE_ENABLED=false`), 2 repetitions each (group-rotated), 5 s warm-up + 15 s measured. Median req/s; brackets = the 2 repetitions.

| workload | gen | Phase 1 | Phase 2 default | Phase 2 id cache OFF | P2 / P1 | P2 off / P1 |
|---|---|---|---|---|---|---|
| search | k6 | 1,709 | 6,242 | 2,979 | 3.65x | 1.74x |
| search | Locust | 1,830 | 4,631 | 4,156 | 2.53x | 2.27x |
| detail | k6 | 18,478 | 37,645 | 37,733 | 2.04x | 2.04x |
| detail | Locust | 15,971 | 30,469 | 30,033 | 1.91x | 1.88x |
| browse | k6 | 3,858 | 11,962 | 6,488 | 3.10x | 1.68x |
| browse | Locust | 3,690 | 9,123 | 8,353 | 2.47x | 2.26x |
| booking (legacy-compatible) | k6 | 4,944 | 9,996 | 9,935 | 2.02x | 2.01x |
| booking (legacy-compatible) | Locust | 5,259 | 9,574 | 9,430 | 1.82x | 1.79x |

Not valid: Locust `history` (worker validation bug: it expected a bare list of 50 and counted every response as a body failure); excluded. k6 `book` saw some 409 at the end of the window (seat slice exhausted); successes only are counted.

Reading: Locust compresses the cached-read gains (search 3.65x -> 2.53x, browse 3.10x -> 2.47x) and shows the id-cache OFF build at 4.1-4.2k, above what k6 measures (3.0k), i.e. the Locust ceiling on this box is about 4.6k req/s on search and it hides differences between the Phase 2 builds. Detail (2.04x -> 1.91x) and booking (2.02x -> 1.82x) are only mildly affected. The Kaggle ratios (search +83%, detail +64%, browse +85%, booking +66-71%, 1 round, different commits) are lower still, so the generator explains part of the gap to Kaggle and the machine / single-round noise / commits explain the rest; this experiment does not separate those.
This is a port of the Kaggle worker with our API-seeded ids, not the Kaggle notebook itself.
