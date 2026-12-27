# Replay Tool: settings

The tool is set only from the environment. `Settings.load` reads every variable once at the start. When any is missing
or wrong the tool prints one line per problem to stderr, `<VARIABLE> <problem>`, and exits with status 2; it never
prints a value. `SettingsSpec` holds this table's defaults and limits.

How values are written:

- A **duration** is a whole number and `ms`, `s`, `m` or `h`, longer than zero and at most 7 days (`168h`): `500ms`,
  `30s`, `5m`, `1h`. Only `REPLAY_KEEP_FOR` may be longer.
- A **size** is a whole number of bytes, or of `k`, `m` or `g`, at most `1048576g`: `768m`, `5g`.
- A **path** is absolute.
- A **name** is letters, digits, `.`, `_`, `-` and `/`, with no slash at either end.
- A variable that is empty or blank counts as not set.

## The service

| Variable | Default | Meaning |
|---|---|---|
| `HTTP_PORT` | `8080` | The port of the pages and the API. 1 to 65535 |
| `WEB_DIR` | `/opt/replay/web` | The folder of the built pages (`web/dist`) |
| `TOOL_JVM_HEAP` | `512m` | The heap of the tool's own JVM, as `-Xmx` takes it. Read by the image's entrypoint, not by `Settings.load`: a wrong value stops the JVM, not the settings check |
| `BUILD_COMMIT` | `unknown` | The commit the tool was built from, a name. The tool's image sets it from its build argument of the same name, and the instance logs it when it starts |

## Postgres

| Variable | Default | Meaning |
|---|---|---|
| `DATABASE_URL` | required | `jdbc:postgresql://...`. It must not hold a user or a password: they have their own variables, and an address is printed like any other text |
| `DATABASE_USER` | required | |
| `DATABASE_PASSWORD` | required | |
| `DATABASE_POOL_SIZE` | `10` | Connections of the pool. 2 to 100. The heartbeat has one more of its own |
| `DATABASE_STATEMENT_TIMEOUT` | `30s` | Set on every connection. A connection that hears nothing from the server for this long and 5 s more is closed |
| `DATABASE_LOCK_TIMEOUT` | `5s` | Set on every connection |

## Image registry

| Variable | Default | Meaning |
|---|---|---|
| `REGISTRY_URL` | required | `http://` or `https://` address of the OCI registry |
| `REGISTRY_REPOSITORY` | required | The one repository the tool reads, a name. Handler images must be pushed to it |
| `REGISTRY_USER`, `REGISTRY_PASSWORD` | none | The user to read as. Both or neither: one without the other stops the start. With neither the tool reads as anyone |
| `REGISTRY_TIMEOUT` | `30s` | The limit of a tag list or a manifest, and of each read of a layer. A request of the API waits for the registry 60 s in all, whatever this is |
| `IMAGE_CACHE_DIR` | `/var/cache/replay/images` | The instance's own disk cache of pulled images. Never shared |
| `IMAGE_CACHE_SIZE` | `5g` | Over it, the image used longest ago is removed. Also the largest image the tool accepts: an image whose layers, or what they unpack to, are larger is refused. At least `64m`. The disk needs room for it and for one image more, which is unpacked before an older one is removed |

The tool sends the user and password only when the registry asks who is reading (401): as Basic, or to the token
service the registry names, whose Bearer token it then sends. It keeps what it earned for later requests.
`Authorization` goes only to the scheme, host and port of `REGISTRY_URL`: a layer the registry redirects to another
host is fetched without it, and a challenge from that host is not answered. The password is in no log, no error and
no `toString`.

## Bucket of recorded runs

The tool passes these on to the replay JVM, which reads the exports.

| Variable | Default | Meaning |
|---|---|---|
| `BUCKET_ENDPOINT` | required | `http://` or `https://` address of S3 |
| `BUCKET_REGION` | `us-east-1` | |
| `BUCKET_ACCESS_KEY` | required | |
| `BUCKET_SECRET_KEY` | required | |
| `BUCKET_NAME` | required | |
| `BUCKET_PREFIX` | required | An hour's export is under `<prefix>-<yyyyMMdd>-<HH>/` |
| `BUCKET_PATH_STYLE` | `true` | `true` or `false` |
| `BUCKET_CONNECT_TIMEOUT` | `5s` | |
| `BUCKET_READ_TIMEOUT` | `30s` | |
| `BUCKET_CALL_TIMEOUT` | `1m` | One S3 call with its retries. Shorter than `REPLAY_RUN_TIME_LIMIT` and `REPLAY_JVM_READ_DEADLINE` together: a replay JVM that waits for the bucket would otherwise be taken for one that hangs |

## Warehouse

Only the speed test reads it.

| Variable | Default | Meaning |
|---|---|---|
| `WAREHOUSE_URL` | required | `jdbc:mysql://...`. It must not hold a user or a password |
| `WAREHOUSE_USER` | required | A user that may only SELECT |
| `WAREHOUSE_PASSWORD` | required | |
| `WAREHOUSE_QUERY_TIMEOUT` | `10m` | |

## Replaying

| Variable | Default | Meaning |
|---|---|---|
| `REPLAY_LANES` | `4` | Runs replayed at once. 1 to 64. No request can name another number: a replay is stored with the number of the instance that starts it and keeps it on every instance |
| `REPLAY_HOURS_IN_FLIGHT` | `2` | Hours one instance keeps in its replay JVM. 1 to 8 |
| `REPLAY_RUN_TIME_LIMIT` | `30s` | A run that takes longer is a `timeout` |
| `REPLAY_MAX_NON_MATCH_RUNS` | `10000` | Non-Match runs kept per hour; all are counted. 1 to 1000000. The kept runs of every hour in flight are in the tool's heap until the hour is saved: this number × `REPLAY_HOURS_IN_FLIGHT` × 4 KiB must fit in half of `TOOL_JVM_HEAP` |
| `REPLAY_JVM_HEAP` | `2g` | The heap of the replay JVM. At least `256m` |
| `REPLAY_ENGINE_CLASS_PATH` | `/opt/replay/engine` | The folder of the engine's jars |
| `REPLAY_JACOCO_AGENT` | `/opt/replay/jacocoagent.jar` | |
| `REPLAY_JVM_READY_DEADLINE` | `1m` | From starting the replay JVM to its `Ready` |
| `REPLAY_JVM_READ_DEADLINE` | `2m` | A replay JVM none of whose hours moves for two run time limits and this long is lost (`stalled`) |
| `REPLAY_JVM_STOP_DEADLINE` | `10s` | The wait for a cancelled hour, and for the JVM to exit, before it is killed |
| `REPLAY_DESCRIBE_DEADLINE` | `1m` | The whole life of the JVM that reads a description |

## Queue

| Variable | Default | Meaning |
|---|---|---|
| `REPLAY_HOUR_ATTEMPTS` | `3` | Failed tries at an hour before it is `failed`. 1 to 10. Which endings of an attempt count is in `docs/architecture.md`, section 7, "Attempts" |
| `QUEUE_LEASE` | `30s` | A holder that has not renewed for this long has lost its hour, its finalize or its speed test. At least 3 × `QUEUE_HEARTBEAT`. Each holder writes the end of its own lease, so instances with different values agree |
| `QUEUE_HEARTBEAT` | `10s` | How often a holder renews. Also how soon a Stop reaches a running hour |
| `QUEUE_POLL` | `2s` | How often an instance looks for work, for expired leases, for a replay to finalize and for one to clean up after |
| `QUEUE_RETRY_PAUSE` | `30s` | How long an hour stays out of the queue after a failed try of its own, once for each of its failed tries. Also how long an instance claims nothing after an attempt that got nothing replayed, once for each such attempt in a row, at most 4 times |
| `QUEUE_OUTAGE_LIMIT` | `1h` | When the attempts at a replay's hours have ended `not replayed` for this long without one that ended another way, every open hour of the replay fails with the word of the outage |

## Speed test

| Variable | Default | Meaning |
|---|---|---|
| `SPEED_TEST_MEMORY_BUDGET` | `128m` | Bytes of files decoded in memory at once, each counted as large as it is in the bucket. Decoding takes up to twice that. At least `1m`, at most a quarter of the tool's heap (`TOOL_JVM_HEAP`), and never more than that quarter when it is not set |
| `SPEED_TEST_FILES_AT_ONCE` | `4` | 1 to 64 |

## Report

| Variable | Default | Meaning |
|---|---|---|
| `REPORT_EXAMPLES_PER_GROUP` | `100` | Example runs kept for each group. 1 to 1000 |
| `REPLAY_KEEP_FOR` | none | A replay that ended longer ago is deleted, with its report. A duration of at most `87600h` (ten years). Not set: replays are kept for ever. Whatever it is, the stored non-Match runs and the execution data of a replay are deleted as soon as the replay has ended, and speed tests are never deleted |

## The memory of an instance

An instance is three JVMs at most, and its container needs memory for all of them at once:

| What | Heap | When |
|---|---|---|
| The tool | `TOOL_JVM_HEAP` | always |
| The replay JVM | `REPLAY_JVM_HEAP` | while the instance is bound to a replay |
| The JVM that reads a description | 256 MB, fixed | for a moment, when the instance binds to an image whose description is not cached, and at finalize if it still is not |

Each JVM also uses memory outside its heap: its classes, its threads (one per lane and per abandoned thread in the
replay JVM) and the buffers of its connections. `GET /service/readiness` shows the tool's own heap and non-heap use.
A container limit has to hold the three heaps and that memory. `docs/measurements.md` has the resident memory of the
tool's process under load: about 650 MiB for a heap of 512 MiB. A process that the kernel kills for memory shows in
the hours it held: `jvm lost` with `exited 137` when it was the replay JVM, `lease lost` when it was the tool.

## The image-build command

Not settings of the tool: the command a handler's CI runs reads these two from its own environment
(`docs/adapter.md`, step 5). They have the names and the rules of the tool's own two above.

| Variable | Default | Meaning |
|---|---|---|
| `REGISTRY_USER`, `REGISTRY_PASSWORD` | none | The user to push as. Both or neither; an empty value counts as not set |
