package replay.engine.verdict

import io.circe.Json
import io.circe.jawn.{decodeByteArray, parseByteArray}
import replay.domain.{Description, Reason}
import replay.engine.calls.RecordedCall
import replay.recording.RecordedRun

import java.nio.charset.StandardCharsets.UTF_8

/** A recorded run that can be handed to the adapter: it is the handler's own and nothing of it is missing. */
private[engine] final case class ReplayableRun(input: String, calls: Vector[RecordedCall], output: Json)

private[engine] object ReplayableRun:

  /** The first two rows of the verdict table: a run that is out of scope or misses data is never replayed. */
  def of(run: RecordedRun, description: Description): Either[Reason, ReplayableRun] =
    for
      _ <- Either.cond(description.taskTypes.contains(run.taskType), (), Reason.taskTypeOutOfScope)
      _ <- Either.cond(description.states.contains(run.state), (), Reason.stateOutOfScope)
      input <- run.input.toRight(Reason.inputMissing)
      calls <- run.calls.flatMap(decodeByteArray[Vector[RecordedCall]](_).toOption).toRight(Reason.callsMissing)
      output <- run.output.flatMap(parseByteArray(_).toOption).toRight(Reason.outputMissing)
    yield ReplayableRun(new String(input, UTF_8), calls, output)
