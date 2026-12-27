package com.example.allocation

import io.circe.{Codec, Decoder, Encoder}

private[allocation] object EnumNames {

  /** The codec of an enum: each case under its own name in capitals, as `PARTIALLY_ALLOCATED`. */
  def codec[A](cases: A*): Codec[A] = {
    val named = cases.map(value => name(value) -> value).toMap
    Codec.from(
      Decoder.decodeString.emap(text => named.get(text).toRight("not a name of the enum")),
      Encoder.encodeString.contramap(name)
    )
  }

  private def name(value: Any): String = value.toString.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase
}
