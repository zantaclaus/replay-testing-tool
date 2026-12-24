package replay.tool.settings

/** An amount of memory or disk, in bytes. Written as a whole number with an optional `k`, `m` or `g`. */
opaque type ByteSize = Long

object ByteSize:

  def bytes(count: Long): ByteSize = count
  def megabytes(count: Long): ByteSize = count * 1024 * 1024
  def gigabytes(count: Long): ByteSize = megabytes(count) * 1024

  private val written = "([0-9]{1,12})([kmg]?)".r

  def parse(text: String): Option[ByteSize] = text.toLowerCase match
    case written(digits, unit) =>
      val scale = unit match
        case "k" => 1024L
        case "m" => 1024L * 1024
        case "g" => 1024L * 1024 * 1024
        case _ => 1L
      Some(digits.toLong * scale)
    case _ => None

  extension (size: ByteSize)
    def toBytes: Long = size
    def half: ByteSize = size / 2

  given Ordering[ByteSize] = Ordering.Long
