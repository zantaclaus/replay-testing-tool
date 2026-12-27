package replay.mockdata

/** What `inventory.lookup` answers for a sku: the warehouse that holds it and the units there. */
private[mockdata] final case class Stock(warehouse: String, available: Int)
