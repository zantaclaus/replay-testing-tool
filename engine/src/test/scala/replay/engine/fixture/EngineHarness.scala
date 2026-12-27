package replay.engine.fixture

import replay.adapter.ReplayAdapter
import replay.domain.Fixtures.hour
import replay.domain.{Hour, NonMatchRun}
import replay.engine.hour.HourRuns
import replay.engine.image.{Adapters, LoadedAdapter}
import replay.engine.{Engine, EngineThreads, ExitStatus}
import replay.protocol.{AttemptId, FromEngine, ToEngine}
import replay.recording.{ExportFailure, PositionedRun, RecordedRun, RunReader}

import java.util.UUID
import scala.annotation.tailrec
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.{CopyOnWriteArrayList, CountDownLatch, LinkedBlockingQueue, TimeUnit}
import scala.concurrent.duration.{DurationInt, FiniteDuration}
import scala.jdk.CollectionConverters.*

/** An engine in this JVM, on the scripted handler unless a test says otherwise: its hours come from memory, its frames
  * go to a queue, and a halt is only noted.
  *
  * @param source
  *   opens an hour, as the export would
  * @param make
  *   runs for each adapter instance a lane asks for, with the counter of replays; the scripted adapter unless a test
  *   says otherwise
  * @param described
  *   what the engine knows of that adapter
  */
final class EngineHarness(
    lanes: Int,
    source: Hour => Either[ExportFailure, HourRuns],
    coverage: () => Option[Array[Byte]],
    make: AtomicInteger => ReplayAdapter[?] = new ScriptedAdapter(_),
    described: LoadedAdapter = EngineHarness.scripted
):

  val adaptersMade = new AtomicInteger
  val replays = new AtomicInteger
  private val frames = new LinkedBlockingQueue[FromEngine]
  private val halts = new CopyOnWriteArrayList[Int]
  private val firstHalt = new CountDownLatch(1)

  private val adapter = described.copy(make = () =>
    adaptersMade.incrementAndGet()
    make(replays))

  private val engine =
    Engine.start(
      adapter,
      lanes,
      source,
      frames.put,
      coverage,
      new EngineThreads((_, _) => halt(ExitStatus.Failed)),
      halt
    )

  private def halt(status: Int): Unit =
    halts.add(status)
    firstHalt.countDown()

  def halted: List[Int] = halts.asScala.toList

  /** The halts so far, once there is one or the time is up. */
  def awaitHalt(within: FiniteDuration = 10.seconds): List[Int] =
    firstHalt.await(within.toMillis, TimeUnit.MILLISECONDS)
    halted

  def start(attempt: AttemptId, runTimeLimit: FiniteDuration = 30.seconds, maxNonMatchRuns: Int = 10_000): Unit =
    engine.handle(ToEngine.StartHour(attempt, runTimeLimit, maxNonMatchRuns))

  def cancel(attempt: AttemptId): Unit = engine.handle(ToEngine.CancelHour(attempt))

  def shutdown(): Unit = engine.handle(ToEngine.Shutdown)

  /** The frames up to and including the first one `last` accepts. */
  def framesUntil(last: PartialFunction[FromEngine, Boolean], within: FiniteDuration = 60.seconds): List[FromEngine] =
    val deadline = System.nanoTime() + within.toNanos
    @tailrec def collect(seen: List[FromEngine]): List[FromEngine] =
      val frame = Option(frames.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS))
        .getOrElse(throw new AssertionError(s"no such frame within $within, only ${seen.reverse}"))
      if last.applyOrElse(frame, _ => false) then (frame :: seen).reverse else collect(frame :: seen)
    collect(Nil)

  /** Replays an hour to its end and returns the frames about it. */
  def replay(
      attempt: AttemptId,
      runTimeLimit: FiniteDuration = 30.seconds,
      maxNonMatchRuns: Int = 10_000
  ): EngineHarness.Replayed =
    start(attempt, runTimeLimit, maxNonMatchRuns)
    EngineHarness.Replayed(
      framesUntil(EngineHarness.ends(attempt)).filter(EngineHarness.attemptOf(_).contains(attempt))
    )

object EngineHarness:

  private def scripted: LoadedAdapter = Adapters
    .load(getClass.getClassLoader, classOf[ScriptedAdapter].getName)
    .fold(fault => throw new AssertionError(fault), identity)

  def apply(lanes: Int, hours: Map[Hour, Vector[Vector[RecordedRun]]]): EngineHarness =
    new EngineHarness(lanes, hour => hours.get(hour).map(inMemory).toRight(ExportFailure.NoExport), () => None)

  /** An hour whose data files each hold the given runs, read in batches as a `RunReader` cuts them. */
  def inMemory(files: Vector[Vector[RecordedRun]]): HourRuns =
    val batches =
      files.zipWithIndex.flatMap((runs, file) => Runs.positioned(file, runs).grouped(RunReader.BatchRuns))
    HourRuns(
      files.map(_.size.toLong).sum,
      batches.iterator.map(Right[ExportFailure, Vector[PositionedRun]](_)),
      () => ()
    )

  def attempt(hourText: String, number: Int = 1): AttemptId =
    AttemptId(UUID.fromString("7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01"), hour(hourText), number)

  def attemptOf(frame: FromEngine): Option[AttemptId] = frame match
    case FromEngine.Progress(attempt, _, _) => Some(attempt)
    case FromEngine.NonMatchRuns(attempt, _) => Some(attempt)
    case FromEngine.Coverage(attempt, _) => Some(attempt)
    case done: FromEngine.HourDone => Some(done.attempt)
    case FromEngine.HourFailed(attempt, _, _) => Some(attempt)
    case FromEngine.HourCancelled(attempt) => Some(attempt)
    case FromEngine.Ready(_, _) | FromEngine.StartFailed(_, _) | FromEngine.EngineFailed(_, _) => None

  /** Accepts the frame that ends the attempt. */
  def ends(attempt: AttemptId): PartialFunction[FromEngine, Boolean] =
    case done: FromEngine.HourDone => done.attempt == attempt
    case FromEngine.HourFailed(`attempt`, _, _) => true
    case FromEngine.HourCancelled(`attempt`) => true

  /** The frames of one attempt, in the order they were sent. */
  final case class Replayed(frames: List[FromEngine]):

    def done: FromEngine.HourDone = frames
      .collectFirst { case done: FromEngine.HourDone => done }
      .getOrElse(throw new AssertionError(s"the hour was not done: ${frames.lastOption}"))

    def nonMatchRuns: List[NonMatchRun] = frames.collect { case FromEngine.NonMatchRuns(_, runs) => runs }.flatten
