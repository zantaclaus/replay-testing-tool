package replay.kit

import replay.adapter.{Name, RecordedCalls}

import java.lang.invoke.{MethodHandle, MethodHandles}
import java.lang.reflect.{InvocationHandler, Method, Proxy}
import scala.concurrent.ExecutionContext

/** A client trait whose every abstract method is a recorded call, `<service>.<method name>` unless told otherwise. It
  * is declared once, when the adapter is made, and gives a client per run.
  *
  * What a client does on a call:
  *   - It asks the recording at once, on the calling thread, so calls reach the recording in the order the handler made
  *     them.
  *   - A method that returns a `Future` gets one that is already complete, failed when the call failed. Any other
  *     method throws the failure.
  *   - A method that returns `Unit` or `Future[Unit]` asks too and drops the response.
  *   - A concrete method of the trait runs its own code. A checked exception it throws reaches the caller wrapped in
  *     `java.lang.reflect.UndeclaredThrowableException`, unless the method declares it with `@throws`.
  *
  * Every abstract member is a call: also `def name: String`, an abstract `val` and the `close()` of `AutoCloseable`. A
  * member that one parent trait declares and another implements is not: it runs the implementing code.
  */
final class Fake[T] private (
    clientTrait: Class[T],
    service: String,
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
        case None if method == HandWritten.asking =>
          calls.answer(service, passed(0).asInstanceOf[String], passed(1).asInstanceOf[String])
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
    * @param operations
    *   the recorded operation of each method that production recorded under another name than the method's
    * @param leftOut
    *   the classes whose arguments are no part of a request, such as a request context the client takes implicitly. An
    *   `ExecutionContext` never is
    * @tparam T
    *   the client trait the handler takes
    * @throws Refused
    *   `NotATrait`, `TraitHasFields`, `NotACallName`, `OverloadedMethod`, `UnknownMethod`, `FunctionArgument`,
    *   `NoCodec`, `UnnamedArguments` or `ErasedType`
    */
  def of[T](
      service: String,
      codec: JsonCodec,
      operations: Map[String, String] = Map.empty,
      leftOut: Set[Class[_]] = Set.empty
  )(implicit clientTrait: Manifest[T]): Fake[T] = {
    val asked = clientTrait.runtimeClass.asInstanceOf[Class[T]]
    if (!asked.isInterface) throw new NotATrait(asked)
    // scalac compiles a trait's val to a setter named <trait>$_setter_$<name>_=, which the implementing class must call.
    if (asked.getMethods.exists(_.getName.contains("$_setter_$"))) throw new TraitHasFields(asked)
    if (!Name.isName(service)) throw new NotACallName(service)
    val methods = new ClientMethods(Types.of(clientTrait))
    val calls = methods.calls
    val called = calls.map(_.mostSpecific.name)
    operations.keys.toList.sorted.find(!called.contains(_)).foreach(name => throw new UnknownMethod(asked, name))
    val derived = for {
      declarations <- calls
      client = declarations.mostSpecific
      recordedAs = operations.getOrElse(client.name, client.name)
      operation = Operation.of(service, recordedAs, client, codec, leftOut + classOf[ExecutionContext])
      method <- declarations.all
    } yield method -> operation
    new Fake(
      asked,
      service,
      derived.toMap,
      methods.implemented.map { case (declared, body) => declared -> implementationOf(body) }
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
