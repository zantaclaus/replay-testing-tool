package replay.tool.database

import cats.syntax.all.*
import doobie.*

/** A rolling deploy seen from the previous version: a newer instance has migrated the database, and every table has
  * gained a nullable column and a defaulted one.
  */
trait NewerSchema extends PostgresSuite:

  private val tables = List(
    "replay",
    "replay_hour",
    "hour_attempt",
    "hour_group",
    "non_match_run",
    "image_source",
    "handler_description",
    "speed_test",
    "instance"
  )

  override protected def schemaChange: ConnectionIO[Unit] = tables.traverse_ : table =>
    Fragment
      .const(
        s"""ALTER TABLE $table
              ADD COLUMN IF NOT EXISTS added_nullable text,
              ADD COLUMN IF NOT EXISTS added_defaulted integer NOT NULL DEFAULT 7"""
      )
      .update
      .run
