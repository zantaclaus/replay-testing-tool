package replay.protocol

/** The talk between a tool instance and its replay JVM: JSON frames on a Unix domain socket, each after a 4-byte
  * big-endian length.
  */
object Protocol:

  /** Goes up when a frame changes in a way the other side cannot read. `Ready` keeps its shape in every version. */
  val Version = 1

  /** The newest adapter-api version the engine of this build replays. The tool has no adapter-api on its class path, so
    * it reads the number here; the engine's tests hold it equal to `AdapterApi.VERSION`.
    */
  val AdapterApiVersion = 1

  val MaxFrameBytes: Int = 8 * 1024 * 1024

  /** The size the engine cuts non-Match runs and coverage data to, far enough under the limit of a frame. */
  val ChunkBytes: Int = 1024 * 1024
