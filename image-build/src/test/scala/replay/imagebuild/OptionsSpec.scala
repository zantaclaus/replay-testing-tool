package replay.imagebuild

import munit.FunSuite
import replay.imagebuild.Fixtures.{arguments, commit}
import replay.registryauth.Credentials

import java.io.File
import java.net.URI
import java.nio.file.Path
import java.time.Instant

class OptionsSpec extends FunSuite:

  private val required = Map(
    "--commit" -> commit.text,
    "--class-path" -> List("lib/orders.jar", "lib/json.jar").mkString(File.pathSeparator),
    "--registry" -> "http://localhost:5000",
    "--repository" -> "replay/allocate-order"
  )

  private def parsed(more: (String, String)*): Options = parsedWith(Map.empty, more*)

  private def parsedWith(environment: Map[String, String], more: (String, String)*): Options =
    Options
      .parse(arguments(required.toList ++ more*), environment)
      .fold(problem => fail(s"not parsed: $problem"), identity)

  private def problem(arguments: List[String], environment: Map[String, String] = Map.empty): String =
    Options.parse(arguments, environment).fold(identity, options => fail(s"parsed: $options"))

  private def problemWith(more: (String, String)*): String = problem(arguments(required.toList ++ more*))

  private def here(path: String): Path = Path.of(path).toAbsolutePath

  test("the required options alone give an image of the class path in its order, pushed under the commit"):
    val options = parsed()

    assertEquals(options.build, HandlerBuild(commit, List(here("lib/orders.jar"), here("lib/json.jar")), Nil, Nil))
    assertEquals(options.registry, URI.create("http://localhost:5000"))
    assertEquals(options.repository, "replay/allocate-order")
    assertEquals(options.tags, List(commit.text))
    assertEquals(options.builtAt, None)
    assertEquals(options.credentials, None)

  test("the user to push as comes from the environment"):
    val options = parsedWith(Map("REGISTRY_USER" -> "ci", "REGISTRY_PASSWORD" -> "ci-secret"))

    assertEquals(options.credentials, Some(Credentials("ci", "ci-secret")))

  test("an empty variable is a variable that was not given"):
    assertEquals(parsedWith(Map("REGISTRY_USER" -> "", "REGISTRY_PASSWORD" -> "")).credentials, None)

  for alone <- List("REGISTRY_USER", "REGISTRY_PASSWORD") do
    test(s"$alone without the other is refused"):
      assertEquals(
        problem(arguments(required.toList*), Map(alone -> "ci")),
        "REGISTRY_USER and REGISTRY_PASSWORD are given together or not at all"
      )

  test("credentials never show their password when printed"):
    assert(!Credentials("ci", "ci-secret").toString.contains("ci-secret"))

  test("a pull request number adds the tag PR-<number> to the commit"):
    assertEquals(parsed("--pull-request" -> "128").tags, List(commit.text, "PR-128"))

  test("test jars and source roots may be given several times and keep their order"):
    val options = parsed(
      "--test-jar" -> "lib/orders-tests.jar",
      "--source-root" -> "orders/src/main/scala",
      "--test-jar" -> "lib/more-tests.jar",
      "--source-root" -> "shared/src/main/scala"
    )

    assertEquals(options.build.testJars, List(here("lib/orders-tests.jar"), here("lib/more-tests.jar")))
    assertEquals(
      options.build.sourceRoots,
      List(
        SourceRoot(here("orders/src/main/scala"), "orders/src/main/scala"),
        SourceRoot(here("shared/src/main/scala"), "shared/src/main/scala")
      )
    )

  test("a source root keeps its path below the working directory as its name in the image"):
    val options = parsed("--source-root" -> "./orders/../orders/src/main/scala/")

    assertEquals(options.build.sourceRoots.map(_.name), List("orders/src/main/scala"))

  for outside <- List("/home/ci/orders/src", "../orders/src", ".") do
    test(s"the source root $outside is refused, because its path would not mean the same on another machine"):
      assertEquals(
        problemWith("--source-root" -> outside),
        "--source-root is not a folder below the working directory, relative to it"
      )

  test("the build time may be given with an offset, as git prints a commit's time"):
    val options = parsed("--built-at" -> "2026-12-01T09:30:00+07:00")

    assertEquals(options.builtAt, Some(Instant.parse("2026-12-01T02:30:00Z")))

  for name <- required.keys.toList.sorted do
    test(s"without $name nothing is built, and the problem names the option"):
      assertEquals(problem(arguments((required - name).toList*)), s"$name is required")

  for (name, value, said) <- List(
      ("--commit", "4f1c2d3e", "--commit is not 40 hex characters in lower case"),
      ("--commit", commit.text.toUpperCase, "--commit is not 40 hex characters in lower case"),
      ("--registry", "localhost:5000", "--registry is not an http or https URL"),
      ("--repository", "Replay/Orders", "--repository is not a repository name"),
      ("--pull-request", "0", "--pull-request is not a pull request number"),
      ("--pull-request", "1234567890", "--pull-request is not a pull request number"),
      ("--pull-request", "PR-7", "--pull-request is not a pull request number"),
      ("--built-at", "yesterday", "--built-at is not an instant such as 2026-12-01T09:30:00+07:00")
    )
  do
    test(s"$name $value is refused with: $said"):
      assertEquals(problem(arguments(required.updated(name, value).toList*)), said)

  test("an option that is not known is refused by name"):
    assertEquals(problemWith("--tag" -> "latest"), "unknown option --tag")

  test("an option without its value is refused by name"):
    assertEquals(problem(arguments(required.toList*) :+ "--pull-request"), "--pull-request needs a value")

  test("an option that takes one value is refused when given twice"):
    assertEquals(problemWith("--commit" -> commit.text), "--commit is given twice")
