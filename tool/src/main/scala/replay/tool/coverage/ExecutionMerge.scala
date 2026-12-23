package replay.tool.coverage

import cats.effect.IO
import fs2.Stream
import org.jacoco.core.data.{ExecutionDataReader, ExecutionDataStore}

import java.io.ByteArrayInputStream

private[coverage] object ExecutionMerge:

  /** What any of the hours ran. Each hour is read and dropped before the next, so memory is one hour's execution data
    * and the union, which is one array of flags per class of the scope.
    */
  def union(hours: Stream[IO, Array[Byte]]): IO[ExecutionDataStore] =
    IO(ExecutionDataStore()).flatTap(union => hours.evalMap(hour => IO.blocking(add(union, hour))).compile.drain)

  private def add(union: ExecutionDataStore, hour: Array[Byte]): Unit =
    val reader = ExecutionDataReader(ByteArrayInputStream(hour))
    reader.setExecutionDataVisitor(union)
    reader.setSessionInfoVisitor(_ => ())
    val _ = reader.read()
