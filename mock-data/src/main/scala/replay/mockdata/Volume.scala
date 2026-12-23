package replay.mockdata

/** How many runs an hour holds: quiet nights, a busy day with its top after lunch, a second rise in the evening. */
private[mockdata] object Volume:

  val MaxPeak = 50_000

  private val shareOfPeak = Vector(
    0.05, 0.04, 0.03, 0.03, 0.04, 0.06, 0.15, 0.30, 0.50, 0.70, 0.85, 0.95, 0.90, 1.00, 0.95, 0.90, 0.85, 0.80, 0.75,
    0.80, 0.70, 0.50, 0.30, 0.15
  )

  /** No two days are alike: an hour reaches at least this share of what its hour of the day can hold. */
  private val QuietestDay = 0.85

  /** @param busyness
    *   between 0, this hour of the day at its quietest, and 1, at its fullest
    */
  def runs(hourOfDay: Int, peak: Int, busyness: Double): Int =
    val share = shareOfPeak(hourOfDay) * (QuietestDay + (1 - QuietestDay) * busyness)
    (peak * share).round.toInt.max(1)
