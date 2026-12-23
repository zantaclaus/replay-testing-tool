package replay.tool.health

import cats.effect.{Deferred, IO}

/** Whether this instance has brought the schema up to its migrations. `/startup` answers from it, so the instance gets
  * no other request before its tables are there.
  */
final class Startup private (migrated: Deferred[IO, Unit]):

  /** Runs `migrate` and, when it succeeds, marks the instance as started. */
  def after(migrate: IO[Unit]): IO[Unit] = migrate *> migrated.complete(()).void

  def started: IO[Boolean] = migrated.tryGet.map(_.isDefined)

object Startup:

  def create: IO[Startup] = Deferred[IO, Unit].map(new Startup(_))
