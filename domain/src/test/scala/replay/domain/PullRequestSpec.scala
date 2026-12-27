package replay.domain

import munit.FunSuite
import replay.domain.Fixtures.pullRequest

class PullRequestSpec extends FunSuite:

  test("the tag of a pull request is PR- and its number, and reads back"):
    assertEquals(pullRequest(128).tag, "PR-128")
    assertEquals(PullRequest.ofTag("PR-128"), Some(pullRequest(128)))

  for text <- List("0", "07", "-1", "+7", "12a", "1234567890", "") do
    test(s"'$text' is no pull request number, and PR-$text no tag of one"):
      assertEquals(PullRequest.parse(text), None)
      assertEquals(PullRequest.ofTag(s"PR-$text"), None)
