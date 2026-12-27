package replay.tool.replays

import cats.effect.IO
import munit.CatsEffectSuite
import replay.tool.CapturedLogs
import replay.tool.images.{ImageFailure, RegistryFault}

import scala.concurrent.duration.DurationInt

class ImageProblemSpec extends CatsEffectSuite:

  private def answered(failure: ImageFailure) =
    CapturedLogs.during(ImageProblem.answering(IO.pure(Left[ImageFailure, Unit](failure))))

  test("a registry that failed is answered as 'registry failed', and what went wrong is logged once"):
    answered(ImageFailure.RegistryFailed(RegistryFault.Status(503))).map: captured =>
      assertEquals(captured.result, Left(ImageProblem.RegistryFailed))
      assertEquals(captured.logs.count(_.contains("registry failed")), 1)
      assert(captured.logs.exists(_.contains("503")), captured.logs)

  test("a registry that takes longer than a request may wait is answered as 'registry failed', and logged once"):
    CapturedLogs
      .during(ImageProblem.answering(IO.never[Either[ImageFailure, Unit]], within = 10.millis))
      .map: captured =>
        assertEquals(captured.result, Left(ImageProblem.RegistryFailed))
        assertEquals(captured.logs.count(_.contains("registry failed")), 1)

  for (failure, problem) <- List(
      ImageFailure.UnknownImage -> ImageProblem.UnknownImage,
      ImageFailure.NotAReplayImage -> ImageProblem.NotAReplayImage
    )
  do
    test(s"$failure is no failure of the registry, and nothing is logged"):
      answered(failure).map: captured =>
        assertEquals(captured.result, Left(problem))
        assertEquals(captured.logs, Nil)

  test("a reference that does not read as one is refused without asking the registry"):
    val notAsked = ImageProblem.resolving(_ => IO.raiseError(AssertionError("the registry was asked")))

    assertIO(notAsked("not a reference!"), Left(ImageProblem.InvalidReference))
