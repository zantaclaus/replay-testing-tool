package replay.kit

import java.lang.reflect.{Method, Modifier}

/** The methods of a client trait that become recorded calls: the public abstract ones of the trait and its parents that
  * no parent implements.
  */
private[kit] object ClientMethods {

  /** One operation: the methods of one name and one list of argument types. They are several when two parents declare
    * the method, or when the trait narrows the return type of a parent's.
    *
    * @param mostSpecific
    *   the one with the most specific return type, which says what the answer is read as
    */
  final case class Declarations(mostSpecific: Method, all: List[Method])

  /** @throws OverloadedMethod
    *   when two methods share a name and differ in their argument types
    */
  def of(clientTrait: Class[_]): List[Declarations] = {
    val implementedElsewhere = implemented(clientTrait)
    val declared = abstractOf(clientTrait).filterNot(implementedElsewhere.contains)
    val operations = declared.groupBy(signature).values.toList
    val overloaded = operations.map(_.head).groupBy(_.getName).values.find(_.size > 1)
    overloaded.foreach(sameName => throw new OverloadedMethod(sameName.head))
    // getMethods has no order: sorted, the method a refusal names is the same one every time.
    operations.map(same => Declarations(mostSpecific(same), same)).sortBy(_.mostSpecific.getName)
  }

  /** Each abstract method that another parent of the trait implements, with the method that implements it. Scala and
    * the JVM run the implemented one, so such a method is no recorded call.
    */
  def implemented(clientTrait: Class[_]): Map[Method, Method] = {
    val concrete = clientTrait.getMethods.toList.filter { method =>
      !isAbstract(method) && !method.isBridge && !Modifier.isStatic(method.getModifiers)
    }
    val pairs = for {
      declared <- abstractOf(clientTrait)
      body <- concrete.find(signature(_) == signature(declared))
    } yield declared -> body
    pairs.toMap
  }

  private def abstractOf(clientTrait: Class[_]): List[Method] =
    clientTrait.getMethods.toList.filter(method => isAbstract(method) && !method.isBridge)

  private def signature(method: Method): (String, List[Class[_]]) = (method.getName, method.getParameterTypes.toList)

  private def isAbstract(method: Method): Boolean = Modifier.isAbstract(method.getModifiers)

  private def mostSpecific(same: List[Method]): Method =
    same.find(method => same.forall(_.getReturnType.isAssignableFrom(method.getReturnType))).getOrElse(same.head)
}
