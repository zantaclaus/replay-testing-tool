package replay.tool.worker

import replay.protocol.AttemptId

/** The hours this instance holds, all of the replay it is bound to or about to be. */
private[worker] final case class Flights(byAttempt: Map[AttemptId, Flight]):

  def all: List[Flight] = byAttempt.values.toList

  def get(attempt: AttemptId): Option[Flight] = byAttempt.get(attempt)

  def holding(flight: Flight): Flights = Flights(byAttempt.updated(flight.attempt, flight))

  def without(attempt: AttemptId): Flights = Flights(byAttempt - attempt)

  /** The replay JVM has counted the runs of the hour. */
  def begun(attempt: AttemptId): Flights = Flights:
    byAttempt.updatedWith(attempt):
      case Some(held: Flight.InJvm) => Some(held.copy(begun = true))
      case other => other

  def hasBegun(attempt: AttemptId): Boolean = get(attempt).exists:
    case held: Flight.InJvm => held.begun
    case _: Flight.Starting | _: Flight.Answered => false

  def answered(attempt: AttemptId): Flights =
    Flights(byAttempt.updatedWith(attempt)(_.map(flight => Flight.Answered(flight.claimed))))

private[worker] object Flights:

  val none: Flights = Flights(Map.empty)
