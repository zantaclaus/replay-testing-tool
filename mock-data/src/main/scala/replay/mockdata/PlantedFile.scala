package replay.mockdata

import io.circe.syntax.*
import io.circe.{Encoder, Json}

/** The file the end-to-end tests assert a report against: what a load planted, hour by hour, and what made it. */
private[mockdata] final case class PlantedFile(seed: Long, peak: Int, mix: Mix, hours: List[PlantedHour])

private[mockdata] object PlantedFile:

  given Encoder[PlantedFile] = Encoder.instance: file =>
    Json.obj(
      "seed" -> file.seed.asJson,
      "peak" -> file.peak.asJson,
      "rates" -> Json.fromFields(RunKind.planted.map(kind => kind.word -> file.mix.rates(kind).asJson)),
      "hours" -> file.hours.asJson
    )
