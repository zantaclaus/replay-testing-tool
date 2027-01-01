package replay.build

import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters

/** Holds nothing: the test tasks take turns at it. */
abstract class OneTestJvm : BuildService<BuildServiceParameters.None>
