package replay.tool.settings

import cats.syntax.all.*
import replay.domain.Secret
import replay.tool.settings.Environment.*

import scala.concurrent.duration.{DurationInt, FiniteDuration}

/** The tool's own Postgres. Both timeouts are set on every connection. */
final case class DatabaseSettings(
    url: String,
    user: String,
    password: Secret,
    poolSize: Int,
    statementTimeout: FiniteDuration,
    lockTimeout: FiniteDuration
)

object DatabaseSettings:

  private[settings] def read(env: Environment): Read[DatabaseSettings] = (
    env.required("DATABASE_URL")(jdbcAddress("postgresql")),
    env.required("DATABASE_USER")(text),
    env.required("DATABASE_PASSWORD")(secret),
    env.optional("DATABASE_POOL_SIZE", 10)(wholeNumber(from = 2, to = 100)),
    env.optional("DATABASE_STATEMENT_TIMEOUT", 30.seconds)(duration),
    env.optional("DATABASE_LOCK_TIMEOUT", 5.seconds)(duration)
  ).mapN(DatabaseSettings.apply)
