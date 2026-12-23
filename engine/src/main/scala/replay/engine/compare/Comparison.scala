package replay.engine.compare

import io.circe.Json
import replay.domain.{CallName, Difference, DifferenceKind, Path}

/** Finds where a new JSON document is not what was recorded. A difference says where and of what kind, never a value.
  * Every place is found on its own, so a list that differs in three items gives three differences, which generalise to
  * one path.
  */
private[engine] object Comparison:

  def state(recorded: Json, replayed: Json): List[Difference] =
    places(recorded, replayed).map((segments, kind) => Difference(Path.state(segments), kind))

  def request(call: CallName, recorded: Json, asked: Json): List[Difference] =
    places(recorded, asked).map((segments, kind) => Difference(Path.request(call, segments), kind))

  private type Place = (List[String], DifferenceKind)

  private def places(recorded: Json, replayed: Json): List[Place] =
    compare(recorded, replayed, Nil).map((innermostFirst, kind) => (innermostFirst.reverse, kind))

  private def compare(recorded: Json, replayed: Json, at: List[String]): List[Place] =
    (recorded.asObject, replayed.asObject, recorded.asArray, replayed.asArray) match
      case _ if recorded == replayed => Nil
      case (Some(was), Some(is), _, _) =>
        val missing = was.keys.filterNot(is.contains).map(key => (key :: at, DifferenceKind.Missing))
        val added = is.keys.filterNot(was.contains).map(key => (key :: at, DifferenceKind.Added))
        val inBoth = was.toIterable.flatMap((key, value) => is(key).toList.flatMap(compare(value, _, key :: at)))
        (missing ++ added ++ inBoth).toList
      case (_, _, Some(was), Some(is)) =>
        val missing = was.indices.drop(is.size).map(index => (index.toString :: at, DifferenceKind.Missing))
        val added = is.indices.drop(was.size).map(index => (index.toString :: at, DifferenceKind.Added))
        val inBoth = was.zip(is).zipWithIndex.flatMap { case ((one, other), index) =>
          compare(one, other, index.toString :: at)
        }
        (missing ++ added ++ inBoth).toList
      case _ if recorded.name == replayed.name => List((at, DifferenceKind.Changed))
      case _ => List((at, DifferenceKind.Type))
