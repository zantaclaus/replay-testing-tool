package replay.build

private val scalaSuffix = Regex("""_(2\.13|3)$""")

/** Whether a library names the Scala it is built for, as `circe-core_3` does. */
internal fun builtForScala(module: String): Boolean = scalaSuffix.containsMatchIn(module)

/** The libraries, as `group:name`, that are present for more than one Scala, each with all its builds. */
internal fun inTwoScalaBuilds(libraries: Set<String>): List<String> =
    libraries.filter(::builtForScala)
        .groupBy { it.replace(scalaSuffix, "") }
        .values
        .filter { it.size > 1 }
        .map { it.sorted().joinToString(" and ") }

internal object EarlySemver {

    fun compatible(one: String, other: String): Boolean = one == other || rangeOf(one) == rangeOf(other)

    /** What two compatible versions have in common. A pre-release of x.0.0 or 0.x.0 is compatible with itself alone. */
    private fun rangeOf(version: String): String {
        val withoutBuild = version.substringBefore('+')
        val numbers = withoutBuild.substringBefore('-').split('.')
        val major = numbers[0]
        val minor = numbers.getOrElse(1) { "0" }
        val patch = numbers.getOrElse(2) { "0" }
        val startsRange = patch == "0" && (major == "0" || minor == "0")
        return when {
            startsRange && '-' in withoutBuild -> withoutBuild
            major == "0" -> "0.$minor"
            else -> major
        }
    }
}
