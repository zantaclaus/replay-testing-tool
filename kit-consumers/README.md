# Kit consumers

Two builds that take the kit as a handler repository does: as the published jars `io.replay:replay-kit_2.13` and
`io.replay:replay-adapter-api`, from a Maven-layout folder. Neither is part of the tool's sbt build, and neither
knows anything of it but that folder. They show that the two jars and their poms are enough for a build outside
this repository, and they are the smallest starting point to copy into a handler repository.

| Folder | Build | Test framework |
|---|---|---|
| `sbt/` | sbt 1.13, Scala 2.13.18 | munit |
| `gradle/` | Gradle 8.14 through its wrapper, Kotlin DSL, Scala 2.13.18 | munit, run by Gradle as JUnit 4 |

Both hold the same sources: a handler `allocate-order` with one client trait (`InventoryClient`), its adapter
written with the kit (`AllocateOrderReplay`), the registration line under `META-INF/services`, and one unit test of
the adapter with `RecordedCallList`. The handler's JSON library is circe; `com.example.json.Circe` is the few lines
that hand it to the kit.

## Run

```sh
make test-kit-consumers
```

It runs `sbt -batch publishKit`, which publishes both jars to `target/kit-repo` of this repository, then `sbt -batch
test` in `sbt/` and `./gradlew --no-daemon test` in `gradle/`. `make test` includes it. It needs a JDK and no Docker.

## Copy into a handler repository

Replace the address of `kit-repo` in `build.sbt` or `build.gradle.kts` with the address of the repository's own
artifact store. The dependency lines stay as they are. `docs/adapter.md` explains the adapter and the test.
