package replay.mockdata

import replay.domain.CallName

/** What the generator made of a run: all that a replay's verdict for it depends on. */
private[mockdata] enum Planted:
  /** A whole `allocate-order` run, with the changes of v2 it triggers. */
  case Allocation(changes: Set[PlantedChange])

  /** A whole `release-order` run. */
  case Release

  /** A run of a task type no handler owns. */
  case ForeignTaskType

  /** An `allocate-order` run recorded in a state its adapter does not know. */
  case UnknownState

  /** An `allocate-order` run whose input the adapter cannot decode. */
  case MalformedInput

  /** An `allocate-order` run with a null in one payload column. */
  case NullColumn(column: PayloadColumn)

  /** An `allocate-order` run whose recording lacks one call the handler made. */
  case DroppedCall(call: CallName)

  /** The name the planted file counts it under. */
  def word: String = this match
    case Allocation(_) => "clean"
    case Release => RunKind.ReleaseOrder.word
    case ForeignTaskType => RunKind.ForeignTaskType.word
    case UnknownState => RunKind.UnknownState.word
    case MalformedInput => RunKind.MalformedInput.word
    case NullColumn(column) => s"${RunKind.NullColumn.word}:${column.name}"
    case DroppedCall(call) => s"${RunKind.DroppedCall.word}:${call.text}"
