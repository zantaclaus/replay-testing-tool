package replay.kit

import java.lang.reflect.{ParameterizedType, Type}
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
    case Some(valueType) => Answer.decoded(response)(codec.read(_, valueType)).asInstanceOf[AnyRef]
  }
}

private[kit] object Answer {

  /** @throws AnswerNotDecoded
    *   when `decode` fails on the response
    */
  def decoded[A](response: String)(decode: String => A): A =
    try decode(response)
    catch { case NonFatal(failure) => throw new AnswerNotDecoded(failure) }

  /** @throws Refused
    *   `ErasedType` or `NoCodec`
    */
  def of(client: ClientMethod, codec: JsonCodec): Answer = {
    val (inFuture, answered) = client.returnType match {
      case future: ParameterizedType if future.getRawType == classOf[Future[_]] =>
        (true, future.getActualTypeArguments.head)
      case other => (false, other)
    }
    if (Types.isErased(answered)) throw new ErasedType(s"what ${Refused.named(client.method)} returns")
    val isUnit = answered == java.lang.Void.TYPE || answered == classOf[BoxedUnit]
    if (!isUnit && !codec.supports(answered)) throw new NoCodec(answered)
    new Answer(inFuture, if (isUnit) None else Some(answered), codec)
  }
}
