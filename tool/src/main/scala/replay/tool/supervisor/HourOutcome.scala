package replay.tool.supervisor

import replay.domain.{NonMatchRun, RuleHits, VerdictCounts}
import replay.protocol.{HourFailure, HourGroup, HourTimings, StartFailure}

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

  final case class Failed(failure: HourFailure) extends HourOutcome

  /** The tool cancelled the attempt. */
  case object Cancelled extends HourOutcome

  /** The JVM replays nothing more: every attempt it held ends this way, and so does every attempt started later. */
  sealed trait JvmEnded extends HourOutcome

  /** The only one of the three that another JVM may get right. */
  final case class JvmLost(cause: JvmLoss) extends JvmEnded

  final case class StartFailed(failure: StartFailure) extends JvmEnded

  /** @param engine
    *   the version the JVM said it speaks; none when its first frame was not `Ready`
    */
  final case class ProtocolMismatch(engine: Option[Int], tool: Int) extends JvmEnded:
    def message: String =
      s"the replay JVM speaks protocol ${engine.fold("unknown")(_.toString)}, the tool speaks protocol $tool"
