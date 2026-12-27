package replay.adapter

/** Patterns the factory must accept and refuse. The domain module checks its own parser against the same lists, so what
  * an adapter may write and what the tool can read cannot drift apart.
  */
object RulePatterns:

  val valid: List[String] = List(
    "state:/summary",
    "state:/lines/*/total",
    "state:/**",
    "state:/lines/**/warehouse-id",
    "state:/_meta/x1",
    "call:quota.reserve",
    "call:*.*",
    "call:quota.*",
    "call:quota.reserve:request/traceId",
    "call:*.*:request/**/traceId",
    "call:inventory.lookup:request/items/*/sku"
  )

  val invalid: List[String] = List(
    "",
    "state:",
    "state:/",
    "state:summary",
    "state:/lines//total",
    "state:/lines/0/total",
    "state:/lines/***",
    "state:/lines/to*",
    "state:/total amount",
    "state:/" + "a" * 65,
    "state:/batches/ABC-123/total",
    "state:/deadbeef",
    "output:/summary",
    "call:quota",
    "call:quota.reserve.again",
    "call:quota.reserve:request",
    "call:quota.reserve:request/",
    "call:quota.reserve:response/code",
    "call:**.reserve",
    "call:1quota.reserve",
    "call:payment.charge-3ds"
  )
