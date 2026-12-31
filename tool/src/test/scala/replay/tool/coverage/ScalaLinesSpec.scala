package replay.tool.coverage

import cats.effect.IO
import fs2.Stream
import munit.CatsEffectSuite
import replay.tool.report.LineCounts

/** What the lines of Scala 2.13 code say of a replay that ran `Shipping.ship`. */
class ScalaLinesSpec extends CatsEffectSuite:

  private val image = ResourceSuiteLocalFixture("image", ParcelImage.unpacked)

  override def munitFixtures = List(image)

  private val analysed: IO[AnalysedCode] =
    IO.defer(ExecutionMerge.union(Stream.emit(ParcelImage.hour)))
      .flatMap(Analysis.analyse(image(), ParcelImage.measured, _))

  /** Every line of the file that has a status, with its status, in line order. */
  private def marked(name: String): IO[List[(String, String)]] =
    analysed.map: code =>
      val file = code.files.find(_.path == s"com/example/parcel/$name").getOrElse(fail(s"$name not measured"))
      val ranges = file.coveredLines.map(_ -> "covered") ++ file.gaps.map(gap => gap.lines -> gap.kind.word)
      val text = ParcelImage.linesOf(name)
      for
        (lines, status) <- ranges.sortBy((lines, _) => lines.first)
        line <- (lines.first to lines.last).toList
      yield text(line) -> status

  // The lambda of the last line is the author's: no run takes the branch in which its pattern does not match.
  test("a case class that was made is covered on its declaration, its parameters and the codec a macro wrote for it"):
    assertIO(
      marked("Parcel.scala"),
      List(
        "final case class Parcel(" -> "covered",
        "sku: String," -> "covered",
        "units: Int," -> "covered",
        "note: Option[String]" -> "covered",
        "object Parcel {" -> "covered",
        "Parcel(sku, units = 1, note = None)" -> "missed",
        "implicit val codec: Codec.AsObject[Parcel] = Codec.AsObject.from(" -> "covered",
        "deriveDecoder[Parcel]," -> "covered",
        "deriveEncoder[Parcel].mapJsonObject(_.filter { case (_, value) => !value.isNull })" -> "partly covered"
      )
    )

  test(
    "a case class without a companion is covered when one was made, and the toString its author wrote is missed"
  ):
    assertIO(
      marked("Address.scala"),
      List(
        "final case class Address(" -> "covered",
        "street: String," -> "covered",
        "city: String" -> "covered",
        "val label: String = city.toUpperCase" -> "covered",
        "s\"Address($label)\"" -> "missed"
      )
    )

  test("a toString the author wrote on the line of the declaration counts towards that line"):
    assertIO(
      marked("Phone.scala"),
      List(
        "final case class Phone(number: String) { override def toString: String = \"Phone(***)\" }" -> "partly covered"
      )
    )

  test("a case object is covered when it was used, and partly when the toString its author wrote on its line was not"):
    assertIO(
      marked("Carrier.scala"),
      List(
        "object Carrier {" -> "missed",
        "case object Road extends Carrier" -> "covered",
        "case object Air extends Carrier { override def toString: String = \"by air\" }" -> "partly covered"
      )
    )

  test("an if of which one side ran is partly covered"):
    assertIO(
      marked("Postage.scala"),
      List("object Postage {" -> "covered", "if (weight.kilos > 1) 9 else 4" -> "partly covered")
    )

  // The case class stays partly covered: scalac makes its companion on first use, in methods of the object.
  test("an if of which one side ran is partly covered in an apply that starts with a case class of its own"):
    assertIO(
      marked("Route.scala"),
      List(
        "object Route {" -> "covered",
        "case class Leg(miles: Int)" -> "partly covered",
        "if (stops > 1) Leg(10).miles else 0" -> "partly covered"
      )
    )

  test("a case class that extends AnyVal has no status on its declaration, and that of its code on its methods"):
    assertIO(marked("Weight.scala"), List("def kilos: Int = grams / 1000" -> "covered"))

  test("the counts of a file are those of its lines"):
    analysed.map: code =>
      assertEquals(
        code.files.find(_.path == "com/example/parcel/Parcel.scala").map(_.lines),
        Some(LineCounts(covered = 7, partlyCovered = 1, missed = 1))
      )
