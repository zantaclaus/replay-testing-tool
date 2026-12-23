package replay.tool.report

import replay.domain.{Hour, Position}

/** Where a stored non-Match run is: its hour and its position in it. */
private[report] final case class RunPlace(hour: Hour, position: Position)
