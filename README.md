# Replay Tool

The Replay Tool proves that a rewritten task handler behaves like the one in production. It replays recorded runs
through the new code, answers the new code's calls from the recording, compares what the new code produced with what
production produced, and reports which runs match, which do not and why, and how much of the new code the replay ran.

This repository holds the tool, a kit for writing a handler's adapter in Scala, a sample handler in two versions, a
generator of mock recorded runs, and a playground that runs all of it on a laptop with `docker compose`. Nothing
reaches outside the laptop at run time.

Start with [docs/README.md](docs/README.md): it is the way into the documents and says which to read for what.

- What it must do: [docs/requirement.md](docs/requirement.md)
- How it is built and why: [docs/architecture.md](docs/architecture.md)
- The system in ten minutes: [docs/overview.md](docs/overview.md)
- Every fixed word: [docs/glossary.md](docs/glossary.md)
- The Scala kit, the handler contract, and how to add a handler: [docs/adapter.md](docs/adapter.md)
- The HTTP API: [docs/api.md](docs/api.md)
- Every setting: [docs/settings.md](docs/settings.md)
- Measurements, and what was not done or done differently: [docs/measurements.md](docs/measurements.md)
- How code is written here, for the next change: [docs/conventions.md](docs/conventions.md)

## From clone to a finished replay

You need:

- Docker with Compose: [colima](https://github.com/abiosoft/colima) (`colima start --cpu 8 --memory 12`) or Docker
  Desktop, with at least 8 GB for the containers
- JDK 21 and [sbt](https://www.scala-sbt.org), to build the sample images and the mock data on the host
- Node 22.12 or newer, for the web checks and the end-to-end tests only
- `make` and `bash`

```
git clone <this repository> replay-tool
cd replay-tool
make demo
```

`make demo` runs three steps, each also a target of its own:

| Step | Does | Takes |
|---|---|---|
| `make up` | builds the tool's image and starts the playground, then waits until every service is healthy | a few minutes the first time, seconds after that |
| `make images` | pushes the sample handler as `PR-1` (v1, what production ran), `PR-2` (v2, the rewrite) and `PR-3` (v2 with its rounding rule approved) | seconds, after sbt has compiled the build once |
| `make data` | loads 3 days of mock recorded runs, 2026-12-01 to 2026-12-03, about 340,000 runs, into the bucket and the warehouse | half a minute |

Then, in the browser:

1. Open <http://localhost:8081/replays/new>.
2. Pick the image `PR-2` and the handler `allocate-order`.
3. Pick the hours 2026-12-01 09:00 to 2026-12-01 11:00 and start the replay.
4. The replay's page shows live progress, and its report when it is done: the renamed field as an Expected mismatch,
   and the rounding change, the new call and the bug as Mismatch groups.

Replay `PR-1` over the hours 00:00 to 02:00 of the same day to see a replay where every run is a Match.
<http://localhost:8082> is the second instance; both serve the same replays.

`make down` stops the playground and keeps its data. `make reset` stops it and deletes the data.

When something fails:

- `docker compose logs tool-1 tool-2` shows the tool's logs. They hold counts, durations and fixed words, never a
  recorded value.
- The Hours tab of a replay shows each hour's status, its attempts and, for a failed hour, the failure word
  ([docs/glossary.md](docs/glossary.md), Failure).
- <http://localhost:8081/service> shows whether the database, the registry and the bucket answer, and the queue.
- `make reset`, then `make demo`, starts from nothing.

`make up` stops at once, naming the port, when another program holds one of the host ports 8081, 8082, 9000, 9001,
5050 or 3306. Each has a variable that names another port, read by `docker-compose.yml` and the scripts alike:
`TOOL_1_PORT`, `TOOL_2_PORT`, `MINIO_PORT`, `MINIO_CONSOLE_PORT`, `REGISTRY_PORT`, `MYSQL_PORT`.

## The playground

| Service | Stands in for | From the host | Notes |
|---|---|---|---|
| `tool-1`, `tool-2` | the production pods | <http://localhost:8081>, <http://localhost:8082> | one image (`replay-tool:replay`, built once, by `tool-1`), one database, an image cache each |
| `postgres` | the tool's database | `docker compose exec postgres psql -U replay replay` | the only queue and the only store of results |
| `minio` | the S3 bucket of recorded runs | `localhost:9000`, console <http://localhost:9001> | bucket `recordings`; the tool's user can only read it |
| `minio-init` | | | creates the bucket and its two users, then exits |
| `registry` | the image registry | <http://localhost:5050> | `registry:5000` inside the network; port 5000 on a Mac belongs to AirPlay |
| `mysql` | the warehouse | `localhost:3306` | database `warehouse`; only the speed test reads it, as a user with `SELECT` and nothing else |

The mock data loader has users of its own, `mock-data-loader` in the bucket and in the warehouse, which may write.
The tool never gets them. All credentials are playground values and are written out in `docker-compose.yml` and
`compose/`.

Every setting that has a default keeps it.

`make up` over a running playground builds the image again from the cache and recreates a container only when the
image or the compose file changed.

### Mock data

```
scripts/load-mock-data.sh                                        # what make data runs
scripts/load-mock-data.sh --peak 50000                           # the volume profile: 50,000 runs in a busy hour
scripts/load-mock-data.sh --from 2026120100 --to 2026120102      # a few hours only
```

The data is a function of the seed (42), the hour and the peak. Loading an hour again replaces it. The loader writes
`.playground/planted.json`: what it planted in each hour and what each replay will report for it, which is what the
end-to-end tests assert against. [mock-data/README.md](mock-data/README.md) describes the hours and that file.

## Tests

```
make test
```

runs, in this order, and stops at the first failure:

1. the format check and every Scala test (`sbt scalafmtCheckAll scalafmtSbtCheck test`). The integration tests start
   Postgres, MySQL, MinIO and a registry through Testcontainers, so Docker must be running
2. the kit consumers (`make test-kit-consumers`): `sbt publishKit` publishes the kit and the contract to
   `target/kit-repo`, then `kit-consumers/sbt` and `kit-consumers/gradle` build and test an adapter against those
   jars. It needs a JDK and no Docker; the first run downloads Gradle through the wrapper
3. the web checks: lint, type check, unit tests, build
4. the end-to-end tests in `e2e/`: lint, type check, then Playwright against a stack of their own

The end-to-end tests never touch the playground. They start the same `docker-compose.yml` from nothing as project
`replay-e2e`, with an image of their own (`replay-tool:replay-e2e`), on host ports of their own (18081, 18082, 19000,
19001, 15050, 13306; `E2E_TOOL_1_PORT` and so on name others), push the sample images, load fourteen hours of seed 42
and twelve busy hours, and remove the stack when they end. A port held by another program stops them before anything
is built. What the last run left is in `e2e/.stack/`: the planted files, every API answer, and the containers' logs.
The safety tests, which search those for recorded values, run after all the others and only when all the others
passed.

A missing Docker fails the command; nothing is skipped silently. It ends by naming the volume tests, which it does
not run:

| Command | Runs |
|---|---|
| `make test-volume-finalize` | the report of a 7-day replay in which nearly every run is a Mismatch: 1.68 million stored non-Match runs, under the default statement timeout and a 512 MB heap |
| `make test-volume-replay` | a 3-day replay at 50,000 runs in a busy hour, about 1.7 million runs and half a gigabyte in the bucket, then three more of it while the memory of the tool's processes is read |
| `make bench` | the busiest hour, 49,658 runs, replayed with 1, 2, 4 and 8 lanes with coverage on and with 8 lanes without; writes the table in [docs/measurements.md](docs/measurements.md) |

The volume replay and the bench start the same stack of their own with their own hours, so they cannot run while
`make test` does. Both give every container of that stack the same 8 CPUs, because the targets are for a laptop with
8 cores, and stop before anything is built when Docker has fewer. `E2E_CPUS=4 make bench` names another number; the
figures are then for that many.

To run one Scala module or one suite:

```
sbt kit/test
sbt tool/test
sbt "tool/testOnly replay.tool.queue.*"
npm --prefix web test
```

## Add a handler

A handler is connected by one adapter class next to it, registered in
`META-INF/services/replay.adapter.ReplayAdapter`, plus its rules. A handler written in Scala 2.13 writes that class
with the kit: a description, the codecs of its own JSON library, one line per client trait and one method. A handler
in another language implements the Java contract directly. The guide is steps 1 to 5 of
[docs/adapter.md](docs/adapter.md). `kit-consumers/sbt` and `kit-consumers/gradle` are complete builds to copy into
a handler repository; `sample-handler-v2` is a larger adapter, with rules.

A handler repository needs three things from this one. `sbt publishKit` publishes the two jars, in Maven layout, to
`target/kit-repo`, which is what the builds under `kit-consumers/` read. A shared repository and a registry need an
address and credentials that are the owner's to give: for the jars, change `publishTo` in `publishedForHandlers` of
`build.sbt`.

- **The contract jar**, `io.replay:replay-adapter-api`, to compile the adapter against, as `provided`.
- **The kit**, `io.replay:replay-kit` for Scala 2.13, as a normal dependency that goes into the image. An adapter
  written against the contract does not need it.
- **The image-build command**, which its CI job runs after the jars are built. As a container:

  ```
  docker build --target image-build -t replay-image-build .

  docker run --rm --user "$(id -u):$(id -g)" -v "$PWD:/work" \
    -e REGISTRY_USER -e REGISTRY_PASSWORD replay-image-build \
    --commit "$(git rev-parse HEAD)" --pull-request "$PR_NUMBER" \
    --class-path "$RUNTIME_CLASS_PATH" --test-jar target/orders-tests.jar --source-root src/main/scala \
    --registry https://registry.example.com --repository replay/orders
  ```

  The checkout is mounted at the container's working directory, so every path is given relative to the repository
  root and every jar must lie under it. Without Docker, `sbt stage` lays the same jars out in
  `target/stage/image-build/`, and the command is `java -cp 'target/stage/image-build/*' replay.imagebuild.Main`.
  `REGISTRY_USER` and `REGISTRY_PASSWORD`, both or neither, name the user to push as; Basic and Bearer-token
  registries are answered. How to get `$RUNTIME_CLASS_PATH` is in step 5 of the guide.

The tool then replays the handler from the registry and repository named by its `REGISTRY_URL` and
`REGISTRY_REPOSITORY`, so `--registry` and `--repository` must name the same two. The tool reads one repository and
`PR-<n>` tags are per repository: one tool deployment and one registry repository per handler repository. For a
registry that asks who is reading, give the tool its own `REGISTRY_USER` and `REGISTRY_PASSWORD`
([docs/settings.md](docs/settings.md)); the playground's registry asks nobody.

## Layout

| Path | Holds |
|---|---|
| `adapter-api/` | the handler contract. Java 17, no dependencies |
| `kit/` | the Scala kit a handler's adapter is written with: derived fakes, a run loop, a recording for unit tests. Scala 2.13 |
| `domain/` | the shared vocabulary: hour, verdict, reason, difference, rule pattern |
| `protocol/` | the frames between the tool and the replay JVM |
| `recording/` | reading the export: hour folders, the Parquet schema, row groups in ranges from S3, runs in batches |
| `registry-auth/` | answering a registry that asks for credentials, shared by `image-build` and `tool` |
| `engine/` | the code that runs inside the replay JVM |
| `image-build/` | the CLI that builds a replay image and pushes it |
| `tool/` | the service: API, queue, replay JVM supervisor, images, coverage, report, speed test |
| `web/` | the pages (React, TypeScript) |
| `e2e/` | end-to-end tests against a compose stack of their own (Playwright) |
| `sample-handler-v1/`, `-v2/`, `-v2-approved/` | the handler under test with its adapter, written with the kit in Scala 2.13; stands in for another repository |
| `kit-consumers/` | two builds outside the sbt build, one sbt and one Gradle, that take the kit and the contract as published jars; the starting point for a handler repository |
| `mock-data/` | the generator of mock recorded runs |
| `contract/` | one sample per API body, checked by the Scala codecs and by the pages |
| `design/` | the design the pages follow |
| `Dockerfile` | the tool's image, and the image-build command's |
| `docker-compose.yml`, `compose/` | the playground, and what its services start with |
| `scripts/` | what the `make` targets run |
| `docs/` | the documents; [docs/README.md](docs/README.md) lists them |

`sbt stage` lays out what the images copy: `target/stage/tool/`, `target/stage/engine/`,
`target/stage/image-build/` and `target/stage/jacocoagent.jar`.
