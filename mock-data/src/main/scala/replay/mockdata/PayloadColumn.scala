package replay.mockdata

import replay.recording.ExportSchema

/** The three columns that hold what a run recorded. */
private[mockdata] enum PayloadColumn(val name: String):
  case Input extends PayloadColumn(ExportSchema.Input)
  case Calls extends PayloadColumn(ExportSchema.Calls)
  case Output extends PayloadColumn(ExportSchema.Output)
