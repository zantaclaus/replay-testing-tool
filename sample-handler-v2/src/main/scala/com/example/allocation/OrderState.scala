package com.example.allocation

import io.circe.derivation.ConfiguredEnumCodec

enum OrderState derives ConfiguredEnumCodec:
  case Allocated, PartiallyAllocated, Backordered, Rejected, Held
