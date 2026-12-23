package replay.mockdata

/** The kinds of run an hour holds. Every kind but `Clean` has a rate: the share of an hour's runs that are of it. */
private[mockdata] enum RunKind(val word: String, val defaultRate: Double):
  case Clean extends RunKind("clean", 0)
  case ReleaseOrder extends RunKind("release-order", 0.02)
  case ForeignTaskType extends RunKind("foreign-task-type", 0.003)
  case UnknownState extends RunKind("unknown-state", 0.003)
  case MalformedInput extends RunKind("malformed-input", 0.002)
  case NullColumn extends RunKind("null-column", 0.003)
  case DroppedCall extends RunKind("dropped-call", 0.003)

private[mockdata] object RunKind:

  /** The kinds that have a rate. */
  val planted: List[RunKind] = values.toList.filterNot(_ == Clean)
