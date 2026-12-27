package replay.tool.database

import doobie.Fragment
import doobie.implicits.*

import scala.concurrent.duration.FiniteDuration

/** A lease on a row: the time, on the database's clock, by which its holder promised to renew it. The holder writes the
  * promise and everybody else compares it with `now()`, so two instances with different settings agree on when it ends.
  */
object Lease:

  /** What a holder writes when it takes or renews a lease. */
  def until(lease: FiniteDuration): Fragment = fr"now() + ${Interval.of(lease)}"
