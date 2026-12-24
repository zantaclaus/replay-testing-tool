# Replay Tool: settings

The tool is set only from the environment. `Settings.load` reads every variable once at the start. When any is missing
or wrong the tool prints one line per problem to stderr, `<VARIABLE> <problem>`, and exits with status 2; it never
prints a value. `SettingsSpec` holds this table's defaults and limits.

How values are written:

- A **duration** is a whole number and `ms`, `s`, `m` or `h`, longer than zero: `500ms`, `30s`, `5m`, `1h`.
- A **size** is a whole number of bytes, or of `k`, `m` or `g`: `768m`, `5g`.
- A **path** is absolute.
- A **name** is letters, digits, `.`, `_`, `-` and `/`, with no slash at either end.
- A variable that is empty or blank counts as not set.

## The service

| Variable | Default | Meaning |
|---|---|---|
| `HTTP_PORT` | `8080` | The port of the pages and the API. 1 to 65535 |
| `WEB_DIR` | `/opt/replay/web` | The folder of the built pages (`web/dist`) |
| `TOOL_JVM_HEAP` | `512m` | The heap of the tool's own JVM, as `-Xmx` takes it. Read by the image's entrypoint, not by `Settings.load`: a wrong value stops the JVM, not the settings check |

## Postgres

| Variable | Default | Meaning |
|---|---|---|
| `DATABASE_URL` | required | `jdbc:postgresql://...` |
| `DATABASE_USER` | required | |
| `DATABASE_PASSWORD` | required | |
| `DATABASE_POOL_SIZE` | `10` | Connections of the pool. 2 to 100. The heartbeat has one more of its own |
| `DATABASE_STATEMENT_TIMEOUT` | `30s` | Set on every connection |
| `DATABASE_LOCK_TIMEOUT` | `5s` | Set on every connection |

## Image registry

| Variable | Default | Meaning |
|---|---|---|
| `REGISTRY_URL` | required | `http://` or `https://` address of the OCI registry |
| `REGISTRY_REPOSITORY` | required | The one repository the tool reads, a name. Handler images must be pushed to it |
| `REGISTRY_USER`, `REGISTRY_PASSWORD` | none | The user to read as. Both or neither: one without the other stops the start. With neither the tool reads as anyone |
| `REGISTRY_TIMEOUT` | `30s` | The limit of a tag list or a manifest, and of each read of a layer |
| `IMAGE_CACHE_DIR` | `/var/cache/replay/images` | The instance's own disk cache of pulled images. Never shared |
| `IMAGE_CACHE_SIZE` | `5g` | Over it, the image used longest ago is removed. At least `64m` |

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
| `BUCKET_CALL_TIMEOUT` | `2m` | One S3 call with its retries |

## Warehouse

Only the speed test reads it.

| Variable | Default | Meaning |
|---|---|---|
| `WAREHOUSE_URL` | required | `jdbc:mysql://...` |
| `WAREHOUSE_USER` | required | A user that may only SELECT |
| `WAREHOUSE_PASSWORD` | required | |
| `WAREHOUSE_QUERY_TIMEOUT` | `10m` | |

## Replaying

| Variable | Default | Meaning |
|---|---|---|
| `REPLAY_LANES` | `4` | Runs replayed at once, for a replay that does not say. 1 to 64 |
| `REPLAY_HOURS_IN_FLIGHT` | `2` | Hours one instance keeps in its replay JVM. 1 to 8 |
| `REPLAY_RUN_TIME_LIMIT` | `30s` | A run that takes longer is a `timeout` |
| `REPLAY_MAX_NON_MATCH_RUNS` | `10000` | Non-Match runs kept per hour; all are counted. 1 to 1000000 |
| `REPLAY_JVM_HEAP` | `2g` | The heap of the replay JVM. At least `256m` |
| `REPLAY_ENGINE_CLASS_PATH` | `/opt/replay/engine` | The folder of the engine's jars |
| `REPLAY_JACOCO_AGENT` | `/opt/replay/jacocoagent.jar` | |
| `REPLAY_JVM_READY_DEADLINE` | `1m` | From starting the replay JVM to its `Ready` |
| `REPLAY_JVM_READ_DEADLINE` | `30s` | With the run time limit: a replay JVM none of whose hours moves for that long is lost |
| `REPLAY_JVM_STOP_DEADLINE` | `10s` | The wait for a cancelled hour, and for the JVM to exit, before it is killed |
| `REPLAY_DESCRIBE_DEADLINE` | `1m` | The whole life of the JVM that reads a description |

## Queue

| Variable | Default | Meaning |
|---|---|---|
| `REPLAY_HOUR_ATTEMPTS` | `3` | Failed tries at an hour before it is `failed`. 1 to 10 |
| `QUEUE_LEASE` | `30s` | A holder that has not renewed for this long has lost its hour. At least 3 × `QUEUE_HEARTBEAT` |
| `QUEUE_HEARTBEAT` | `10s` | How often a holder renews. Also how soon a Stop reaches a running hour |
| `QUEUE_POLL` | `2s` | How often an instance looks for work, for expired leases and for a replay to finalize |
| `QUEUE_RETRY_PAUSE` | `30s` | How long an hour stays out of the queue after a failure that may pass, once for each of its failed tries |

## Speed test

| Variable | Default | Meaning |
|---|---|---|
| `SPEED_TEST_MEMORY_BUDGET` | `128m` | Bytes of files decoded in memory at once. At least `1m`, at most half the tool's heap (`TOOL_JVM_HEAP`) |
| `SPEED_TEST_FILES_AT_ONCE` | `4` | 1 to 64 |

## Report and sign-off

| Variable | Default | Meaning |
|---|---|---|
| `REPORT_EXAMPLES_PER_GROUP` | `100` | Example runs kept for each group. 1 to 1000 |
| `SIGN_OFF_MAX_ERROR_SHARE` | `0.01` | A number from 0 to 1 |
| `SIGN_OFF_MIN_FULL_DAYS` | `3` | 0 to 31 |
| `SIGN_OFF_MAX_GAP_LINES` | `20` | The longest stretch of lines that did not fully run. 0 to 100000 |

## The image-build command

Not settings of the tool: the command a handler's CI runs reads these two from its own environment
(`docs/adapter.md`, step 5). They have the names and the rules of the tool's own two above.

| Variable | Default | Meaning |
|---|---|---|
| `REGISTRY_USER`, `REGISTRY_PASSWORD` | none | The user to push as. Both or neither; an empty value counts as not set |
