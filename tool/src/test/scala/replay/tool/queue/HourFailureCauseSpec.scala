package replay.tool.queue

import io.circe.syntax.*
import munit.FunSuite
import replay.protocol.{HourFailure, StartFailure}
import replay.tool.supervisor.JvmLoss

class HourFailureCauseSpec extends FunSuite:

  private val jvmLosses = List(
    JvmLoss.Exited(137),
    JvmLoss.SocketClosed,
    JvmLoss.UnreadableFrame,
    JvmLoss.Stalled,
    JvmLoss.WriteFailed,
    JvmLoss.NotReady,
    JvmLoss.CancelNotAcknowledged,
    JvmLoss.Stopped
  )
  private val all = HourFailureCause.named ++ jvmLosses.map(HourFailureCause.Jvm(_))
  private val words = all.map(_.word)

  test("every word the engine can fail an hour or a start with is a cause"):
    val fromEngine = HourFailure.values.map(_.word) ++ StartFailure.values.map(_.word)

    assertEquals(fromEngine.toSet -- words, Set.empty[String])

  test("no two causes share a word"):
    assertEquals(words.distinct, words)

  test("every cause reads back from its word"):
    all.foreach(cause => assertEquals(cause.asJson.as[HourFailureCause], Right(cause)))

  test("a replay JVM that exited has its exit code in the word"):
    assertEquals(HourFailureCause.Jvm(JvmLoss.Exited(137)).word, "exited 137")

  test("a word that is no cause does not read, and the error does not repeat it"):
    val refused = "exited early".asJson.as[HourFailureCause].left.map(_.message)

    assertEquals(refused, Left("not one of the fixed words"))

  test("only the attempts that end in a failure of the hour use up one of the hour's attempts"):
    assertEquals(
      AttemptCause.values.toList.filter(_.countsAsFailed),
      List(AttemptCause.HourFailed, AttemptCause.NotSaved, AttemptCause.JvmLost, AttemptCause.LeaseLost)
    )
