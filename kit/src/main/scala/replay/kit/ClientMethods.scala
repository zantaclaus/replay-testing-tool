package replay.kit

import java.lang.reflect.{Method, Modifier, Type}

/** The methods of a client trait, told apart by what a fake does with them.
  *
  * @param clientTrait
  *   the trait, with its type arguments when it has any
  */
private[kit] final class ClientMethods(clientTrait: Type) {

  private val types = TypeArguments.of(clientTrait)

  private val declared: List[ClientMethod] =
    Types.classOfValues(clientTrait).getMethods.toList.filterNot(_.isBridge).map(ClientMethod.of(_, types))

  /** The abstract ones, but for the one that `HandWritten` asks through. */
  private val abstractOnes =
    declared.filter(client => ClientMethods.isAbstract(client.method) && client.method != HandWritten.asking)

  /** Each abstract method that another parent of the trait implements, with the method that implements it. Scala and
    * the JVM run the implemented one, so such a method is no recorded call.
    */
  val implemented: Map[Method, Method] = {
    val concrete = declared.filter { client =>
      !ClientMethods.isAbstract(client.method) && !Modifier.isStatic(client.method.getModifiers)
    }
    val pairs = for {
      asked <- abstractOnes
      body <- concrete.find(_.signature == asked.signature)
    } yield asked.method -> body.method
    pairs.toMap
  }

  /** The methods that become recorded calls: the abstract ones of the trait and its parents that no parent implements.
    *
    * @throws OverloadedMethod
    *   when two methods share a name and differ in their argument types
    */
  def calls: List[ClientMethods.Declarations] = {
    val operations =
      abstractOnes.filterNot(client => implemented.contains(client.method)).groupBy(_.signature).values.toList
    val overloaded = operations.map(_.head).groupBy(_.name).values.find(_.size > 1)
    overloaded.foreach(sameName => throw new OverloadedMethod(sameName.head.method))
    // getMethods has no order: sorted, the method a refusal names is the same one every time.
    operations.map(ClientMethods.Declarations.of).sortBy(_.mostSpecific.name)
  }
}

private[kit] object ClientMethods {

  /** One operation: the methods of one name and one list of argument types. They are several when two parents declare
    * the method, or when the trait narrows the return type of a parent's.
    *
    * @param mostSpecific
    *   the one with the most specific return type, which says what the answer is read as
    */
  final case class Declarations(mostSpecific: ClientMethod, all: List[Method])

  private object Declarations {

    def of(same: List[ClientMethod]): Declarations = {
      def returned(client: ClientMethod) = Types.classOfValues(client.returnType)
      val narrowest = same.find(client => same.forall(returned(_).isAssignableFrom(returned(client))))
      Declarations(narrowest.getOrElse(same.head), same.map(_.method))
    }
  }

  private def isAbstract(method: Method): Boolean = Modifier.isAbstract(method.getModifiers)
}
