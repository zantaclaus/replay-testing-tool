package replay.tool.images

import replay.tool.settings.ByteSize

import java.util.concurrent.atomic.AtomicLong

/** What one image may still put on the disk. A layer is compressed, so its size says little of what comes out of it.
  * The layers of an image are unpacked at the same time and share this.
  */
private[images] final class UnpackLimit(size: ByteSize, files: Long = UnpackLimit.Files):

  private val bytesLeft = AtomicLong(size.toBytes)
  private val filesLeft = AtomicLong(files)

  /** Whether one more file or folder is within the limit. */
  def allowsFile(): Boolean = filesLeft.decrementAndGet >= 0

  /** Whether so many more bytes are within the limit. */
  def allows(bytes: Int): Boolean = bytesLeft.addAndGet(-bytes.toLong) >= 0

private[images] object UnpackLimit:

  /** The jars and the sources of a handler are some thousands of files. */
  val Files: Long = 200_000
