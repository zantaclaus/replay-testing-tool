package replay.kit

import java.lang.reflect.{Method, Type}

/** A method of a client trait, with its types as they are in that trait: a type parameter of a generic parent is
  * replaced by what the trait says it is.
  */
private[kit] final case class ClientMethod(method: Method, argumentTypes: Vector[Type], returnType: Type) {

  def name: String = method.getName

  /** Two methods with one signature are the same method, declared twice. */
  def signature: (String, Vector[Class[_]]) = (name, argumentTypes.map(Types.classOfValues))
}

private[kit] object ClientMethod {

  def of(method: Method, types: TypeArguments): ClientMethod = ClientMethod(
    method,
    method.getGenericParameterTypes.toVector.map(types.in),
    types.in(method.getGenericReturnType)
  )
}
