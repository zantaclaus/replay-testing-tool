package replay.tool.replays

import cats.effect.IO
import doobie.implicits.*
import replay.tool.api.ErrorWord
import replay.tool.database.PostgresSuite
import replay.tool.images.Image
import replay.tool.queue.HourStatus
import replay.tool.replays.Fixtures.*

class StartReplaySpec extends PostgresSuite:

  private val defaultLanes = 4

  private def replays(resolveImage: String => IO[Either[ImageProblem, Image]] = _ => IO.pure(Right(image()))) =
    Replays(transactor, resolveImage, defaultLanes, supportedAdapterApi)

  private def started(request: StartReplay): IO[ReplayDetail] =
    for
      answer <- replays().start(request)
      id <- IO.fromOption(answer.toOption.map(_.id))(AssertionError("the replay was refused"))
      detail <- replays().find(id)
    yield detail.get

  private def replaysOf(handler: String): IO[Int] =
    sql"SELECT count(*)::int FROM replay WHERE handler = $handler".query[Int].unique.transact(transactor)

  test("a started replay is queued with the pin its image reference led to"):
    started(request(from = "2026120800", to = "2026120802", lanes = Some(8), coverage = Some(false))).map: detail =>
      val replay = detail.replay
      assertEquals(replay.status, ReplayStatus.Queued)
      assertEquals(replay.image, pin)
      assertEquals((replay.from, replay.to), (hour("2026120800"), hour("2026120802")))
      assertEquals((replay.lanes, replay.coverage), (8, false))
      assertEquals(replay.finishedAt, None)

  test("a replay that names neither lanes nor coverage runs with the instance's lanes and measures coverage"):
    started(request(lanes = None, coverage = None)).map: detail =>
      assertEquals((detail.replay.lanes, detail.replay.coverage), (defaultLanes, true))

  test("one queued hour is written for every hour of a range that crosses midnight and the end of a month"):
    started(request(from = "2026113022", to = "2026120101")).map: detail =>
      assertEquals(
        detail.hours.map(_.hour.text),
        List("2026113022", "2026113023", "2026120100", "2026120101")
      )
      assert(detail.hours.forall(_.status == HourStatus.Queued))

  test("a replay of 31 days gets 744 hours"):
    started(request(from = "2026120100", to = "2026123123")).map: detail =>
      assertEquals(detail.replay.hours.queued, 744)

  for problem <- ImageProblem.values do
    test(s"an image reference that ends in '${problem.error.word}' is refused with those words"):
      val refused = replays(_ => IO.pure(Left(problem))).start(request())

      assertIO(refused, Left(StartRefusal.NoImage(problem)))

  test("an unknown image is not found, and a registry that fails is a bad gateway"):
    assertEquals(StartRefusal.NoImage(ImageProblem.UnknownImage).error, ErrorWord.UnknownImage)
    assertEquals(StartRefusal.NoImage(ImageProblem.RegistryFailed).error, ErrorWord.RegistryFailed)

  test("a request out of range is refused without asking the registry"):
    val registryNotAsked = replays(_ => IO.raiseError(AssertionError("the registry was asked")))

    assertIO(
      registryNotAsked.start(request(from = "2026120801", to = "2026120800")),
      Left(StartRefusal.FromAfterTo)
    ) *> assertIO(registryNotAsked.start(request(lanes = Some(65))), Left(StartRefusal.InvalidLanes))

  test("a handler the image does not hold is refused and nothing is written"):
    val handler = uniqueHandler()

    for
      refused <- replays().start(request(handler = handler))
      written <- replaysOf(handler)
    yield
      assertEquals(refused, Left(StartRefusal.HandlerNotInImage))
      assertEquals(written, 0)

  test("an image built against a newer adapter-api than the tool has is refused"):
    val newer = replays(_ => IO.pure(Right(image(adapterApi = supportedAdapterApi + 1))))

    assertIO(newer.start(request()), Left(StartRefusal.AdapterApiUnsupported))

  test("the image is looked up by the reference of the request"):
    for
      asked <- IO.ref(List.empty[String])
      _ <- replays(reference => asked.update(reference :: _).as(Right(image()))).start(request())
      references <- asked.get
    yield assertEquals(references, List("PR-128"))
