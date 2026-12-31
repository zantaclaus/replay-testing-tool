package com.example.parcel

class Pallet(parcels: List[Parcel]) extends Product {
  override def productArity: Int = parcels.size
  override def productElement(index: Int): Any = parcels(index)
  override def canEqual(that: Any): Boolean = that.isInstanceOf[Pallet]
}
