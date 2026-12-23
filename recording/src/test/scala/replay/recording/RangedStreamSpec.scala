package replay.recording

import munit.FunSuite
import replay.recording.FetchLog.Fetch

import java.io.EOFException
import java.nio.ByteBuffer

class RangedStreamSpec extends FunSuite:

  private val megabyte = 1024 * 1024
  private val content = Array.tabulate[Byte](megabyte)(index => (index % 251).toByte)

  private def openStream(): (RangedStream, FetchLog) =
    val log = new FetchLog(ByteRanges.of(content))
    (new RangedStream(log), log)

  test("a read fetches exactly its range"):
    val (stream, log) = openStream()
    val target = ByteBuffer.allocate(2000)

    stream.seek(1000)
    stream.readFully(target)

    assertEquals(log.fetches, Vector(Fetch(1000, 2000)))
    assertEquals(target.array().toSeq, content.slice(1000, 3000).toSeq)
    assertEquals(stream.getPos, 3000L)

  test("the single-byte reads of the last eight bytes of a file, and the read after them, share one fetch"):
    val (stream, log) = openStream()
    val magic = new Array[Byte](4)

    stream.seek(megabyte - 8)
    val footerLength = List.fill(4)(stream.read())
    stream.readFully(magic)

    assertEquals(log.fetches, Vector(Fetch(megabyte - 8, 8)))
    assertEquals(footerLength ++ magic.map(_ & 0xff), content.takeRight(8).map(_ & 0xff).toList)

  test("a single-byte read fetches eight bytes at most, and no more than the file has left"):
    val (stream, log) = openStream()

    stream.read()
    stream.seek(megabyte - 3)
    stream.read()

    assertEquals(log.fetches, Vector(Fetch(0, 8), Fetch(megabyte - 3, 3)))

  test("a seek moves where the next read starts"):
    val (stream, _) = openStream()

    stream.seek(500_000)

    assertEquals(stream.read(), content(500_000) & 0xff)
    assertEquals(stream.getPos, 500_001L)

  test("a read at the end of the file returns -1 and fetches nothing"):
    val (stream, log) = openStream()

    stream.seek(megabyte)

    assertEquals(stream.read(), -1)
    assertEquals(stream.read(ByteBuffer.allocate(10)), -1)
    assertEquals(log.fetches, Vector.empty)

  test("a read that may come back short returns what the file has left"):
    val (stream, _) = openStream()
    val target = ByteBuffer.allocate(10)

    stream.seek(megabyte - 4)

    assertEquals(stream.read(target), 4)
    assertEquals(target.position(), 4)
    assertEquals(stream.getPos, megabyte.toLong)

  test("a read that must be whole fails past the end of the file and fetches nothing"):
    val (stream, log) = openStream()

    stream.seek(megabyte - 4)

    intercept[EOFException](stream.readFully(new Array[Byte](5)))
    assertEquals(log.fetches, Vector.empty)
