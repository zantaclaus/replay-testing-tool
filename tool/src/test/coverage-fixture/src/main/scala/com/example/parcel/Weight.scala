package com.example.parcel

final case class Weight(grams: Int) extends AnyVal {
  def kilos: Int = grams / 1000
}
