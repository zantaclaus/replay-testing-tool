package replay.tool.database

import cats.effect.IO
import cats.syntax.all.*
import doobie.implicits.*
import doobie.{ConnectionIO, Transactor}
import munit.CatsEffectSuite
import replay.tool.settings.DatabaseSettings

import scala.concurrent.duration.{Duration, DurationInt}

/** A suite whose tests share one migrated Postgres. A test must not count on a table being empty, unless its suite is
  * an [[EmptyDatabase]].
  */
trait PostgresSuite extends CatsEffectSuite:

  override def munitIOTimeout: Duration = 2.minutes

  private val postgres = ResourceSuiteLocalFixture("postgres", Postgres.migrated)

  override def munitFixtures = List(postgres)

  def database: DatabaseSettings = postgres()._1
  def transactor: Transactor[IO] = postgres()._2

  /** What a suite does to the schema before its tests use it. */
  protected def schemaChange: ConnectionIO[Unit] = ().pure[ConnectionIO]

  override def beforeEach(context: BeforeEach): Unit =
    super.beforeEach(context)
    schemaChange.transact(transactor).unsafeRunSync()
