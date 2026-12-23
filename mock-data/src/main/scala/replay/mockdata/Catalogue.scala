package replay.mockdata

/** What the shop sells and where it ships from. Prices end in quarters and halves often enough that a discounted line
  * total lands on an exact half cent in some runs.
  */
private[mockdata] object Catalogue:

  private val listPrices = Vector(
    "TEA-ASSAM" -> "12.50",
    "TEA-EARL-GREY" -> "7.90",
    "TEA-JASMINE" -> "9.25",
    "TEA-MATCHA" -> "34.50",
    "TEA-OOLONG" -> "18.75",
    "TEA-SENCHA" -> "15.05",
    "CUP-CERAMIC" -> "4.50",
    "CUP-GLASS" -> "6.25",
    "CUP-TRAVEL" -> "22.50",
    "POT-CAST-IRON" -> "185.00",
    "POT-CLAY" -> "129.50",
    "POT-GLASS" -> "45.00",
    "KETTLE-SMART" -> "289.00",
    "KETTLE-STEEL" -> "349.50",
    "FILTER-PAPER" -> "1.25",
    "INFUSER" -> "3.75",
    "TIN-LARGE" -> "5.35",
    "TIN-SMALL" -> "2.10",
    "SET-CEREMONY" -> "64.90",
    "SET-GIFT" -> "120.00"
  ).map((sku, price) => sku -> BigDecimal(price))

  val skus: Vector[String] = listPrices.map((sku, _) => sku)

  val unitPrice: Map[String, BigDecimal] = listPrices.toMap

  val warehouses: Map[String, Vector[String]] = Map(
    "TH-CENTRAL" -> Vector("BKK-1", "BKK-2"),
    "TH-NORTH" -> Vector("CNX-1"),
    "TH-NORTHEAST" -> Vector("KKC-1"),
    "TH-SOUTH" -> Vector("HKT-1", "HDY-1")
  )

  val regions: Vector[String] = warehouses.keys.toVector.sorted
