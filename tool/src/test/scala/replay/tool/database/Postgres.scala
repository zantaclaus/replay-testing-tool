package replay.tool.database

import cats.effect.{IO, Resource}
import cats.syntax.all.*
import doobie.Transactor
import org.testcontainers.postgresql.PostgreSQLContainer
import replay.domain.Secret
import replay.tool.settings.DatabaseSettings

import scala.concurrent.duration.DurationInt

/** A Postgres 16 in a container, for tests. */
object Postgres:

  /** An empty database, gone when the resource is released. */
  val empty: Resource[IO, DatabaseSettings] =
    Resource
      .make(IO.blocking { val container = PostgreSQLContainer("postgres:16-alpine"); container.start(); container })(
        container => IO.blocking(container.stop())
      )
      .map: container =>
        DatabaseSettings(
          url = container.getJdbcUrl,
          user = container.getUsername,
          password = Secret(container.getPassword),
          poolSize = 4,
          statementTimeout = 30.seconds,
          lockTimeout = 5.seconds
        )

  /** A database with the tool's schema, and a pool of connections to it. */
  val migrated: Resource[IO, (DatabaseSettings, Transactor[IO])] =
    empty.evalTap(Database.migrate).mproduct(Database.transactor)
