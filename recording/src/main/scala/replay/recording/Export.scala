package replay.recording

import replay.domain.Hour
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.{GetObjectRequest, ListObjectsV2Request}

import scala.jdk.CollectionConverters.*

/** The recorded runs in the bucket: one folder `<prefix>-<yyyyMMdd>-<HH>/` of Parquet files per hour. Read-only. A data
  * file that was replaced or removed since it was listed fails as `Transport`, so the hour is listed again.
  */
final class Export(client: S3Client, bucket: String, prefix: String):

  /** The hour's data files in name order. Names starting with `_` or `.` are not data. */
  def dataFiles(hour: Hour): Either[ExportFailure, List[DataFile]] =
    val folder = hour.folder(prefix) + "/"
    val request = ListObjectsV2Request.builder().bucket(bucket).prefix(folder).delimiter("/").build()
    ExportFailure
      .catching:
        client
          .listObjectsV2Paginator(request)
          .contents()
          .asScala
          .map(found => DataFile.Listed(found.key, found.size, found.eTag))
      .map(DataFile.inNameOrder(folder, _))
      .filterOrElse(_.nonEmpty, ExportFailure.NoExport)

  /** Opens a data file for reading in ranges: this reads its footer and none of its runs. */
  def open(file: DataFile): Either[ExportFailure, RunReader] =
    RunReader.open(new ObjectRanges(client, bucket, file), file.index)

  /** The whole data file, for the speed test, which decodes it with `RunReader.inMemory`. */
  def download(file: DataFile): Either[ExportFailure, Array[Byte]] =
    val request = GetObjectRequest.builder().bucket(bucket).key(file.key).ifMatch(file.eTag).build()
    ExportFailure.catching(client.getObjectAsBytes(request).asByteArrayUnsafe())
