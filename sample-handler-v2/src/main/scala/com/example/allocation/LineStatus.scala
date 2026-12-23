package com.example.allocation

import io.circe.derivation.ConfiguredEnumCodec

enum LineStatus derives ConfiguredEnumCodec:
  case Allocated, Backordered, Rejected
