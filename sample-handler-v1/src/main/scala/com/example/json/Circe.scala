package com.example.json

import io.circe.parser.decode
import io.circe.syntax._
import io.circe.{Decoder, Encoder}
import replay.kit.JsonCodec

import scala.reflect.ClassTag

/** How a replay adapter writes and reads a class that has a circe codec: the bytes production records. */
object Circe {

  def entry[A: Encoder: Decoder: ClassTag]: JsonCodec.Entry[A] =
    JsonCodec.entry[A](_.asJson.noSpaces, decode[A](_).fold(throw _, identity))
}
