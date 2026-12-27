package replay.tool.settings

import cats.syntax.all.*
import replay.domain.Secret
import replay.tool.settings.Environment.*

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** The warehouse (MySQL protocol). Only the speed test reads it. */
final case class WarehouseSettings(url: String, user: String, password: Secret, queryTimeout: FiniteDuration)

object WarehouseSettings:

  private[settings] def read(env: Environment): Read[WarehouseSettings] = (
    env.required("WAREHOUSE_URL")(jdbcAddress("mysql")),
    env.required("WAREHOUSE_USER")(text),
    env.required("WAREHOUSE_PASSWORD")(secret),
    env.optional("WAREHOUSE_QUERY_TIMEOUT", 10.minutes)(duration)
  ).mapN(WarehouseSettings.apply)
