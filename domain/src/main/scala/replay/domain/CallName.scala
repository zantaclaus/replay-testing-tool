package replay.domain

/** A call to another service, named `<service>.<operation>`. */
final case class CallName private (service: String, operation: String):
  def text: String = s"$service.$operation"

  /** False only for a call read from where an earlier version stored it under a name that looks like an id today. */
  def isName: Boolean = Name.isName(service) && Name.isName(operation)

object CallName:

  /** None when either part is not a name; such a run is `unit failed`. */
  def parse(service: String, operation: String): Option[CallName] = stored(service, operation).filter(_.isName)

  /** A call name as an earlier version stored it: both parts have the shape of a name, and one may look like an id. */
  private[domain] def stored(service: String, operation: String): Option[CallName] =
    Option.when(Name.hasShape(service) && Name.hasShape(operation))(CallName(service, operation))
