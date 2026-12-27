package replay.tool.worker

/** What an instance does next about the hours of its replay. */
private[worker] enum NextStep:
  /** Ask the queue for one more hour. */
  case Claim

  /** Stop the replay JVM: it replays nothing more, and nothing waits for it. */
  case Unbind

  case Wait

private[worker] object NextStep:

  /** The export's files have row groups of up to about this many runs. */
  val RowGroupRuns = 25_000L

  /** An hour this instance holds.
    *
    * @param unread
    *   the runs the replay JVM has not replayed yet; none until it has counted the hour's runs
    */
  final case class Held(solo: Boolean, unread: Option[Long])

  /** @param jvmLost
    *   the replay JVM this instance is bound to died, hung or could not be read
    * @param backingOff
    *   see [[BackOff]]
    * @param hoursInFlight
    *   how many hours the instance may hold
    */
  def of(jvmLost: Boolean, backingOff: Boolean, held: List[Held], hoursInFlight: Int): NextStep =
    if jvmLost then if held.isEmpty then Unbind else Wait
    else if backingOff then Wait
    else if held.isEmpty then Claim
    else if held.size >= hoursInFlight || held.exists(_.solo) then Wait
    // The next hour is claimed only when the hours held are nearly read, so that the hours of a replay are shared
    // between the instances and not all taken by the first one.
    else if held.forall(_.unread.isDefined) && held.flatMap(_.unread).sum < RowGroupRuns then Claim
    else Wait
