package replay.tool.queue

import io.circe.syntax.*
import munit.FunSuite
import replay.protocol.{HourFailure, StartFailure}

class HourFailureCauseSpec extends FunSuite:

  private val words = HourFailureCause.all.map(_.word)

  test("every word the engine can fail an hour or a start with is a cause"):
    val fromEngine = HourFailure.values.map(_.word) ++ StartFailure.values.map(_.word)

    assertEquals(fromEngine.toSet -- words, Set.empty[String])

  test("no two causes share a word"):
    assertEquals(words.distinct, words)

  test("every cause reads back from its word"):
    HourFailureCause.all.foreach(cause => assertEquals(cause.asJson.as[HourFailureCause], Right(cause)))

  test("only the attempts that end in a failure use up one of the hour's attempts"):
    assertEquals(
      AttemptCause.values.toList.filter(_.countsAsFailed),
      List(AttemptCause.HourFailed, AttemptCause.JvmLost, AttemptCause.LeaseLost)
    )
