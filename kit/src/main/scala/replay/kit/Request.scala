package replay.kit

import java.lang.reflect.{Type, TypeVariable}
import scala.util.control.NonFatal

/** How the arguments of a client method become the request of its call: the one argument as the codec writes it, an
  * object keyed by the argument names for several, `{}` for none.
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

  /** @param leftOut
    *   the classes whose arguments are no part of the request
    * @throws Refused
    *   `FunctionArgument`, `ErasedType`, `NoCodec` or `UnnamedArguments`
    */
  def of(client: ClientMethod, codec: JsonCodec, leftOut: Set[Class[_]]): Request = {
    val method = client.method
    val parameters = method.getParameters
    val sent = client.argumentTypes.zipWithIndex.collect {
      case (valueType, index) if !leftOut.exists(_.isAssignableFrom(Types.classOfValues(valueType))) =>
        Argument(index, parameters(index).getName, valueType)
    }
    sent.map(_.valueType).foreach { valueType =>
      if (function.matcher(Types.classOfValues(valueType).getName).matches) throw new FunctionArgument(method)
      val isSupported = !isUnknown(valueType) && codec.supports(valueType)
      if (!isSupported && Types.isErased(valueType)) throw new ErasedType(s"an argument of ${Refused.named(method)}")
      if (!isSupported) throw new NoCodec(valueType)
    }
    if (sent.size > 1 && !parameters.forall(_.isNamePresent)) throw new UnnamedArguments(method)
    new Request(sent, codec)
  }

  /** A type parameter or `Any`: whatever the codec says of it, the class file does not say what the request is. Only
    * the argument's own type is looked at, so a codec that writes an `Option[Int]` by the value it finds may do so.
    */
  private def isUnknown(argument: Type): Boolean = argument match {
    case plain: Class[_] => plain == classOf[Object]
    case _: TypeVariable[_] => true
    case _ => false
  }
}
