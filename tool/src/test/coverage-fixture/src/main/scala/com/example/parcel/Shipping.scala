package com.example.parcel

import io.circe.syntax._

/** What the tests run of this package: every class is made, and little of it is used. */
object Shipping {

  def ship(): String = {
    val parcel = Parcel("TEA", 2, None)
    val carriers = List(Carrier.Road, Carrier.Air)
    val address = Address("Main Street", "Springfield")
    val phone = Phone("555-0100")
    val postage = Postage.of(Weight(300))
    val miles = Route(2)
    s"${parcel.asJson.noSpaces} ${carriers.size} ${address.label} ${phone.number} $postage $miles"
  }
}
