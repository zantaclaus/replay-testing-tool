# Replay Tool: architecture

`docs/requirement.md` says what the tool must do. This document says how it is built and why. Words follow the domain
table of the requirement and are used the same way in code, API, database and pages. Words this design adds:

| Word | Means |
|---|---|
| Position | A run's place in its hour: (file index, row index), files in name order. Gives every "first N" its order |
| Attempt | One try at replaying an hour by one instance. Identified by (replay id, hour, attempt number) |
| Instance | One running tool process. Identified by a UUID made at process start |
| Engine | The tool's code that runs inside the replay JVM |
| Description | What an adapter says about itself: handler, task types, states, coverage scope, rules |
| Difference | One path where the new output or request is not what was recorded, with a kind, never a value |

## 1. Processes

```
browser ──HTTP──> tool instance (x2) ──SQL──> Postgres        the only queue, the only store
                     │  ├──HTTP──> OCI registry               images: manifest, sources, jars
                     │  ├──S3────> bucket                      speed test and readiness only, read-only
                     │  └──JDBC──> warehouse (MySQL)           speed test only, read-only
                     │ Unix domain socket, protocol v1
                     ▼
               replay JVM (one per instance, bound to one replay)
                     └──S3──> bucket                            reads recorded runs itself, read-only
```

- **Tool instance**: HTTP API, pages, queue worker, replay JVM supervisor, finalize. The only writer to Postgres.
- **Replay JVM**: child process of an instance. Runs the engine; loads the image's jars in their own class loader;
  runs
  under the JaCoCo agent when coverage is on. Reads runs from S3, replays them in lanes, sends back counts, groups,
  non-Match runs and coverage data. It has no database driver and no database credentials.
- A replay JVM is **bound to one replay**. The instance keeps it across that replay's hours and starts a new one only
  when it moves to another replay. JVM start is paid once per replay and instance, the JIT stays warm, and coverage
  per replay is exact (section 8).

## 2. Modules

sbt multi-project, Scala 3 LTS, JDK 21. Two parts are not Scala 3: `adapter-api` is Java 17, and `kit` and the
sample handlers are Scala 2.13, the Scala of the handlers the kit serves.

| Module | Package | Job | Depends on |
|---|---|---|---|
| `adapter-api` | `replay.adapter` | The handler contract. Java 17, no dependencies, published for handler repositories | |
| `domain` | `replay.domain` | The shared vocabulary: Hour, Verdict, Reason, Difference, RulePattern, NonMatchRun | circe |
| `protocol` | `replay.protocol` | Frames between tool and replay JVM, their codec, the version; the engine's command line and environment (`EngineCommand`) and what `describe` writes, so the tool and the engine cannot drift | domain |
| `recording` | `replay.recording` | Reading the export: hour folders, Parquet schema, row groups in ranges from S3. Read-only | domain, parquet, AWS S3 |
| `registry-auth` | `replay.registryauth` | Answering a registry that asks who is there, without the HTTP: credentials, the `WWW-Authenticate` challenge, the token service's answer, and the rule that only the registry's own origin is told. One copy for the two modules that talk to a registry | circe |
| `engine` | `replay.engine` | Main class of the replay JVM and of `describe` | adapter-api, protocol, recording |
| `image-build` | `replay.imagebuild` | CLI for CI: describes the adapters, builds the three layers, pushes to a registry | engine, registry-auth |
| `tool` | `replay.tool.*` | The service | protocol, recording, registry-auth |
| `kit` | `replay.kit` | Writes the adapter of a Scala handler: fakes derived from client traits, a run loop for handlers that return a `Future`, a recording for unit tests. Scala 2.13, published for handler repositories. Runs inside the image, never in the tool (section 4) | adapter-api (provided) |
| `sample-handler-v1`, `-v2`, `-v2-approved` | `com.example.allocation` | The handler under test with its adapter, written with the kit. Scala 2.13. Stands in for another repository | kit, adapter-api (provided) |
| `mock-data` | `replay.mockdata` | Runs v1 over generated inputs, records the runs, writes the export and the warehouse rows | recording, adapter-api; loads `sample-handler-v1` from its class path at run time |
| `web` | TypeScript | The pages | the HTTP API |
| `e2e` | TypeScript, Playwright | End-to-end tests against the compose stack | everything |

`tool` packages, one job each. Each owns its SQL; there is no separate persistence layer and no trait with a single
implementation.

| Package | Job |
|---|---|
| `settings` | Environment to a validated `Settings` |
| `api` | Routes, request validation, JSON, static pages |
| `replays` | Starting, listing, reading and stopping replays |
| `queue` | Claiming hours, leases, attempts, the reaper, saving an hour, the instance registry |
| `supervisor` | The replay JVM process and the protocol client |
| `worker` | The loop that ties queue, images and supervisor together |
| `images` | Registry client, references and pins, pull, disk cache |
| `coverage` | Description cache, merge, analysis, source text |
| `report` | Finalize: totals, groups, rules, hours, coverage |
| `speedtest` | The speed test |
| `health` | Health checks and readiness |
| `database` | Migrations, the connection pool, how hours and fixed words are stored |

**Stack and why.** `tool` uses cats-effect 3, http4s (ember), doobie, fs2, circe, Flyway. The service is leases,
heartbeats, deadlines, cancellation and a child process whose every failure must end waiting hours; structured
concurrency with `Resource` and `race` states those rules directly. Rejected: direct style on virtual threads (the
same
rules become hand-written try/finally and interrupt handling), ZIO (no gain here, smaller pool of readers), Akka/Pekko
(an actor system for one queue loop). Rule in `tool`: no bare `.start`; every fibre is supervised or raced, and all
blocking I/O (process, tar, JaCoCo, JDBC) runs on the blocking pool.

`engine` uses plain JDK threads and no effect system. It shares a JVM with handler code, must start fast, and its
concurrency is one bounded queue and N lanes.

Tests: munit, munit-cats-effect, Testcontainers. Pages: React 19, TypeScript (strict), Vite, TanStack Query, React
Router, Motion, zod, Vitest, Playwright.

## 3. The export

One Parquet row is one run.

| Column | Type | Read by speed test | Notes |
|---|---|---|---|
| `run_id` | string | yes | the only recorded value the tool stores |
| `task_type` | string | yes | which handler produced the run |
| `state` | string | yes | the final state production recorded |
| `recorded_at` | timestamp (ms, UTC) | yes | decides the hour |
| `member_id`, `member_name`, `member_email` | string | no | personal |
| `note` | string | no | free text |
| `input` | binary, JSON | yes | the task input |
| `calls` | binary, JSON array | yes | `[{service, operation, request, response}]` in production order |
| `output` | binary, JSON | yes | what production wrote |

- Hour folder `<prefix>-<yyyyMMdd>-<HH>/`, Asia/Bangkok. Names starting with `_` or `.` are not data. Files in name
  order, row groups of up to about 25,000 runs.
- `recording.RunReader` opens a file through a Parquet `InputFile` backed by ranged S3 GETs
  (`ParquetFileReader.open(InputFile, ParquetReadOptions)`), never a Hadoop `FileSystem`. It fetches one row group at
  a time, when the first run of it is asked for, and holds that one in memory. It yields batches of up to 128 runs as
  they are decoded; no batch spans two row groups, and nothing is read after the first failure. It can start at a row
  inside a row group and read a given count. Compression is ZSTD, decoded by our own codec. parquet-java cannot be
  used without Hadoop classes: `hadoop-common` and
  `hadoop-mapreduce-client-core` are on the class path with every transitive dependency excluded. A build check fails
  when `hadoop-aws`, `hadoop-hdfs` or any other `hadoop-mapreduce` jar reaches a class path.
- Parquet footers hold each column's smallest and largest value and every reader fetches the footer, so the writer
  turns statistics off for the personal columns.
- `recording` has no write or delete call. Writing Parquet lives in `mock-data`. A build check fails when the `tool`
  or
  `engine` class path references `PutObject`, `DeleteObject` or multipart upload, and the tool's bucket user is
  read-only.
- A missing folder or one with no data file fails the hour as `no export`, not retryable. A footer that cannot be
  read fails it as `unreadable export`, not retryable. S3 transport errors are retryable.
- Warehouse table `task_runs`: the same columns, `input`/`calls`/`output` as `LONGBLOB` (never `JSON`, which rewrites
  documents), strings `utf8mb4`, plus `hour CHAR(10)` (indexed) written from the same `Hour` value as the folder.

## 4. The adapter

Full text in `docs/adapter.md`. In short: `adapter-api` is Java, so a handler in any Scala version, Java or Kotlin can
implement it, and the replay JVM shares nothing with the handler but this jar. A Scala 2.13 handler writes its adapter
with the kit, which implements this interface for it (see "The kit" below).

```java
public interface ReplayAdapter<I> {
  String handler();                                   // "allocate-order"
  Set<String> states();                               // recorded final states this handler knows
  I input(String recordedInput) throws Exception;     // a throw here is `bad input`
  String replay(I input, RecordedCalls calls) throws Exception;   // a throw here is a `new-path error`
  default Set<String> taskTypes() { return Set.of(handler()); }
  default CoverageScope coverage() { return CoverageScope.packageOf(getClass()); }
  default List<Rule> rules() { return List.of(); }
}
@FunctionalInterface public interface RecordedCalls {
  String answer(String service, String operation, String request);
}
```

- One public class with a no-argument constructor per handler, registered in
  `META-INF/services/replay.adapter.ReplayAdapter`.
- **Thread safety**: the engine makes one adapter instance per lane and a new one after a timeout. An instance replays
  one run at a time. Anything static is shared by all lanes and must be immutable or thread-safe. `replay` must be a
  function of its arguments: no state may carry from one run to the next. A `RecordedCalls` belongs to one run, is
  thread-safe, and refuses calls after the run ended or timed out.
- **Class loading**: the engine and its libraries are on the application loader. The image's class path, in manifest
  order and without test jars, is a `URLClassLoader` whose parent delegates `replay.adapter.*` to the engine's loader
  and everything else to the platform loader. An `adapter-api` copy inside the image is therefore ignored. Lane
  threads and `describe` set the context class loader to the image loader.
- **Call matching**: among the run's recorded calls with the same service and operation not yet answered, the first
  whose request equals the new request after approved `ignore` and `mask` rules. If none is equal, the one with the
  fewest request differences, ties by recorded order; its request differences are reported. If none is left, the run
  is an `unrecorded call`; the mark is set before the exception is thrown and every later call of the run throws too,
  so a handler that catches cannot produce a Match. A recorded call never asked for is a `missing` difference at
  `call:<service>.<operation>`.
- **Paths**: `state:/<segments>` for the output, `call:<service>.<operation>:request/<segments>` for a request,
  `call:<service>.<operation>` for a call. Patterns: `*` is one segment, `**` any number.
- **Generalising**: before a path is stored or shown, every segment that is not a name becomes `*`. A name has the
  shape `[A-Za-z_][A-Za-z0-9_-]{0,63}`, and none of its hyphen-separated parts starts with a digit or is eight or more
  hex digits. That turns list indexes, UUIDs, hashes and ids such as `ABC-123` or `order-2026-12-01` into `*`, so they
  form one group. Service and operation names must be names by the same rule; otherwise the run is `unit failed` with
  the word `call name`. A rule pattern and a handler name are written by hand and hold no recorded value, so they may
  be anything of the plain shape. The shape is a guess and is wrong both ways (`docs/adapter.md`, Known limits). A
  real name with such a part is taken for an id: the field `address-line-1` is shown as `*`, and a call to an
  operation `charge-3ds` makes its run `unit failed`. A recorded value used as a map key that starts with a letter
  and has no such part passes for a name and is stored and shown: a surname, `SKU_12345`, `user42`. Only a hyphen
  splits a name, so nothing joined by underscores is looked into.
- **Difference kinds**: `missing` (recorded only), `added` (new only), `changed` (value differs), `type` (JSON type
  differs). Differences of a run are generalised, de-duplicated and sorted by path; at most 20 are kept, with the
  total count.
- **Rule kinds**: `ignore` drops every difference at or under the path, also for call matching. `presence` drops
  `changed` and `type`. `mask` drops `changed` (also for call matching) and keeps `type`, `missing`, `added`.
  `expected` accepts the differences at the path. A rule is `approved` or `proposed`: a proposed rule is counted by
  the
  runs it would apply to and changes no verdict. A rule's hit count is the number of runs in which it applied.
- **The kit**: `kit` is a library of the handler, not of the tool. Its jar is on the image's class path with the
  handler's jars and its Scala library, so it is loaded by the image loader, on the handler's side of the loader
  boundary; the engine's loader has no `replay.kit` class and delegates only `replay.adapter.*`. `HandlerReplay`
  implements `ReplayAdapter`, and that is all the engine, `describe` and the tool see of it: no frame, table or page
  knows whether an adapter was written with the kit. The kit keeps the adapter rules above: a fake is declared once
  per adapter instance and gives a client per run, and each run gets a run loop of its own that runs every task of a
  handler's `Future`s on the lane's thread in the order given, so the lane count cannot change what a run does. The
  kit ships no JSON library; the adapter hands it the handler's own. What cannot be derived is refused in the
  adapter's constructor, which `describe` reports as `adapter threw` with the class of the refusal.
- **Description and versioning**: `image-build` runs the engine's `describe` over the class path in CI. It reads the
  class names registered in `META-INF/services/replay.adapter.ReplayAdapter` itself (`ServiceLoader` reports a class
  without a usable constructor in a message, not by name), loads each, and writes handler names, adapter classes and
  the adapter-api version into the image manifest. The pages list handlers from the manifest and never run image
  code. The build fails, naming the class, when there is no adapter, a registered class is not found or is not a
  `ReplayAdapter`, it has no public no-argument constructor, it threw while it was loaded, made or asked about itself,
  a handler name has not the plain shape of a name or is used twice, a rule pattern is invalid, a coverage scope is invalid or empty, or
  a scope matches no class. Of what an adapter threw only the class is kept, and the name of a class that was
  missing. `adapter-api` only gains default methods and
  static factories. An image built against a newer adapter-api than the tool supports is refused at `POST /replays`
  (400) and again by the engine (`StartFailed`, not retried).

## 5. Verdicts and reasons

Checked in this order; the first that applies decides.

| Verdict | Reason kind | When | Detail |
|---|---|---|---|
| Couldn't replay | `out of scope` | task type not in `taskTypes()`, or state not in `states()` | `task type` or `state` |
| Couldn't replay | `missing data` | `input`, `calls` or `output` is null, or `calls`/`output` is not JSON | the column |
| Couldn't replay | `bad input` | `input(..)` threw | `input` |
| Couldn't replay | `timeout` | the run exceeded its time limit | `REPLAY_RUN_TIME_LIMIT` |
| Couldn't replay | `unit failed` | the output is not JSON, a call name is malformed, the adapter could not be made | `output`, `call name`, `adapter` |
| Mismatch | `unrecorded call` | the new code made a call the recording lacks | `service.operation` |
| Mismatch | `new-path error` | `replay(..)` threw | the exception class name |
| Mismatch | `difference` | a difference no approved rule explains | sorted generalised paths, first 3, then `+N more` |
| Expected mismatch | `approved rules` | every difference is accepted by an approved `expected` rule | the rule patterns, sorted |
| Match | | no difference left | |

`bad input`, `timeout` and `unit failed` are replay errors. Error share = their runs / all runs.
`timeout` is the one verdict that depends on load; its default limit is far above a normal run and the clock starts
when the lane calls the adapter.

## 6. Replaying an hour

### Protocol v1

Length-prefixed JSON frames (4-byte length, at most 8 MiB) on a Unix domain socket. The tool listens on a socket in a
private directory and passes its path as an argument. The JVM's stdout and stderr go to the null device: handler code
may print recorded values, and HotSpot may print to fd 1. Lanes and coverage are JVM arguments, fixed per replay: the
lanes are the `REPLAY_LANES` of the instance that started the replay, stored in `replay.lanes`.

| Direction | Frame | |
|---|---|---|
| J→T | `Ready(protocol, adapterApi)` | first frame, under a deadline. Another protocol version fails the hours as not retryable, with a message naming both versions |
| J→T | `StartFailed(word)` | the adapter could not be loaded or the adapter-api is unsupported: every hour of the replay fails, not retried |
| T→J | `StartHour(attempt, hour, runTimeLimit, maxNonMatchRuns)` | several attempts may be in flight |
| J→T | `Progress(attempt, runsDone, runsTotal)` | when the hour's runs are counted, before any is read; then every 5,000 runs replayed; and about once a second whatever happens, as the liveness signal |
| J→T | `NonMatchRuns(attempt, runs)` | at the end of the hour, in position order, chunked under the frame limit. A frame with a path whose call is not a name is malformed: the engine makes no such path |
| J→T | `HourDone(attempt, counts, groups, ruleHits, coverage, timings)` | coverage chunked under the frame limit |
| J→T | `HourFailed(attempt, word, retryable)` | fixed words only |
| T→J | `CancelHour(attempt)` → J→T `HourCancelled(attempt)` | the slot is free only after the acknowledgement |
| T→J | `Shutdown` | the engine halts |

Frames for an attempt the supervisor no longer tracks are dropped.

### Engine

- **Lanes** are threads, each with its own adapter instance, warmed before the first timed run. All attempts in
  flight feed one bounded work queue (2 × lanes batches); a reader thread per attempt reads batches of up to 128 runs,
  hands each over as soon as it is decoded, and blocks when the queue is full. Lanes decode JSON themselves, so the
  reader is not the bottleneck and memory is one row group per attempt in flight. Readers hand over in start order, one
  reader at a time, so the earlier hour is fed whole before the later one. With one lane it therefore also finishes
  first; with more, the lanes replay an hour's last batches beside the next hour's first, and a short later hour can
  end before it.
- **Determinism**: every run carries its position. Counts, groups and rule hits are sums. The kept non-Match runs are
  the first `maxNonMatchRuns` by position, held in a bounded heap. Groups per hour are capped at 500 in first-position
  order; the rest count into one group per reason kind with detail `other`. 1 lane and 64 lanes give the same counts,
  groups, rule
  hits and non-Match list.
- **Time limit**: each run has an atomic state. The watchdog and the lane race to set it; only the winner records the
  result. On timeout the run's `RecordedCalls` is closed, the thread is interrupted and abandoned, and the lane gets a
  new thread and a new adapter instance. When live abandoned threads exceed the lane count the engine fails the
  attempts in flight as `lanes exhausted` (retryable) and halts, and the supervisor starts a clean JVM.
- **Nothing hangs**: an hour counts the batches its reader fed and the batches the lanes finished, and is done when
  the reader has nothing more and the two counts are equal. A batch that cannot be read fails the hour. An uncaught
  exception on any engine thread halts the JVM, so no hour waits for runs that will not come. The JVM runs with
  `-XX:+ExitOnOutOfMemoryError`. The S3 client has connect, read and
  total timeouts. End of stream or a failed write on the socket halts the JVM, so an orphan never outlives its tool.

### Supervisor

One `Resource`: frame reader, frame writer, stall watchdog and process exit are raced. Whichever ends first fails
every attempt in flight as `jvm lost`, and the finalizer kills the process (which unblocks the reads) and then closes
the socket. The stall watchdog is for the JVM as a whole: the JVM is lost when no attempt in flight has advanced (any
change of its `Progress`) within the run time limit plus a read deadline. One attempt alone may stand still for
longer,
because readers hand over in start order and a later hour waits for an earlier one. Every wait has a deadline:
`Ready`,
`HourCancelled` (also when the caller of the cancel gave up), process exit after `Shutdown` (then `destroyForcibly`).

The command line and the environment of the replay JVM are `replay.protocol.EngineCommand`, which the engine's `Main`
reads them by: `replay <socket> <image folder> <handler> <lanes>`, and the bucket in ten `BUCKET_*` variables with
its timeouts in whole milliseconds.

## 7. Queue, leases, finalize

Postgres is the only queue. Every transition is derived from rows and checked by every instance's poll, so no
transition depends on a particular instance staying alive.

**States.** Replay: `queued → running → finalizing → done | failed`, and `stopped` from `queued` or `running`.
Hour: `queued → running → finished | failed | stopped`.

**Binding.** An instance is bound to one replay while it holds any of its hours, and claims only that replay's hours.
Before each claim it checks whether an older replay has claimable hours; if so it claims nothing more, lets its hours
end, and rebinds. Only an instance holding nothing picks a replay (oldest first) and starts the replay JVM for it.

**Claim.** `UPDATE … WHERE (replay_id, hour) IN (SELECT … FOR UPDATE SKIP LOCKED)` sets holder (the instance UUID),
heartbeat (`now()`) and a new attempt number, and inserts the `hour_attempt` row. An instance keeps up to
`REPLAY_HOURS_IN_FLIGHT` (default 2) hours; it claims the next when the unread remainder of those it holds falls
under one row group, so two instances share a replay's hours. Every claim locks the replay's row first, as Stop and
the failure of a whole replay do, so the three cannot deadlock and no hour is claimed halfway through a Stop. A
queued hour with a `not_before` in the future (see Attempts) is not there to claim.

**Heartbeat.** One statement per instance on its own connection, outside the pool, every `QUEUE_HEARTBEAT`
(at most lease / 3). It writes the instance's row in `instance` (the heartbeat is the only writer of that table;
health
only reads it), renews each attempt the instance names whose hour it still holds in a replay that is still `running`,
writes `runs_done`/`runs_total`, and returns the attempts renewed. It beats at a fixed rate: a slow heartbeat does
not make the next one late. An hour the database says the instance holds and
the instance does not name (a claim whose answer was lost) is left to expire. An attempt that is named and not
returned has lost its lease or was stopped: it is cancelled in the JVM at once. The instance removes its row when it
shuts down.

**Attempts.** Each attempt ends with a cause: `saved`, `hour failed`, `jvm lost`, `lease lost`, `released`, `stopped`.
Only `hour failed`, `jvm lost` and `lease lost` count towards `REPLAY_HOUR_ATTEMPTS` (default 3). On SIGTERM an
instance cancels its hours and returns them to `queued` as `released`, so a rolling deploy spends no attempt. After a
`jvm lost` attempt an hour is marked `solo` and is replayed alone, so a poison hour cannot use up its neighbours'
attempts. A hard cap of 10 claims per hour ends anything that would loop.

An hour that goes back to the queue after a failure that may pass (a retryable `hour failed`, a retryable
`image unavailable`, `jvm lost`, or an hour this instance could not start in its JVM) is not claimed again at once:
`replay_hour.not_before` is set to now plus `QUEUE_RETRY_PAUSE` (default 30 s) times the hour's failed attempts, at
least once. A registry or a bucket that is down for a while then costs no hour all its attempts. An hour that could
not be started ends its attempt as `released`, so it spends none. An hour released at shutdown or taken back by the
reaper has no pause. `claim_millis` of an attempt runs from the end of the attempt before it, so it includes the
pause. An older instance in a rolling deploy does not know the column and may claim such an hour early, which is
harmless.

**Reaper.** Each poll: an hour with an expired lease returns to `queued`, or becomes `failed` (`attempts exhausted`)
at the limit, and the row of an instance that stopped renewing is removed. A replay whose hours have all ended becomes
claimable for finalize.

**Worker.** One loop per instance (`replay.tool.worker`), a pure decision (`NextStep`) and a thin shell:

- Holding nothing, it claims the oldest replay's next hour and binds to that replay: the image out of the cache, held
  for as long as the JVM runs on it; the description (always, so the report has its rules); the agent option when
  coverage is on; the replay JVM. An image that cannot be had ends the hour as `image unavailable`: back to the queue
  when the registry may answer later (unreachable, 5xx, a layer this instance could not unpack), and every remaining
  hour of the replay `failed` when it never will (no such image, not a replay image, digest mismatch, unsafe entry).
- It claims the next hour of its replay while it holds fewer than `REPLAY_HOURS_IN_FLIGHT`, none of them solo, and
  less than one row group (25,000 runs) of what it holds is unread, by the `Progress` totals. An hour the JVM has
  answered for and that is only being saved is not held. The loop looks at every `QUEUE_POLL`, and at once whenever
  the JVM says something new of an hour whose total it has given, when it answers for an hour, and when an hour
  leaves the instance's hands. The next hour is therefore in the JVM before the lanes run out of the one before.
- A round of claims stops after an hour that could not be started; the next try waits for the next poll, so one
  failing start does not spend the other hours' attempts.
- Each attempt ends in the queue the way it ended in the JVM: saved, `hour failed` with the engine's word, `jvm lost`
  (the JVM is stopped once its hours have ended, and a new one is started for the next claim), or, for a JVM that
  cannot replay the replay at all, every remaining hour fails: at once for `StartFailed`, hour by hour in the same
  ended JVM for a protocol mismatch. No second JVM is started for either.
- When the queue has no hour for it, it stops its JVM and lets the image go.
- The reaper and "finalize one replay" run on every poll, on every instance.
- On SIGTERM: stop claiming, cancel the hours in the JVM, release them, stop the JVM, remove the instance row, then
  close the server and the pools. An hour whose JVM had already answered is still saved.

**Saving an hour** is one transaction. Its first statement locks the hour row `WHERE holder = me AND attempt = n AND
status = 'running'`; no row means nothing is written. Then groups, non-Match runs (plain batched inserts keyed by
position, so a conflict is an error and not a merge), counts, rule hits, coverage and the status. An hour is counted
exactly once whatever happened to leases.

**Finalize** is claimed like an hour: a replay with no queued or running hour and no report, with a lease and at most
3 attempts; after that the replay ends `failed` with the word `finalize failed`, and the per-hour counts stay visible.
A replay that was stopped stays `stopped` and carries the same word.
Status changes are `UPDATE … WHERE status = :from`; a write that changes no row has lost and is dropped. The replay
ends `done` when at least one hour finished, `failed` when none did.

**Stop** is one transaction from any instance: the replay becomes `stopped`, its queued and running hours become
`stopped`. It locks the replay's row first, like a claim. A running hour's holder sees it at its next heartbeat and
cancels it; a dead holder needs no cooperation. A stopped hour and its attempt end no earlier than the claim. A
stopped replay still gets a report of the hours that finished. Stop of a replay that is already stopped changes
nothing and answers 204. Stop after all hours ended returns 409.

**Report memory.** Totals and group counts are sums over `replay_hour` and `hour_group`, exact for every run. The
stored non-Match runs are read one hour at a time, only to fill each group's first N examples and one example
difference list, and reading stops when every group is full. A report holds at most 200 groups; the rest count into
one group with detail `other`.

**Rolling deploy.** Migrations are additive within a release: new columns are nullable or defaulted; no rename, drop
or type change. Every statement names its columns. Flyway ignores future migrations, so an older instance can restart
on a newer schema. Each migration sets `lock_timeout`. JSON decoders ignore unknown fields. Proven by
`RollingDeploySpec`, which adds a nullable and a defaulted column to every table and runs on that schema every
suite of statements a package writes itself: queue, replays, report, coverage with the description cache, speed test
and health. The first real case is `V2`, which adds
`replay_hour.not_before`. One release broke the rule on purpose: the one that removed the sign-off (section 9).

Tables: `replay`, `replay_hour`, `hour_attempt`, `hour_group`, `non_match_run`, `image_source`,
`handler_description`, `speed_test`, `instance`.

## 8. Coverage

- **Description.** The tool runs the engine's `describe` in a short-lived JVM under a hard deadline, once per image
  digest and handler, and caches the description in Postgres. That JVM runs the adapter's code, so it has the
  data-safety flags of the replay JVM (section 15), an empty environment, so adapter code finds none of the tool's
  passwords, and its output goes to the null device. Scope entries must match `[A-Za-z0-9_.$*?]+` and the
  scope must not be empty; otherwise the replay runs without the agent and the report carries one warning.
- **Agent.** `includes` from the scope; `excludes` `*Spec:*Spec$*:*Test:*Test$*` and the adapter class with its
  nested classes; `output=none`. The fixed excludes are defined once, in `replay.domain.CoverageScope.measuredFor`,
  for the engine's
  `describe`, the agent and the analysis. If the JVM dies before `Ready` with the agent on, it is started once more
  without it and the report carries the warning.
- **An hour without data.** A finished hour of a replay with coverage on that recorded no data is saved with the
  report warning that says why (`replay_hour.coverage_failure`): `coverage scope unusable`, `describe failed`,
  `coverage agent failed`, or `not every hour finished with coverage data` when the agent ran and gave nothing.
- **Exact per replay.** At the end of each hour the engine reads the agent's execution data **without reset**. Data
  accumulates per JVM and a JVM is bound to one replay, so the union of all hours from all instances is what the
  replay ran. Per-hour data is an approximation and is never shown as exact.
- **Measured** only when every hour of the replay finished and recorded data. Otherwise "not measured" with one
  warning.
- **Analysis** at finalize: the instance gets the image through the cache like any other user, merges the hours' data
  and analyses the scope's classes from the non-test jars with the same excludes. Lines per file, and gaps as ranges
  of lines next to each other that did not fully run, which is what the source view marks, line by line.
- **Source text.** The manifest lists source roots. A measured file is `<root>/<package path>/<file name>`, first root
  in manifest order. Skipped and counted by fixed reason: `not under sources`, `not utf-8`, `over 512 KB`,
  `line over 4096`, `looks like a credential` (PEM header, AWS key id, `password|secret|token|api key` assignments).
  Text is stored in `image_source` keyed by image digest and path.
- **Coverage off**: no agent, the report says "Coverage off", "Replay again" turns it on.
- Any failure in coverage becomes the one warning; the replay completes. Measuring (`ReplayCoverage`) may fail; the
  report builder alone holds the off-switch, the timeout and the handler that turns a failure into the warning.

## 9. Sign-off (removed)

Removed on 2026-12-24 at the owner's request: the tool reports and the developer decides. The report keeps every
fact the checks were made from (the status of each hour, the error share of the totals, the coverage with its gaps)
and gives no verdict, and there are no `SIGN_OFF_*` settings.

The database keeps what was stored before: the column `replay.sign_off_ready`, which is no longer read or written
and is not dropped because migrations only add (section 7), and a `signOff` object in the reports of older replays,
which the reader ignores like any field it does not know. While this change is rolled out, an instance of the
previous version answers 500 for a report a new instance stored, because it still expects `signOff`; that ends with
the roll.

## 10. Images

- Layers, each a gzip tar: (1) `manifest.json` alone: commit, `builtAt`, adapter-api version, handlers with adapter
  class, class path in order, test jars, source roots; (2) `sources/`; (3) `jars/`. `image-build` writes
  deterministic layers and pushes them with plain registry HTTP, no Docker daemon.
- Tags: the 40-hex commit and `PR-<n>`. A reference is a commit prefix of 8 to 40 hex characters (resolved through
  the tag list: none is 404, several is 400 `ambiguous commit`), `PR-<n>`, or a pin `<commit>@<digest>`. The replay
  stores the pin.
- `GET /images` lists `PR-*` tags, newest first by `builtAt` from layer 1, cached by digest.
- Pull: every layer's digest is verified while streaming; tar entries that are links or leave the target folder are
  refused; unpack to a temporary folder, then rename into place.
- Disk cache per instance, never shared. Over the size limit it removes the image used longest ago. Users (hours,
  describe, finalize) hold a reference; an image in use is never removed.
- A registry that fails is logged once at WARN, with the kind of fault, where the failure becomes an answer.
- Credentials are optional on both sides, `REGISTRY_USER` and `REGISTRY_PASSWORD`: the tool reads with them and
  `image-build` pushes with them. Neither sends them unasked. A 401 from the registry is answered with Basic, or with
  a Bearer token from the token service the registry names, and what was earned is kept. `Authorization` goes only to
  the registry's own scheme, host and port: a layer or an upload the registry sends to another host goes there
  without it, and a challenge from that host is not answered. That rule and the parsing are `registry-auth`; the
  sending is each module's own, blocking `java.net.http` in `image-build` and http4s in the tool.

## 11. The speed test

- `POST /pull-tests {source: "warehouse" | "s3", hour}`. One at a time per instance; a second returns 409.
- Both sources read `run_id, task_type, state, recorded_at, input, calls, output` (Parquet projection; explicit
  `SELECT` list). Bytes are counted by one shared function: UTF-8 length of strings, length of binaries, 8 for the
  timestamp, 0 for null. Rows are counted and dropped.
- Warehouse: streaming result set, query timeout, a SELECT-only user. Steps timed: connect, query, fetch.
- S3: files are listed with sizes; a byte budget (`SPEED_TEST_MEMORY_BUDGET`) admits up to `SPEED_TEST_FILES_AT_ONCE`
  files, each downloaded whole and decoded in memory. A file larger than the budget fails the test with
  `file larger than memory budget (SPEED_TEST_MEMORY_BUDGET)`. Steps timed: list, download, decode.
- The row carries holder and heartbeat; a `running` test whose holder is gone reads as `failed: instance lost`.
  A read that breaks down in a way that has no word of its own ends the test as `failed: internal error`.
- This is the one place recorded bytes enter the tool's process. They are counted and dropped.

## 12. API

JSON. Errors are `{"error": "<fixed words>", "field": "<name>"}`. Ids are UUIDs. Exact shapes in `docs/api.md`, which
is written by hand and points at the samples in `contract/` that the Scala codecs and the zod schemas are tested
against; `ApiDocumentSpec` keeps it in step.

- `POST /replays`: 400 for validation (hour format, from ≤ to, at most 31 days, handler not in the image,
  adapter-api unsupported), 404 for an unknown image, 502 when the registry fails. The request does not name lanes:
  the replay is stored with the `REPLAY_LANES` of the instance that answers, and every instance replays it with that
  number. A `lanes` that an older page still sends is ignored like any unknown field (section 7), not refused.
- `GET /replays`: the newest 100, never selecting the report; filters `status`, `handler`, `q`.
- `GET /replays/{id}`: the replay, live progress from `replay_hour` (so any instance answers the same), queue
  position (older replays with unfinished hours), and the report when it exists.
- `GET /replays/{id}/timings`: per hour and attempt: claim (queued, or the end of the attempt before, to claimed),
  image (pull or cache), JVM start
  (spawn to `Ready`), wait (`StartHour` to first run), replay (first to last run), save (the transaction).
- A body or a query parameter that does not read is 400 `invalid request` with the name of the field; nothing that
  was sent comes back or is logged. A request that breaks down is 500 `internal error`, and the log has the class of
  the error only.
- The tool serves the built pages from `WEB_DIR` on the same port. A GET whose path is a file in that folder gets the
  file (`assets/`, named after their content, cached for good; everything else `no-cache`). Any other GET whose
  `Accept` names `text/html` and not `application/json` gets `index.html`. Everything else is the API.
- A HEAD is answered as the GET of the same path, with its status and headers and no body. Answers are
  gzip-compressed for a client that accepts it.
- `/startup`: migrations applied. `/liveness`: the process. `/readiness`: the database. `/service/readiness`:
  database, registry and bucket, each under a 2 s timeout as `ok`, `slow` or `down`, and the queue (workers = live
  instances × hours in flight, busy = hours with a live lease, waiting = queued hours), and `memory`: the heap used,
  the heap's limit and the non-heap memory of the instance that answers, not of its replay JVM.

## 13. Pages

- Routes: `/replays`, `/replays/new`, `/replays/:id/:tab` with tab `overview | not-a-match | coverage | rules |
  hours`, `/service`. Filters, search, selected group, file and line live in the URL.
- Feature folders (`replays`, `new-replay`, `replay`, `service`), one `api/` client with a zod schema per endpoint,
  design tokens taken from `design/`.
- Live pages poll every 3 s while a replay is queued or running. The lists of replays and of speed tests never stop:
  with nothing live they ask again every 30 s, so that a replay started elsewhere shows up. The Service page asks
  every 30 s. Every request has a 10 s timeout. Only a request that got no answer is tried again; an answer, also an
  error, is final.
- Each page is a chunk of its own, fetched when it is first opened. A page that cannot be fetched or that throws
  while it renders leaves the navigation in place and offers Reload. A replay's page whose first load failed offers
  "Try again", except for an unknown replay.
- Hours are picked and shown in Asia/Bangkok whatever the browser's zone.
- The New replay form has four steps: image, handler, hours, coverage. The image is picked from the list of pull
  request images or typed into its search as a commit or a tag. Lanes are not on the form (section 12).
- "Replay again" opens the form filled from the replay, with coverage on.
- The source view of the Coverage tab tints every marked line: covered green, partly covered amber, missed red.
- Light and dark theme. Until the reader picks one from the top bar the pages follow the system
  (`prefers-color-scheme`); the pick is kept in the browser's `localStorage`. A script in `index.html` sets the
  theme before the first paint.
- Motion: page and tab transitions, list entrance, verdict bar and progress fills, number count-up, the live
  indicator. All of it stops under `prefers-reduced-motion`, which the Playwright tests emulate.

## 14. Settings

Only from the environment. `Settings.load` collects every error, names the variable, never echoes the value, and the
process exits. Cross-checks: lease ≥ 3 × heartbeat; speed-test budget ≤ half the heap; lanes 1 to 64; hours in flight
1 to 8; attempts ≥ 1. The full table is in `docs/settings.md`.

## 15. Data safety

- Logs, errors, the database and the report carry counts, durations, fixed words, and names of fields, calls and
  settings. From handler code, JSON parsers and the Parquet reader only an exception's class is ever kept.
- The run id is the only recorded value stored. Paths are generalised (section 4) before they leave the engine, and
  the tool refuses a frame of non-Match runs with a path whose call is not a name. A path is generalised again
  whenever it is read from the database, so a row stored when fewer shapes counted as ids is shown by today's rule.
  Such a row keeps the call name it was stored under, and the text of a group's reason is shown as it was stored.
  What the shape of a name cannot catch is in section 4.
- Recorded runs live in replay JVM memory and are dropped. On disk: image layers only (jars, and the image's sources,
  which are code and not recorded runs).
- Both JVMs: `-XX:-HeapDumpOnOutOfMemoryError -XX:+ExitOnOutOfMemoryError -XX:+DisableAttachMechanism
  -XX:-CreateCoredumpOnCrash -XX:ErrorFile=/dev/null -XX:-UsePerfData`. The last one stops HotSpot from keeping its
  counters in a file under the temporary folder, a file a JVM writes unasked.
- A JVM that is killed with SIGABRT would still leave a core file, whatever its flags. The tool's image therefore
  starts the JVM from a shell that sets the core file limit to 0 and then `exec`s it, so the JVM is process 1 and the
  replay JVM inherits the limit. A deployment that starts the tool another way must set the limit itself.
- Tested with a canary: the mock personal fields carry a marker, and the end-to-end suite searches all container
  logs, a database dump and every API response for it.

## 16. The sample handler and mock data

`allocate-order` takes an order with lines (the work items). It calls `inventory.lookup` once per line,
`quota.reserve`
once per order and `pricing.quote` once per order, branches on stock, quota and price, and writes a state per line and
an order summary. Each request carries a generated `traceId`, covered in both versions by an approved `ignore` rule.
A second small handler, `release-order`, shares the image to show one image holding several handlers. Both adapters
are written with the kit, which is what proves it: the unit tests of the samples, the image build and the end-to-end
replays all go through it.

| v2 change | Shows as | Verdict | Rule in v2 | Rule in v2-approved |
|---|---|---|---|---|
| line field `warehouse` renamed `warehouseId` | `missing` and `added` on every allocated line | Expected mismatch | approved `expected` | same |
| line total rounded half-even, not half-up | `changed` at `state:/lines/*/total` on exact half cents | Mismatch | proposed `expected` | approved `expected` |
| new call `fraud.screen` for orders over a threshold | `unrecorded call` `fraud.screen` | Mismatch | none | none |
| bug: stock equal to the quantity asked is back-ordered | `changed` at `state:/lines/*/status` | Mismatch | none | none |

Each change is triggered by a predicate on the input and the recorded answers. The generator evaluates the predicates
itself and writes, per hour, the number of runs per combination to a file; the end-to-end tests assert the report
against that file, not against observed output.

Mock data is a function of (seed, hour): a volume curve with quiet nights and busy days up to 50,000 runs. Hours 00 to
05 hold only clean `allocate-order` runs. Other hours also hold `release-order` runs, runs of a task type no handler
owns, runs in a state the adapter does not know, malformed inputs, rows missing a column, and runs whose recording
lacks a call the handler makes. Personal fields carry the canary marker.

## 17. Tests

| Requirement | Test |
|---|---|
| 1 lane and many lanes give the same result | `engine`: one fixture hour at 1 and 16 lanes; e2e 4 at 1 and 8 |
| JVM dies / hangs / cannot be read / feeder dies | `tool.supervisor` against a scripted fake engine process, one test each |
| Old protocol fails clearly, not retried | `tool.supervisor` with a fake engine speaking version 0 |
| Exactly one instance per hour and per finalize | `tool.queue` on Postgres with two workers; e2e 3 kills a container mid-hour |
| Rolling deploy | `tool.database.RollingDeploySpec`: the suites of queue, replays, report, coverage, speed test and health on a schema with an extra column in every table |
| Finalize at 1.7 million rows | volume test under the default statement timeout and a 512 MB heap |
| Each data-safety rule | canary tests at unit and e2e level; JVM flag test; no-write class-path check |

One command (`make test`) runs unit, integration, web and end-to-end tests; a missing Docker fails it. Volume tests
are a separate target that the main command reports as not run. Every test HTTP client has connect and request
timeouts, and the stack fails fast when a port is taken.

The end-to-end tests start `docker-compose.yml` from nothing under a project name and host ports of their own, so a
developer's playground and its data are never touched. The image is tagged `replay-tool:<project name>`, so the
tests do not replace the playground's image either. They run one at a time against that one stack, as two Playwright
projects: `behaviour` is the folders `api` (the replays, against what the loader planted) and `pages` (the browser);
`safety` depends on it, so it runs after it and searches what it left behind. When a behaviour test fails, the safety
tests do not run. The volume replay and the bench (`docs/measurements.md`) use
the same stack with their own hours, and lay `e2e/compose.cpus.yml` over it: every container then runs on the same 8
CPUs (`E2E_CPUS` names another number), because the targets are for a laptop with 8 cores.

No request can name lanes, so a test picks them by the instance it starts a replay on. `e2e/compose.lanes.yml` gives
each instance its `REPLAY_LANES` (`E2E_TOOL_1_LANES`, `E2E_TOOL_2_LANES`). The end-to-end tests run `tool-1` at one
lane, where a busy hour takes long enough to stop a replay or kill an instance mid-hour, and `tool-2` at eight, and
compare the reports of the two. The volume replay leaves both at the default. The bench creates its one instance
again with each lane count it measures.

## 18. Other kinds of adapter later

Decided on 2026-12-27: adapters are written in Scala through the kit, and the kit serves one kind of handler, a
class that takes its clients as traits and returns its output or a `Future` of it. Four things were considered with
it and are deliberately not built:

| Not built | What it would be |
|---|---|
| A legacy-agent adapter | an adapter for a handler of another kind than the one the kit serves. It depends on things production does not record yet |
| Recorded context | what production knew besides the input and the calls, such as flags and experiments, given to the handler from the recording |
| Recorded call failures | a call that failed in production, replayed as the same failure. The export's `calls` column has no failure field today |
| Call-order checks | a difference when the new code makes its calls in another order than production did. Calls are matched by what was asked, not by order (section 4) |

The system already allows each of them, for these reasons:

- **The tool knows nothing about kinds of handler.** The engine sees a `ReplayAdapter` and a `RecordedCalls`; the
  tool sees a description, counts, paths and fixed words (sections 4 and 6). A new kind of adapter is a new class in
  an image.
- **An image may hold several adapters.** Each is registered on its own line, and the manifest lists them by handler
  name (section 10). Adapters of different kinds can share an image, and a replay names one handler.
- **Each adapter scopes its own runs and carries its own rules.** `taskTypes()` and `states()` decide which runs are
  an adapter's, and `rules()` and `coverage()` are its own, so a second kind of adapter beside the first changes no
  verdict of the first.
- **The contract is Java and images load in isolation.** Whatever an adapter is built on, the kit or something
  else, is loaded by the image's class loader and shares only `replay.adapter.*` with the engine. A second kit, or
  one for another Scala version, needs no change to the tool.
- **The kit does not assume it is the only one.** `HandlerReplay` is one implementation of the contract, and neither
  the engine nor the tool names it. `Recorded` can only be made by the kit, so it can gain recorded context without
  breaking an adapter, and `fake` can gain parameters the same way.

All four are additive changes to the contract: a default method on `ReplayAdapter` or `RecordedCalls`, or a static
factory, and `AdapterApi.VERSION` up by one (section 4, "Description and versioning"). Recorded context and recorded
call failures also need columns or fields the export does not have (section 3). None of them needs a change to what
exists, and none is started.
