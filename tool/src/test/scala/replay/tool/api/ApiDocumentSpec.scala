package replay.tool.api

import munit.FunSuite
import replay.tool.database.JsonStyle

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*

/** `docs/api.md` is written by hand. These keep it from drifting away from the samples and the error words. */
class ApiDocumentSpec extends FunSuite:

  private val document = Files.readString(Path.of(sys.props("replay.apiDocument")))
  private val samples =
    Files.list(Path.of(sys.props("replay.contract"))).iterator.asScala.map(_.getFileName.toString).toSet

  test("the document points at every sample in contract/"):
    assertEquals(samples.filterNot(file => document.contains(s"contract/$file")), Set.empty[String])

  test("every sample the document points at exists"):
    val pointedAt = "contract/([a-z0-9.-]+\\.json)".r.findAllMatchIn(document).map(_.group(1)).toSet

    assertEquals(pointedAt -- samples, Set.empty[String])

  test("the document lists every error word with its status"):
    val missing =
      ErrorWord.values.toList.filterNot(error => document.contains(s"| ${error.status.code} | `${error.word}` |"))

    assertEquals(missing, Nil)

  test("an error is written as its fixed words, with the field at fault when there is one"):
    import io.circe.syntax.*

    assertEquals(
      JsonStyle.printer.print(ApiError(ErrorWord.InvalidRequest, field = Some("from")).asJson),
      """{"error":"invalid request","field":"from"}"""
    )
    assertEquals(JsonStyle.printer.print(ApiError(ErrorWord.UnknownReplay).asJson), """{"error":"unknown replay"}""")
