package replay.domain

import io.circe.Json
import munit.FunSuite

class CommitSpec extends FunSuite:

  private val commit = "81c4a9d2e07b5f3a6c1d9e4b2a7f0c8d5e3b1a69"

  test("a commit is 40 hex characters in lower case"):
    assertEquals(Commit.parse(commit).map(_.text), Some(commit))

  for (name, text) <- List(
      "an abbreviated commit" -> commit.take(12),
      "a longer text" -> s"${commit}0",
      "a commit in upper case" -> commit.toUpperCase,
      "a branch name" -> "main",
      "an empty text" -> ""
    )
  do
    test(s"$name is not a commit, in text or in JSON"):
      assertEquals(Commit.parse(text), None)
      assert(Json.fromString(text).as[Commit].isLeft)
