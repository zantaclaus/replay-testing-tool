package replay.kit

import replay.kit.JsonCodec.Entry

import java.lang.reflect.{ParameterizedType, Type}

/** The codec of `JsonCodec.of`: one entry per type. */
private[kit] final class CodecOfEntries(listed: List[Entry[_]]) extends JsonCodec {

  private val entries: Map[Type, Entry[_]] = listed.map(entry => boxed(entry.valueType) -> entry).toMap

  private val refusal: Option[Refused] = {
    val types = listed.map(_.valueType)
    val erased = types.find(Types.isErased).map(found => new ErasedType(s"the codec entry for ${found.getTypeName}"))
    val twice = types.groupBy(boxed).collectFirst { case (found, same) if same.size > 1 => found }
    erased.orElse(twice.map(found => new DuplicateCodec(found)))
  }

  def supports(valueType: Type): Boolean = entryOf(valueType).isDefined

  def write(value: Any, valueType: Type): String = known(valueType).write(value)

  def read(json: String, valueType: Type): Any = known(valueType).read(json)

  private def entryOf(valueType: Type): Option[Entry[Any]] = {
    refusal.foreach(refused => throw refused)
    entries.get(boxed(valueType)).map(_.asInstanceOf[Entry[Any]])
  }

  private def known(valueType: Type): Entry[Any] = entryOf(valueType).getOrElse(throw new NoCodec(valueType))

  /** One form for the types that are one to a codec: a primitive class and its boxed one, and a type with arguments
    * whoever made it.
    */
  private def boxed(valueType: Type): Type = valueType match {
    case plain: Class[_] => Boxed.of(plain)
    case generic: ParameterizedType =>
      AppliedType(Types.classOfValues(generic), generic.getActualTypeArguments.toList.map(boxed))
    case other => other
  }
}
