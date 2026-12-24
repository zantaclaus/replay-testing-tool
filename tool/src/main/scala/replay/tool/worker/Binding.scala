package replay.tool.worker

import replay.tool.queue.{AttemptSteps, HourCoverage}
import replay.tool.supervisor.ReplayJvm

import scala.concurrent.duration.{Duration, FiniteDuration}

/** The replay JVM an instance replays one replay's hours in.
  *
  * @param withoutData
  *   what an hour that recorded no coverage data is saved with: coverage is off, or why it is on and not recorded
  * @param image
  *   how long getting the image took
  * @param jvmStart
  *   from starting the replay JVM to its `Ready`
  */
final case class Binding(jvm: ReplayJvm, withoutData: HourCoverage, image: FiniteDuration, jvmStart: FiniteDuration):

  def coverage(data: Option[Array[Byte]]): HourCoverage = data.fold(withoutData)(HourCoverage.Recorded(_))

  /** The steps of the attempt the JVM was started for. */
  def startSteps: AttemptSteps = AttemptSteps(Some(image), Some(jvmStart), engine = None)

object Binding:

  /** The steps of an attempt that found its JVM running. */
  val runningSteps: AttemptSteps = AttemptSteps(Some(Duration.Zero), Some(Duration.Zero), engine = None)
