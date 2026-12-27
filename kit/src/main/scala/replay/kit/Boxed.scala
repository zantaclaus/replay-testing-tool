package replay.kit

/** A primitive class as the class of its boxed values, so that `Int` and `java.lang.Integer` are one class to a codec.
  */
private[kit] object Boxed {

  private val boxes: Map[Class[_], Class[_]] = Map(
    java.lang.Boolean.TYPE -> classOf[java.lang.Boolean],
    java.lang.Byte.TYPE -> classOf[java.lang.Byte],
    java.lang.Short.TYPE -> classOf[java.lang.Short],
    java.lang.Character.TYPE -> classOf[java.lang.Character],
    java.lang.Integer.TYPE -> classOf[java.lang.Integer],
    java.lang.Long.TYPE -> classOf[java.lang.Long],
    java.lang.Float.TYPE -> classOf[java.lang.Float],
    java.lang.Double.TYPE -> classOf[java.lang.Double]
  )

  def of(valueClass: Class[_]): Class[_] = boxes.getOrElse(valueClass, valueClass)
}
