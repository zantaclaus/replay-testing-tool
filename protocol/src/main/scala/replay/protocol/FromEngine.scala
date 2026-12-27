package replay.protocol

import io.circe.Codec
import io.circe.derivation.{Configuration, ConfiguredCodec}
import io.circe.syntax.*
import replay.domain.{NonMatchRun, RuleHits, VerdictCounts}

import java.nio.charset.StandardCharsets.UTF_8

/** What a replay JVM tells its tool. */
enum FromEngine:

  /** The first frame: the versions the engine speaks. */
  case Ready(protocol: Int, adapterApi: Int)

  /** Sent in place of `Ready`: no hour of this replay can be replayed.
    *
    * @param fault
    *   what is wrong with the image or its adapter, when that is why
    */
  case StartFailed(failure: StartFailure, fault: Option[DescribeFailure])

  /** How far an attempt is. Sent when the hour's runs are counted, then every few thousand runs replayed, and about
    * once a second whatever happens: it is also the sign that the attempt is alive.
    *
    * @param runsTotal
    *   zero until the hour's runs are counted
    */
  case Progress(attempt: AttemptId, runsDone: Long, runsTotal: Long)

  /** Some of the hour's kept non-Match runs, in position order. Sent at the end of the hour, before `HourDone`. */
  case NonMatchRuns(attempt: AttemptId, runs: List[NonMatchRun])

  /** One piece of the hour's coverage data. Sent at the end of the hour, before `HourDone`. */
  case Coverage(attempt: AttemptId, chunk: CoverageChunk)

  /** The hour was replayed.
    *
    * @param coverageChunks
    *   how many `Coverage` frames were sent for this attempt. Zero when the hour recorded no coverage: it is off, or
    *   the agent could not be read
    */
  case HourDone(
      attempt: AttemptId,
      counts: VerdictCounts,
      groups: List[HourGroup],
      ruleHits: RuleHits,
      coverageChunks: Int,
      timings: HourTimings
  )

  /** The hour could not be replayed.
    *
    * @param exception
    *   the class of what was thrown and nothing else of it, when an exception is why
    */
  case HourFailed(attempt: AttemptId, failure: HourFailure, exception: Option[String])

  /** The answer to `CancelHour`: nothing more follows for this attempt. */
  case HourCancelled(attempt: AttemptId)

  /** The last frame of an engine that ends because an exception ended one of its threads. It may come in place of
    * `Ready`.
    *
    * @param thread
    *   the engine's own name for the thread
    * @param exception
    *   the class of what was thrown and nothing else of it
    */
  case EngineFailed(thread: String, exception: String)

object FromEngine:
  private given Configuration = Frames.configuration
  given Codec[FromEngine] = ConfiguredCodec.derived

  /** The frames that carry an hour's non-Match runs, each well under the limit of a frame, in the order given. */
  def nonMatchRuns(attempt: AttemptId, runs: Iterable[NonMatchRun]): List[NonMatchRuns] =
    final case class Cut(done: Vector[Vector[NonMatchRun]], open: Vector[NonMatchRun], openBytes: Int)
    val cut = runs.foldLeft(Cut(Vector.empty, Vector.empty, 0)): (cut, run) =>
      val bytes = run.asJson.noSpaces.getBytes(UTF_8).length
      if cut.open.nonEmpty && cut.openBytes + bytes > Protocol.ChunkBytes then
        Cut(cut.done :+ cut.open, Vector(run), bytes)
      else Cut(cut.done, cut.open :+ run, cut.openBytes + bytes)
    (cut.done :+ cut.open).filter(_.nonEmpty).toList.map(chunk => NonMatchRuns(attempt, chunk.toList))

  /** The frames that carry an hour's coverage data. At least one, so that recorded but empty data is not taken for
    * none.
    */
  def coverage(attempt: AttemptId, data: Array[Byte]): List[Coverage] =
    val pieces = if data.isEmpty then List(data) else data.grouped(Protocol.ChunkBytes).toList
    pieces.map(piece => Coverage(attempt, CoverageChunk(piece)))
