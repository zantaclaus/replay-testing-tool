package replay.tool.health

import io.circe.Codec

/** @param memory of the instance that answers; everything else is the same whichever instance is asked */
final case class ServiceReadiness(
    database: DependencyState,
    registry: DependencyState,
    bucket: DependencyState,
    queue: QueueState,
    memory: Memory
) derives Codec.AsObject
