package replay.tool.supervisor

import replay.domain.{NonMatchRun, RuleHits, VerdictCounts}
import replay.protocol.{DescribeFailure, HourFailure, HourGroup, HourTimings, StartFailure}

/** How an attempt ended. */
sealed trait HourOutcome

object HourOutcome:

  /** The hour was replayed.
    *
    * @param nonMatchRuns
    *   the kept ones, in position order
    * @param coverage
    *   the JaCoCo execution data; none when the hour recorded none
    */
  final case class Done(
      counts: VerdictCounts,
      groups: List[HourGroup],
      ruleHits: RuleHits,
      nonMatchRuns: List[NonMatchRun],
      coverage: Option[Array[Byte]],
      timings: HourTimings
  ) extends HourOutcome

  /** The JVM could not replay the hour.
    *
    * @param exception
    *   the class of what was thrown, when an exception is why
    */
  final case class Failed(failure: HourFailure, exception: Option[String]) extends HourOutcome

  /** The tool cancelled the attempt. */
  case object Cancelled extends HourOutcome

  /** The JVM had been lost before it was asked for the hour, so the hour had no part in that. */
  final case class NotStarted(cause: JvmLoss) extends HourOutcome

  /** The JVM replays nothing more: every attempt it held ends this way. So does every attempt started later, but on a
    * lost JVM that one is [[NotStarted]].
    */
  sealed trait JvmEnded extends HourOutcome

  /** The only one of the three that another JVM may get right. */
  final case class JvmLost(cause: JvmLoss) extends JvmEnded

  /** @param fault
    *   what is wrong with the image or its adapter, when the engine said so
    */
  final case class StartFailed(failure: StartFailure, fault: Option[DescribeFailure]) extends JvmEnded

  /** @param engine
    *   the version the JVM said it speaks; none when its first frame was not `Ready`
    */
  final case class ProtocolMismatch(engine: Option[Int], tool: Int) extends JvmEnded:
    def message: String =
      s"the replay JVM speaks protocol ${engine.fold("unknown")(_.toString)}, the tool speaks protocol $tool"
