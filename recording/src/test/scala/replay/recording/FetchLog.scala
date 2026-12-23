package replay.recording

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.ISO_8859_1

/** Remembers every range read through it, and the bytes that came back. */
final class FetchLog(underlying: ByteRanges) extends ByteRanges:

  private var log = Vector.empty[FetchLog.Fetch]
  private var content = Vector.empty[String]

  def fetches: Vector[FetchLog.Fetch] = log

  def bytesFetched: Long = log.map(_.length).sum

  /** Whether any fetch brought back `text` uncompressed. */
  def holds(text: String): Boolean = content.exists(_.contains(text))

  def length: Long = underlying.length

  def read(offset: Long, target: ByteBuffer): Unit =
    val fetched = target.duplicate()
    log :+= FetchLog.Fetch(offset, target.remaining.toLong)
    underlying.read(offset, target)
    content :+= ISO_8859_1.decode(fetched.limit(target.position())).toString

object FetchLog:

  final case class Fetch(offset: Long, length: Long):
    def overlaps(start: Long, size: Long): Boolean = offset < start + size && start < offset + length
