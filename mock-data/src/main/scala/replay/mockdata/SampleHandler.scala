package replay.mockdata

/** The handlers every sample image holds. */
private[mockdata] enum SampleHandler(val name: String):
  case AllocateOrder extends SampleHandler(AllocationRun.TaskType)
  case ReleaseOrder extends SampleHandler(ReleaseRun.TaskType)
