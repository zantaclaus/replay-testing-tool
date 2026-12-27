# Replay Tool: API

JSON over HTTP. The exact shape of every body is its sample in `contract/`. The Scala codecs read and write every
sample unchanged (`ContractSpec`), and the pages check the same files against their zod schemas, so the two cannot
drift. A test (`ApiDocumentSpec`) keeps this document in step with the samples and the error words.

## Style

- Keys are camelCase. A field that has no value is left out, never `null`.
- An hour is ten digits, `yyyyMMddHH`, in Asia/Bangkok: `"2026120800"`. `from` and `to` are both replayed.
- An instant is ISO-8601 in UTC: `"2026-12-12T02:12:03Z"`. A duration is whole milliseconds in a key ending `Millis`.
- A share is a number from 0 to 1.
- Ids are UUIDs.
- Closed sets are fixed words, the same in the database and on the pages: verdicts (`match`, `expected mismatch`,
  `mismatch`, `couldn't replay`), reason kinds, rule kinds, difference kinds, statuses, causes and failures.
- A reader ignores fields it does not know. A new field is always optional.
- A POST with a body is sent as `Content-Type: application/json`. A POST that a page of another site makes a browser
  send is refused: its `Sec-Fetch-Site` is neither `same-origin` nor `none`, or, without that header, the host of its
  `Origin` is not its `Host`. A proxy before the tool must therefore pass `Host` on unchanged.
- `/replays` is a page or JSON by the request's `Accept`, so every answer has `Vary: Accept, Accept-Encoding`. No cache
  keeps an answer of the API (`Cache-Control: no-store`).
- A HEAD is answered as the GET of the same path, without the body. An answer is gzip-compressed for a client that
  accepts it.
- No body ever holds a recorded value other than a run id.

## Endpoints

| Endpoint | Success | Body | Errors |
|---|---|---|---|
| `POST /replays` | 202 | request `contract/replays.start.request.json` (all fields) or `contract/replays.start.request.minimal.json`; lanes are not asked for: the replay runs with the `REPLAY_LANES` of the instance that starts it; response `contract/replays.start.response.json` | 400, 404 `unknown image`, 502 |
| `GET /replays?status=&handler=&q=` | 200 | `contract/replays.list.json`: the newest 100 that pass the filters, without reports; `more` says whether older ones are left out | 400 |
| `GET /replays/{id}` | 200 | one of the replay samples below | 404 `unknown replay` |
| `GET /replays/{id}/timings` | 200 | `contract/replay.timings.json`, `contract/replay.timings.in-flight.json` | 404 `unknown replay` |
| `GET /replays/{id}/source/{path}` | 200 | `contract/replay.source.json`; `path` is a file's `path` in the report's coverage | 404 `unknown replay`, `unknown source file` |
| `POST /replays/{id}/stop` | 204 | none | 404 `unknown replay`, 409 `replay already ended` |
| `GET /images` | 200 | `contract/images.list.json`: the `PR-*` images, newest first, of the 100 highest pull request numbers | 502 |
| `GET /images/latest` | 200 | `contract/images.latest.json`: the newest of the images `/images` lists | 404 `unknown image`, 502 |
| `GET /images/{reference}` | 200 | `contract/image.json`; the reference is a commit, a `PR-<n>` tag or a pin | 400, 404 `unknown image`, 502 |
| `POST /pull-tests` | 202 | request `contract/pull-tests.start.request.json`; response `contract/pull-tests.start.response.json` | 400, 409 `speed test already running` |
| `GET /pull-tests` | 200 | `contract/pull-tests.list.json`: the newest 100 | |
| `GET /pull-tests/{id}` | 200 | `contract/pull-test.running.json`, `contract/pull-test.done.json`, `contract/pull-test.failed.json` | 404 `unknown speed test` |
| `GET /service/readiness` | 200 | `contract/service.readiness.json`; each dependency is `ok`, `slow` or `down`; `queue`; `memory` of the answering instance's own JVM in bytes (`heapUsedBytes`, `heapMaxBytes`, `nonHeapUsedBytes`) | |
| `GET /startup`, `/readiness`, `/liveness` | 204 | none | 503 `not ready` |

`/startup` answers 204 once the migrations are applied, `/readiness` while the database answers the instance in time,
and `/liveness` while the instance's heartbeat and reaper still turn: 503 there means that only a new process helps.

### What a request holds

A body is at most 64 KiB. A field the tool does not know is ignored.

| Request | Field | Required | Value |
|---|---|---|---|
| `POST /replays` | `image` | yes | a commit of 8 to 40 hex characters, a `PR-<n>` tag or a pin `<commit>@<digest>` |
| `POST /replays` | `handler` | yes | the name of a handler in the image |
| `POST /replays` | `from`, `to` | yes | hours; both are replayed; at most 31 days |
| `POST /replays` | `coverage` | no | `true` or `false`. Left out, coverage is on |
| `POST /pull-tests` | `source` | yes | `s3` or `warehouse` |
| `POST /pull-tests` | `hour` | yes | an hour |

| Query parameter of `GET /replays` | Lets through |
|---|---|
| `status` | the replays of that status, one of `queued`, `running`, `finalizing`, `done`, `failed`, `stopped` |
| `handler` | the replays of the handler with exactly that name |
| `q` | the replays whose id or commit starts with it, or whose handler's name holds it anywhere; case does not matter |

A parameter that is sent empty counts as left out. A `status` that is not a status, and a `handler` or `q` with a
control character, are 400 with the parameter's name as `field`.

### Fields that come later

A field without a value is left out, so these are absent until the moment named:

| Where | Field | There |
|---|---|---|
| a replay | `queuePosition` | only while the replay is `queued`: itself and the older replays that still have a queued hour |
| a replay | `startedAt` | from its first claim |
| a replay | `finishedAt` | once the report is stored or finalize was given up; nothing changes after it |
| a replay | `failure` | when it ended with `no hour finished` or `finalize failed` |
| `GET /replays/{id}` | `report` | once it is built |
| an hour | `runsTotal` | once the engine has read the footers of the hour's files |
| an hour | `claimedAt` | from the first claim; the time of the latest one |
| an hour | `finishedAt` | when the hour ended as `finished`, `failed` or `stopped` |
| an hour | `failure` | when the hour is `failed`: one of the failures below |
| an attempt in the timings | `endedAt`, `cause` | when the attempt has ended |
| an attempt in the timings | `failure` | when it ended `hour failed` or `not replayed` (why) or `jvm lost` (how the replay JVM was lost) |
| an attempt in the timings | `claimMillis` and the other steps | each when the step has been taken; an attempt that failed early has only the first ones |
| a speed test | `finishedAt`, `rows`, `bytes`, `failure` | when it has ended: the counts when it is `done`, the failure when it is `failed` |

An hour's `attempt` is always there: 0 until the hour is first claimed, then the number of its latest attempt.

### Causes and failures

An attempt ends with one `cause`: `saved`, `hour failed`, `not replayed`, `not saved`, `jvm lost`, `lease lost`,
`released` or `stopped`. `docs/architecture.md`, section 7, "Attempts", says which of them count against the hour.

A `failure` of an hour or of an attempt is one of: `no export`, `unreadable export`, `bucket unreachable`,
`lanes exhausted`, `image unavailable`, `replay JVM not started`, `adapter not loaded`, `adapter-api unsupported`,
`protocol mismatch`, `attempts exhausted`, and the ways a replay JVM is lost: `exited <code>` (as in `exited 137`),
`socket closed`, `unreadable frame`, `stalled`, `write failed`, `not ready`, `cancel not acknowledged`, `stopped`.
The same section says for each whether the hour is tried again.

### One replay

`GET /replays/{id}` always has `replay` (the same shape as an entry of the list) and `hours` (each hour as it stands
now). `report` is there once the report is built. `replay.lanes` is the number the replay was started with, and it
does not change.

`replay.finishedAt`, not `status`, says that nothing more will happen to a replay. A replay that is stopped is
`stopped` at once and gets its `report` and its `finishedAt` a moment later.

| Sample | Shows |
|---|---|
| `contract/replay.queued.json` | `queuePosition` (1 is next in line), every hour `queued` |
| `contract/replay.running.json` | live progress: `runsDone`, `runsTotal` once counted, the latest `attempt` |
| `contract/replay.done.json` | the full report: coverage `measured` with files, gaps and skipped sources |
| `contract/replay.done.coverage-off.json` | groups with examples and differences, proposed rules, a failed hour, coverage `off` |
| `contract/replay.failed.json` | `failure: "no hour finished"`, coverage `not measured` with its warning |
| `contract/replay.stopped.json` | a report of the hours that finished before Stop |

`warnings` of a report are fixed words for what it lacks: one that says why coverage was on and not measured, and
`rules unknown` when the adapter could not be described and `rules` is empty for that reason.

In a report, `verdict` of a group and `runs` and `errorShare` of totals are worked out from the fields beside them
and written for the reader's convenience.

The report gives no judgement of its own. Whether a replay is good enough is for its reader to say, from the totals,
the hours and the coverage.

## Errors

Every response that is not a success has the body of `contract/error.validation.json` or
`contract/error.not-found.json`: `error` is one of the fixed words below, and `field` names the request field or query
parameter at fault when there is one. Neither repeats anything that was sent.

| Status | `error` | When |
|---|---|---|
| 400 | `invalid request` | the body is not JSON or not sent as JSON, or a field or query parameter is missing or not what it must be |
| 400 | `from after to` | |
| 400 | `more than 31 days` | |
| 400 | `invalid image reference` | not a commit of 8 to 40 hex characters, a `PR-<n>` tag or a pin |
| 400 | `ambiguous commit` | the commit prefix matches several images |
| 400 | `not a replay image` | the registry has the image, and `image-build` did not make it |
| 400 | `handler not in image` | |
| 400 | `adapter-api unsupported` | the image was built against a newer adapter-api than the tool has |
| 403 | `cross-site request` | a POST that a page of another site made a browser send |
| 404 | `unknown image` | |
| 404 | `unknown replay` | |
| 404 | `unknown source file` | the file was not measured, or its source text was not kept |
| 404 | `unknown speed test` | |
| 404 | `not found` | no such endpoint |
| 409 | `replay already ended` | Stop after all hours ended. Stop of a replay that is already `stopped` answers 204 |
| 409 | `speed test already running` | one at a time per instance |
| 500 | `internal error` | |
| 502 | `registry failed` | the registry failed, or gave no answer within 60 seconds |
| 503 | `not ready` | a health check that fails |
