package replay.tool.images

/** What went wrong between the tool and the registry. Nothing here repeats what the registry sent: `exception` is the
  * class name of what was thrown and nothing else of it.
  */
enum RegistryFault:

  /** No answer, none in time, or an answer that broke off before its end. */
  case Unreachable(exception: String)

  /** An answer that is neither a success nor "not found". */
  case Status(code: Int)

  /** An answer that is not what a replay image is made of: a tag list or a manifest that does not read, an image
    * without its three layers, a first layer without a readable `manifest.json`.
    */
  case Malformed

  /** A layer arrived whole, and its bytes are not a gzip tar or the cache folder did not take them. */
  case LayerUnreadable(exception: String)

  /** The bytes of a manifest or a layer are not the ones its digest names. */
  case DigestMismatch

  /** A layer holds a link, or an entry that would be written outside the image's folder. */
  case UnsafeEntry
