package replay.tool.health

import io.circe.Codec

/** How busy the queue is.
  *
  * @param workers
  *   hours all live instances can keep in flight together
  * @param busy
  *   hours with a live lease
  * @param waiting
  *   hours queued
  */
final case class QueueState(workers: Int, busy: Int, waiting: Int) derives Codec.AsObject
