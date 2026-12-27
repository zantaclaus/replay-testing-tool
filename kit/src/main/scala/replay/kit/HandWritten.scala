package replay.kit

import java.lang.reflect.Method

/** For a client trait with a method no fake can derive. Extend the client trait and this one in a trait of your own,
  * write that method there, and declare the fake of your trait. The other methods stay derived and checked:
  *
  * {{{
  * trait ReplayedInventoryClient extends InventoryClient with HandWritten {
  *
  *   def incoming(sku: String): Future[Int] =
  *     Future.fromTry(Try(recordedCall("incoming", sku.asJson.noSpaces)(_.toInt)))
  * }
  * }}}
  */
trait HandWritten {

  /** The response of a recorded call, as a JSON document. The fake answers it. */
  private[kit] def recordedResponse(operation: String, request: String): String

  /** One recorded call to the service the fake was declared for.
    *
    * @param operation
    *   the operation as production recorded it, a constant
    * @param request
    *   the request as a JSON document, in the shape production recorded it
    * @param decode
    *   reads the recorded response
    * @throws AnswerNotDecoded
    *   when `decode` fails
    */
  protected final def recordedCall[A](operation: String, request: String)(decode: String => A): A =
    Answer.decoded(recordedResponse(operation, request))(decode)
}

private[kit] object HandWritten {

  /** The abstract method behind `recordedCall`. */
  val asking: Method = classOf[HandWritten].getMethod("recordedResponse", classOf[String], classOf[String])
}
