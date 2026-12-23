package replay.mockdata

import replay.domain.Hour
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{DeleteObjectRequest, ListObjectsV2Request, PutObjectRequest}

import scala.jdk.CollectionConverters.*

/** The writing side of the export: one folder `<prefix>-<yyyyMMdd>-<HH>/` per hour. The tool has no such code and its
  * bucket user could not run it.
  */
private[mockdata] final class ExportBucket(client: S3Client, bucket: String, prefix: String):

  /** Removes what an earlier load left in the hour's folder, which may be more files than this load will write. */
  def clear(hour: Hour): Unit =
    val listing = ListObjectsV2Request.builder().bucket(bucket).prefix(folder(hour)).build()
    client
      .listObjectsV2Paginator(listing)
      .contents()
      .asScala
      .map(_.key)
      .toList
      .foreach: key =>
        client.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(key).build())

  def putDataFile(hour: Hour, index: Int, parquet: Array[Byte]): Unit =
    put(f"${folder(hour)}part-$index%05d.parquet", parquet)

  /** The marker a batch writer leaves when a folder is complete. Its name starts with `_`, so it is not data. */
  def markComplete(hour: Hour): Unit = put(s"${folder(hour)}_SUCCESS", Array.empty)

  private def folder(hour: Hour): String = hour.folder(prefix) + "/"

  private def put(key: String, content: Array[Byte]): Unit =
    val _ = client.putObject(PutObjectRequest.builder().bucket(bucket).key(key).build(), RequestBody.fromBytes(content))
