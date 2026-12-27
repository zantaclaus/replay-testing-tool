package replay.kit

import java.lang.reflect.{ParameterizedType, Type, TypeVariable}

/** What the type parameters of a client trait and its parents stand for: `Order` for the `A` of `Repository[A]` in
  * `trait Orders extends Repository[Order]`.
  */
private[kit] final class TypeArguments private (known: Map[TypeVariable[_], Type]) {

  /** The declared type with every known type parameter replaced. */
  def in(declared: Type): Type = declared match {
    case parameter: TypeVariable[_] => known.getOrElse(parameter, parameter)
    case generic: ParameterizedType =>
      AppliedType(Types.classOfValues(generic), generic.getActualTypeArguments.toList.map(in))
    case other => other
  }
}

private[kit] object TypeArguments {

  def of(clientTrait: Type): TypeArguments = new TypeArguments(knownIn(clientTrait))

  private def knownIn(applied: Type): Map[TypeVariable[_], Type] = {
    val declaring = Types.classOfValues(applied)
    val own: Map[TypeVariable[_], Type] = applied match {
      case generic: ParameterizedType => declaring.getTypeParameters.zip(generic.getActualTypeArguments).toMap
      case _ => Map.empty
    }
    val here = new TypeArguments(own)
    declaring.getGenericInterfaces.foldLeft(own)((known, parent) => known ++ knownIn(here.in(parent)))
  }
}
