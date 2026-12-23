package replay.recording

import software.amazon.awssdk.core.exception.SdkClientException
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.model.GetObjectRequest

import java.nio.ByteBuffer

/** A data file in the bucket, read with one ranged GET per read. */
private[recording] final class ObjectRanges(client: S3Client, bucket: String, file: DataFile) extends ByteRanges:

  def length: Long = file.size

  def read(offset: Long, target: ByteBuffer): Unit =
    val last = offset + target.remaining - 1
    val request = GetObjectRequest.builder().bucket(bucket).key(file.key).range(s"bytes=$offset-$last").build()
    val answer = client.getObjectAsBytes(request).asByteBuffer()
    // S3 answers a range that runs past the end with the bytes it has: the object is no longer the one that was
    // listed. Thrown as the S3 client's own failure, so the hour is tried again from a new listing.
    if answer.remaining < target.remaining then throw SdkClientException.create("object shorter than listed")
    val _ = target.put(answer)
