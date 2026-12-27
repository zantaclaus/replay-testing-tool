package replay.kit

import replay.kit.JsonCodec.Entry

import java.lang.reflect.Type

/** The codec of `JsonCodec.of`: one entry per class, found by the class a type names. */
private[kit] final class CodecOfEntries(listed: List[Entry[_]]) extends JsonCodec {

  private val entries: Map[Class[_], Entry[_]] = listed.map(entry => entry.valueClass -> entry).toMap

  private val refusal: Option[Refused] = {
    val erased = listed.map(_.valueClass).find(_.getTypeParameters.nonEmpty).map(found => new ErasedType(found.getName))
    val twice = listed.groupBy(_.valueClass).collectFirst { case (found, same) if same.size > 1 => found }
    erased.orElse(twice.map(found => new DuplicateCodec(found)))
  }

  def supports(valueType: Type): Boolean = entryOf(valueType).isDefined

  def write(value: Any, valueType: Type): String = known(valueType).write(value)

  def read(json: String, valueType: Type): Any = known(valueType).read(json)

  private def entryOf(valueType: Type): Option[Entry[Any]] = {
    refusal.foreach(refused => throw refused)
    valueType match {
      case plain: Class[_] => entries.get(Boxed.of(plain)).map(_.asInstanceOf[Entry[Any]])
      case _ => None
    }
  }

  private def known(valueType: Type): Entry[Any] = entryOf(valueType).getOrElse(throw new NoCodec(valueType))
}
