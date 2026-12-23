package com.example.allocation

object Discount:

  def rate(tier: MemberTier, quantity: Int): BigDecimal = tier.discount + volume(quantity)

  private def volume(quantity: Int): BigDecimal =
    if quantity >= 25 then BigDecimal("0.10")
    else if quantity >= 10 then BigDecimal("0.05")
    else BigDecimal(0)
