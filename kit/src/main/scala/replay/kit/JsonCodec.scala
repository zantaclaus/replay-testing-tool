package replay.kit

import java.lang.reflect.Type

/** The JSON library of the handler's team, asked by type. The kit ships none: fakes and adapters write requests and
  * outputs and read responses and inputs through this, so the bytes are those production recorded.
  *
  * Implement it directly for a library that finds its codecs by reflection, with `supports` always true. For a library
  * that finds them at compile time, list them with [[JsonCodec.of]].
  *
  * A type is what the class file says: `Order`, `int`, `scala.collection.immutable.List<Order>`. A value class reaches
  * the codec as the type it wraps.
  */
trait JsonCodec {

  /** Whether values of this type can be written and read. Asked when a fake or an adapter is made, never in a run. */
  def supports(valueType: Type): Boolean

  /** The value as a JSON document. */
  def write(value: Any, valueType: Type): String

  /** The value a JSON document holds. Whatever this throws is the JSON library's own exception. */
  def read(json: String, valueType: Type): Any
}

object JsonCodec {

  /** How the values of one type are written and read. */
  final class Entry[A] private[kit] (
      private[kit] val valueType: Type,
      private[kit] val write: A => String,
      private[kit] val read: String => A
  )

  /** An entry for `A`, with its type arguments when it has any: `Order`, `Option[Order]`, `List[Order]`. `Int` and
    * `java.lang.Integer` are one class.
    */
  def entry[A](write: A => String, read: String => A)(implicit valueType: Manifest[A]): Entry[A] =
    new Entry(Types.of(valueType), write, read)

  /** A codec that supports exactly the listed types. An entry for `Order` does not make one for `List[Order]`.
    *
    * A list that cannot work is refused at the first question the codec is asked and not here: a codec is usually made
    * in a companion, where a refusal would reach the image build as `ExceptionInInitializerError`. It is refused as
    * `ErasedType` when an entry is for `Any` or has it as a type argument, and as `DuplicateCodec` when two entries are
    * for one type.
    */
  def of(entries: Entry[_]*): JsonCodec = new CodecOfEntries(entries.toList)
}
