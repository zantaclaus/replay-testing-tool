package com.example.allocation

import io.circe.parser.decode
import io.circe.syntax._
import replay.kit.HandWritten

import scala.concurrent.Future
import scala.util.Try

/** The inventory client a replay hands to the handler. The kit derives `lookup`. It cannot derive `incoming`, because
  * scalac leaves the `Int` of a `Future[Int]` out of the class file, so that call is written here.
  */
trait ReplayedInventoryClient extends InventoryClient with HandWritten {

  def incoming(sku: String): Future[Int] =
    Future.fromTry(Try(recordedCall("incoming", sku.asJson.noSpaces)(decode[Int](_).fold(throw _, identity))))
}
