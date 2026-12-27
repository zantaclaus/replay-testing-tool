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
- A HEAD is answered as the GET of the same path, without the body. An answer is gzip-compressed for a client that
  accepts it.
- No body ever holds a recorded value other than a run id.

## Endpoints

| Endpoint | Success | Body | Errors |
|---|---|---|---|
| `POST /replays` | 202 | request `contract/replays.start.request.json` (all fields) or `contract/replays.start.request.minimal.json`; lanes are not asked for: the replay runs with the `REPLAY_LANES` of the instance that starts it, and a `lanes` in the request is ignored like any field the tool does not know; response `contract/replays.start.response.json` | 400, 404 `unknown image`, 502 |
| `GET /replays?status=&handler=&q=` | 200 | `contract/replays.list.json`: the newest 100, without reports | 400 |
| `GET /replays/{id}` | 200 | one of the replay samples below | 404 `unknown replay` |
| `GET /replays/{id}/timings` | 200 | `contract/replay.timings.json`, `contract/replay.timings.in-flight.json` | 404 `unknown replay` |
| `GET /replays/{id}/source/{path}` | 200 | `contract/replay.source.json`; `path` is a file's `path` in the report's coverage | 404 `unknown replay`, `unknown source file` |
| `POST /replays/{id}/stop` | 204 | none | 404 `unknown replay`, 409 `replay already ended` |
| `GET /images` | 200 | `contract/images.list.json`: the `PR-*` images, newest first | 502 |
| `GET /images/latest` | 200 | `contract/images.latest.json` | 404 `unknown image`, 502 |
| `GET /images/{reference}` | 200 | `contract/image.json`; the reference is a commit, a `PR-<n>` tag or a pin | 400, 404 `unknown image`, 502 |
| `POST /pull-tests` | 202 | request `contract/pull-tests.start.request.json`; response `contract/pull-tests.start.response.json` | 400, 409 `speed test already running` |
| `GET /pull-tests` | 200 | `contract/pull-tests.list.json` | |
| `GET /pull-tests/{id}` | 200 | `contract/pull-test.running.json`, `contract/pull-test.done.json`, `contract/pull-test.failed.json` | 404 `unknown speed test` |
| `GET /service/readiness` | 200 | `contract/service.readiness.json`; each dependency is `ok`, `slow` or `down`; `queue`; `memory` of the answering instance's own JVM in bytes (`heapUsedBytes`, `heapMaxBytes`, `nonHeapUsedBytes`) | |
| `GET /startup`, `/readiness`, `/liveness` | 204 | none | 503 `not ready` |

### One replay

`GET /replays/{id}` always has `replay` (the same shape as an entry of the list) and `hours` (each hour as it stands
now). `report` is there once the report is built. `replay.lanes` is the number the replay was started with, and it
does not change.

| Sample | Shows |
|---|---|
| `contract/replay.queued.json` | `queuePosition` (1 is next in line), every hour `queued` |
| `contract/replay.running.json` | live progress: `runsDone`, `runsTotal` once counted, the latest `attempt` |
| `contract/replay.done.json` | the full report: coverage `measured` with files, gaps and skipped sources |
| `contract/replay.done.coverage-off.json` | groups with examples and differences, proposed rules, a failed hour, coverage `off` |
| `contract/replay.failed.json` | `failure: "no hour finished"`, coverage `not measured` with its warning |
| `contract/replay.stopped.json` | a report of the hours that finished before Stop |

In a report, `verdict` of a group and `runs` and `errorShare` of totals are worked out from the fields beside them
and written for the reader's convenience.

The report gives no judgement of its own. Whether a replay is good enough is for its reader to say, from the totals,
the hours and the coverage. A report stored before 2026-12-24 still holds a `signOff`; it is not read and not shown.

## Errors

Every response that is not a success has the body of `contract/error.validation.json` or
`contract/error.not-found.json`: `error` is one of the fixed words below, and `field` names the request field or query
parameter at fault when there is one. Neither repeats anything that was sent.

| Status | `error` | When |
|---|---|---|
| 400 | `invalid request` | the body is not JSON, or a field or query parameter is missing or not what it must be |
| 400 | `from after to` | |
| 400 | `more than 31 days` | |
| 400 | `invalid image reference` | not a commit of 8 to 40 hex characters, a `PR-<n>` tag or a pin |
| 400 | `ambiguous commit` | the commit prefix matches several images |
| 400 | `handler not in image` | |
| 400 | `adapter-api unsupported` | the image was built against a newer adapter-api than the tool has |
| 404 | `unknown image` | |
| 404 | `unknown replay` | |
| 404 | `unknown source file` | the file was not measured, or its source text was not kept |
| 404 | `unknown speed test` | |
| 404 | `not found` | no such endpoint |
| 409 | `replay already ended` | Stop after all hours ended. Stop of a replay that is already `stopped` answers 204 |
| 409 | `speed test already running` | one at a time per instance |
| 500 | `internal error` | |
| 502 | `registry failed` | |
| 503 | `not ready` | a health check that fails |
