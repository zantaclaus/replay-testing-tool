package replay.kit

/** A task was given to the `ExecutionContext` of a run that has ended: the handler, or a client or collaborator of it,
  * was kept from an earlier run. A class of its own, because a report names what a run failed with by its class.
  */
final class RunHasEnded private[kit] extends IllegalStateException("the run of this ExecutionContext has ended")
