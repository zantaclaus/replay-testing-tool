package replay.domain

/** A call to another service, named `<service>.<operation>`. */
final case class CallName private (service: String, operation: String):
  def text: String = s"$service.$operation"

object CallName:

  /** None when either part is not shaped like a name; such a run is `unit failed`. */
  def parse(service: String, operation: String): Option[CallName] =
    Option.when(Name.isName(service) && Name.isName(operation))(CallName(service, operation))
