package replay.adapter

/** Texts that are names and texts that are not. The domain module checks its own rule against the same lists, so what
  * an adapter may name and what the tool stores and shows cannot drift apart.
  */
object Names:

  val valid: List[String] =
    List("quota", "reserve", "_internal", "stock-release", "lookupV2", "address_line_1", "n" * 64)

  val invalid: List[String] =
    List("", "9lives", "n" * 65, "has space", "a.b", "$plus", "order-2026", "deadbeef", "address-line-1", "ABC-123") ++
      List("trace-0a1b2c3d4e", "charge-3ds", "utf-8", "42", "CANARY-7f3a", "ada@example.com") ++
      List("7f3c2a10-5b1e-4c1d-9a55-0d2f6f1f3b01")
