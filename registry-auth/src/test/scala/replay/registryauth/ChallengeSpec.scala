package replay.registryauth

import munit.FunSuite

import java.net.URI

class ChallengeSpec extends FunSuite:

  test("Basic asks for the user and the password with every request"):
    assertEquals(Challenge.parse("""Basic realm="Registry Realm""""), Some(Challenge.Basic))

  test("Bearer names the token service, the service to name to it and the scope to ask it for"):
    val header =
      """Bearer realm="https://auth.example.com/token",service="registry.example.com",scope="repository:replay/orders:pull,push""""

    assertEquals(
      Challenge.parse(header),
      Some(
        Challenge.Bearer(
          URI.create("https://auth.example.com/token"),
          Some("registry.example.com"),
          Some("repository:replay/orders:pull,push")
        )
      )
    )

  test("Bearer may name a token service alone"):
    assertEquals(
      Challenge.parse("""bearer realm="https://auth.example.com/token""""),
      Some(Challenge.Bearer(URI.create("https://auth.example.com/token"), None, None))
    )

  for unanswerable <- List("""Bearer service="registry.example.com"""", """Bearer realm="auth"""", "Negotiate", "") do
    test(s"the challenge '$unanswerable' cannot be answered"):
      assertEquals(Challenge.parse(unanswerable), None)
