package replay.tool.replays

import cats.effect.IO
import munit.CatsEffectSuite
import replay.tool.CapturedLogs
import replay.tool.images.{ImageFailure, RegistryFault}

class ImageProblemSpec extends CatsEffectSuite:

  private def answered(failure: ImageFailure) =
    CapturedLogs.during(ImageProblem.answering(IO.pure(Left[ImageFailure, Unit](failure))))

  test("a registry that failed is answered as 'registry failed', and what went wrong is logged once"):
    answered(ImageFailure.RegistryFailed(RegistryFault.Status(503))).map: captured =>
      assertEquals(captured.result, Left(ImageProblem.RegistryFailed))
      assertEquals(captured.logs.count(_.contains("registry failed")), 1)
      assert(captured.logs.exists(_.contains("503")), captured.logs)

  test("an image that is not there is no failure of the registry, and nothing is logged"):
    answered(ImageFailure.UnknownImage).map: captured =>
      assertEquals(captured.result, Left(ImageProblem.UnknownImage))
      assertEquals(captured.logs, Nil)

  test("a reference that does not read as one is refused without asking the registry"):
    val notAsked = ImageProblem.resolving(_ => IO.raiseError(AssertionError("the registry was asked")))

    assertIO(notAsked("not a reference!"), Left(ImageProblem.InvalidReference))
