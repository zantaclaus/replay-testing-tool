package replay.kit

import java.lang.reflect.{Method, Parameter, Type, TypeVariable}
import scala.concurrent.ExecutionContext
import scala.util.control.NonFatal

/** How the arguments of a client method become the request of its call: the one argument as the codec writes it, an
  * object keyed by the argument names for several, `{}` for none. An `ExecutionContext` is no part of a request.
  */
private[kit] final class Request private (arguments: Vector[Request.Argument], codec: JsonCodec) {

  /** @throws RequestNotEncoded
    *   when the codec fails on an argument
    */
  def of(passed: Array[AnyRef]): String =
    try
      arguments match {
        case Vector(only) => written(only, passed)
        case several =>
          several.map(argument => s""""${argument.name}":${written(argument, passed)}""").mkString("{", ",", "}")
      }
    catch { case NonFatal(failure) => throw new RequestNotEncoded(failure) }

  private def written(argument: Request.Argument, passed: Array[AnyRef]): String =
    codec.write(passed(argument.index), argument.valueType)
}

private[kit] object Request {

  private final case class Argument(index: Int, name: String, valueType: Type)

  private val function = "scala\\.Function[0-9]+".r.pattern

  /** @throws Refused
    *   `FunctionArgument`, `ErasedType`, `NoCodec` or `UnnamedArguments`
    */
  def of(method: Method, codec: JsonCodec): Request = {
    val sent = method.getParameters.toVector.zipWithIndex.filterNot { case (parameter, _) => isContext(parameter) }
    sent.foreach { case (parameter, _) =>
      if (function.matcher(parameter.getType.getName).matches) throw new FunctionArgument(method)
      if (isErased(parameter.getParameterizedType)) throw new ErasedType(s"an argument of ${Refused.named(method)}")
      if (!codec.supports(parameter.getParameterizedType)) throw new NoCodec(parameter.getParameterizedType)
    }
    if (sent.size > 1 && !sent.forall(_._1.isNamePresent)) throw new UnnamedArguments(method)
    new Request(
      sent.map { case (parameter, index) => Argument(index, parameter.getName, parameter.getParameterizedType) },
      codec
    )
  }

  /** A type parameter or `Any`: whatever the codec says of it, the class file does not say what the request is. Only
    * the argument's own type is looked at, so a `List[Order]` is left to the codec.
    */
  private def isErased(argument: Type): Boolean = argument match {
    case plain: Class[_] => plain == classOf[Object]
    case _: TypeVariable[_] => true
    case _ => false
  }

  private def isContext(parameter: Parameter): Boolean = classOf[ExecutionContext].isAssignableFrom(parameter.getType)
}
