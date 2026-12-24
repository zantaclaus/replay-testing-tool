package replay.adapter

/** Scope entries the record must accept and refuse. The domain module checks its own rule against the same lists, so a
  * scope an adapter may build and a scope the agent is given cannot drift apart.
  */
object CoverageEntries:

  val valid: List[String] = List(
    "com.example.allocation.*",
    "com.example.shared.Money",
    "com.example.Money$?",
    "com.example.allocation.Legacy$*",
    "com.example.v2.Order_1",
    "*"
  )

  val invalid: List[String] = List(
    "",
    "com.example:allocation",
    "com.example.*:org.other.*",
    "com.example.*,org.other.*",
    "com.example.*,output=file",
    "com/example/*",
    "com.example.* ",
    "com.example.Größe"
  )
