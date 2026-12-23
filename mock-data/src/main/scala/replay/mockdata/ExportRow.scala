package replay.mockdata

import replay.recording.RecordedRun

/** One row of the export and of the warehouse table: the run, with the personal and free-text columns the tool never
  * reads.
  */
private[mockdata] final case class ExportRow(run: RecordedRun, person: Person, note: String)
