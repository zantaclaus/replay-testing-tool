package replay.kit

import java.lang.reflect.{ParameterizedType, Type}

/** Types as reflection gives them: a class, or a class with type arguments. */
private[kit] object Types {

  /** The type the compiler saw. It knows more than a class file: the `Int` of an `Option[Int]` is still there. */
  def of(seen: Manifest[_]): Type =
    // The manifest of an array lists the element type as an argument, which the class of the array already says.
    if (seen.typeArguments.isEmpty || seen.runtimeClass.isArray) seen.runtimeClass
    else AppliedType(seen.runtimeClass, seen.typeArguments.map(of(_)))

  /** Whether some part of the type is not known: `Any`, which is also what scalac writes for the `Int` of an
    * `Option[Int]`, a type parameter or a wildcard.
    */
  def isErased(valueType: Type): Boolean = valueType match {
    case plain: Class[_] => plain == classOf[Object]
    case generic: ParameterizedType => generic.getActualTypeArguments.exists(isErased)
    case _ => true
  }

  /** The class of the type's values. */
  def classOfValues(valueType: Type): Class[_] = valueType match {
    case plain: Class[_] => plain
    case generic: ParameterizedType => generic.getRawType.asInstanceOf[Class[_]]
    case _ => classOf[Object]
  }
}
