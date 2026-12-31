package com.example.parcel

object Postage {
  def of(weight: Weight): Int =
    if (weight.kilos > 1) 9 else 4
}
