# Kit consumers

`gradle/` is a build that takes the kit as a handler repository does: as the published jars
`io.replay:replay-kit_2.13` and `io.replay:replay-adapter-api`, from a Maven-layout folder. It is not part of the
tool's Gradle build: it has a `settings.gradle.kts` and a wrapper of its own, and knows nothing of the tool's build
but that folder. It shows that the two jars and their poms are enough for a build outside this repository, and it is
the smallest starting point to copy into a handler repository.

| Folder | Build | Test framework |
|---|---|---|
| `gradle/` | Gradle 8.14 through its wrapper, Kotlin DSL, Scala 2.13.18, JDK 17 or later | munit, run by Gradle as JUnit 4 |

It holds:

- a handler `allocate-order` with one client trait, `InventoryClient`;
- its adapter written with the kit, `AllocateOrderReplay`, and the registration line under `META-INF/services`;
- `ReplayedInventoryClient`, which writes by hand the one method of the trait that the kit cannot derive;
- unit tests of the adapter with `RecordedCallList`, and one of the registration line.

The handler's JSON library is circe; `com.example.json.Circe` is the few lines that hand it to the kit.

## Run

```sh
make test-kit-consumers
```

It runs `./gradlew publishKit checkPublishedJars` at the root, then `./gradlew check` in `gradle/`. `make test`
includes it. It needs no Docker. The root build needs JDK 21.

- `publishKit` publishes both jars to `build/kit-repo` of this repository.
- `checkPublishedJars` is the tool's own check of what it publishes, a task of the root build. It fails when the
  folder holds a jar under another name than `replay-kit_2.13` and `replay-adapter-api`, when a pom names other
  dependencies than the Scala library and, as `provided`, the contract, or when a Gradle `.module` file lies beside
  a pom: Gradle reads that file instead of the pom, and it would ask a handler's build for the JDK of the tool's
  build. The build in `gradle/` would not notice a second jar, a dependency too many or, on the same JDK, that file.
- `check` in `gradle/` compiles the handler and its adapter against the published jars and runs the unit tests.

`./gradlew format` and `./gradlew formatCheck` at the root also cover the Scala sources of `gradle/src`.

## Copy into a handler repository

`gradle/` holds only what a handler repository needs. Replace the address of `kit-repo` in `build.gradle.kts` with
the address of the repository's own artifact store. The dependency lines stay as they are. The wrapper checks the
Gradle it downloads against the checksum in `gradle/gradle/wrapper/gradle-wrapper.properties`. `docs/adapter.md`
explains the adapter and the test; its step 1 also names the kit and the contract for an sbt build.
