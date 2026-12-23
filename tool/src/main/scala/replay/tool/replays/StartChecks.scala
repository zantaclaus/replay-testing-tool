package replay.tool.replays

import replay.domain.Hour
import replay.tool.images.Image
import replay.tool.settings.ReplaySettings

import java.time.Duration

/** What a request to start a replay must pass. */
private[replays] object StartChecks:

  val MaxHours: Long = 31L * Hour.HoursPerDay

  def range(request: StartReplay): Either[StartRefusal, Unit] =
    val hours = Duration.between(request.from.start, request.to.start).toHours + 1
    if hours < 1 then Left(StartRefusal.FromAfterTo)
    else if hours > MaxHours then Left(StartRefusal.TooManyHours)
    else Right(())

  /** The lanes the replay runs with: the request's, or `default` when it names none. */
  def lanes(request: StartReplay, default: Int): Either[StartRefusal, Int] =
    val lanes = request.lanes.getOrElse(default)
    Either.cond(1 <= lanes && lanes <= ReplaySettings.MaxLanes, lanes, StartRefusal.InvalidLanes)

  def image(request: StartReplay, image: Image, supportedAdapterApi: Int): Either[StartRefusal, Unit] =
    if image.adapterApi > supportedAdapterApi then Left(StartRefusal.AdapterApiUnsupported)
    else Either.cond(image.handlers.contains(request.handler), (), StartRefusal.HandlerNotInImage)
