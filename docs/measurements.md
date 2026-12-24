# Replay Tool: measurements

The targets are those of `docs/requirement.md`, section 15, for the sample handler. Everything here was measured on
one laptop, an Apple M5 Max with 18 cores and 64 GB, where Docker runs in a colima VM of 10 CPUs and 24 GiB. The
targets name a laptop with 8 cores; the VM has two more.

## An hour of 50,000 runs, and lanes

`make bench` starts a stack of its own with one tool instance, so that lanes are the only thing that replays runs
side by side, and replays the busiest hour of the bench data with each lane count. The time is the hour's `replay`
step from `GET /replays/{id}/timings`: first run to last, without the claim, the image pull, the JVM start or the
save. It rewrites the block below.

<!-- bench:begin -->
Measured 2026-12-24 by `make bench` on: Apple M5 Max, 18 cores, 64 GB; Docker has 10 CPUs and 23 GB.

Hour 2026120813, 49,658 runs, image v1, one tool instance. Each figure is the median of 3 replays.

| Lanes | Coverage | Fresh JVM, s | runs/s | Warm JVM, s | runs/s | Warm speed-up over 1 lane |
|---|---|---|---|---|---|---|
| 1 | on | 1.36 | 37,000 | 0.87 | 57,000 | 1.0× |
| 2 | on | 1.23 | 41,000 | 0.52 | 95,000 | 1.7× |
| 4 | on | 1.05 | 47,000 | 0.31 | 161,000 | 2.8× |
| 8 | on | 1.00 | 50,000 | 0.27 | 183,000 | 3.2× |
| 8 | off | 0.95 | 52,000 | 0.24 | 208,000 | 3.7× |
<!-- bench:end -->

- **Fresh JVM** is the hour replayed alone, by a replay JVM that has run nothing before. This is the figure for the
  target "an hour of 50,000 runs in under 2 minutes with coverage on": **1.0 s at 8 lanes**. About 0.7 s of every
  figure in this column is the JVM compiling the code it runs for the first time, which lanes do not shorten, so
  the column is nearly flat.
- **Warm JVM** is the same hour as the fifth and last of a five-hour replay, after 160,000 runs in the same JVM. This
  is what an hour costs in a replay of days, and the column that shows what lanes do.
- **The curve.** Two lanes are 1.7 times as fast as one, four are 2.8 times, eight are 3.2 times. Past four lanes
  the hour gains little although CPUs are free. At 180,000 runs a second the lanes are no longer what the hour
  waits for; the likely limit is the hour's one reader thread, which fetches and decompresses the row groups. This
  was not profiled.
- **Coverage.** Without JaCoCo the warm hour takes 0.24 s against 0.27 s: coverage costs about a tenth here, not the
  40% of the production handler. JaCoCo slows only the handler's own classes, and the sample handler is small next
  to the decoding and comparing around it.
- **Two instances.** The playground runs two instances, and each brings its own replay JVM and lanes to the same
  replay. A replay there is faster than this table says, and stops gaining at fewer lanes.

## A three-day replay, and the memory of the tool

`make test-volume-replay` loads three days at up to 50,000 runs an hour (72 hours, 1,706,334 runs, seed 42) into a
stack of its own with two instances and replays them on image v2, where nine runs in ten are not a Match, so every
busy hour stores its limit of 10,000 non-Match runs.

- The replay finishes in **17 s**, every hour finished and saved by exactly one attempt, and its groups equal what
  the loader planted.
- It then replays the same three days three more times and reads the resident memory of each tool process (not its
  replay JVM) for as long as they run. Median per replay: 433, 441, 452 MiB on one instance and 429, 445, 447 MiB on
  the other; the highest single reading was 554 MiB. The tool's heap is 512 MiB.
- Run by hand, twenty such replays in a row (60 days of hours, 34 million runs) moved the median from 418 to 494 MiB
  on the instance that also answered the test's polling, and from 408 to between 450 and 472 MiB on the other, where
  it stayed from the sixth replay on.

What this proves and what it does not: the tool replays 60 days of busy hours in a 512 MiB heap, and it exits when
that heap is full, so it does not keep what it saves hour by hour. Resident memory is what the JVM has taken from
the system, not what it still needs, so the slow rise on one instance cannot be told apart from the heap growing
towards its limit. The tool has no heap figure to read: attaching to it is turned off, by design.

## The report of a seven-day replay

`make test-volume-finalize`: 168 hours with 10,000 stored non-Match runs each, 1,680,000 rows. The report is built in
**2.3 s**, under the default statement timeout of 30 s and a heap of 512 MB. The whole test, with writing the rows,
takes 15 s.

## How long the tests take

| Command | Time |
|---|---|
| `make test` | 5.5 to 5.7 min |
| of which the Scala checks and tests: 723 tests | 2 min |
| of which the end-to-end tests: 35 tests, with starting and removing their stack | 3.3 min |
| `make test-volume-finalize` | 18 s |
| `make test-volume-replay` | 2.1 min |
| `make bench` | 2.9 min |
