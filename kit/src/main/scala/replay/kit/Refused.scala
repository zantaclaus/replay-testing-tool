package replay.kit

import java.lang.reflect.{Method, Type}

/** Why the kit refuses a declaration: a fake, a codec or an adapter that cannot work is refused when it is made, which
  * for an adapter is the image build. The build reports only the class of what was thrown, so the class says the cause.
  * The message names classes and methods of the handler's code and never a value.
  */
sealed abstract class Refused(what: String) extends IllegalArgumentException(what)

/** A fake was asked of a class that is not a trait. */
final class NotATrait private[kit] (asked: Class[_]) extends Refused(s"${asked.getName} is not a trait")

/** The trait has a field with a value, which a fake cannot hold. Make it a `def`. */
final class TraitHasFields private[kit] (asked: Class[_]) extends Refused(s"${asked.getName} has a field with a value")

/** A type is not known when the code runs: a method's type parameter, `Any`, or a type argument the compiler erased, as
  * it does with the `Int` of `Future[Int]`.
  */
final class ErasedType private[kit] (where: String) extends Refused(s"the type of $where is erased")

/** A method takes several arguments and its class file does not name them, as javac writes it without `-parameters`. */
final class UnnamedArguments private[kit] (method: Method)
    extends Refused(s"the arguments of ${Refused.named(method)} have no names")

/** A method takes a function or a by-name argument, which is code and not a request. */
final class FunctionArgument private[kit] (method: Method)
    extends Refused(s"${Refused.named(method)} takes a function or a by-name argument")

/** Two methods of the trait share a name and take different arguments, so they would be one operation. */
final class OverloadedMethod private[kit] (method: Method) extends Refused(s"${Refused.named(method)} is overloaded")

/** A service or a method name does not have the shape the tool accepts for the name of a call. */
final class NotACallName private[kit] (name: String) extends Refused(s"$name is not a call name")

/** An operation is given for a method that is no recorded call of the trait: none has that name, or it has a body. */
final class UnknownMethod private[kit] (asked: Class[_], method: String)
    extends Refused(s"${asked.getName} has no recorded call $method")

/** The codec does not support a type that a fake or an adapter needs. A codec of your own may throw it too. */
final class NoCodec(valueType: Type) extends Refused(s"no codec for ${valueType.getTypeName}")

/** A codec has two entries for one type. */
final class DuplicateCodec private[kit] (valueType: Type) extends Refused(s"two codecs for ${valueType.getTypeName}")

private[kit] object Refused {

  def named(method: Method): String = s"${method.getDeclaringClass.getName}.${method.getName}"
}
