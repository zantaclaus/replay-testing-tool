# Replay Tool

The Replay Tool proves that a rewritten task handler behaves like the one in production. It replays recorded runs
through the new code, answers the new code's calls from the recording, compares what the new code produced with what
production produced, and reports which runs match, which do not and why, and how much of the new code the replay ran.

This repository holds the tool, a kit for writing a handler's adapter in Scala, a sample handler in two versions, a
generator of mock recorded runs, and a playground that runs all of it on a laptop with `docker compose`. Nothing
reaches outside the laptop at run time.

The documents are listed in [docs/README.md](docs/README.md), with what each answers and the order to read them
in. New here? Read [docs/overview.md](docs/overview.md) first.

## From clone to a finished replay

You need:

- Docker with Compose: [colima](https://github.com/abiosoft/colima) (`colima start --cpu 8 --memory 12`) or Docker
  Desktop, with at least 8 GB for the containers
- JDK 21, to build the sample images and the mock data on the host. The build is Gradle, run through its wrapper
  (`./gradlew`), which downloads Gradle the first time. Every module is compiled, tested and run with JDK 21,
  whatever JDK starts Gradle. Gradle does not download a JDK: without a JDK 21 on the machine the build stops and
  says so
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
| `make images` | pushes the sample handler as `PR-1` (v1, what production ran), `PR-2` (v2, the rewrite) and `PR-3` (v2 with its rounding rule approved) | seconds, after Gradle has compiled the build once |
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
- The Hours tab of a replay shows each hour's status, its attempts and, for a failed hour, the failure word.
  `curl localhost:8081/replays/<id>/timings` shows every attempt of every hour with its cause, its failure and where
  its time went.
- <http://localhost:8081/service> shows whether the database, the registry and the bucket answer, and the queue.
- [docs/architecture.md](docs/architecture.md), "When an hour or a replay does not move", says for each failure word
  whether the hour is tried again and what to do, and which rows to read in Postgres.
- A tool that does not start after a `git pull` (`docker compose logs tool-1` shows Flyway refusing the schema) has a
  database made by an older `V1__replays.sql`. The playground's data is made to be thrown away: `make reset`.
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

The data is a function of the seed (42), the hour, the peak and the rates. Loading an hour again replaces it. The loader
writes `.playground/planted.json`: what it planted in each hour and what each replay will report for it, which is what
the end-to-end tests assert against. [mock-data/README.md](mock-data/README.md) describes the hours and that file.

## Tests

```
make test
```

runs, in this order, and stops at the first failure:

1. the format check (`./gradlew formatCheck`), the tests of the build's own code (`./gradlew :build-logic:check`) and
   every Scala test (`./gradlew test --continue`: a failed test in one module does not keep the other modules from
   running theirs). The integration tests start Postgres, MySQL, MinIO and a registry through Testcontainers, so
   Docker must be running. The build ends with the number of tests that passed, failed and were skipped, for each
   module and in all. One is skipped: the volume test of the report, which has a target of its own below. The tests
   of the build's own code are not among the counts
2. the kit consumer (`make test-kit-consumers`): `./gradlew publishKit checkPublishedJars` publishes the kit and the
   contract to `build/kit-repo` and checks the names and the dependencies they are published with, then
   `kit-consumers/gradle` builds and tests an adapter against those jars. It needs no Docker
3. the web checks: lint, type check, unit tests, build
4. the end-to-end tests in `e2e/`: lint, type check, then Playwright against a stack of their own

The end-to-end tests never touch the playground. They start the same `docker-compose.yml` from nothing as project
`replay-e2e`, with an image of their own (`replay-tool:replay-e2e`), on host ports of their own (18081, 18082, 19000,
19001, 15050, 13306; `E2E_TOOL_1_PORT` and so on name others), push the sample images, load fourteen hours at up to
10,000 runs and three days at up to 50,000 (about 1.7 million runs) of seed 42, and remove the stack when they end. With
`E2E_KEEP=1` the stack stays, to look at after a failure, and the next run with it starts on that stack. A port held by
another program stops them before anything is built. What the last run left is in `e2e/.stack/`: the planted files,
every API answer, and the containers' logs. The safety tests, which search those for recorded values, run after all the
others, also when one of the others failed. The end-to-end tests read the tool's answers with the zod schemas of `web/`,
so they need `npm --prefix web ci` as well as `npm --prefix e2e ci`; `make test` runs both.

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
./gradlew :kit:test
./gradlew :tool:test
./gradlew :tool:test --tests "replay.tool.queue.*"
npm --prefix web test
```

Gradle does not run a module's tests again when nothing they depend on changed: it prints the counts of their last
run, also when Docker is not running. `--rerun` after the task runs them again: `./gradlew :tool:test --rerun`.

With `--tests` the skipped column of the counts shows `-`: munit reports every test a filter leaves out as skipped,
and nothing tells those from ignored tests. A filter that leaves a module no test to run fails its test task, so name
the module before `--tests`. A module whose test task failed although no test did, for example because its JVM died, is
listed as `not counted: the task failed, and not by a test`, and the last line is then `total of the others`. When the
JVM dies after a test failed, the counts are those up to that moment.

To run the end-to-end tests by themselves, install what `make test` installs for them, once:

```
npm --prefix web ci
npm --prefix e2e ci
npm --prefix e2e exec playwright install chromium
npm --prefix e2e test
```

## Add a handler

A handler is connected by one adapter class next to it, registered in
`META-INF/services/replay.adapter.ReplayAdapter`, plus its rules. A handler written in Scala 2.13 writes that class
with the kit; a handler in another language implements the Java contract directly. The guide is steps 1 to 5 of
[docs/adapter.md](docs/adapter.md). `kit-consumers/gradle` is a complete build to copy into a handler repository;
`sample-handler-v2` is a larger adapter, with rules.

A handler repository needs three things from this one:

| What | Is | How it gets there |
|---|---|---|
| The contract jar | `io.replay:replay-adapter-api`, to compile the adapter against, as `provided` | `./gradlew publishKit` publishes it, in Maven layout, to `build/kit-repo` (step 1) |
| The kit | `io.replay:replay-kit` for Scala 2.13, a normal dependency that goes into the image. An adapter written against the contract does not need it | the same command (step 1) |
| The image-build command | what the handler's CI runs after its jars are built: it checks the adapters, builds the image and pushes it | `docker build --target image-build -t replay-image-build .`; the command line and its options are step 5 |

- A shared repository for the jars and a registry for the container need an address and credentials that are the
  owner's to give: for the jars, name the repository under `publishing.repositories` in
  `build-logic/src/main/kotlin/replay.published-for-handlers.gradle.kts`.
- The adapters are asked to describe themselves inside the image-build command, so their code can read its
  `REGISTRY_PASSWORD`: give it a user who can push to this one repository and to nothing else.
- The tool replays the handler from the registry and repository named by its `REGISTRY_URL` and
  `REGISTRY_REPOSITORY`, so `--registry` and `--repository` must name the same two. The tool reads one repository
  and `PR-<n>` tags are per repository: one tool deployment and one registry repository per handler repository.
- For a registry that asks who is reading, give the tool its own `REGISTRY_USER` and `REGISTRY_PASSWORD`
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
| `image-adapters/` | loading an image's adapters and describing them, shared by `engine` and `image-build` |
| `engine/` | the code that runs inside the replay JVM |
| `image-build/` | the CLI that builds a replay image and pushes it |
| `tool/` | the service: API, queue, replay JVM supervisor, images, coverage, report, speed test |
| `tool/src/test/coverage-fixture/` | the Scala 2.13 code the coverage tests of `tool` measure |
| `web/` | the pages (React, TypeScript) |
| `e2e/` | end-to-end tests against a compose stack of their own (Playwright) |
| `sample-handler-v1/`, `-v2/`, `-v2-approved/` | the handler under test with its adapter, written with the kit in Scala 2.13; stands in for another repository |
| `kit-consumers/` | a build outside this Gradle build, with a wrapper of its own, that takes the kit and the contract as published jars; the starting point for a handler repository |
| `mock-data/` | the generator of mock recorded runs |
| `contract/` | one sample per API body, checked by the Scala codecs and by the pages |
| `design/` | the mock-ups the pages started from. Not a specification: [docs/measurements.md](docs/measurements.md) lists where the pages differ. The pages' own tokens and components are in `web/src/design` |
| `settings.gradle.kts`, `build.gradle.kts` | the modules of the Gradle build, and its tasks `stage`, `publishKit` and `checkPublishedJars` |
| `build-logic/` | the Gradle conventions the modules share: the JDK, Scala version and compiler flags, test settings, publishing, the format tasks, the build checks; and the tests of that code |
| `gradle/` | the version of every library (`libs.versions.toml`) and the Gradle wrapper |
| `Dockerfile` | the tool's image, and the image-build command's |
| `docker-compose.yml`, `compose/` | the playground, and what its services start with |
| `scripts/` | what the `make` targets run |
| `docs/` | the documents; [docs/README.md](docs/README.md) lists them |

`./gradlew stage` lays out what the images copy: `build/stage/tool/`, `build/stage/engine/`,
`build/stage/image-build/` and `build/stage/jacocoagent.jar`.
