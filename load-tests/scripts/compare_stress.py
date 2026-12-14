"""Compare BusBooking stress runs from Kaggle ZIPs or extracted result directories."""

import argparse
import csv
import io
import json
import sys
from contextlib import nullcontext
from pathlib import Path
from zipfile import BadZipFile, ZipFile


SETTINGS = (
    "suite", "quick", "unpaced", "native_reader", "client_processes", "effective_cpus",
    "java", "python", "postgres", "levels", "write_levels", "seconds", "write_users",
    "warmup_seconds", "soak_seconds",
)


def read_run(path, phase):
    path = Path(path)
    with (nullcontext() if path.is_dir() else ZipFile(path)) as archive:
        def read(name):
            raw = archive.read(name) if archive is not None else (path / name).read_bytes()
            return raw.decode("utf-8-sig")

        manifest = json.loads(read("manifest.json"))
        if manifest.get("shared_enabled") is False:
            raise ValueError(f"Phase {phase} shared stages were disabled.")
        # Never aggregate phase2_only/summary.csv into the main comparison.
        rows = list(csv.DictReader(io.StringIO(read("summary.csv"))))
    if manifest.get("phase") != phase or manifest.get("suite") != "stress":
        raise ValueError(f"Expected Phase {phase} stress results in {path}")
    if not manifest.get("shared_passed", manifest.get("passed")) or any(manifest["audit"].values()):
        failed = [
            f"{row['mode']} ({row['users']} users) {row['op']} {row['failures']}/{row['requests']}"
            for row in rows if row["op"] != "ALL" and int(row["failures"])
        ]
        detail = ", ".join(failed) or "Inspect manifest.json and requests.csv."
        raise ValueError(f"Phase {phase} shared checks failed. {detail}")
    if not manifest.get("passed"):
        print("Warning: Phase 2 feature checks did not all pass.", file=sys.stderr)
    stages = {}
    for row in rows:
        if row["op"] != "ALL":
            continue
        users = int(row["users"])
        stage = (row["mode"], users)
        if stage in stages or int(row["active_users"]) != users or int(row["failures"]):
            raise ValueError(f"Phase {phase} has a duplicate, incomplete or failed stage {stage}")
        stages[stage] = row
    return manifest, stages


def compare(first, second):
    a, left = read_run(first, 1)
    b, right = read_run(second, 2)
    different = [name for name in SETTINGS if a[name] != b[name]]
    if different:
        raise ValueError("Run settings differ for " + ", ".join(different))
    if a["quick"]:
        print("Smoke runs only. Do not use these rates as benchmark results.", file=sys.stderr)
    order = [("warmup", 20), *(("read", n) for n in a["levels"]), ("recovery", 20)]
    for mode in ("varied", "profile", "hold", "mixed"):
        order.extend((mode, n) for n in a["write_levels"])
    order.append(("soak", a["write_users"]))
    order.extend(("legacy", n) for n in a["write_levels"])
    normalized = [("hold" if m == "create_cancel" else m, u) for m, u in left]
    if normalized != order or list(right) != order:
        raise ValueError("Missing, extra or reordered stages. Use both stress notebooks.")
    for mode, users in order:
        if mode not in ("read", "varied", "profile", "legacy"):
            continue
        x, y = left[mode, users], right[mode, users]
        r1, r2 = float(x["ok_rps"]), float(y["ok_rps"])
        p1, p2 = float(x["p95_ms"]), float(y["p95_ms"])
        if min(r1, r2, p1, p2) <= 0:
            raise ValueError(f"Missing measurements for {mode} at {users} users")
        degraded = any(flag in y["warnings"] for flag in
                       ("Redis exited", "cache fallback", "cache invalidation error"))
        if degraded:
            print(f"Phase 2 {mode} at {users} users ran with cache issues. Report separately.",
                  file=sys.stderr)
        yield (mode, users, r1, r2, round(r2/r1, 3), p1, p2, round(100*(p2/p1-1), 2),
               x["warnings"], y["warnings"], "degraded" if degraded else "normal")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("phase1")
    parser.add_argument("phase2")
    args = parser.parse_args()
    try:
        rows = list(compare(args.phase1, args.phase2))
    except (ValueError, KeyError, OSError, BadZipFile) as exc:
        parser.error(str(exc))
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(("mode", "users", "p1_rps", "p2_rps", "rps_ratio", "p1_p95_ms",
                     "p2_p95_ms", "p95_change_pct", "p1_warnings", "p2_warnings", "p2_cache_status"))
    writer.writerows(rows)
