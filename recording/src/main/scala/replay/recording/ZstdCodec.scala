package replay.recording

import com.github.luben.zstd.Zstd
import org.apache.parquet.bytes.BytesInput
import org.apache.parquet.compression.CompressionCodecFactory
import org.apache.parquet.compression.CompressionCodecFactory.{BytesInputCompressor, BytesInputDecompressor}
import org.apache.parquet.hadoop.metadata.CompressionCodecName
import org.apache.parquet.hadoop.metadata.CompressionCodecName.ZSTD

import java.nio.ByteBuffer

/** Decompression for ZSTD, the one codec the export is written with. Parquet's own codec factory builds a Hadoop
  * `Configuration`, which drags in Hadoop's dependencies; this one calls zstd-jni, which parquet-hadoop already brings.
  */
private[recording] object ZstdCodec extends CompressionCodecFactory:

  def getDecompressor(codec: CompressionCodecName): BytesInputDecompressor = codec match
    case ZSTD => Decompressor
    case other => throw new UnsupportedOperationException(other.name)

  def getCompressor(codec: CompressionCodecName): BytesInputCompressor =
    throw new UnsupportedOperationException("the export is only read")

  def release(): Unit = ()

  private object Decompressor extends BytesInputDecompressor:

    def decompress(compressed: BytesInput, size: Int): BytesInput = BytesInput.from(inflate(compressed, size))

    def decompress(compressed: ByteBuffer, compressedSize: Int, target: ByteBuffer, size: Int): Unit =
      val _ = target.put(inflate(BytesInput.from(compressed), size))

    def release(): Unit = ()

    private def inflate(compressed: BytesInput, size: Int): Array[Byte] =
      Zstd.decompress(compressed.toInputStream.readAllBytes(), size)
