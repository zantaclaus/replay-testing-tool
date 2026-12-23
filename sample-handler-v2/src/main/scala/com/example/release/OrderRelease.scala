package com.example.release

import io.circe.Codec
import io.circe.derivation.{Configuration, ConfiguredEnumCodec}

final case class OrderRelease(orderId: String, state: ReleaseState, lines: List[ReleasedLine]) derives Codec.AsObject

final case class ReleasedLine(sku: String, released: Int, stillHeld: Int) derives Codec.AsObject

enum ReleaseState derives ConfiguredEnumCodec:
  case Released, PartiallyReleased

object ReleaseState:
  private given Configuration = Configuration.default.withScreamingSnakeCaseConstructorNames
