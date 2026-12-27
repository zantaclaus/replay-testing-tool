package com.example.tracing

import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

object TraceId {

  /** A new id in the form of a UUID. It ties a request to its log lines and guards nothing, so it is not drawn from
    * `UUID.randomUUID`: that takes the JVM's one secure random source, where every thread handling an order would wait
    * for the others.
    */
  def next(): String = {
    val random = ThreadLocalRandom.current()
    new UUID(random.nextLong(), random.nextLong()).toString
  }
}
