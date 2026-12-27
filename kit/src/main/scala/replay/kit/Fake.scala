package replay.kit

import replay.adapter.RecordedCalls

import java.lang.invoke.{MethodHandle, MethodHandles}
import java.lang.reflect.{InvocationHandler, Method, Proxy}
import scala.reflect.ClassTag

/** A client trait whose every abstract method is the recorded call `<service>.<method name>`. It is declared once, when
  * the adapter is made, and gives a client per run.
  *
  * What a client does on a call:
  *   - It asks the recording at once, on the calling thread, so calls reach the recording in the order the handler made
  *     them.
  *   - A method that returns a `Future` gets one that is already complete, failed when the call failed. Any other
  *     method throws the failure.
  *   - A method that returns `Unit` or `Future[Unit]` asks too and drops the response.
  *   - A concrete method of the trait runs its own code. A checked exception it throws reaches the caller wrapped in
  *     `java.lang.reflect.UndeclaredThrowableException`.
  *
  * Every abstract member is a call: also `def name: String`, an abstract `val` and the `close()` of `AutoCloseable`. A
  * member that one parent trait declares and another implements is not: it runs the implementing code.
  */
final class Fake[T] private (
    clientTrait: Class[T],
    operations: Map[Method, Operation],
    implemented: Map[Method, MethodHandle]
) {

  /** A client of one run: each call asks `calls` and returns what production got.
    *
    * @param calls
    *   the recorded calls of that run
    */
  def answeredFrom(calls: RecordedCalls): T = {
    val handler: InvocationHandler = (proxy, method, arguments) => {
      val passed = if (arguments == null) Array.empty[AnyRef] else arguments
      operations.get(method) match {
        case Some(operation) => operation.call(calls, passed)
        case None if method.isDefault => InvocationHandler.invokeDefault(proxy, method, passed: _*)
        case None =>
          implemented.get(method) match {
            case Some(body) => body.bindTo(proxy).invokeWithArguments(passed: _*)
            case None => ofObject(proxy, method, passed)
          }
      }
    }
    clientTrait.cast(Proxy.newProxyInstance(clientTrait.getClassLoader, Array[Class[_]](clientTrait), handler))
  }

  private def ofObject(proxy: AnyRef, method: Method, arguments: Array[AnyRef]): AnyRef = method.getName match {
    case "equals" => Boolean.box(proxy eq arguments(0))
    case "hashCode" => Int.box(System.identityHashCode(proxy))
    case _ => s"fake ${clientTrait.getName}"
  }
}

object Fake {

  /** Reads the trait and refuses what cannot be derived, so a client that cannot work fails the image build and not a
    * run.
    *
    * @param service
    *   the other service as production recorded it, a constant
    * @param codec
    *   writes the arguments and reads the responses
    * @tparam T
    *   the client trait the handler takes
    * @throws Refused
    *   `NotATrait`, `TraitHasFields`, `NotACallName`, `OverloadedMethod`, `FunctionArgument`, `NoCodec`,
    *   `UnnamedArguments` or `ErasedType`
    */
  def of[T](service: String, codec: JsonCodec)(implicit clientTrait: ClassTag[T]): Fake[T] = {
    val asked = clientTrait.runtimeClass.asInstanceOf[Class[T]]
    if (!asked.isInterface) throw new NotATrait(asked)
    // scalac compiles a trait's val to a setter named <trait>$_setter_$<name>_=, which the implementing class must call.
    if (asked.getMethods.exists(_.getName.contains("$_setter_$"))) throw new TraitHasFields(asked)
    if (!CallNames.isName(service)) throw new NotACallName(service)
    val operations = for {
      declarations <- ClientMethods.of(asked)
      operation = Operation.of(service, declarations.mostSpecific, codec)
      method <- declarations.all
    } yield method -> operation
    new Fake(
      asked,
      operations.toMap,
      ClientMethods.implemented(asked).map { case (declared, body) =>
        declared -> implementationOf(body)
      }
    )
  }

  /** The code of a default method, to be run on a proxy. `InvocationHandler.invokeDefault` refuses a method whose name
    * another parent of the trait declares abstract, so this goes to the declaring interface itself.
    */
  private def implementationOf(body: Method): MethodHandle = {
    val declaring = body.getDeclaringClass
    MethodHandles.privateLookupIn(declaring, MethodHandles.lookup()).unreflectSpecial(body, declaring)
  }
}
