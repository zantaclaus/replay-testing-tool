package replay.build

import org.gradle.api.Project
import org.gradle.api.plugins.BasePluginExtension
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named

/** The name a handler's build takes the jar of this module by: the file and the `artifactId` of the POM. */
fun Project.publishedAs(name: String) {
    extensions.getByType<BasePluginExtension>().archivesName.set(name)
    extensions.getByType<PublishingExtension>().publications.named<MavenPublication>("jars") { artifactId = name }
}
