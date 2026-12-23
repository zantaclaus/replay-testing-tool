package replay.tool.coverage

import munit.FunSuite
import replay.tool.report.SourceSkip

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

class SourceCheckSpec extends FunSuite:

  private def check(text: String) = SourceCheck.keptText(text.getBytes(UTF_8))

  test("the text of an ordinary source file is kept as it is"):
    val text = "package com.example\n\nfinal class Café(token: Token):\n  def name = \"café\"\n"

    assertEquals(check(text), Right(text))

  test("a file that is not UTF-8 is skipped"):
    assertEquals(SourceCheck.keptText("val name = \"café\"".getBytes(ISO_8859_1)), Left(SourceSkip.NotUtf8))

  test("a file with a zero character is not text, and is skipped as not UTF-8"):
    assertEquals(check("val name = \"\u0000\""), Left(SourceSkip.NotUtf8))

  test("a file of exactly 512 KB is kept, and one byte more is skipped"):
    val atTheLimit = ("//" + "x" * 61 + "\n") * (SourceCheck.maxBytes / 64)

    assertEquals(check(atTheLimit), Right(atTheLimit))
    assertEquals(check(atTheLimit + "\n"), Left(SourceSkip.TooLarge))

  test("a file with a line of 4096 characters is kept, and with one of 4097 is skipped"):
    val longest = "first\n" + "x" * 4096 + "\nlast\n"
    val tooLong = "first\n" + "x" * 4097 + "\nlast\n"

    assertEquals(check(longest), Right(longest))
    assertEquals(check(tooLong), Left(SourceSkip.LineTooLong))

  for (what, text) <- List(
      "the header of a PEM block" -> "val key = \"\"\"-----BEGIN RSA PRIVATE KEY-----\nMIIE\"\"\"",
      "an AWS access key id" -> "val id = \"AKIAIOSFODNN7EXAMPLE\"",
      "a password given a value" -> "val password = \"correct-horse\"",
      "a secret given a value with a type" -> "private val clientSecret: String = \"s3cr3t-value\"",
      "a token given a value in JSON" -> """{"auth_token": "eyJhbGciOiJIUzI1"}""",
      "an API key given a value in single quotes" -> "api_key = 'k-1234567890'",
      "an API key given a value in Java" -> "String apiKey = \"k-1234567890\";"
    )
  do
    test(s"a file with $what looks like a credential, and is skipped"):
      assertEquals(check(s"package com.example\n\n$text\n"), Left(SourceSkip.LooksLikeCredential))

  for (what, text) <- List(
      "a password read from elsewhere" -> "val password = settings.password",
      "a token given a value under 8 characters" -> "val token = \"short\"",
      "a parameter named secret" -> "def sign(secret: Secret, payload: String): String",
      "an ordinary string" -> "val greeting = \"good morning, everyone\""
    )
  do
    test(s"a file with $what does not look like a credential, and is kept"):
      assert(check(s"package com.example\n\n$text\n").isRight)
