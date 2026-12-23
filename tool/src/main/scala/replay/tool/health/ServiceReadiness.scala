package replay.tool.health

import io.circe.Codec

final case class ServiceReadiness(
    database: DependencyState,
    registry: DependencyState,
    bucket: DependencyState,
    queue: QueueState
) derives Codec.AsObject
