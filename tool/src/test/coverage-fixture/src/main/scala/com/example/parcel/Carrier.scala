package com.example.parcel

sealed trait Carrier

object Carrier {
  case object Road extends Carrier
  case object Air extends Carrier { override def toString: String = "by air" }
}
