# Replay Tool: measurements

The targets are those of `docs/requirement.md`, section 15, for the sample handler, "on a laptop with 8 cores".
Everything here was measured on one laptop: an Apple M5 Max with 18 cores and 64 GB, where Docker runs in a colima
VM of 10 CPUs and 24 GiB.

**The build each figure is of.** A figure holds for the build it was measured on, and only the command that made it
makes it again. The table of `make bench`, the figures quoted from it and the time of `make bench` are of
2026-12-27, with the sample handlers on Scala 2.13 and the kit. Every other figure is of 2026-12-24, on a build
whose sample handlers were Scala 3 and whose queue had no back-off, outage limit or cleanup: the figures "by hand",
the three-day replay, the memory of the tool, the report of a seven-day replay and the times of the two volume
commands.

**The 8 cores.** The bench and the volume replay lay `e2e/compose.cpus.yml` over `docker-compose.yml`, which gives
every container of their stack the same 8 CPUs (`cpuset: 0-7`): both tool instances, their replay JVMs, Postgres,
MinIO and the registry. A JVM inside counts 8 processors. `E2E_CPUS` names another number, and the run stops before
anything is built when Docker has fewer. This is 8 CPUs of a faster machine, not a laptop with 8 cores: the VM's
other two CPUs and the host take the work of Docker itself, and the playground stack stood idle beside the runs.

`make bench` rewrites the table below; the sentences around it are written by hand. Figures marked "by hand" come
from scripts run once against the same stack and are not kept in the repository. The last section lists what was
not done or was done differently.

## An hour of 50,000 runs, and lanes

`make bench` starts a stack of its own with one tool instance, so that lanes are the only thing that replays runs
side by side, and replays the busiest hour of the bench data with each lane count. The time is the hour's `replay`
step from `GET /replays/{id}/timings`: first run to last, without the claim, the image pull, the JVM start or the
save.

No request can name lanes: the number is the `REPLAY_LANES` of the instance that starts the replay. So the bench
creates its instance again with that setting before it measures a lane count (`e2e/compose.lanes.yml` passes it on to
`tool-1`), and checks on every replay that it ran with the lanes of its row in the table.

<!-- bench:begin -->
Measured 2026-12-27 by `make bench` on: Apple M5 Max, 18 cores, 64 GB; Docker has 10 CPUs and 23 GB, of which the stack's containers share 8 CPUs.

Hour 2026120813, 49,658 runs, image v1, one tool instance. Each figure is the median of 3 replays.

| Lanes | Coverage | Fresh JVM, s | runs/s | Warm JVM, s | runs/s | Warm speed-up over 1 lane |
|---|---|---|---|---|---|---|
| 1 | on | 1.44 | 34,000 | 0.88 | 56,000 | 1.0× |
| 2 | on | 1.25 | 40,000 | 0.52 | 96,000 | 1.7× |
| 4 | on | 1.06 | 47,000 | 0.29 | 171,000 | 3.0× |
| 8 | on | 1.18 | 42,000 | 0.24 | 209,000 | 3.7× |
| 8 | off | 1.05 | 47,000 | 0.19 | 261,000 | 4.7× |
<!-- bench:end -->

- **Fresh JVM** is the hour replayed alone, by a replay JVM that has run nothing before. This is the figure for the
  target "an hour of 50,000 runs in under 2 minutes with coverage on": **1.2 s at 8 lanes, 1.4 s at 1 lane**. The
  column is nearly flat because the JVM is compiling the code it runs for the first time: by hand, in the first hour
  of a replay the JIT compiler's threads used 2.2 to 2.5 CPUs at 2, 4 and 8 lanes, and 1.2 at 1 lane.
- **Warm JVM** is the same hour as the fifth and last of a five-hour replay, after 160,000 runs in the same JVM. This
  is what an hour costs in a replay of days, and the column that shows what lanes do.
- **The curve.** Two lanes are 1.7 times as fast as one, four are 3.0 times, eight are 3.7 times.
- **What limits it.** By hand: the time every thread of the tool's container spent on a CPU and waiting for one
  (`/proc/<pid>/task/<tid>/schedstat`, read every 45 ms) while a five-hour replay ran, over the warm hours, 38,000
  to 47,000 runs each.

  | Lanes | Lane threads on a CPU | Lane threads waiting for a CPU | Reader thread on a CPU | All threads of the container on a CPU |
  |---|---|---|---|---|
  | 1 | 0.98 | not read | 0.06 | 1.3 |
  | 2 | 1.9 | not read | 0.12 | 2.3 to 2.6 |
  | 4 | 3.5 to 3.8 | 0.02 to 0.10 | 0.2 | 4.4 to 5.2 |
  | 8 | 4.7 to 5.9 | 1.0 to 1.4 | 0.2 to 0.3 | 6.1 to 6.9 |

  The last column includes the reading itself, about 0.1 of a CPU. MinIO and Postgres run on the same 8 CPUs and
  were not read.

  - Up to four lanes every lane is on a CPU for about nine tenths of the hour or more, and CPUs stand free.
  - At eight lanes the lanes are on a CPU for 60 to 75% of the hour. Together they waited for a CPU the equivalent
    of 1.0 to 1.4 lanes, so they were short of CPU for part of the hour: they share the 8 with the JIT compiler (0.3
    to 0.9), the reader, the garbage collector and the tool's own process. Whether all 8 were in use is not shown:
    the container's threads account for 6.1 to 6.9.
  - The reader is not the limit: it used a quarter of one CPU.
  - That leaves the equivalent of 1 to 2 lanes neither running nor waiting for a CPU, so blocked: on an empty work
    queue while the reader fetches the hour's second row group from the bucket, or on a lock the lanes share.
    **Which of the two is not known.** Attaching a profiler to the replay JVM is turned off by design, and no build
    with it turned on was measured.
- **Coverage.** Without JaCoCo the warm hour takes 0.19 s against 0.24 s, and the fresh one 1.05 s against 1.18 s:
  coverage costs an eighth to a quarter here. JaCoCo slows only the handler's own classes, and the sample handler is
  small next to the decoding and comparing around it, so a handler with more code of its own pays more. The bench
  fails when eight lanes without coverage are not faster than eight lanes with it.

## A three-day replay

`make test-volume-replay` loads three days at up to 50,000 runs an hour (72 hours, 1,706,334 runs, seed 42) into a
stack of its own with two instances and replays them on image v2 with the default 4 lanes, where nine runs in ten
are not a Match, so every busy hour stores its limit of 10,000 non-Match runs. The command was run twice, and each
run replays the three days four times.

- From the request to the stored report a replay takes **14.4 to 15.1 s** (eight replays), about 115,000 runs a
  second with both instances on the same 8 CPUs. That includes the image pull, two JVM starts and the report.
- Every hour was finished and saved by exactly one attempt, and the groups equal what the loader planted.
- **Hours in flight.** In one of these replays, at 53 of the 70 borders between one hour and the next on the same
  instance the next hour was claimed before the last run of the one before. From its first run to its last, one
  instance spent 11.4 of 11.7 s in the `replay` step of some hour, the other 9.78 of 9.82 s.

## The memory of the tool

The same command replays the three days three more times and reads, for as long as they run, the resident memory of
each tool process (not its replay JVM) and the `memory` of `GET /service/readiness`. The tool's heap is 512 MiB.

| | Instance 1 | Instance 2 |
|---|---|---|
| Resident, median of each of the three replays, MiB: first run | 471, 492, 521 | 482, 523, 521 |
| second run | 464, 463, 470 | 458, 488, 483 |
| Resident, highest reading, MiB | 615 and 623 | 634 and 619 |
| Heap used, lowest reading of each replay, MiB: first run | 37, 50, 47 | 36, 41, 40 |
| second run | 43, 43, 46 | 49, 45, 43 |

By hand, twenty such replays in a row on one stack (60 days of hours, 34 million runs):

| | Instance 1 | Instance 2 |
|---|---|---|
| Heap used, lowest reading: replay 1 | 26 MiB | 27 MiB |
| replays 2 to 20 | 33 to 55 MiB, no trend | 40 to 53 MiB, no trend |
| Heap used, highest reading of all | 218 MiB | 239 MiB |
| Non-heap, median: replay 1, 10, 20 | 112, 128, 125 MiB | 108, 132, 127 MiB |
| Resident, median: replay 1, 10, 20 | 421, 495, 517 MiB | 457, 547, 548 MiB |
| Resident, highest reading of all | 633 MiB | 647 MiB |

What this shows. Heap used is read between collections, so it holds garbage; its lowest reading in a replay is the
nearest figure to what the tool still needs. That figure stays between 33 and 55 MiB from the second replay to the
twentieth, and the heap never held more than 239 of its 512 MiB. So the memory the tool needs does not grow with
the hours or the runs replayed. Resident memory is what the JVM has taken from the system and not given back: it
rose by about 90 MiB over the twenty replays and stayed under 650 MiB. The volume test holds every reading under
one and a half times the heap, 768 MiB, and the third replay's median under 1.2 times the first's.

## The report of a seven-day replay

`make test-volume-finalize`: 168 hours with 10,000 stored non-Match runs each, 1,680,000 rows. The report is built in
**2.2 s**, under the default statement timeout of 30 s and a heap of 512 MB. The whole test, with writing the rows,
takes 15 s. It runs on the host with Postgres in a container, not on the 8 CPUs.

## How long the commands take

| Command | Time |
|---|---|
| `make bench` | 3.8 min |
| `make test-volume-finalize` | 18 s |
| `make test-volume-replay` | 1.8 min |

Each with the tool's image already built and the Scala code already compiled. `make test` has no figure here.

## Against the targets, and what was not done

This is the report that section 16 of the requirement asks for, in its row of `docs/measurements.md`.

### The targets of section 15

| Target | Measured | Met |
|---|---|---|
| An hour of 50,000 runs replays in under 2 minutes with coverage on | 1.2 s at 8 lanes in a fresh JVM, 1.4 s at 1 lane; the hour has 49,658 runs | yes |
| Memory of the tool's process does not grow with the hours or runs of a replay | 60 days of busy hours, 34 million runs: the least heap in use stays between 33 and 55 MiB from the second replay to the twentieth, in a heap of 512 MiB; resident memory rises by about 90 MiB and stays under 650 MiB | yes for the memory the tool needs; resident memory was still rising slowly at the twentieth replay |
| Adding lanes speeds up an hour until the CPU is full; the curve for 1, 2, 4 and 8 lanes | warm JVM: 1.0×, 1.7×, 3.0×, 3.7×; at 8 lanes on 8 CPUs the lanes wait for a CPU | to 4 lanes: yes. At 8: the lanes wait for a CPU part of the hour, but the 8 CPUs are not shown to be full, and the equivalent of 1 to 2 lanes is blocked on something not found |

All on 8 CPUs of a VM on an 18-core laptop, not on a laptop with 8 cores.

### Not done, or done differently, and why

Recorded values. Each is a limit of the design that only a change of the handler contract closes:

- **A recorded value used as a map key can be stored and shown.** A path segment is kept when it has the shape of a
  name, and a key that starts with a letter and has no hyphen-separated part that starts with a digit or is eight or
  more hex digits has that shape: a surname, `SKU_12345`, `user42`, `WH-A12`. The mock data has no such key, so the
  canary tests pass. A handler whose output or requests are keyed by such values would put them in the database and
  the report, against the rule that no recorded value is stored. Closing it means deciding by position, not by
  shape: the adapter would say which paths are maps, which is a change of the contract.
- **A real name that looks like an id is treated as one.** A field `address-line-1` is shown as `*`. A service or an
  operation named `charge-3ds` makes every run that calls it `unit failed`. Loosening the rule for call names lets an
  id through as a call name. `docs/adapter.md` states both under Known limits.
- **A reason's detail is free text on the wire.** The tool refuses a frame whose path names a call that is not a
  name, but the `detail` of a reason is stored as the engine sent it. The engine builds it from generalised paths and
  checked call names; the tool does not check it a second time.

Measurements:

- **A laptop with 8 cores.** None was at hand. The stack was held to 8 CPUs of a larger machine (above).
- **What blocks the lanes at eight,** and whether the 8 CPUs are then full. Not found (above).
- **Memory over very long runs.** Shown to 60 days of hours. Resident memory was still rising slowly then; the heap
  in use was not.
- **An hour of more than one row group with a slow handler.** The tool sends the next hour when less than one row
  group of the held hour is unread, which it learns from a `Progress` every 5,000 runs. With the sample handler the
  next hour arrives in time (above). A handler that takes seconds per run was not measured.
- **The cost of coverage** (section 10) is small with the sample handler. JaCoCo slows only the handler's own
  classes, and the sample handler is small next to the decoding and comparing around it: coverage costs an eighth
  to a quarter. The bench therefore asserts only that eight lanes without coverage replay the warm hour faster
  than eight lanes with it, and no ratio. End-to-end test 5 asserts what does not depend on the clock: a replay with
  coverage off starts its replay JVM without the agent.

The playground (section 4):

- **MinIO image.** `pgsty/minio`, because `minio/minio` is no longer published.
- **Registry port.** The registry is on host port 5050. macOS AirPlay holds 5000. Inside the network it is still
  `registry:5000`.
- **The registry asks for no credentials.** The tool can read one that does (`REGISTRY_USER`, `REGISTRY_PASSWORD`),
  which is tested against a real `registry:2` with a password file, not in the playground or end to end.
- **"Adding an approved rule"** in end-to-end test 2 is a third image, `PR-3`. Rules are code in the image, so a
  rule changes with a new image and never in a running tool.

Replaying (sections 6, 7 and 10):

- **The engine comes with the tool, not with the image.** The replay JVM runs the engine from the tool's own image
  and loads the handler's jars from the replay image. A tool and its engine are therefore always the same version,
  and a replay JVM that does not speak the tool's version cannot happen in a deployment. The check
  exists and is tested with a fake engine that speaks version 0.
- **Reading from a row for a count.** `RunReader.read(from, count)` is built and tested. Nothing in the tool calls
  it with anything but a whole file: a replay always reads whole hours.
- **The first hours of an instance.** An instance that joins a replay pulls the image and starts its JVM before its
  first hour, and its lanes have nothing to replay until then. That is paid once per replay and instance.
- **The description is cached per image digest and handler,** not per commit and handler. A commit pushed twice
  with different jars has two digests, and the digest is what a replay pins.

Images and pages (sections 11 and 13):

- **The disk cache removes the image used longest ago,** not the oldest: an image that old replays still use is
  worth more than a newer one nobody replays.
- **The Bearer flow** sends the user and the password to the token service the registry names, as the protocol asks.
  A registry on `https` that names a token service on `http` is not refused. The tests that a redirect to another
  host gets no `Authorization` use the Basic flow; the Bearer token passes the same guard and has no such test of
  its own.
- **Polling.** A replay's page asks every 3 s until the replay has its `finishedAt`. The two lists ask every 3 s
  while something is live and every 30 s otherwise; the Service page asks every 30 s. "Every few seconds" holds for
  live pages only.
- **Memory on the Service page is of one instance,** the one that answered. `GET /service/readiness` carries no
  instance id, so the page cannot show the instances side by side.
- **Pages and the mock-ups.** `design/` holds the mock-ups the pages started from. They are not a specification:
  where the two differ, the pages and `docs/requirement.md` hold. The pages differ on purpose in this:
  - No sign-off panel, sign-off checks or sign-off answer, which the Overview, Replaying, Queued and Failed mock-ups
    show: the report gives no judgement of its own (`docs/api.md`, "One replay").
  - Stop asks for confirmation in a centred dialog, which the mock-ups do not have.
  - The banner of a failed replay has no second "Replay again": the header's is just above it.
  - The Coverage gaps view keeps the pane widths of the file view. The mock-up's layout assumes the source text is
    not served, and here it is.
  - The list of runs scrolls and has no "Show 300 more".
  - The Coverage tab has no "covered / not covered" label: the report has no such status.
  - The Queued page has no estimate of what will run: the API has nothing to make one from.
  - Dates are the browser's own date inputs, not the mock-up's fields.
  - A group's detail has no × on its Mismatch label.
  - No lanes field, which the mock-ups show: lanes are a setting.
  - The source view tints a covered line green; the mock-up tints only the partly covered and the missed lines.
  - The switch between the light and the dark theme is a button in the top bar; the mock-ups show no control for it.
- **Pages, known faults:**
  - A pick list is cut off by a card that clips its content. The two cards that hold one today do not clip; a third
    would have to do the same.
  - A page whose chunk failed to load shows its message again until the browser reloads, because the failed import
    is remembered.
  - A row's Actions menu closes on any scroll, so in a short window it can close as it opens.

The adapter (section 5):

- **The contract jar, the kit and the image-build container reach no shared repository.** `./gradlew publishKit` writes
  the two jars to a folder of this repository, and the container is built here. A shared repository and a registry
  need an address and credentials the owner has (`docs/adapter.md`, steps 1 and 5).
- **One tool deployment per handler repository.** The tool reads one registry repository, and `PR-<n>` tags are per
  repository.
- **Only a Scala adapter is shown.** A second listing in Java would have to be kept in step with the sample; the
  guide says in two sentences what differs.

Open in the code:

- The rule for a name is written in two places, `replay.domain.Name` and `replay.adapter.Name`, because
  `adapter-api` must not be on the tool's class path. One shared list of names is run by the tests of both.
- The describe JVM and the replay JVM run as the tool's user. The cleared environment of the describe JVM is no
  boundary (`docs/architecture.md`, section 14, "What the tool leaves to its deployment").
- While the tool answers a registry's 401, that answer's connection stays open until the request sent again is
  done. It happens once per earned authorization.

What the tool leaves to its deployment (sign-in, a boundary around handler code, retention, metrics, backups) is in
`docs/architecture.md`, section 14.
