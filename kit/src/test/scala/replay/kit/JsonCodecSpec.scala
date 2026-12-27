package replay.kit

import munit.FunSuite
import replay.kit.Fixtures.{codec, thrownBy}

import java.lang.reflect.Type

class JsonCodecSpec extends FunSuite {

  private def askAsText = JsonCodec.entry[Ask](_.text, Ask(_))

  private def returnedBy(method: String): Type = classOf[ListClient].getMethod(method).getGenericReturnType

  private trait ListClient {
    def asks(): List[Ask]
    def tolds(): List[Told]
    def byName(): Map[String, List[Ask]]
  }

  test("a codec of entries writes and reads a value of a listed class") {
    val written = codec.write(Ask("where"), classOf[Ask])
    val read = codec.read("\"there\"", classOf[Told])

    assertEquals((written, read), ("\"where\"", Told("there"): Any))
  }

  test("an entry for Int serves the primitive and the boxed class alike") {
    val supported = List[Type](java.lang.Integer.TYPE, classOf[java.lang.Integer]).map(codec.supports)
    val read = codec.read("7", java.lang.Integer.TYPE)

    assertEquals((supported, read), (List(true, true), 7: Any))
  }

  test("an entry for a type with type arguments serves that type alone") {
    val asks = JsonCodec.of(JsonCodec.entry[List[Ask]](_.toString, _ => Nil))

    val supported = List(returnedBy("asks"), returnedBy("tolds"), classOf[Ask], classOf[List[_]]).map(asks.supports)

    assertEquals(supported, List(true, false, false, false))
  }

  test("an entry for a type whose arguments have arguments serves that type") {
    val byName = JsonCodec.of(JsonCodec.entry[Map[String, List[Ask]]](_.toString, _ => Map.empty))

    assert(byName.supports(returnedBy("byName")))
  }

  test("an entry for an array serves the array") {
    val bytes = JsonCodec.of(JsonCodec.entry[Array[Byte]](_.length.toString, _ => Array.emptyByteArray))

    assert(bytes.supports(classOf[Array[Byte]]))
  }

  test("a class without an entry is not supported, and is refused as NoCodec when it is written or read") {
    val supported = codec.supports(classOf[Letter])
    val written = thrownBy(codec.write(Letter("dear"), classOf[Letter]))
    val read = thrownBy(codec.read("\"dear\"", classOf[Letter]))

    assertEquals(
      (supported, written.getClass.getName, read.getClass.getName),
      (false, classOf[NoCodec].getName, classOf[NoCodec].getName)
    )
  }

  test("two entries for one type are refused as DuplicateCodec at the first question the codec is asked") {
    val twice = JsonCodec.of(askAsText, askAsText)

    val refused = thrownBy(twice.supports(classOf[Ask]))

    assertEquals(refused.getClass.getName, classOf[DuplicateCodec].getName)
  }

  test("an entry for Int and one for java.lang.Integer are two entries for one class") {
    val twice = JsonCodec.of(
      JsonCodec.entry[Int](_.toString, _.toInt),
      JsonCodec.entry[java.lang.Integer](_.toString, Integer.valueOf(_))
    )

    val refused = thrownBy(twice.supports(java.lang.Integer.TYPE))

    assertEquals(refused.getClass.getName, classOf[DuplicateCodec].getName)
  }

  test("an entry with Any as a type argument is refused as ErasedType at the first question") {
    val erased = JsonCodec.of(JsonCodec.entry[List[Any]](_.toString, _ => Nil))

    val refused = thrownBy(erased.supports(classOf[Ask]))

    assertEquals(refused.getClass.getName, classOf[ErasedType].getName)
  }
}
