package replay.kit

import java.lang.reflect.{ParameterizedType, Type}

/** A class with type arguments, such as `Option[Order]`. Two of the same class and arguments are equal. */
private[kit] final case class AppliedType(valueClass: Class[_], arguments: List[Type]) extends ParameterizedType {

  def getActualTypeArguments: Array[Type] = arguments.toArray

  def getRawType: Type = valueClass

  def getOwnerType: Type = valueClass.getDeclaringClass

  /** What `getTypeName` gives, and so what a refusal names. */
  override def toString: String = arguments.map(_.getTypeName).mkString(s"${valueClass.getName}<", ", ", ">")
}
