package replay.engine.wire

import munit.FunSuite
import replay.engine.fixture.EngineHarness.attempt
import replay.engine.EngineThreads
import replay.protocol.{FrameDecoder, FromEngine, Framing, Protocol, ToEngine}

import java.nio.ByteBuffer
import java.nio.channels.{Channels, ClosedChannelException, Pipe, WritableByteChannel}
import java.util.concurrent.{CopyOnWriteArrayList, LinkedBlockingQueue, TimeUnit}
import scala.collection.mutable
import scala.concurrent.duration.DurationInt
import scala.jdk.CollectionConverters.*

class FramesSpec extends FunSuite:

  private def bytesOf(frames: ToEngine*): Array[Byte] =
    frames.toArray.flatMap(frame => Framing.encode(frame).fold(error => fail(error.toString), identity))

  private def read(bytes: Array[Byte]): List[ToEngine] =
    val pipe = Pipe.open()
    val handled = mutable.ListBuffer.empty[ToEngine]
    val _ = pipe.sink.write(ByteBuffer.wrap(bytes))
    pipe.sink.close()
    FrameReader.readAll(pipe.source)(handled += _)
    handled.toList

  test("every frame the tool sends is handed over in order, and reading returns when the stream ends"):
    val sent = List(
      ToEngine.StartHour(attempt("2026120109"), 30.seconds, 10_000),
      ToEngine.CancelHour(attempt("2026120109")),
      ToEngine.Shutdown
    )

    assertEquals(read(bytesOf(sent*)), sent)

  test("reading returns at bytes that are not a frame, after the frames before them"):
    assertEquals(read(bytesOf(ToEngine.Shutdown) ++ Array[Byte](0, 0, 0, 2, '{', '}')), List(ToEngine.Shutdown))

  test("frames sent from many threads each reach the socket whole"):
    val pipe = Pipe.open()
    val failed = new CopyOnWriteArrayList[String]
    val writer = FrameWriter.start(pipe.sink, new EngineThreads((thread, _) => failed.add(thread): Unit))
    val senders = (1 to 8).map: number =>
      val sender = new Thread(() =>
        (1 to 50).foreach(done => writer.send(FromEngine.Progress(attempt("2026120109", number), done, 50)))
      )
      sender.start()
      sender
    senders.foreach(_.join(30_000))
    writer.drain(10.seconds)
    pipe.sink.close()

    val step = FrameDecoder[FromEngine].feed(Channels.newInputStream(pipe.source).readAllBytes())

    assert(step.next.isRight)
    val perSender =
      step.frames.collect { case FromEngine.Progress(sender, done, _) => (sender.number, done) }.groupMap(_._1)(_._2)
    assertEquals(perSender, (1 to 8).map(number => number -> (1L to 50L).toVector).toMap)
    assertEquals(failed.asScala.toList, Nil)

  test("a write that fails ends the writer, and what it was started with is told"):
    val failed = new LinkedBlockingQueue[(String, Throwable)]
    val closed: WritableByteChannel = Pipe.open().sink
    closed.close()
    val writer = FrameWriter.start(closed, new EngineThreads((thread, thrown) => failed.put((thread, thrown))))

    writer.send(FromEngine.Ready(Protocol.Version, adapterApi = 1))

    val (thread, thrown) = failed.poll(10, TimeUnit.SECONDS)
    assertEquals(thread, "frame-writer")
    assert(thrown.isInstanceOf[ClosedChannelException], thrown)

  test("the last frame reaches the socket after every frame sent before it"):
    val pipe = Pipe.open()
    val writer = FrameWriter.start(pipe.sink, new EngineThreads((_, _) => ()))
    val sent = List(
      FromEngine.Ready(Protocol.Version, adapterApi = 1),
      FromEngine.EngineFailed("watchdog", "java.lang.IllegalStateException")
    )

    sent.init.foreach(writer.send)
    writer.sendLast(sent.last, 10.seconds)
    pipe.sink.close()

    assertEquals(FrameDecoder[FromEngine].feed(Channels.newInputStream(pipe.source).readAllBytes()).frames.toList, sent)
