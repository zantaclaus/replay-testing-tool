package replay.tool.database

import replay.tool.coverage.{DescriptionsSpec, ReplayCoverageSpec, SourcesSpec}
import replay.tool.health.HealthSpec
import replay.tool.queue.{AttemptEndSpec, ClaimSpec, HeartbeatSpec, OutageSpec, ReaperSpec, SaveSpec}
import replay.tool.replays.{ReplayDetailSpec, ReplayListSpec, StartReplaySpec, StopReplaySpec}
import replay.tool.report.{CleanupSpec, FinalizeSpec, ReportBuilderSpec}
import replay.tool.speedtest.SpeedTestsSpec

/** Every suite of statements a package writes itself, run again as the previous version sees a rolling deploy. Left out
  * are the suites that reach the database only through those statements, such as the worker's, and the checks of query
  * plans and of volume.
  */
class ClaimOnNewerSchemaSpec extends ClaimSpec, NewerSchema
class AttemptEndOnNewerSchemaSpec extends AttemptEndSpec, NewerSchema
class OutageOnNewerSchemaSpec extends OutageSpec, NewerSchema
class SaveOnNewerSchemaSpec extends SaveSpec, NewerSchema
class HeartbeatOnNewerSchemaSpec extends HeartbeatSpec, NewerSchema
class ReaperOnNewerSchemaSpec extends ReaperSpec, NewerSchema

class StartReplayOnNewerSchemaSpec extends StartReplaySpec, NewerSchema
class StopReplayOnNewerSchemaSpec extends StopReplaySpec, NewerSchema
class ReplayListOnNewerSchemaSpec extends ReplayListSpec, NewerSchema
class ReplayDetailOnNewerSchemaSpec extends ReplayDetailSpec, NewerSchema

class FinalizeOnNewerSchemaSpec extends FinalizeSpec, NewerSchema
class CleanupOnNewerSchemaSpec extends CleanupSpec, NewerSchema
class ReportBuilderOnNewerSchemaSpec extends ReportBuilderSpec, NewerSchema

class ReplayCoverageOnNewerSchemaSpec extends ReplayCoverageSpec, NewerSchema
class SourcesOnNewerSchemaSpec extends SourcesSpec, NewerSchema
class DescriptionsOnNewerSchemaSpec extends DescriptionsSpec, NewerSchema

class SpeedTestsOnNewerSchemaSpec extends SpeedTestsSpec, NewerSchema
class HealthOnNewerSchemaSpec extends HealthSpec, NewerSchema
