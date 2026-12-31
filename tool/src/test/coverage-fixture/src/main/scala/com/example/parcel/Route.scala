package com.example.parcel

object Route {
  def apply(stops: Int): Int = {
    case class Leg(miles: Int)
    if (stops > 1) Leg(10).miles else 0
  }
}
