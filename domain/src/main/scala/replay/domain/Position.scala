package replay.domain

import io.circe.Codec

/** A run's place in its hour: the file, in name order, and the row in that file. Gives every "first N" its order. */
final case class Position(file: Int, row: Long) derives Codec.AsObject

object Position:
  given Ordering[Position] = Ordering.by(position => (position.file, position.row))
