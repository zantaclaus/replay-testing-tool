package replay.mockdata

/** A line of a generated order: how many units of a sku it asks for. */
private[mockdata] final case class AskedLine(sku: String, quantity: Int)
