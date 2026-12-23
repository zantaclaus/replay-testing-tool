package replay.recording

import org.apache.parquet.io.{InputFile, SeekableInputStream}

import java.io.EOFException
import java.nio.ByteBuffer

/** What the Parquet reader reads a file through. A read fetches exactly the range asked for, straight into the reader's
  * buffer: nothing here grows with the file, and no byte of a column that was not asked for is fetched.
  */
private[recording] final class RangedStream(ranges: ByteRanges) extends SeekableInputStream:

  private var position = 0L
  private var windowStart = 0L
  private var window = ByteBuffer.allocate(0)

  def getPos: Long = position

  def seek(newPosition: Long): Unit = position = newPosition

  // The Parquet reader takes the footer's length from the end of the file one byte at a time.
  def read(): Int =
    if position >= ranges.length then -1
    else
      if !inWindow(1) then fillWindow()
      val byte = window.get((position - windowStart).toInt) & 0xff
      position += 1
      byte

  override def read(target: Array[Byte], offset: Int, length: Int): Int =
    read(ByteBuffer.wrap(target, offset, length))

  def read(target: ByteBuffer): Int =
    val available = (ranges.length - position).min(target.remaining.toLong).toInt
    if !target.hasRemaining then 0
    else if available <= 0 then -1
    else
      val part = target.duplicate().limit(target.position() + available)
      readFully(part)
      target.position(part.position())
      available

  def readFully(target: Array[Byte]): Unit = readFully(ByteBuffer.wrap(target))

  def readFully(target: Array[Byte], offset: Int, length: Int): Unit =
    readFully(ByteBuffer.wrap(target, offset, length))

  def readFully(target: ByteBuffer): Unit =
    val length = target.remaining
    if length > ranges.length - position then throw new EOFException
    if length > 0 then
      if inWindow(length) then target.put(window.slice((position - windowStart).toInt, length)): Unit
      else ranges.read(position, target)
      position += length

  private def inWindow(length: Int): Boolean =
    position >= windowStart && position + length <= windowStart + window.limit()

  private def fillWindow(): Unit =
    val fetched = ByteBuffer.allocate((ranges.length - position).min(RangedStream.FooterTail).toInt)
    ranges.read(position, fetched)
    window = fetched.flip()
    windowStart = position

private[recording] object RangedStream:

  /** A Parquet file ends with the footer's length and the magic number, four bytes each. One fetch serves the
    * single-byte reads of them.
    */
  private val FooterTail = 8L

  def inputFile(ranges: ByteRanges): InputFile = new InputFile:
    def getLength: Long = ranges.length
    def newStream(): SeekableInputStream = new RangedStream(ranges)
