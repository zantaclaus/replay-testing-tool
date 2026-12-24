package replay.tool.images

import munit.FunSuite
import replay.tool.images.ImageReference.{CommitPrefix, Pinned, PullRequest, tag}

class ImageReferenceSpec extends FunSuite:

  private val commit = "81c4a9d2e07b5f3a6c1d9e4b2a7f0c8d5e3b1a69"
  private val written = "sha256:4f1c6a0e9d2b7c35a8e1f0d4b6c9a2e7f3d5b8c1a0e6f9d2b4c7a5e8f1d3b6c9"
  private val digest = Digest.parse(written).get

  private val references = List(
    "81c4a9d2" -> Some(CommitPrefix("81c4a9d2")),
    commit -> Some(CommitPrefix(commit)),
    "81C4A9D2E0" -> Some(CommitPrefix("81c4a9d2e0")),
    "12345678" -> Some(CommitPrefix("12345678")),
    "PR-128" -> Some(PullRequest(128)),
    "PR-1" -> Some(PullRequest(1)),
    s"$commit@$written" -> Some(Pinned(ImagePin(commit, digest))),
    "81c4a9d" -> None,
    s"${commit}0" -> None,
    "81c4a9dg" -> None,
    "PR-" -> None,
    "PR-0128" -> None,
    "PR-12a" -> None,
    "pr-128" -> None,
    "PR-1234567890" -> None,
    s"81c4a9d2@$written" -> None,
    s"$commit@sha256:4f1c" -> None,
    s"$commit@md5:${"0" * 64}" -> None,
    s"$commit@${written.toUpperCase}" -> None,
    s"$commit@sha256:../../elsewhere" -> None,
    "latest" -> None,
    "" -> None
  )

  references.foreach: (text, reference) =>
    val reading = reference.fold("is not an image reference")(read => s"is read as $read")
    test(s"'$text' $reading"):
      assertEquals(ImageReference.parse(text), reference)

  test("a pin is written as its commit, an @ and its digest"):
    assertEquals(ImagePin(commit, digest).written, s"$commit@$written")

  test("a written pin reads back as the same pin"):
    val pin = ImagePin(commit, digest)

    assertEquals(ImagePin.parse(pin.written), Some(pin))

  test("a pull request is tagged PR- and its number"):
    assertEquals(PullRequest(128).tag, "PR-128")
