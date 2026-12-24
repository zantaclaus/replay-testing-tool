package replay.tool.health

import cats.effect.IO
import io.circe.Codec

import java.lang.management.ManagementFactory

/** The memory of the tool's own JVM, so that it can be watched over a long run. Its replay JVM is another process and
  * is not in these numbers.
  *
  * @param heapMaxBytes
  *   what the heap may grow to
  * @param nonHeapUsedBytes
  *   classes, compiled code and the JVM's other own memory
  */
final case class Memory(heapUsedBytes: Long, heapMaxBytes: Long, nonHeapUsedBytes: Long) derives Codec.AsObject

object Memory:

  val now: IO[Memory] = IO:
    val memory = ManagementFactory.getMemoryMXBean
    val heap = memory.getHeapMemoryUsage
    Memory(heap.getUsed, heap.getMax, memory.getNonHeapMemoryUsage.getUsed)
