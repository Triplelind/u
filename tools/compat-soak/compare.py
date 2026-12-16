#!/usr/bin/env python3
"""Validate Project U soak checkpoints and summarize process memory samples."""

import argparse
import csv
import json
import re
from itertools import zip_longest
from math import isfinite
from pathlib import Path
from statistics import median


SERVER_CHECKPOINT = re.compile(r"\[Server thread/INFO\]: .*\[Server\] Local fixture checkpoint (\d+)\s*$")
CLIENT_CHECKPOINT = re.compile(r"\[Render thread/INFO\]: .*\[CHAT\] \[Server\] Local fixture checkpoint (\d+)\s*$")


def checkpoints(pattern, lines):
    return [int(match[1]) for line in lines if (match := pattern.search(line))]


def verify_trace(reference, observed, producer, consumer):
    for i, (expected, actual) in enumerate(zip_longest(reference, observed), start=1):
        if expected != actual:
            expected = expected if expected is not None else "end of trace"
            actual = actual if actual is not None else "end of trace"
            raise ValueError(
                f"checkpoint #{i}: {producer} expected {expected}; {consumer} observed {actual}"
            )


def read_case(case, minimum_seconds):
    server = (case / "server.log").read_text(errors="replace").splitlines()
    client = (case / "client.log").read_text(errors="replace").splitlines()
    with (case / "samples.csv").open(newline="") as stream:
        rows = list(csv.DictReader(stream))

    times = [float(row["connected_seconds"]) for row in rows]
    if len(times) < 2 or times[-1] < minimum_seconds:
        elapsed = times[-1] if times else 0
        raise ValueError(f"observed {elapsed:g} of {minimum_seconds:g} required seconds")
    if times[0] != 0 or not all(map(isfinite, times)) or any(a >= b for a, b in zip(times, times[1:])):
        raise ValueError("memory sample times must start at zero and increase")

    sent = checkpoints(SERVER_CHECKPOINT, server)
    received = checkpoints(CLIENT_CHECKPOINT, client)
    verify_trace(range(1, len(times)), sent, "workload", "server")
    verify_trace(sent, received, "server", "client")

    first_checkpoint = next(i for i, line in enumerate(client) if CLIENT_CHECKPOINT.search(line))
    rss = [float(row["client_rss_mib"]) for row in rows]
    heap = [float(row["client_heap_used_mib"]) for row in rows]
    if any(not isfinite(value) or value < 0 for value in [*rss, *heap]):
        raise ValueError("memory samples must be finite and nonnegative")
    warmed = [value for time, value in zip(times, rss) if time >= 60]
    return {
        "observed_seconds": times[-1],
        "paired_checkpoints": len(received),
        "memory_samples": len(times),
        "client_rss_mib": {
            "first": rss[0], "last": rss[-1], "peak_sample": max(rss),
            "median_after_60_seconds": median(warmed) if warmed else None,
        },
        "client_heap_mib": {"min_sample": min(heap), "max_sample": max(heap), "last": heap[-1]},
        "client_full_gc_count": int(rows[-1]["client_full_gc"]),
        "server_tick_lag_warnings": sum("Can't keep up!" in line for line in server),
        "client_errors_after_first_checkpoint": sum(
            bool(re.search(r"/(?:ERROR|FATAL)\]:", line)) for line in client[first_checkpoint:]
        ),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("fixture", type=Path, help="Parent directory containing one folder per server")
    parser.add_argument("case", nargs="+", help="Server folder and required duration, e.g. vanilla:180")
    args = parser.parse_args()
    result = {}
    for target in args.case:
        name, separator, seconds = target.rpartition(":")
        if not separator or not name or not seconds.isdecimal() or int(seconds) < 1:
            parser.error(f"expected server folder:positive seconds, got {target!r}")
        if name in result:
            parser.error(f"duplicate server folder: {name!r}")
        try:
            result[name] = read_case(args.fixture / name, int(seconds))
        except (OSError, ValueError, KeyError) as error:
            parser.exit(1, f"{name}: {error}\n")
    print(json.dumps(result, indent=2))


if __name__ == "__main__":
    main()
