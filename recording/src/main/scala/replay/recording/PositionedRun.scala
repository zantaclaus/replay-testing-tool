package replay.recording

import replay.domain.Position

final case class PositionedRun(position: Position, run: RecordedRun)
