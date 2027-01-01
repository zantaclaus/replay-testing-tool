package replay.build

import org.gradle.api.Project
import org.gradle.api.artifacts.ExternalModuleDependencyBundle
import org.gradle.api.artifacts.MinimalExternalModuleDependency
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.provider.Provider
import org.gradle.kotlin.dsl.getByType

/** A library of gradle/libs.versions.toml. The `libs` accessors exist in the build files of the modules, not here. */
internal fun Project.library(alias: String): Provider<MinimalExternalModuleDependency> =
    catalog.findLibrary(alias).orElseThrow()

/** A bundle of gradle/libs.versions.toml. */
internal fun Project.bundle(alias: String): Provider<ExternalModuleDependencyBundle> =
    catalog.findBundle(alias).orElseThrow()

private val Project.catalog: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")
