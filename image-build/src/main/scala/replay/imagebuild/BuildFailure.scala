package replay.imagebuild

import replay.protocol.{AdapterFault, DescribeFailure}

/** Why no image was built. */
enum BuildFailure:
  case UnusableInput(problem: String)
  case FaultyAdapters(failures: List[DescribeFailure])

  /** One line per thing to fix. When a class is named, `no adapter` is left unsaid: it only repeats that the faulty
    * ones did not count.
    */
  def lines: List[String] = this match
    case UnusableInput(problem) => List(problem)
    case FaultyAdapters(failures) =>
      val someAreNamed = failures.exists(_.adapter.isDefined)
      failures
        .filterNot(failure => someAreNamed && failure.fault == AdapterFault.NoAdapter)
        .map(_.text)
