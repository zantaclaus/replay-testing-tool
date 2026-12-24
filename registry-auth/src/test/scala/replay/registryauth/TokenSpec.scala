package replay.registryauth

import munit.FunSuite

import java.net.URI

class TokenSpec extends FunSuite:

  private val tokenService = URI.create("https://auth.example.com/token")

  test("the token is asked for at the token service, for the service and the scope the registry named"):
    val challenge: Challenge.Bearer =
      Challenge.Bearer(tokenService, Some("registry.example.com"), Some("repository:replay/orders:pull"))

    assertEquals(
      Token.request(challenge, scope = "repository:other:pull"),
      URI.create(
        "https://auth.example.com/token?service=registry.example.com&scope=repository%3Areplay%2Forders%3Apull"
      )
    )

  test("a registry that names no scope is asked for the caller's own"):
    assertEquals(
      Token.request(Challenge.Bearer(tokenService, None, None), scope = "repository:replay/orders:pull"),
      URI.create("https://auth.example.com/token?scope=repository%3Areplay%2Forders%3Apull")
    )

  test("a token service address with a query of its own keeps it"):
    val withQuery: Challenge.Bearer =
      Challenge.Bearer(URI.create("https://auth.example.com/token?account=ci"), None, None)

    assertEquals(
      Token.request(withQuery, scope = "pull"),
      URI.create("https://auth.example.com/token?account=ci&scope=pull")
    )

  test("a token service names its token token or access_token"):
    assertEquals(Token.in("""{"token":"let-ci-in"}"""), Some("let-ci-in"))
    assertEquals(Token.in("""{"access_token":"let-ci-in","expires_in":300}"""), Some("let-ci-in"))

  for answer <- List("{}", """{"token":""}""", """{"token":7}""", "<html>", "") do
    test(s"the answer '$answer' holds no token"):
      assertEquals(Token.in(answer), None)
