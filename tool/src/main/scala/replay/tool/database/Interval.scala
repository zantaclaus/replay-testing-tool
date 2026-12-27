package replay.tool.database

import doobie.Fragment
import doobie.implicits.*

import scala.concurrent.duration.FiniteDuration

object Interval:

  /** A duration as an SQL interval, for sums with `now()` and the other times of a row. */
  def of(duration: FiniteDuration): Fragment = fr0"make_interval(secs => ${duration.toMillis / 1000.0})"
