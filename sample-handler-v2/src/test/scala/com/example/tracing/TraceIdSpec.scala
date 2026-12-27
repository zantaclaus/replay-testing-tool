package com.example.tracing

import munit.FunSuite

import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TraceIdSpec extends FunSuite {

  test("a trace id reads as a UUID") {
    val id = TraceId.next()

    assertEquals(UUID.fromString(id).toString, id)
  }

  test("threads that ask at the same time each get ids of their own") {
    val idsPerThread = 10_000
    val ids = ConcurrentHashMap.newKeySet[String]()
    val threads = List.fill(8)(new Thread(() => (1 to idsPerThread).foreach(_ => ids.add(TraceId.next()))))

    threads.foreach(_.start())
    threads.foreach(_.join())

    assertEquals(ids.size, 8 * idsPerThread)
  }
}
