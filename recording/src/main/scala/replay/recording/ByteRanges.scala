package replay.recording

import java.nio.ByteBuffer

/** Bytes that can be read from any offset: an object in the bucket, or a file held in memory. */
private[recording] trait ByteRanges:

  def length: Long

  /** Fills what remains of `target` with the bytes that start at `offset`. */
  def read(offset: Long, target: ByteBuffer): Unit

private[recording] object ByteRanges:

  def of(bytes: Array[Byte]): ByteRanges = new ByteRanges:
    def length: Long = bytes.length.toLong
    def read(offset: Long, target: ByteBuffer): Unit =
      val _ = target.put(bytes, offset.toInt, target.remaining)
