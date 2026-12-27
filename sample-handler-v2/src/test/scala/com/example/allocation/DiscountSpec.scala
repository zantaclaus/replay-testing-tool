package com.example.allocation

import munit.FunSuite

class DiscountSpec extends FunSuite {

  test("a standard member buying a few units gets no discount") {
    assertEquals(Discount.rate(MemberTier.Standard, quantity = 9), BigDecimal(0))
  }

  test("ten units or more earn 5%, twenty-five or more earn 10%") {
    assertEquals(Discount.rate(MemberTier.Standard, quantity = 10), BigDecimal("0.05"))
    assertEquals(Discount.rate(MemberTier.Standard, quantity = 24), BigDecimal("0.05"))
    assertEquals(Discount.rate(MemberTier.Standard, quantity = 25), BigDecimal("0.10"))
  }

  test("a silver member gets 2% and a gold member 5%") {
    assertEquals(Discount.rate(MemberTier.Silver, quantity = 1), BigDecimal("0.02"))
    assertEquals(Discount.rate(MemberTier.Gold, quantity = 1), BigDecimal("0.05"))
  }

  test("the member discount is added to the volume discount") {
    assertEquals(Discount.rate(MemberTier.Gold, quantity = 25), BigDecimal("0.15"))
  }
}
