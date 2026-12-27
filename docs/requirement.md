# Replay Tool: requirement

What the tool must do. How it is built, and why, is in `docs/architecture.md`.

## 1. What this is

The Replay Tool proves that a rewritten task handler behaves like the one in production. Production recorded every run
of the handler: the input it got, each call it made to another service with the answer it got back, and the output it
wrote. The tool replays those recorded runs through the new code, answers the new code's calls from the recording,
compares what the new code produced with what production produced, and gives the engineer a report: which runs match,
which do not and why, and how much of the new code the replay actually ran.

The report gives facts and no judgement. Whether a replay is good enough to trust the new code is for its reader to say.

## 2. Goals

1. Replay recorded runs through a new build of a handler and report the result (sections 4 to 12).
2. Code that a new engineer can read and change with confidence:
   - Clean and simple. Each module has one job and a small interface.
   - No comments that restate the code, no speculative abstractions, no dead code, no "manager"/"helper"/"util"
     dumping grounds, no defensive checks for cases that cannot happen, no TODOs.
   - Names from the domain (section 3), used the same way everywhere: code, API, database, pages and docs.
3. A handler that is easy to onboard. Adding a new handler to the tool is a small, obvious piece of work (section 5).
4. Tests at every level, including end-to-end tests that run the whole system from the API to the pages against real
   containers (section 14).
5. Everything runs on a laptop with `docker compose` and mock data. No access to any real database, bucket, registry or
   warehouse.

## 3. Domain words

Use these words and only these.

| Word | Means |
|---|---|
| Handler | The code under test: a task handler that takes an input, calls other services, and produces an output |
| Run | One recorded execution of the handler in production: its input, its calls with their answers, its output |
| Call | One request the handler made to another service during a run, with the answer production got |
| Hour | All runs whose recorded time falls in one hour, written `yyyyMMddHH` in the production zone (Asia/Bangkok). The unit the export is written in |
| Replay | Running one handler, built from one image, over a range of hours, and its report |
| Image | A versioned package of the handler code to replay, pulled from an OCI registry and pinned by digest |
| Adapter | What connects a handler to the tool (section 5) |
| Instance | One running copy of the tool. Several share one database |
| Lane | What replays one run at a time inside the replay JVM. Several lanes replay several runs at once (section 7) |
| Attempt | One try of one instance at one hour |
| Verdict | The outcome of one replayed run: **Match**, **Expected mismatch**, **Mismatch** or **Couldn't replay** |
| Reason | Why a run is not a Match: a kind (below) and a short detail that names a field, a call or a setting, never a value |
| Difference | One place where the new output or a new request is not what production recorded, named by a path and a kind |
| Rule | An approved or proposed statement about a known difference: ignore a field, accept a difference as expected, compare presence only, mask a value |
| Group | Runs with the same verdict and reason, shown together in the report |
| Coverage | Which lines of the handler code the replay ran, measured with JaCoCo |
| Speed test | A read-only measurement of how fast one hour of runs can be read from the warehouse or from S3 |

Reason kinds: `out of scope`, `missing data`, `bad input`, `timeout`, `unit failed`, `unrecorded call`,
`new-path error`, `difference`, `approved rules`. `bad input`, `timeout` and `unit failed` are **replay errors**: they
count towards the error share in the report's totals. `out of scope` and `missing data` do not.

## 4. The playground

A `docker-compose.yml` starts everything the tool needs, and nothing that reaches outside the laptop:

| Service | Stands in for | Notes |
|---|---|---|
| Postgres 16 | The tool's database | The only queue and the only store of results |
| MinIO | The S3 bucket of recorded runs | Read-only for the tool. The mock data loader writes to it |
| OCI registry (`registry:2`) | The image registry | Holds the replay images of the sample handler |
| MySQL 8 | The warehouse | Only the speed test reads it |
| The tool, 2 instances | The production pods | Same image, same database, so the behaviour with several instances is real |

With it:

- **A sample handler** that looks like real business code: it takes a task input, calls at least two other services
  (one of them more than once per run), applies some branching logic, and produces a state per work item. Two versions
  of it: **v1**, which is what "production" ran, and **v2**, the rewrite, with a few deliberate differences (a renamed
  field, a rounding change, one new call, one bug) so the report has something real to show.
- **A mock data generator** that runs v1 over generated inputs and records each run (input, calls with answers,
  output) as production would. It writes the export to MinIO and the same task rows to MySQL. It is deterministic from
  a seed and able to produce at least 3 days of hours at up to 50,000 runs per hour, with a realistic spread (quiet and
  busy hours, a few malformed runs, a few runs that call a service the recording lacks). The records include fake
  personal fields (a member id, a name, an email), so the rule that no recorded value is ever logged (section 13) can be
  tested.
- **An image build** for the sample handler, so v1, v2 and v2 with its rule approved are pushed to the registry under
  their commits and as `PR-1`, `PR-2` and `PR-3`, the same way a CI job would.
- A `README.md` that takes a new engineer from `git clone` to a finished replay in the browser in a few commands.

## 5. The adapter and the handler contract

An adapter connects one handler to the tool. The guide an adapter author follows is `docs/adapter.md`.

**How an adapter is written.**

- **In Scala, through the kit** (`kit/`, the jar `io.replay:replay-kit`). The kit serves a handler written in Scala
  2.13 that takes its clients as traits and returns its output or a `Future` of it. It derives a fake client from each
  client trait, so the adapter is a description, a list of codecs and one method.
- **The Java contract is underneath** (`adapter-api/`, the jar `io.replay:replay-adapter-api`, Java 17, no
  dependencies). The kit implements it, the replay JVM knows nothing else of an adapter, and a handler the kit cannot
  serve may implement it directly.
- **Not a goal for now:** an adapter for a handler of another kind (the legacy agent), recorded context, recorded call
  failures and call-order checks. None is built. The system must stay generic enough to take another kind of adapter
  later without a change to what exists: `docs/architecture.md`, "Other kinds of adapter later".

**Outcomes.**

1. **Onboarding is small.** Connecting a new handler is one small piece of code next to the handler, plus its rules.
   The sample handler's adapter is short enough to read in a minute, and is written by following the guide.
2. **The tool can replay a run.** From a recorded run, build the handler's input, run the new handler code, and collect
   what it produced in a form that can be compared with the recorded output.
3. **Calls are answered from the recording.** Every call the new code makes to another service is answered with what
   production got for the matching call in that run. A call with no recorded match fails the run as `unrecorded call`,
   named by service and operation. Matching handles a service called more than once in a run. The handler code under
   test does not need to know it is being replayed.
4. **Differences are explained.** The comparison names each difference by a path (`state:/allocation/total`,
   `call:quota.reserve:request/traceId`), and rules apply to path patterns with wildcards. Path segments that are not
   names (list indexes, ids) generalise, so one difference across many runs forms one group.
5. **Out of scope runs are recognised.** The adapter says which recorded runs belong to the handler and which states it
   knows, so runs it never handled are `out of scope`, not mismatches.
6. **Coverage scope.** The adapter says which packages and classes are the code under test, so coverage measures them
   and nothing else.
7. **One version for many handlers.** One image can hold several handlers. The image says which handlers it has, so the
   pages can offer them without running any of its code.
8. **Thread safety is explicit.** Runs are replayed in parallel (section 7). The contract states what may be shared
   between runs and what must not, and the tool gives each lane its own instance of what must not be shared.
9. **A mistake stops the image build, not a replay.** An adapter that cannot work (a client no fake can be derived
   for, a bad rule pattern, a coverage scope that matches no class) fails the image build with the class and the fault.

## 6. Recorded runs and the export

- The export of one hour is one or more Parquet files under `<prefix>-<yyyyMMdd>-<HH>/` in the bucket. A file has one or
  more row groups of up to about 25,000 runs. Names that start with `_` or `.` are not data.
- One row is one run. A run carries its input, its calls with answers, and its output.
- Files are read in ranges, one row group at a time, so memory does not grow with the size of a file. Reading can start
  at a row inside a row group and read a given count.
- The tool only reads the bucket. It has no call that writes or deletes there.

## 7. Replaying an hour

- Hours run in a separate, long-lived **replay JVM** per tool instance, started on the jars of the replay's image (plus
  what the tool itself must add). It is separate so that the handler's code, memory and threads cannot harm the tool,
  and it is long-lived so that the JIT stays warm and a JVM start is paid once per replay, not once per hour.
- The replay JVM reads its runs from S3 itself. Recorded runs never pass through the tool's process.
- The replay JVM never reaches Postgres. The tool is the only writer to the database.
- **Lanes.** The replay JVM replays several runs at once, one per lane. The number of lanes is backend configuration:
  `REPLAY_LANES`, 1 to 64, per instance. No request names lanes and no page asks for them. A replay is stored with the
  lanes of the instance that starts it, and an answer shows that number as a fact (`replay.lanes`). With 1 lane and with
  many lanes, the same hour gives exactly the same counts, rule hits and list of non-Match runs, in the same order. A
  test proves it.
- **In flight.** An instance can keep more than one hour in flight in its replay JVM, so lanes never idle at the border
  of two hours.
- **Time limit.** A run that takes longer than its limit is a `timeout`, and only that run's lane is reset.
- Each hour keeps at most a configurable number of non-Match runs (default 10,000), the first ones by their place in the
  hour, and counts all of them.
- The talk between the tool and the replay JVM is a small, versioned protocol. A replay JVM that does not speak the
  tool's version fails the hour with a clear message and is not retried.
- If the replay JVM dies, hangs, cannot be read, or a thread that feeds it dies, every hour it holds fails and is
  retried. Nothing hangs forever. A test proves each of these.

## 8. The queue, workers and instances

- Postgres is the only queue. Starting a replay writes the replay and one row per hour. Workers in any instance claim
  hours with `FOR UPDATE SKIP LOCKED`, oldest replay first.
- A claimed hour and the finalize step hold a **lease** (holder and heartbeat time on the database's clock). A holder
  that stops renewing loses it after a set time, and any instance takes the work back.
- An hour is tried a limited number of times (default 3 attempts). A replay ends `done` if at least one hour finished
  and `failed` if none did.
- **Stop** works from any instance: a queued replay stops at once, a running one at the next heartbeat, and the replay
  ends `stopped`.
- With 2 or more instances, every hour and every finalize is done by exactly one instance at a time. A test proves it
  by running 2 instances and killing one mid-hour.
- A rolling deploy is safe: a migration only adds, so it never breaks an instance of the version before it.

## 9. The report

When all hours have ended, one instance builds the report and stores it with the replay.

- **Totals:** runs, runs per verdict, error share.
- **Groups:** per verdict and reason, the run count, share, first and last hour, the first N example runs (hour and run
  id, in hour and run order), and one example list of differences. Sorted by run count, then reason.
- **Rules:** every rule of the adapter with how many runs it applied to, including rules no run hit.
- **Hours:** each hour's status, counts and how long it took.
- **Coverage** (section 10).
- **No judgement.** The report states no "ready" or "not ready". The engineer decides from the totals, the hours and
  the coverage.
- **Memory is bounded.** Building the report reads the stored non-Match runs one hour at a time and keeps only what the
  report shows. A 7-day replay where nearly every run is a Mismatch (about 1.7 million stored rows) finalizes within the
  database's statement timeout and within the tool's heap. A test proves it at that volume.

## 10. Coverage

- The replay JVM runs under the JaCoCo agent, limited to the adapter's coverage scope. The tool asks the image for the
  scope once per image digest and handler, in a short-lived JVM, and caches the answer.
- Test classes in the image (its test jar, and classes named `*Spec` or `*Test`) are never part of the scope.
- Each hour hands its coverage data to the tool in memory, and the report merges all hours. Coverage is measured only
  when every hour finished and recorded data.
- **Exact per replay.** With more than one hour in flight in one JVM, coverage per hour is only approximate and is
  never shown as exact. Coverage per replay is exact.
- The report shows covered and missed lines per file, and the gaps (missed line ranges).
- **Source text.** The tool keeps the source of the files that were measured (from the image) so the Coverage tab can
  show each file with its covered and missed lines. A file is skipped, and counted by a fixed reason, if it is not under
  the image's sources, is not UTF-8 text, is over 512 KB, has a line over 4,096 characters, or looks like it holds a
  credential. No log or error ever prints a line of it.
- **Coverage off.** A replay can be started without coverage, for runs that only need verdicts: the agent costs replay
  time. Such a replay shows "Coverage off". "Replay again" starts with coverage on.
- A failure in coverage never fails a replay: the report then says coverage was not measured, and one warning says why.

## 11. Replay images

- An image is an OCI image with three layers: (1) a manifest with the commit and the handlers, and the classpath in
  order; (2) the handler's source tree; (3) the jars, including a test jar.
- The tool accepts a commit (8 to 40 hex characters), a `PR-<n>` tag, or a pin (`<commit>@<digest>`). It resolves the
  first two to a pin and stores the pin, so moving a tag changes no running replay.
- Listing the handlers of an image reads only the first layer.
- Pulling checks every layer against its digest while reading, refuses tar entries that leave the target folder or are
  links, unpacks into a temporary folder and moves it into place, so a folder that exists is complete.
- A disk cache keeps the newest images that fit in a size limit. An image in use is never removed.

## 12. The speed test

`POST /pull-tests` reads one hour from the warehouse (MySQL) or from S3 and **drops the rows**: it counts rows and bytes
and times each step. Nothing is written anywhere. Both sources read the same columns and count bytes the same way, so
their results for the same hour match. Personal and free-text columns are not read. S3 files are decoded in memory, a
few at a time, under a memory budget; a file that alone exceeds the budget fails the test with a message that says so.
One test runs at a time per instance.

## 13. API, pages, settings and safety

**API** (JSON over HTTP; the exact bodies are in `docs/api.md`):

| | |
|---|---|
| `POST /replays` | image, handler, from and to hour, optional coverage. `202` with the id. `400` for a bad request, `404` for an unknown image, `502` when the registry fails |
| `GET /replays`, `GET /replays/{id}` | the latest replays (without reports), and one replay with live progress while it runs and its report when done |
| `GET /replays/{id}/timings` | per hour and per attempt: where the time went (claim, image, JVM start, wait, replay, save) |
| `GET /replays/{id}/source/{path}` | the kept source text of one measured file |
| `POST /replays/{id}/stop` | Stop |
| `GET /images`, `GET /images/latest`, `GET /images/{reference}` | pull request images, the newest one, and the handlers of one |
| `POST /pull-tests`, `GET /pull-tests`, `GET /pull-tests/{id}` | the speed test |
| `GET /service/readiness` | each dependency (database, registry, bucket) as a fixed word, the queue (workers, busy, waiting) and the memory of the answering instance |
| `/startup`, `/readiness`, `/liveness` | health checks |

**Pages** (React, served by the tool):

- **Replays:** the latest replays with status and verdict totals, with search and filters kept in the URL.
- **New replay:** pick a PR image or type a commit, pick a handler from that image, pick the hours (Asia/Bangkok), and
  "Measure coverage" (on by default).
- **A replay:** queue position or live progress while it runs. When done, tabs **Overview** (match share, verdict bar,
  not-a-match per day, coverage summary, failed hours), **Not a Match** (groups, examples, differences), **Coverage**
  (files and gaps, source view), **Rules**, **Hours**. Every tab and filter can be linked. "Replay again" pre-fills the
  form.
- **Service:** the readiness checks, the queue, the instance's memory and the speed test.
- Live pages poll every few seconds. A request has a timeout.
- A light and a dark theme. Until the reader picks one, the pages follow the system.

**Settings** come only from the environment, with safe defaults, and a wrong value stops the start with a message that
names the variable and never the value. The table is `docs/settings.md`.

**Data safety** (each one has a test):

- Recorded values never appear in logs, error messages, the database or the report. Logs and errors carry only
  durations, counts and fixed words. A reason names a field, a call or a setting. The run id is the only recorded
  value stored.
- Recorded runs are streamed and dropped. Only image layers (the jars and the image's sources) are written to disk.
- No heap dumps.

## 14. Tests

- **Unit tests** for the logic: comparison and rules, call matching, verdicts, report building, coverage merge, the
  protocol, settings parsing, the kit.
- **Integration tests** against real containers: the queue and leases on Postgres, reading Parquet from MinIO, pulling
  from the registry, the warehouse read.
- **End-to-end tests** that start the whole compose stack, push the sample images, load mock data, and drive the system
  the way an engineer does:
  1. Replay v1 over 3 hours: every run is a Match and coverage is measured.
  2. Replay v2 over the same hours: the planted differences show up as the expected groups with the right counts; the
     bug is a Mismatch; adding an approved rule turns one group into Expected mismatch.
  3. Stop a running replay, and kill one of the 2 instances mid-hour: the replay still finishes, each hour counted once.
  4. An instance with 1 lane and an instance with 8 lanes give identical reports.
  5. A replay with coverage off says "Coverage off" and spends less time replaying.
  6. The speed test gives the same rows and bytes from MySQL and from MinIO.
  7. A browser test (Playwright) that starts a replay from New replay, waits for it, and checks each tab.
- **Volume tests**, run on demand: a 3-day replay of 50,000 runs per hour, and the 7-day finalize of section 9.
- The full suite runs with one command, and no test is skipped silently.
- Every HTTP client of a test has a timeout, and the test stack fails fast when a port is taken.

## 15. Targets

On a laptop with 8 cores, for the sample handler (measured in `docs/measurements.md`):

- An hour of 50,000 runs replays in under 2 minutes with coverage on.
- Memory of the tool's process does not grow with the number of hours or runs of a replay.
- Adding lanes speeds up an hour until the CPU is full. The curve is measured for 1, 2, 4 and 8 lanes.

## 16. Documents

| Document | Holds |
|---|---|
| `README.md` | run it, test it, add a handler |
| `docs/README.md` | the index of the documents, and the order to read them in |
| `docs/overview.md` | the system in ten minutes, with diagrams |
| `docs/glossary.md` | every fixed term, where it is defined and how it is spelled |
| `docs/architecture.md` | the parts, how a replay flows through them, and the decisions with their reasons |
| `docs/adapter.md` | the guide for an adapter author: the kit, then the Java contract |
| `docs/api.md`, `docs/settings.md` | every endpoint and every environment variable |
| `docs/conventions.md` | how code is written in this repository |
| `docs/measurements.md` | the measurements of section 15, and anything in this document that was not done, and why |
