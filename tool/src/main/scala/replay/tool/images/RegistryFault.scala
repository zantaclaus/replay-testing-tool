package replay.tool.images

/** What went wrong between the tool and the registry. Nothing here repeats what the registry sent: `exception` is the
  * class name of what was thrown and nothing else of it.
  */
enum RegistryFault:

  /** No answer, none in time, or an answer that broke off before its end. */
  case Unreachable(exception: String)

  /** An answer that is neither a success nor "not found". */
  case Status(code: Int)

  /** A tag list that does not read, or an answer far larger than what was asked for ever is. */
  case Malformed

  /** The bytes of a layer do not read as a gzip tar. */
  case LayerUnreadable(exception: String)

  /** The disk of the image cache did not take the files of a layer, for want of room most of all. */
  case NotStored(exception: String)

  /** An image on the disk of the image cache does not read, though it was whole when it was pulled. */
  case FolderUnreadable

  /** The bytes of a manifest or a layer are not the ones its digest names. */
  case DigestMismatch

  /** The image is larger than the image cache may be, or has more files than any handler's image. */
  case TooLarge

  /** A layer holds a link, or an entry that would be written outside the image's folder. */
  case UnsafeEntry
