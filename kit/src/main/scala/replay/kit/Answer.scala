package replay.kit

import java.lang.reflect.{Method, ParameterizedType, Type}
import scala.concurrent.Future
import scala.runtime.BoxedUnit
import scala.util.control.NonFatal

/** How the recorded response of a call becomes what the client method returns.
  *
  * @param inFuture
  *   whether the method returns a `Future`
  * @param readAs
  *   the type the response is read as; none for a method that returns `Unit`, whose response is dropped
  */
private[kit] final class Answer private (inFuture: Boolean, readAs: Option[Type], codec: JsonCodec) {

  /** What the method returns for the response `ask` gets. A method that returns a `Future` gets a completed one, failed
    * with what `ask` or the codec threw; any other method throws it.
    *
    * @throws AnswerNotDecoded
    *   from a method that returns no `Future`, when the codec fails on the response
    */
  def returned(ask: => String): AnyRef =
    if (inFuture)
      try Future.successful(read(ask))
      catch { case NonFatal(failure) => Future.failed(failure) }
    else read(ask)

  private def read(response: String): AnyRef = readAs match {
    case None => BoxedUnit.UNIT
    case Some(valueType) =>
      try codec.read(response, valueType).asInstanceOf[AnyRef]
      catch { case NonFatal(failure) => throw new AnswerNotDecoded(failure) }
  }
}

private[kit] object Answer {

  /** @throws Refused
    *   `ErasedType` or `NoCodec`
    */
  def of(method: Method, codec: JsonCodec): Answer = {
    val (inFuture, answered) = method.getGenericReturnType match {
      case future: ParameterizedType if future.getRawType == classOf[Future[_]] =>
        (true, future.getActualTypeArguments.head)
      case other => (false, other)
    }
    if (isErased(answered)) throw new ErasedType(s"what ${Refused.named(method)} returns")
    val isUnit = answered == java.lang.Void.TYPE || answered == classOf[BoxedUnit]
    if (!isUnit && !codec.supports(answered)) throw new NoCodec(answered)
    new Answer(inFuture, if (isUnit) None else Some(answered), codec)
  }

  private def isErased(answered: Type): Boolean = answered match {
    case plain: Class[_] => plain == classOf[Object]
    case generic: ParameterizedType => generic.getActualTypeArguments.exists(isErased)
    case _ => true
  }
}
