package replay.imagebuild

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import replay.adapter.AdapterApi
import replay.domain.Commit
import replay.engine.fixture.FixtureJar

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.time.Instant
import java.util.jar.{JarEntry, JarOutputStream}
import java.util.zip.GZIPInputStream
import scala.util.Using

object Fixtures:

  val commit: Commit = replay.domain.Fixtures.commit("4f1c2d3e")
  val BuiltAt: Instant = Instant.parse("2026-12-01T02:00:00Z")

  def newFolder(): Path = Files.createTempDirectory("image-build-spec")

  /** A jar of text entries, in a folder of its own. */
  def jar(name: String, entries: (String, String)*): Path =
    val file = newFolder().resolve(name)
    Using.resource(new JarOutputStream(Files.newOutputStream(file))): out =>
      entries.foreach: (entry, text) =>
        out.putNextEntry(new JarEntry(entry))
        out.write(text.getBytes(UTF_8))
        out.closeEntry()
    file

  /** The adapter-api jar as a handler build has it on its class path, stating `version`. */
  def contractJar(version: Int): Path =
    jar("replay-adapter-api-1.0.0.jar", AdapterApi.VERSION_RESOURCE -> s"version=$version")

  /** The Java source of an adapter. `declared` is how the class is declared, so a test can make it unusable. */
  def adapter(className: String, handler: String, declared: String = "public final class"): (String, String) =
    val (packageName, simpleName) = packageAndName(className)
    className -> s"""
      package $packageName;

      import java.util.Set;
      import replay.adapter.RecordedCalls;
      import replay.adapter.ReplayAdapter;

      $declared $simpleName implements ReplayAdapter<String> {
        public String handler() { return "$handler"; }
        public Set<String> states() { return Set.of("DONE"); }
        public String input(String recordedInput) { return recordedInput; }
        public String replay(String input, RecordedCalls calls) { return input; }
      }
    """

  /** A handler jar named `fixture-handler.jar` that registers these adapters. Each adapter gets a class beside it, the
    * code its default coverage scope measures.
    */
  def handlerJar(adapters: (String, String)*): Path =
    val handlers = adapters.map: (className, _) =>
      val (packageName, _) = packageAndName(className)
      s"$packageName.Handler" -> s"package $packageName; public final class Handler {}"
    FixtureJar.build(
      newFolder(),
      (adapters ++ handlers).toMap,
      registered = adapters.map((className, _) => className).toList
    )

  /** A handler jar with one adapter in order: the handler `orders` of `orders.OrdersReplay`. */
  def ordersJar(): Path = handlerJar(adapter("orders.OrdersReplay", "orders"))

  /** A folder of text files, kept in an image under `name`. */
  def sourceRoot(name: String, files: (String, String)*): SourceRoot =
    val folder = newFolder()
    files.foreach: (path, text) =>
      val file = folder.resolve(path)
      Files.createDirectories(file.getParent)
      Files.writeString(file, text)
    SourceRoot(folder, name)

  /** @param contract
    *   what follows on the class path: the adapter-api jar, unless a test is about that
    */
  def build(
      classPath: List[Path],
      testJars: List[Path] = Nil,
      sourceRoots: List[SourceRoot] = Nil,
      contract: List[Path] = List(contractJar(version = 1))
  ): HandlerBuild = HandlerBuild(commit, classPath ++ contract, testJars, sourceRoots)

  /** A command line of options, each with its value. */
  def arguments(options: (String, String)*): List[String] = options.toList.flatMap((name, value) => List(name, value))

  final case class TarEntry(name: String, text: String, plainFile: Boolean, mode: Int, owner: String, changed: Instant)

  /** The entries of a layer, in the order the tar holds them. */
  def entries(layer: Path): List[TarEntry] = entriesOf(Files.readAllBytes(layer))

  def entriesOf(layer: Array[Byte]): List[TarEntry] =
    Using.resource(new TarArchiveInputStream(new GZIPInputStream(new java.io.ByteArrayInputStream(layer)))): tar =>
      Iterator
        .continually(tar.getNextEntry)
        .takeWhile(_ != null)
        .map: entry =>
          TarEntry(
            entry.getName,
            new String(tar.readAllBytes(), UTF_8),
            entry.isFile && !entry.isLink && !entry.isSymbolicLink,
            entry.getMode,
            s"${entry.getLongUserId}:${entry.getLongGroupId}:${entry.getUserName}:${entry.getGroupName}",
            entry.getLastModifiedTime.toInstant
          )
        .toList

  private def packageAndName(className: String): (String, String) =
    val (packageName, dotAndName) = className.splitAt(className.lastIndexOf('.'))
    (packageName, dotAndName.drop(1))
