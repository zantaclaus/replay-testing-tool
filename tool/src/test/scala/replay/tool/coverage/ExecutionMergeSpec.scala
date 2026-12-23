package replay.tool.coverage

import cats.effect.IO
import cats.syntax.all.*
import fs2.Stream
import munit.CatsEffectSuite

import java.io.IOException
import scala.jdk.CollectionConverters.*

class ExecutionMergeSpec extends CatsEffectSuite:

  private val image = ResourceSuiteLocalFixture("image", PricingImage.unpacked)

  override def munitFixtures = List(image)

  /** Which probes of `Discount` ran in any of the hours. */
  private def ran(hours: Array[Byte]*): IO[List[Boolean]] =
    ExecutionMerge
      .union(Stream.emits(hours))
      .map: union =>
        union.getContents.asScala.toList.filter(_.getName == "com/example/pricing/Discount").flatMap(_.getProbes)

  test("the merge of two hours is the union of what each of them ran"):
    val smallOrder = image().hour(amount = 5)
    val largeOrder = image().hour(amount = 500)

    for
      inSmall <- ran(smallOrder)
      inLarge <- ran(largeOrder)
      inBoth <- ran(smallOrder, largeOrder)
    yield
      assertNotEquals(inSmall, inLarge)
      assertEquals(inBoth, inSmall.zip(inLarge).map(_ || _))

  test("merging an hour with itself changes nothing"):
    val hour = image().hour(amount = 5)

    (ran(hour), ran(hour, hour)).mapN(assertEquals(_, _))

  test("the merge of no hours ran nothing"):
    assertIO(ran(), Nil)

  test("an hour whose execution data cannot be read fails the merge"):
    val unreadable = "not execution data".getBytes

    ran(image().hour(amount = 5), unreadable).intercept[IOException]
