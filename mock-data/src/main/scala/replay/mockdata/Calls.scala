package replay.mockdata

import replay.domain.CallName

/** The calls of the sample handlers, under the names production records them. */
private[mockdata] object Calls:

  val inventoryLookup: CallName = named("inventory", "lookup")
  val quotaReserve: CallName = named("quota", "reserve")
  val pricingQuote: CallName = named("pricing", "quote")
  val inventoryRelease: CallName = named("inventory", "release")

  /** Only v2 makes this call, so no recording holds it. */
  val fraudScreen: CallName = named("fraud", "screen")

  private def named(service: String, operation: String): CallName = CallName.parse(service, operation).get
