package replay.domain

import io.circe.Codec

/** The differences of one run: distinct, sorted by path, the first few kept and all of them counted. */
final case class Differences private (kept: List[Difference], total: Int)

object Differences:

  val MaxKept = 20

  val none: Differences = Differences(Nil, 0)

  def of(found: Iterable[Difference]): Differences =
    val distinct = found.toList.distinct.sorted
    Differences(distinct.take(MaxKept), distinct.size)

  given Codec[Differences] =
    Codec.forProduct2("kept", "total")(Differences.apply)(differences => (differences.kept, differences.total))
