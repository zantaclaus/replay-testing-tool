package replay.engine.calls

import replay.domain.CallName

/** Why a run's calls stopped being answered. */
private[engine] enum CallFailure:
  /** The service or the operation asked for is not shaped like a name. */
  case MalformedName

  /** No recorded call to this service and operation was left. */
  case Unrecorded(call: CallName)
