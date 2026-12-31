package replay.tool.coverage

import munit.FunSuite
import replay.tool.report.LineCounts

import java.nio.file.Files
import scala.jdk.CollectionConverters.*
import scala.util.Using

/** Holds the rule against class files of Scala 2.13. */
class GeneratedMethodsSpec extends FunSuite:

  private val classes: List[CompiledClass] =
    Using.resource(Files.walk(ParcelImage.classes)): files =>
      files.iterator.asScala
        .filter(_.toString.endsWith(".class"))
        .map(file => CompiledClass.read(Files.readAllBytes(file)))
        .toList

  private val generated = GeneratedMethods.of(classes)

  /** The methods with lines that count for a class, by name. */
  private def counted(className: String): List[String] =
    val compiled = classes.find(_.name == s"com/example/parcel/$className").getOrElse(fail(s"no class $className"))
    compiled.methods
      .filter(method => method.line.nonEmpty)
      .filterNot(method => generated(GeneratedMethods.Id(compiled.name, method.name, method.descriptor)))
      .map(_.name)
      .sorted

  for (declared, className, methods) <- List(
      ("a case class", "Parcel", List("<init>")),
      ("a case class with a body", "Address", List("<init>", "label", "toString")),
      ("a case class with a toString on the line of its declaration", "Phone", List("<init>", "toString")),
      ("a companion that is not in the source", "Address$", Nil),
      ("a case class that extends AnyVal", "Weight", Nil),
      ("the companion of a case class that extends AnyVal", "Weight$", List("kilos$extension")),
      ("a case object", "Carrier$Road$", List("<clinit>", "<init>")),
      (
        "a case object with a toString on the line of its declaration",
        "Carrier$Air$",
        List("<clinit>", "<init>", "toString")
      ),
      ("an object that is no companion", "Postage$", List("<clinit>", "<init>", "of"))
    )
  do
    test(s"of $declared, what the author wrote and the constructor count"):
      assertEquals(counted(className), methods)

  test("the methods of Product count when the author wrote them"):
    val byHand = Set("productArity", "productElement", "canEqual")

    assertEquals(counted("Pallet").filter(byHand), List("canEqual", "productArity", "productElement"))

  test(
    "a companion in the source counts with its constructor, the apply and the codec its author wrote, and its lambdas"
  ):
    val (lambdas, others) = counted("Parcel$").partition(_.startsWith("$anonfun$"))

    assertEquals(others, List("<clinit>", "<init>", "apply", "codec"))
    assert(lambdas.nonEmpty)

  test("of two apply methods of a companion, the one the author wrote counts"):
    val applies = classes
      .filter(_.name == "com/example/parcel/Parcel$")
      .flatMap(compiled =>
        compiled.methods.map(method => GeneratedMethods.Id(compiled.name, method.name, method.descriptor))
      )
      .filter(method => method.name == "apply" && !generated(method))

    assertEquals(applies.map(_.descriptor), List("(Ljava/lang/String;)Lcom/example/parcel/Parcel;"))

  test("an apply that starts with a case class of its own counts"):
    assert(counted("Route$").contains("apply"))

  test("of a case class of Scala 3, whose class files are in another order, every method counts"):
    val scala3 = Using.resource(classOf[LineCounts].getResourceAsStream("LineCounts.class"))(_.readAllBytes)

    assertEquals(GeneratedMethods.of(List(CompiledClass.read(scala3))), Set.empty)
