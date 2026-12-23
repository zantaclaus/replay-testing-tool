package replay.mockdata

import replay.domain.Hour

/** The share of an hour's runs that are of each planted kind; the rest are clean `allocate-order` runs. */
private[mockdata] final case class Mix private (rates: Map[RunKind, Double]):

  private val upTo = RunKind.planted.zip(RunKind.planted.scanLeft(0.0)(_ + rates(_)).tail)

  /** The kind of a run of `hour`, for a draw between 0 and 1. */
  def kind(hour: Hour, draw: Double): RunKind =
    if Mix.isCleanHour(hour) then RunKind.Clean
    else upTo.collectFirst { case (kind, limit) if draw < limit => kind }.getOrElse(RunKind.Clean)

private[mockdata] object Mix:

  /** Hours 00 to 05 hold clean `allocate-order` runs only, so a replay of v1 over them is all Match. */
  val LastCleanHourOfDay = 5

  val default: Mix = Mix(RunKind.planted.map(kind => kind -> kind.defaultRate).toMap)

  /** The default mix with `rates` in place of the default ones. None when a rate is not a share, or the rates add up to
    * more than every run of an hour.
    */
  def of(rates: Map[RunKind, Double]): Option[Mix] =
    val all = default.rates ++ rates.removed(RunKind.Clean)
    Option.when(all.values.forall(rate => rate >= 0 && rate <= 1) && all.values.sum <= 1)(Mix(all))

  def isCleanHour(hour: Hour): Boolean = hour.hourOfDay <= LastCleanHourOfDay
