package replay.tool.database

import replay.tool.coverage.{ReplayCoverageSpec, SourcesSpec}
import replay.tool.health.HealthSpec
import replay.tool.queue.{AttemptEndSpec, ClaimSpec, HeartbeatSpec, ReaperSpec, SaveSpec}
import replay.tool.replays.{ReplayDetailSpec, ReplayListSpec, StartReplaySpec, StopReplaySpec}
import replay.tool.report.{FinalizeSpec, ReportBuilderSpec}
import replay.tool.speedtest.SpeedTestsSpec

/** Everything that reads or writes the database, run again as the previous version sees a rolling deploy. */
class ClaimOnNewerSchemaSpec extends ClaimSpec, NewerSchema
class AttemptEndOnNewerSchemaSpec extends AttemptEndSpec, NewerSchema
class SaveOnNewerSchemaSpec extends SaveSpec, NewerSchema
class HeartbeatOnNewerSchemaSpec extends HeartbeatSpec, NewerSchema
class ReaperOnNewerSchemaSpec extends ReaperSpec, NewerSchema

class StartReplayOnNewerSchemaSpec extends StartReplaySpec, NewerSchema
class StopReplayOnNewerSchemaSpec extends StopReplaySpec, NewerSchema
class ReplayListOnNewerSchemaSpec extends ReplayListSpec, NewerSchema
class ReplayDetailOnNewerSchemaSpec extends ReplayDetailSpec, NewerSchema

class FinalizeOnNewerSchemaSpec extends FinalizeSpec, NewerSchema
class ReportBuilderOnNewerSchemaSpec extends ReportBuilderSpec, NewerSchema

class ReplayCoverageOnNewerSchemaSpec extends ReplayCoverageSpec, NewerSchema
class SourcesOnNewerSchemaSpec extends SourcesSpec, NewerSchema

class SpeedTestsOnNewerSchemaSpec extends SpeedTestsSpec, NewerSchema
class HealthOnNewerSchemaSpec extends HealthSpec, NewerSchema
