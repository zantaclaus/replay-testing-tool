# Replay Tool: measurements

The targets are those of `docs/requirement.md`, section 15, for the sample handler. Everything here was measured on
one laptop, an Apple M5 Max with 18 cores and 64 GB, where Docker runs in a colima VM of 10 CPUs and 24 GiB. The
targets name a laptop with 8 cores; the VM has two more.

Every figure here was measured before the fixes that followed the code review, and none was measured again. Three
of those fixes change what an hour costs: the reader hands runs to the lanes in batches of 128 as they are decoded,
where it handed over a whole row group; the sample handler makes its trace id without `UUID.randomUUID`, whose lock
all lanes shared; and an instance claims its next hour as soon as the replay JVM has answered for one. `make bench`
rewrites the table below; the sentences around it are written by hand. The last section lists what was not done or
was done differently.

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
  the hour gains little although CPUs are free, so the target "until the CPU is full" is not met at eight lanes in
  this table. The review profiled it. The hour's one reader thread was not the limit. Two things were: the lock
  inside `UUID.randomUUID`, which the sample handler took for every trace id on every lane, and the reader handing
  a row group to the lanes only when all of it was decoded, which left lanes idle. Both are changed in the code
  (above). The curve after the changes has not been measured.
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
towards its limit. When this was measured the tool had no heap figure to read, because attaching to it is turned
off by design. `GET /service/readiness` has since gained `memory` (heap used, heap limit, non-heap), which a longer
run can watch; no such run was made.

## The report of a seven-day replay

`make test-volume-finalize`: 168 hours with 10,000 stored non-Match runs each, 1,680,000 rows. The report is built in
**2.3 s**, under the default statement timeout of 30 s and a heap of 512 MB. The whole test, with writing the rows,
takes 15 s.

## How long the tests take

| Command | Time |
|---|---|
| `make test` | 5.5 to 5.7 min |
| of which the format check and the Scala tests of every module | 2 min |
| of which the end-to-end tests, with starting and removing their stack | 3.3 min |
| `make test-volume-finalize` | 18 s |
| `make test-volume-replay` | 2.1 min |
| `make bench` | 2.9 min |

Timed before the review's fixes, which added tests: the end-to-end suite was 35 tests then and is 37 now.

## Against the targets, and what was not done

This is the report that section 16, item 5 of the requirement asks for.

### The targets of section 15

| Target | Measured | Met |
|---|---|---|
| An hour of 50,000 runs replays in under 2 minutes with coverage on | 1.0 s at 8 lanes in a fresh JVM, 1.36 s at 1 lane; the hour has 49,658 runs | yes |
| Memory of the tool's process does not grow with the hours or runs of a replay | 60 days of busy hours, 34 million runs, replayed in a 512 MiB heap; median resident memory 418 to 494 MiB on one instance, 408 to 450-472 MiB on the other | bounded: yes. Flat: not shown |
| Adding lanes speeds up an hour until the CPU is full; the curve for 1, 2, 4 and 8 lanes | warm JVM: 1.0×, 1.7×, 2.8×, 3.2× | measured; the CPU was not full at 8 lanes |

All on a VM of 10 CPUs, not on 8 cores, and all before the review's fixes.

### Not done, or done differently, and why

Measurements:

- **8 cores.** The targets name a laptop with 8 cores. The Docker VM has 10 CPUs. No run was made on 8.
- **Memory over very long runs.** Shown to 60 days of hours and no further. Resident memory rose slowly on one
  instance and stayed under the heap limit; whether it would stay flat for longer was not measured.
- **The lane curve after the fixes.** Not measured again, so the table does not show what the batching reader and
  the new trace id gained.
- **The 40% cost of coverage** (section 10) cannot be reproduced with the sample handler. JaCoCo slows only the
  handler's own classes, and the sample handler is small next to the decoding and comparing around it: coverage
  costs about a tenth. End-to-end test 5 therefore asserts only that a replay without coverage spends less time
  replaying, and no ratio.

The playground (section 4):

- **`SIGN_OFF_MIN_FULL_DAYS=0`.** The default is 3 full days. The playground sets 0 so that the 3-hour replays of
  the README and of the end-to-end tests can be ready to sign off.
- **MinIO image.** `pgsty/minio`, because `minio/minio` is no longer published.
- **Registry port.** The registry is on host port 5050. macOS AirPlay holds 5000. Inside the network it is still
  `registry:5000`.
- **Tags `v1` and `v2`.** The sample images are pushed as `PR-1` (v1), `PR-2` (v2) and `PR-3` (v2 with its rounding
  rule approved), each also under a commit. No tag named `v1` or `v2` is pushed: the tool accepts a commit, a
  `PR-<n>` tag or a pin and nothing else (section 11).
- **"Adding an approved rule"** in end-to-end test 2 is a third image, `PR-3`. Rules are code in the image, so a
  rule changes with a new image and never in a running tool.

Replaying (sections 6, 7 and 10):

- **The engine comes with the tool, not with the image.** The replay JVM runs the engine from the tool's own image
  and loads the handler's jars from the replay image. A tool and its engine are therefore always the same version,
  and "a replay JVM from an older image that does not speak the protocol" cannot happen in a deployment. The check
  exists and is tested with a fake engine that speaks version 0.
- **Reading from a row for a count.** `RunReader.read(from, count)` is built and tested. Nothing in the tool calls
  it with anything but a whole file: a replay always reads whole hours.
- **Two hours in flight at the border.** The tool claims the next hour when the JVM first reports the total of the
  one it holds, or answers for it. The engine reports progress once a second, and an hour of the sample handler
  replays in less than that. So for this handler the next hour is usually claimed when the first is answered, and
  lanes can idle for that moment. The engine does not yet report the total at once when it is counted.
- **The description is cached per image digest and handler,** not per commit and handler. A commit pushed twice
  with different jars has two digests, and the digest is what a replay pins.

Images and pages (sections 11 and 13):

- **The disk cache removes the image used longest ago,** not the oldest. The requirement says it "keeps the newest
  images". An image that old replays still use is worth more than a newer one nobody replays.
- **Polling.** A replay's page asks every 3 s while it is live. The two lists ask every 3 s while something is
  live and every 30 s otherwise; the Service page asks every 30 s. "Every few seconds" holds for live pages only.
- **Pages and the mock-ups.** Stop asks for confirmation in a centred dialog, which the mock-ups do not have. The
  failed Overview has no separate table of failed hours and no second "Replay again", because the Hours tab and the
  header already have them. The Coverage gaps view keeps the mock-up's pane widths and has no search. The Service
  page does not show the new `memory` figures. The saved screenshots in `web/screenshots/` predate these changes.

The adapter (section 5):

- **Neither the contract jar nor the image-build container is published.** That needs a repository address and
  credentials the owner has. A handler repository gets both from this one by hand (`docs/adapter.md`, steps 1
  and 5).
- **One tool deployment per handler repository.** The tool reads one registry repository, and `PR-<n>` tags are per
  repository.
- **The tool cannot read a registry that asks for credentials.** `image-build` can push to one; the tool's reader
  sends none.
- **A rule pattern that names an id-like segment,** such as `state:/batches/ABC-123/total`, is accepted and never
  matches. Refusing it needs a second pattern grammar in the contract file.
- **Only a Scala adapter is shown.** A second listing in Java would have to be kept in step with the sample; the
  guide says in two sentences what differs.

Open after the code review, in the code:

- `ImagePin.digest` is text, not a `Digest`.
- The `tool` packages `queue` and `report`, and `replays` and `report`, still import each other.
- The handler name's shape is written in three places (`domain`, `Rule.java`, the engine).
- The describe JVM runs as the tool's user, with an empty environment but not as a second user.
- `image-build` would send its Bearer token to an upload address on another host if a registry redirected there.
  `registry:2` does not.
- `mock-data`'s `LoaderSpec` names the MinIO image itself; the other three tests share one constant.
- Nothing checks that `contract/replay.source.json` is long enough for the lines the coverage sample names.

Nothing else in the requirement was knowingly left out.
