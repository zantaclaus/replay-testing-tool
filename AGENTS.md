# Replay Tool

The Replay Tool replays recorded production runs of a task handler through a new build of that handler and reports
which runs match, which do not and why, and how much of the new code ran. This repository holds the tool, its pages,
a sample handler, a mock-data generator and a `docker compose` playground.

Read [docs/conventions.md](docs/conventions.md) before writing code: it is the full guide, with exemplars.
The design and its reasons are in [docs/architecture.md](docs/architecture.md).
New here? Start at [docs/README.md](docs/README.md); the words are in [docs/glossary.md](docs/glossary.md).

## Modules

| Path | Holds | Stack |
|---|---|---|
| `adapter-api/` | the handler contract | Java 17, no dependencies |
| `domain/`, `protocol/`, `recording/`, `registry-auth/` | vocabulary, frames, reading the export, registry credentials | plain Scala 3 |
| `image-adapters/`, `engine/`, `image-build/`, `mock-data/` | loading and describing an image's adapters, the replay JVM, the CI command, the data generator | plain Scala 3, JDK threads |
| `tool/` | the service: API, queue, supervisor, images, coverage, report | cats-effect, http4s, doobie, Flyway |
| `tool/src/test/coverage-fixture/` | the Scala 2.13 code the coverage tests of `tool` measure | Scala 2.13 |
| `web/` | the pages | React, TypeScript, zod, TanStack Query, Vitest |
| `e2e/` | end-to-end tests, bench, volume replay | Playwright against its own compose stack |
| `kit/` | the Scala kit a handler's adapter is written with: derived fakes, a run loop, a recording for unit tests | Scala 2.13; Scala library and `adapter-api` (provided) only |
| `sample-handler-v1/`, `-v2/`, `-v2-approved/` | the handler under test, its adapter written with the kit; stands in for another repository | Scala 2.13 |
| `kit-consumers/` | a build outside this Gradle build, with a wrapper of its own, that takes the kit and the contract as published jars; the starting point for a handler repository | Scala 2.13; Gradle wrapper |
| `contract/` | one JSON sample per API body, read by Scala, web and e2e tests | |
| `build-logic/`, `gradle/` | the Gradle conventions and build checks the modules share; the version of every library (`gradle/libs.versions.toml`) and the wrapper | Gradle, Kotlin DSL |

## Commands

| Part | Format | Lint and type-check | Test |
|---|---|---|---|
| Scala | `./gradlew format` | `./gradlew formatCheck` and `./gradlew testClasses` (the compiler is the linter: `-Werror`) | `./gradlew test`, `./gradlew :tool:test`, `./gradlew :tool:test --tests "replay.tool.queue.*"`; the build's own code: `./gradlew :build-logic:check` |
| `web/` | `npm --prefix web run format` | `npm --prefix web run lint`, `npm --prefix web run typecheck` | `npm --prefix web test`, then `npm --prefix web run build` |
| `e2e/` | `npm --prefix e2e run format` | `npm --prefix e2e run lint`, `npm --prefix e2e run typecheck` | `npm --prefix e2e test` |
| All | | | `make test` |

- Gradle runs through the wrapper (`./gradlew`) and needs a JDK 21 on the machine: every module is compiled, tested
  and run with it, and Gradle does not download one. It does not run a module's tests again when nothing they depend
  on changed, and prints the counts of their last run; `--rerun` after the task runs them again. With `--tests` the
  skipped column of the counts shows `-`, and a filter that leaves no test to run fails the task.
- The Scala tests and the end-to-end tests need Docker running. A missing Docker fails them when they run; nothing is
  skipped. `make test` checks for Docker first.
- Before the npm commands, run `npm --prefix web ci` once; for `e2e/` also `npm --prefix e2e ci` and
  `npm --prefix e2e exec playwright install chromium` (`e2e/` reads the API with the schemas of `web/`).
  `make test` does all three.
- `npm --prefix e2e test` builds and starts a compose stack of its own (project `replay-e2e`) and removes it at the end,
  unless `E2E_KEEP=1` is set.
- Not part of `make test`: `make test-volume-finalize`, `make test-volume-replay`, `make bench` (minutes and gigabytes).

## Hard rules

1. **No recorded value in a log, an error, the database or the report.** They carry counts, durations, fixed words
   and names of fields, calls and settings. The run id is the only recorded value stored. Of an exception from
   handler code, a JSON parser, the Parquet reader, JDBC or the registry keep the class name only, never the message.
2. **Never edit a Flyway migration that exists.** A schema change is a new `V<n>__<name>.sql` that only adds
   (nullable or defaulted columns; no rename, drop or type change) and starts with `SET LOCAL lock_timeout = '5s';`.
3. **Commit or push only when asked.** Do not stash, reset or switch branch on your own either.
4. **"Lanes" is settled vocabulary.** A lane replays one run at a time inside the replay JVM; lanes are set by
   `REPLAY_LANES` alone. No request names them and no page asks for them. Do not rename the word or add it to a request.
5. **Use the domain words exactly** (replay, hour, run, lane, verdict, reason, difference, rule, attempt, instance)
   and the same fixed words in code, API, database and pages.
6. **The bucket is read-only** for `recording`, `engine` and `tool`. Only `mock-data` writes. A build check enforces it.
7. **`tool` never depends on `engine` or `adapter-api`.** The two sides share `protocol`, `recording` and `domain`, and talk only in `protocol` frames. A build check enforces it.
8. **When an API body changes, change its `contract/` sample, the Scala codec, the zod schema and `docs/api.md`
   together.** Tests on both sides fail otherwise.
9. **No skipped, `.only` or retried test, and no lint or type suppression.** Fix the cause.
10. **Do not start, stop or reset the playground stack** (`make up`, `down`, `reset`) unless asked: it holds a
    developer's data. The tests use their own stack.

A change is done when `make test` passes and the docs that describe the changed behaviour say what the code now does.
