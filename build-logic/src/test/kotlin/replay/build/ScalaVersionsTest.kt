package replay.build

import kotlin.test.Test
import kotlin.test.assertEquals

class ScalaVersionsTest {

    @Test
    fun `two versions are compatible when early-semver says so`() {
        val cases = listOf(
            Triple("0.14.1", "0.14.17", true),
            Triple("0.23", "0.23.39", true),
            Triple("0.23.39", "0.24.0", false),
            Triple("0.9.0", "1.0.0", false),
            Triple("1.2.0", "1.9.3", true),
            Triple("1.9.0", "2.0.0", false),
            Triple("10.1.0", "1.1.0", false),
            // Anything can still change before the first release of a range.
            Triple("1.0.0-RC11", "1.0.0-RC12", false),
            Triple("1.0.0-RC12", "1.0.0", false),
            Triple("1.0.0-RC12", "1.0.0-RC12", true),
            Triple("0.24.0-M1", "0.24.0", false),
            // Within a range, a pre-release comes after releases it has to fit.
            Triple("1.1.0-RC1", "1.0.0", true),
            Triple("0.23.5-M1", "0.23.4", true),
            // Build metadata says nothing of the code.
            Triple("1.0.0+build-5", "1.4.0", true),
            Triple("1.0.0-RC12+build", "1.0.0-RC12", true),
            Triple("1.0.0-RC12+build", "1.0.0", false),
        )
        cases.forEach { (one, other, compatible) ->
            assertEquals(compatible, EarlySemver.compatible(one, other), "$one and $other")
            assertEquals(compatible, EarlySemver.compatible(other, one), "$other and $one")
        }
    }

    @Test
    fun `a library is found when it is there for Scala 2_13 and for Scala 3`() {
        val libraries = setOf(
            "io.circe:circe-core_3",
            "io.circe:circe-core_2.13",
            "io.circe:circe-parser_3",
            "org.example:circe-parser_2.13",
            "org.portable-scala:portable-scala-reflect_2.13",
            "org.scala-lang:scala-library",
        )
        assertEquals(
            listOf("io.circe:circe-core_2.13 and io.circe:circe-core_3"),
            inTwoScalaBuilds(libraries),
        )
    }
}
