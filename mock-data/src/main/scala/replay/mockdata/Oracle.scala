package replay.mockdata

import replay.domain.{Difference, DifferenceKind, Differences, Path, Reason, ReasonKind}

/** Says what a replay will make of a run, from what was planted in it and the order of checks in docs/architecture.md
  * section 5. It never runs a handler.
  */
private[mockdata] object Oracle:

  /** Why the replay will not call the run a Match; None when it will. */
  def reason(replay: SampleReplay, planted: Planted): Option[Reason] = replay.handler match
    case SampleHandler.ReleaseOrder => Option.when(planted != Planted.Release)(Reason.taskTypeOutOfScope)
    case SampleHandler.AllocateOrder =>
      planted match
        case Planted.Release | Planted.ForeignTaskType => Some(Reason.taskTypeOutOfScope)
        case Planted.UnknownState => Some(Reason.stateOutOfScope)
        case Planted.NullColumn(column) => Some(Reason(ReasonKind.MissingData, column.name))
        case Planted.MalformedInput => Some(Reason.badInput)
        case Planted.DroppedCall(call) => Some(Reason.unrecordedCall(call))
        case Planted.Allocation(changes) => ofChanges(replay.image, changes.intersect(replay.image.changes))

  // The fraud call fails the run where it is made, before there is an output to compare. A difference names only the
  // paths no approved rule accepts, as the engine does.
  private def ofChanges(image: SampleImage, changes: Set[PlantedChange]): Option[Reason] =
    if changes(PlantedChange.Fraud) then Some(Reason.unrecordedCall(Calls.fraudScreen))
    else
      val found = changes.toList.flatMap(differences)
      val accepting = image.expected.filter(pattern => found.exists(difference => pattern.matches(difference.path)))
      val unexplained = found.filterNot(difference => accepting.exists(_.matches(difference.path)))
      if found.isEmpty then None
      else if unexplained.isEmpty then Some(Reason.approvedRules(accepting))
      else Some(Reason.difference(Differences.of(unexplained)))

  private def differences(change: PlantedChange): List[Difference] = change match
    case PlantedChange.Rename =>
      List(
        Difference(ofLine("warehouse"), DifferenceKind.Missing),
        Difference(ofLine("warehouseId"), DifferenceKind.Added)
      )
    case PlantedChange.Rounding => List(Difference(ofLine("total"), DifferenceKind.Changed))
    case PlantedChange.Bug => List(Difference(ofLine("status"), DifferenceKind.Changed))
    case PlantedChange.Fraud => Nil

  private def ofLine(field: String): Path = Path.state(List("lines", "0", field))
