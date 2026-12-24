package replay.imagebuild

import replay.protocol.DescribeFailure

/** Why no image was built. */
enum BuildFailure:
  case UnusableInput(problem: String)
  case FaultyAdapters(failures: List[DescribeFailure])

  /** One line per thing to fix. An adapter's fault is its fixed word and the adapter's class, then in brackets what the
    * adapter threw. When a class is named, `no adapter` is left unsaid: it only repeats that the faulty ones did not
    * count.
    */
  def lines: List[String] = this match
    case UnusableInput(problem) => List(problem)
    case FaultyAdapters(failures) =>
      val named = failures.filter(_.adapter.isDefined)
      (if named.isEmpty then failures else named).map: failure =>
        (failure.fault.word :: failure.adapter.toList).mkString(": ") + failure.thrown.fold("")(thrown => s" ($thrown)")
