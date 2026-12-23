package replay.tool.database

import cats.effect.{IO, Resource}
import com.zaxxer.hikari.HikariConfig
import doobie.hikari.HikariTransactor
import org.flywaydb.core.Flyway
import replay.tool.settings.DatabaseSettings

/** The tool's Postgres: its schema and its connections. */
object Database:

  /** Brings the schema up to this version's migrations. A migration this version does not know was applied by a newer
    * instance during a rolling deploy; it is left alone, so an older instance can still start.
    */
  def migrate(settings: DatabaseSettings): IO[Unit] = IO.blocking:
    Flyway
      .configure()
      .dataSource(settings.url, settings.user, settings.password.value)
      .locations("classpath:db/migration")
      .ignoreMigrationPatterns("*:future")
      .load()
      .migrate()
    ()

  /** A pool whose every connection has the statement timeout and the lock timeout, so no query and no wait for a lock
    * outlives them.
    */
  def transactor(settings: DatabaseSettings): Resource[IO, HikariTransactor[IO]] =
    val config = HikariConfig()
    config.setJdbcUrl(settings.url)
    config.setUsername(settings.user)
    config.setPassword(settings.password.value)
    config.setMaximumPoolSize(settings.poolSize)
    config.setPoolName("replay-tool")
    config.addDataSourceProperty("options", sessionOptions(settings))
    HikariTransactor.fromHikariConfig[IO](config)

  /** Given to the server when a connection opens. Also for a connection made outside the pool. */
  def sessionOptions(settings: DatabaseSettings): String =
    s"-c statement_timeout=${settings.statementTimeout.toMillis} -c lock_timeout=${settings.lockTimeout.toMillis}"
