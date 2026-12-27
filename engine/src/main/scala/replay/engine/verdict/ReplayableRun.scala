package replay.engine.verdict

import io.circe.Json
import io.circe.jawn.{decodeByteArray, parseByteArray}
import replay.domain.{Description, Reason}
import replay.engine.calls.RecordedCall
import replay.recording.RecordedRun

import java.nio.charset.StandardCharsets.UTF_8

/** A recorded run that can be handed to the adapter: it is the handler's own and nothing of it is missing. It prints
  * without what was recorded.
  */
private[engine] final case class ReplayableRun(input: String, calls: Vector[RecordedCall], output: Json):
  override def toString: String = s"ReplayableRun(${calls.size} calls)"

private[engine] object ReplayableRun:

  /** The first two rows of the verdict table: a run that is out of scope or misses data is never replayed. Nor is one
    * with a recorded call whose name is not shaped like one: its data is all there, so it is `unit failed`.
    */
  def of(run: RecordedRun, description: Description): Either[Reason, ReplayableRun] =
    for
      _ <- Either.cond(description.taskTypes.contains(run.taskType), (), Reason.taskTypeOutOfScope)
      _ <- Either.cond(description.states.contains(run.state), (), Reason.stateOutOfScope)
      input <- run.input.toRight(Reason.inputMissing)
      written <- run.calls
        .flatMap(decodeByteArray[Vector[RecordedCall.Written]](_).toOption)
        .toRight(Reason.callsMissing)
      output <- run.output.flatMap(parseByteArray(_).toOption).toRight(Reason.outputMissing)
      calls = written.flatMap(_.named)
      _ <- Either.cond(calls.size == written.size, (), Reason.malformedCallName)
    yield ReplayableRun(new String(input, UTF_8), calls, output)
