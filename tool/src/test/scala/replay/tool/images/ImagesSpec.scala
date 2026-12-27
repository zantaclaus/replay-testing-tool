package replay.tool.images

import cats.syntax.all.*
import replay.domain.Digest
import replay.tool.images.Fixtures.*
import replay.tool.images.ImageFailure.{AmbiguousCommit, UnknownImage}
import replay.tool.images.ImageReference.{CommitPrefix, Pinned, Tag}

import java.time.Instant

class ImagesSpec extends RegistrySuite:

  private val first = image(commit("ab12cd34e"), builtAt = "2026-12-09T08:45:10Z")
  private val second = image(commit("ab12cd35f"), builtAt = "2026-12-11T16:02:31Z")

  private def described(image: FixtureImage, tag: Option[String]): Image =
    Image(image.pin, tag, image.manifest.builtAt, adapterApi = 1, List("allocate-order", "release-order"))

  test("a registry that is up answers a ping, whatever was pushed to it"):
    repository.flatMap(_.read().ping)

  test("a commit prefix names the one image built from a commit that starts with it"):
    for
      repository <- repository
      _ <- repository.push(first, first.manifest.commit.text) >> repository.push(second, second.manifest.commit.text)
      images <- Images(repository.read())
      _ <- images.image(CommitPrefix("ab12cd34")).assertEquals(Right(described(first, tag = None)))
      _ <- images.image(CommitPrefix(second.manifest.commit.text)).assertEquals(Right(described(second, tag = None)))
    yield ()

  test("a whole commit names its image without a look at the tag list"):
    val commitOfFirst = first.manifest.commit.text
    for
      images <- Images(FakeRegistry.answering(FakeRegistry.serving(first, commitOfFirst)))
      _ <- images.image(CommitPrefix(commitOfFirst)).assertEquals(Right(described(first, tag = None)))
    yield ()

  test("a commit prefix that starts the commits of several images is an ambiguous commit"):
    for
      repository <- repository
      _ <- repository.push(first, first.manifest.commit.text) >> repository.push(second, second.manifest.commit.text)
      images <- Images(repository.read())
      _ <- images.image(CommitPrefix("ab12cd3")).assertEquals(Left(AmbiguousCommit))
    yield ()

  test("a commit prefix that starts no image's commit is an unknown image, and a PR tag is not a commit"):
    for
      repository <- repository
      _ <- repository.push(first, first.manifest.commit.text, "PR-7")
      images <- Images(repository.read())
      _ <- images.image(CommitPrefix("ffffffff")).assertEquals(Left(UnknownImage))
    yield ()

  test("a PR tag names its image by the digest of its manifest and the commit in its first layer"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7")
      images <- Images(repository.read())
      found <- images.image(Tag(pullRequest(7)))
    yield
      assertEquals(found, Right(described(first, tag = Some("PR-7"))))
      assertEquals(found.map(_.pin), Right(ImagePin(commit("ab12cd34e"), first.digest)))

  test("a PR tag nothing was pushed under is an unknown image"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7")
      images <- Images(repository.read())
      _ <- images.image(Tag(pullRequest(8))).assertEquals(Left(UnknownImage))
    yield ()

  test("a pin names its image whatever the tags say"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7") >> repository.push(second, "PR-7")
      images <- Images(repository.read())
      _ <- images.image(Pinned(first.pin)).assertEquals(Right(described(first, tag = None)))
    yield ()

  test("a pin of a digest the registry lacks, or of another commit than the image's, is an unknown image"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7")
      images <- Images(repository.read())
      _ <- images.image(Pinned(second.pin)).assertEquals(Left(UnknownImage))
      _ <- images.image(Pinned(first.pin.copy(commit = commit("ffff")))).assertEquals(Left(UnknownImage))
    yield ()

  test("pull request images are listed newest first by when they were built, not by their tags"):
    val nine = image(commit("9"), builtAt = "2026-12-11T00:00:00Z")
    val ten = image(commit("10"), builtAt = "2026-12-10T00:00:00Z")
    val eleven = image(commit("11"), builtAt = "2026-12-12T00:00:00Z")
    for
      repository <- repository
      _ <- List(nine -> "PR-9", ten -> "PR-10", eleven -> "PR-11").traverse_ : (image, tag) =>
        repository.push(image, tag, image.manifest.commit.text)
      images <- Images(repository.read())
      listed <- images.list
    yield
      assertEquals(listed.map(_.images.map(_.tag)), Right(List(Some("PR-11"), Some("PR-9"), Some("PR-10"))))
      assertEquals(listed.map(_.images.head), Right(described(eleven, tag = Some("PR-11"))))

  test("the latest image is the pull request image built last"):
    for
      repository <- repository
      _ <- repository.push(second, "PR-3") >> repository.push(first, "PR-4")
      images <- Images(repository.read())
      _ <- images.latest.assertEquals(Right(described(second, tag = Some("PR-3"))))
    yield ()

  test("a repository nothing was pushed to lists no images and has no latest one"):
    for
      repository <- repository
      images <- Images(repository.read())
      _ <- images.list.assertEquals(Right(ImageList(Nil)))
      _ <- images.latest.assertEquals(Left(UnknownImage))
    yield ()

  test("listing images and their handlers downloads the first layer of each and no other layer"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7") >> repository.push(second, "PR-8")
      images <- Images(repository.read())
      listed <- images.list
      downloads <- repository.downloads
    yield
      assertEquals(listed.map(_.images.map(_.handlers)), Right(List.fill(2)(List("allocate-order", "release-order"))))
      assertEquals(downloads.toSet, Set(first, second).map(image => Digest.of(image.manifestLayer).text))

  test("a first layer is downloaded once, however often its image is looked at"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7", first.manifest.commit.text)
      images <- Images(repository.read())
      _ <- images.list >> images.latest >> images.image(CommitPrefix("ab12cd34")) >> images.image(Pinned(first.pin))
      _ <- repository.downloads.assertEquals(List(Digest.of(first.manifestLayer).text))
    yield ()

  test("the tags of a repository are read to the last page"):
    val tags = List("PR-1", "PR-2", "PR-3", "PR-4", "PR-5")
    for
      repository <- repository
      _ <- repository.push(first, tags*)
      read <- repository.read(tagsPerPage = 2).tags
    yield assertEquals(read.map(_.sorted), Right(tags))

  test("an image's time is the one in its first layer"):
    for
      repository <- repository
      _ <- repository.push(first, "PR-7")
      images <- Images(repository.read())
      found <- images.image(Tag(pullRequest(7)))
    yield assertEquals(found.map(_.builtAt), Right(Instant.parse("2026-12-09T08:45:10Z")))
