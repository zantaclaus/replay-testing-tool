package replay.mockdata

import java.util.{SplittableRandom, UUID}

extension (random: SplittableRandom)

  private[mockdata] def pick[A](items: IndexedSeq[A]): A = items(random.nextInt(items.size))

  private[mockdata] def chance(share: Double): Boolean = random.nextDouble() < share

  private[mockdata] def uuid(): String = new UUID(random.nextLong(), random.nextLong()).toString
