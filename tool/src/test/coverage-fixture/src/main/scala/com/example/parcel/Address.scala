package com.example.parcel

final case class Address(
    street: String,
    city: String
) {
  val label: String = city.toUpperCase

  override def toString: String =
    s"Address($label)"
}
