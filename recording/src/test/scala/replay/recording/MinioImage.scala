package replay.recording

import org.testcontainers.utility.DockerImageName

/** The bucket of every test that needs one. */
object MinioImage:

  // minio/minio is no longer on Docker Hub; this is the community fork of it.
  val name: DockerImageName =
    DockerImageName.parse("pgsty/minio:RELEASE.2026-08-04T00-00-00Z").asCompatibleSubstituteFor("minio/minio")
