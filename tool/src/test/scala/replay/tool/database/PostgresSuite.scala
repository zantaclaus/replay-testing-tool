package replay.tool.database

import cats.effect.IO
import doobie.Transactor
import munit.CatsEffectSuite
import replay.tool.settings.DatabaseSettings

import scala.concurrent.duration.{Duration, DurationInt}

/** A suite whose tests share one migrated Postgres. Tests must not count on a table being empty. */
trait PostgresSuite extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 2.minutes

  private val postgres = ResourceSuiteLocalFixture("postgres", Postgres.migrated)

  override def munitFixtures = List(postgres)

  def database: DatabaseSettings = postgres()._1
  def transactor: Transactor[IO] = postgres()._2
