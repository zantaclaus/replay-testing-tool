package replay.imagebuild

import replay.domain.{Commit, PullRequest}
import replay.registryauth.Credentials

import java.io.File
import java.net.URI
import java.nio.file.Path
import java.time.Instant
import scala.jdk.CollectionConverters.*
import scala.util.Try

/** What the command line and the environment asked for.
  *
  * @param builtAt
  *   when given, the time the image says it was built at; otherwise the clock decides
  * @param credentials
  *   the user to push as; a registry that lets anyone push needs none
  */
private[imagebuild] final case class Options(
    build: HandlerBuild,
    builtAt: Option[Instant],
    registry: URI,
    repository: String,
    credentials: Option[Credentials],
    pullRequest: Option[PullRequest]
):

  /** The commit is always a tag, so an image can be asked for by the commit it was built from. */
  def tags: List[String] = build.commit.text :: pullRequest.map(_.tag).toList

private[imagebuild] object Options:

  val RegistryUser = "REGISTRY_USER"
  val RegistryPassword = "REGISTRY_PASSWORD"

  val usage: String =
    s"""Options:
       |  --commit <40 hex>          the commit the jars were built from; the image is pushed under it
       |  --class-path <jars>        the handler's class path in loading order, separated by '${File.pathSeparator}',
       |                             and the replay-adapter-api jar it was compiled against
       |  --test-jar <jar>           a jar the image holds but no replay loads; may be repeated
       |  --source-root <folder>     a folder of sources, relative to the working directory; may be repeated
       |  --registry <url>           the OCI registry, such as http://localhost:5000
       |  --repository <name>        the repository in it, such as replay/allocate-order
       |  --pull-request <number>    also push the image as PR-<number>
       |  --built-at <instant>       the time the image says it was built at, such as the commit's; default: now
       |Environment:
       |  $RegistryUser, $RegistryPassword   the user to push as, when the registry asks who is pushing""".stripMargin

  private val repeatable = Set("--test-jar", "--source-root")
  private val known =
    repeatable ++ Set("--commit", "--class-path", "--registry", "--repository", "--pull-request", "--built-at")

  private val repositoryPart = "[a-z0-9]+(?:[._-][a-z0-9]+)*"
  private val repository = s"$repositoryPart(?:/$repositoryPart)*".r

  /** The options, or what is wrong with the first argument or variable that is wrong. */
  def parse(arguments: List[String], environment: Map[String, String]): Either[String, Options] =
    for
      values <- valuesOf(arguments)
      one = (name: String) => values.getOrElse(name, Nil).lastOption
      required = (name: String) => one(name).toRight(s"$name is required")
      commit <- required("--commit").flatMap(commit)
      classPath <- required("--class-path").map(_.split(File.pathSeparator).toList.filter(_.nonEmpty).map(file))
      sourceRoots <- sequence(values.getOrElse("--source-root", Nil).distinct.map(sourceRoot))
      registry <- required("--registry").flatMap(registry)
      repository <- required("--repository").filterOrElse(repository.matches, "--repository is not a repository name")
      pullRequest <- sequence(one("--pull-request").toList.map(pullRequest))
      builtAt <- sequence(one("--built-at").toList.map(instant))
      credentials <- credentials(environment)
    yield Options(
      HandlerBuild(commit, classPath.distinct, values.getOrElse("--test-jar", Nil).map(file).distinct, sourceRoots),
      builtAt.headOption,
      registry,
      repository,
      credentials,
      pullRequest.headOption
    )

  /** The values given for each option, in the order given. Only the repeatable ones may be given twice. */
  private def valuesOf(arguments: List[String]): Either[String, Map[String, List[String]]] = arguments match
    case Nil => Right(Map.empty)
    case name :: value :: rest if known(name) =>
      valuesOf(rest).flatMap: later =>
        if later.contains(name) && !repeatable(name) then Left(s"$name is given twice")
        else Right(later.updatedWith(name)(values => Some(value :: values.getOrElse(Nil))))
    case name :: Nil if known(name) => Left(s"$name needs a value")
    case unknown :: _ => Left(s"unknown option $unknown")

  private def commit(text: String): Either[String, Commit] =
    Commit.parse(text).toRight("--commit is not 40 hex characters in lower case")

  private def file(text: String): Path = Path.of(text).toAbsolutePath.normalize

  /** A source root keeps its path in the image, so it has to be a path that means the same on every machine. */
  private def sourceRoot(text: String): Either[String, SourceRoot] =
    val path = Path.of(text).normalize
    val name = path.iterator.asScala.mkString("/")
    Either.cond(
      !path.isAbsolute && name.nonEmpty && !path.startsWith(".."),
      SourceRoot(path.toAbsolutePath, name),
      "--source-root is not a folder below the working directory, relative to it"
    )

  private def registry(text: String): Either[String, URI] =
    Try(URI.create(text)).toOption
      .filter(url => Set("http", "https").contains(url.getScheme) && Option(url.getHost).isDefined)
      .toRight("--registry is not an http or https URL")

  /** A CI job gives a secret it does not have as an empty variable, which is the same as not giving it. */
  private def credentials(environment: Map[String, String]): Either[String, Option[Credentials]] =
    val set = (name: String) => environment.get(name).filter(_.nonEmpty)
    (set(RegistryUser), set(RegistryPassword)) match
      case (Some(user), Some(password)) => Right(Some(Credentials(user, password)))
      case (None, None) => Right(None)
      case _ => Left(s"$RegistryUser and $RegistryPassword are given together or not at all")

  private def pullRequest(text: String): Either[String, PullRequest] =
    PullRequest.parse(text).toRight("--pull-request is not a pull request number")

  private def instant(text: String): Either[String, Instant] =
    Try(Instant.parse(text)).toOption.toRight("--built-at is not an instant such as 2026-12-01T09:30:00+07:00")

  private def sequence[A](parsed: List[Either[String, A]]): Either[String, List[A]] =
    parsed.foldRight[Either[String, List[A]]](Right(Nil))((next, rest) => next.flatMap(value => rest.map(value :: _)))
