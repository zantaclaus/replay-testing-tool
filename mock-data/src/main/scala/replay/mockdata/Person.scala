package replay.mockdata

import java.util.SplittableRandom

/** The member a run belongs to. Nobody real: every field carries the canary. */
private[mockdata] final case class Person(memberId: String, name: String, email: String)

private[mockdata] object Person:

  private val firstNames = Vector("Anong", "Kittipong", "Malee", "Niran", "Pim", "Somchai", "Suda", "Thanakorn")
  private val lastNames = Vector("Boonmee", "Chaiyasit", "Intara", "Prasert", "Rattana", "Srisuk", "Wongsa")

  def drawn(random: SplittableRandom): Person =
    val first = random.pick(firstNames)
    val last = random.pick(lastNames)
    Person(
      memberId = Canary.mark(f"member-${random.nextInt(1_000_000)}%06d"),
      name = Canary.mark(s"$first $last"),
      email = Canary.mark(s"${first.toLowerCase}.${last.toLowerCase}@example.test")
    )
