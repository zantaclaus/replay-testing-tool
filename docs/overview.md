# Replay Tool: overview

The system in ten minutes. Each part ends with where the depth is. Words in **bold** are in
[glossary.md](glossary.md).

## The problem

A task handler in production is rewritten. Before the new build goes out, someone must know that it behaves like the
old one on real work, and where it does not.

The Replay Tool answers that without running the new build in production:

- Production recorded each **run** of the handler: its input, every call it made to another service with the answer
  it got, and its output.
- The tool gives the new build the recorded input, answers its calls from the recording, and compares its output and
  its requests with what was recorded.
- It reports which runs match, which do not and why, and how much of the new code ran.

The tool reports. Whether a replay is good enough is for its reader to decide.

## What a replay is

A **replay** is one handler of one image, replayed over a range of hours.

1. An engineer names an **image** (a build of the handler with its **adapter**), a **handler** in it, a first and a
   last **hour**, and whether to measure **coverage**.
2. The tool stores the replay with one row per hour. The rows are the queue.
3. Tool **instances** take hours from the queue. Each starts one **replay JVM** for the replay and loads the image
   into it.
4. The replay JVM reads the hour's recorded runs from the bucket and replays them in **lanes**, one run at a time
   per lane.
5. Each run gets a **verdict**. A run that is not a Match also gets a **reason**.
6. The instance saves each hour's counts, **groups** and non-Match runs.
7. When every hour has ended, one instance builds the **report**: this step is **finalize**.

## The parts

```mermaid
flowchart LR
  engineer["Engineer in a browser"]
  ci["CI of the handler repository"]
  production["Production export"]
  subgraph service["Replay Tool"]
    tool["Tool instance: pages, API, queue worker"]
    jvm["Replay JVM: engine, lanes, adapter, handler"]
  end
  postgres[("Postgres")]
  registry[("Image registry")]
  bucket[("Bucket of recorded runs")]
  warehouse[("Warehouse")]

  engineer -- "HTTP: pages and API" --> tool
  ci -- "image-build pushes an image" --> registry
  production -- "writes one folder per hour" --> bucket
  tool -- "SQL: queue, results, report" --> postgres
  tool -- "HTTP: resolves and pulls images" --> registry
  tool -- "frames on a Unix socket" --> jvm
  jvm -- "S3, read-only: recorded runs" --> bucket
  tool -- "S3, read-only: speed test, readiness" --> bucket
  tool -- "JDBC, read-only: speed test" --> warehouse
```

Notice: only a tool instance writes to Postgres, and the replay JVM, where handler code runs, has no database at all.

| Part | What it is | In this repository |
|---|---|---|
| Pages | New replay form, list of replays, a replay's report, Service page. Served by every instance | `web/` |
| Tool instance | One process of the service: HTTP API, queue worker, supervisor of its replay JVM, finalize. Several run side by side | `tool/` |
| Replay JVM | Child process of an instance, bound to one replay. Runs the engine, which loads the image and replays runs in lanes | `engine/`, `image-adapters/` |
| Lane | A thread in the replay JVM with an adapter instance of its own. Replays one run at a time | `engine/` (`lanes`) |
| Postgres | The only queue and the only store: replays, hours, attempts, groups, non-Match runs, the report | `tool/` (`db/migration`) |
| Bucket | The **export**: one folder of Parquet files per hour, one row per run. Read-only for the tool | read by `recording/` |
| Image registry | Holds handler images: a manifest, the sources and the jars. CI pushes with `image-build` | `image-build/`, `image-adapters/`, `tool/` (`images`) |
| Adapter | A class in the image that connects one handler to the tool. Written with the **kit** in Scala | `adapter-api/`, `kit/`, `sample-handler-*/` |
| Warehouse | A second copy of the recorded runs. Only the **speed test** reads it | `tool/` (`speedtest`) |

- The tool and the engine share the modules `protocol`, `recording` and `domain`, and talk only in `protocol`
  frames. The tool never loads handler code.
- The replay JVM and the handler share the `adapter-api` jar only. Everything else of the image loads in a class
  loader of its own.
- In the playground, `mock-data` stands in for production, MinIO for the bucket and MySQL for the warehouse
  (`README.md`).

Depth: [architecture.md](architecture.md), "Processes" and "Modules".

## From the form to the report

```mermaid
flowchart TD
  form["New replay form: image, handler, hours, coverage"]
  post["POST /replays: checks the request, pins the image"]
  queued["Replay queued, one queued row per hour"]
  claim["An instance claims an hour under a lease"]
  bind["Image from the cache, description, replay JVM started"]
  replayHour["Replay JVM reads the hour and replays it in lanes"]
  save["Hour saved in one transaction"]
  retry["Hour back in the queue, or failed"]
  ended{"Every hour ended?"}
  finalize["One instance claims finalize and builds the report"]
  done["Replay done, failed or stopped, with its report"]

  form --> post
  post -- "202 with the replay id" --> queued
  queued --> claim
  claim -- "first hour of this replay here" --> bind
  bind --> replayHour
  claim -- "replay JVM already bound" --> replayHour
  replayHour -- "HourDone" --> save
  replayHour -- "not replayed, HourFailed, JVM lost or lease lost" --> retry
  save --> ended
  retry --> ended
  ended -- "no" --> claim
  ended -- "yes" --> finalize
  finalize --> done
```

Notice: every arrow after `POST /replays` is decided from rows in Postgres, so any instance can take any step and
none has to stay alive.

- **Start.** `POST /replays` answers 400, 404 or 502 when the hours, the image or the handler do not check out. The
  replay stores the image as a **pin** and the `REPLAY_LANES` of the instance that answered.
- **Claim.** An instance holds a replay's hours under a **lease** that its **heartbeat** renews. It keeps up to
  `REPLAY_HOURS_IN_FLIGHT` hours in its replay JVM, and several instances share one replay's hours.
- **Attempt.** Each claim is an **attempt**. An attempt that got nothing replayed through no fault of the hour (the
  bucket or the registry did not answer) ends `not replayed`: the hour goes back to the queue at once and no attempt
  is spent. An hour that fails in a way that may pass goes back after a pause, up to `REPLAY_HOUR_ATTEMPTS` failed
  attempts. Then the hour is `failed`.
- **Save.** Counts, groups, non-Match runs, rule hits and coverage data of an hour are written once, by the instance
  that still holds the hour.
- **Finalize.** The report sums the hours that finished. The replay ends `done` when at least one hour finished and
  `failed` when none did. What only finalize reads, the stored non-Match runs and the coverage data of the hours, is
  deleted once the replay has ended.
- **Stop.** `POST /replays/{id}/stop` ends the queued and running hours. The replay stays `stopped` and still gets a
  report of the hours that finished.
- **Pages.** The replay's page polls `GET /replays/{id}` every 3 seconds until the replay has its `finishedAt`, and
  shows the report in five tabs: Overview, Not a Match, Coverage, Rules, Hours.

Depth: [architecture.md](architecture.md), "Queue, leases, finalize" and "Images"; bodies in [api.md](api.md).

## One run in a lane

```mermaid
sequenceDiagram
  participant Reader as Hour reader
  participant Lane
  participant Adapter as Adapter and handler
  participant Calls as Recorded calls
  participant Hour as Hour result
  Reader->>Lane: batch of runs, each with input, calls, output
  Lane->>Lane: task type and state in scope, columns present
  Lane->>Adapter: input(recorded input)
  Lane->>Adapter: replay(input, recorded calls)
  loop each call the new code makes
    Adapter->>Calls: answer(service, operation, request)
    Calls-->>Adapter: recorded response of the matching call
  end
  Adapter-->>Lane: new output
  Lane->>Lane: compare with the recorded output, apply rules
  Lane->>Hour: verdict, reason and differences
```

Notice: the new code never reaches a real service. A call the recording cannot answer ends the run as a Mismatch.

- A request is matched to a recorded call of the same service and operation: the first equal one, else the nearest,
  whose request **differences** are reported. Order does not matter while every request equals a recorded one.
- A recorded call that was never asked for is a `missing` difference.
- A run that exceeds `REPLAY_RUN_TIME_LIMIT` is a `timeout`. The lane goes on with a new thread and a new adapter
  instance.
- A lane replays its first run once with the result dropped, so start-up cost counts against no run.
- The result does not depend on the number of lanes: every run carries its **position** in the hour.

Depth: [architecture.md](architecture.md), "The adapter" and "Replaying an hour"; [adapter.md](adapter.md).

## Verdict, reason, rule, coverage

**Verdict.** The outcome of one run. The first row that applies decides.

| Verdict | Means | Reason kinds |
|---|---|---|
| Couldn't replay | the run could not be judged | `out of scope`, `missing data`, `bad input`, `timeout`, `unit failed` |
| Mismatch | the new code behaved differently | `unrecorded call`, `new-path error`, `difference` |
| Expected mismatch | every difference is accepted by an approved `expected` rule | `approved rules` |
| Match | no difference is left | none |

**Reason.** Why a run is not a Match: a kind from the table and a detail. The detail names a field, a call, a setting
or a class, never a recorded value. Runs with the same reason form a **group** in the report.

**Difference.** One **path** where the new output or a request is not what was recorded, with a kind (`missing`,
`added`, `changed`, `type`) and never a value. Segments that are not names, such as list indexes and ids, become `*`.

**Rule.** A statement of the adapter about paths where a difference is known. It has a kind, a pattern, a reason
why, and is approved or proposed.

| Rule kind | Effect on differences at or under its pattern |
|---|---|
| `ignore` | drops all of them, also when calls are matched |
| `presence` | drops `changed` and `type` |
| `mask` | drops `changed`, also when calls are matched |
| `expected` | accepts them: the run is an Expected mismatch when nothing else is left |

A proposed rule changes no verdict. The report counts the runs it would apply to.

**Coverage.** The lines of the new code that the replay ran, measured by the JaCoCo agent in the replay JVM over the
adapter's coverage scope. The report says `measured` with lines and gaps per file, `not measured` with one warning,
or `off`. A failure in coverage never fails a replay.

Depth: [architecture.md](architecture.md), "Verdicts and reasons" and "Coverage".

## Data safety in one paragraph

Recorded runs hold personal data. They live in replay JVM memory and are dropped. Logs, errors, the database and the
report carry counts, durations, fixed words and names of fields, calls and settings. The run id is the only recorded
value stored. Depth: [architecture.md](architecture.md), "Data safety".

## Where to go next

| To | Read |
|---|---|
| run it on a laptop | [../README.md](../README.md) |
| look up a word | [glossary.md](glossary.md) |
| understand a design decision | [architecture.md](architecture.md) |
| connect a handler | [adapter.md](adapter.md) |
| call the API | [api.md](api.md) and the samples in `contract/` |
| deploy or tune it | [settings.md](settings.md), [measurements.md](measurements.md) |
| change the code | [conventions.md](conventions.md) |
| find any document | [README.md](README.md) |
