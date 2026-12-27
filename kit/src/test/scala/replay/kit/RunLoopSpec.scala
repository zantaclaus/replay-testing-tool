package replay.kit

import munit.FunSuite
import replay.kit.Fixtures.thrownBy

import scala.collection.mutable.ListBuffer
import scala.concurrent.{blocking, Await, ExecutionContext, Future, Promise}
import scala.concurrent.duration._

class RunLoopSpec extends FunSuite {

  private final class Broken extends RuntimeException
  private final class BrokenBadly extends Error

  // An interrupt that a test left pending must not end the wait of the next one.
  override def afterEach(context: AfterEach): Unit = {
    val _ = Thread.interrupted()
  }

  /** Interrupts the thread once it waits, as the tool does to a run that passed its time limit. A thread that is not
    * seen waiting within five seconds is interrupted all the same, so the test fails and does not hang.
    */
  private def interruptOnceWaiting(lane: Thread): Unit = {
    val deadline = System.nanoTime + 5.seconds.toNanos
    val interrupter = new Thread(() => {
      while (lane.getState != Thread.State.WAITING && System.nanoTime < deadline) Thread.onSpinWait()
      lane.interrupt()
    })
    interrupter.setDaemon(true)
    interrupter.start()
  }

  /** A handler of several steps that fan out, chain and wait; returns the order in which its steps ran. */
  private def stepsOfOneRun(): List[String] = {
    val steps = ListBuffer.empty[String]
    RunLoop.run { implicit context =>
      def step(name: String): Future[String] = Future { steps += name; name }
      val lookups = Future.traverse(List("lookup-a", "lookup-b", "lookup-c"))(step)
      val waited = Future(Await.result(step("inside-a-wait"), 5.seconds))
      for {
        _ <- lookups
        _ <- step("reserve")
        _ <- waited
        last <- step("quote")
      } yield last
    }
    steps.toList
  }

  test("tasks run on the thread that called run, in the order they were given") {
    val ran = ListBuffer.empty[(Int, Thread)]

    RunLoop.run { context =>
      List(1, 2, 3).foreach(number => context.execute(() => ran += number -> Thread.currentThread))
      Future.unit
    }

    assertEquals(ran.toList, List(1, 2, 3).map(_ -> Thread.currentThread))
  }

  test("nothing runs before the handler has returned its Future") {
    val ran = ListBuffer.empty[String]

    RunLoop.run { implicit context =>
      val task = Future(ran += "task")
      ran += "handler returned"
      task
    }

    assertEquals(ran.toList, List("handler returned", "task"))
  }

  test("the value is returned only when the Future is complete and no task is left") {
    var left = false

    val value = RunLoop.run { context =>
      val promise = Promise[Int]()
      context.execute { () =>
        promise.success(7)
        context.execute(() => context.execute(() => left = true))
      }
      promise.future
    }

    assertEquals((value, left), (7, true))
  }

  test("a task started and not waited for still runs before run returns") {
    var ran = false

    RunLoop.run { implicit context =>
      Future.unit.map(_ => Future(Future { ran = true }))
      Future.successful(1)
    }

    assert(ran)
  }

  test("a failed Future throws its own exception") {
    val failure = new Broken

    val thrown = thrownBy(RunLoop.run(implicit context => Future.unit.map(_ => throw failure)))

    assert(thrown eq failure, thrown)
  }

  test("an Error thrown inside a Future throws from run as itself") {
    val failure = new BrokenBadly

    val thrown = thrownBy(RunLoop.run(implicit context => Future.unit.map(_ => throw failure)))

    assert(thrown eq failure, thrown)
  }

  test("what the handler throws before it returns a Future throws from run") {
    val failure = new Broken

    val thrown = thrownBy(RunLoop.run(_ => throw failure))

    assert(thrown eq failure, thrown)
  }

  test("a task that throws outside a Future throws from run") {
    val failure = new Broken

    val thrown = thrownBy(RunLoop.run { context =>
      context.execute(() => throw failure)
      Future.unit
    })

    assert(thrown eq failure, thrown)
  }

  test("a failure in a callback nobody waits for does not fail a run whose work succeeded") {
    val value = RunLoop.run { implicit context =>
      Future.unit.foreach(_ => throw new Broken)
      Future.successful(1)
    }

    assertEquals(value, 1)
  }

  test("a task that waits for a Future of the same loop does not deadlock") {
    val value = RunLoop.run { implicit context =>
      Future(Await.result(Future(20).map(_ + 1), 5.seconds))
    }

    assertEquals(value, 21)
  }

  test("a task that announces blocking first lets the queued tasks run") {
    val ran = ListBuffer.empty[String]

    RunLoop.run { implicit context =>
      val blocked = Future(blocking(ran += "blocking"))
      Future(ran += "queued behind it")
      blocked
    }

    assertEquals(ran.toList, List("queued behind it", "blocking"))
  }

  test("two hundred tasks that each wait for a Future of the same loop fit the stack") {
    val sum = RunLoop.run { implicit context =>
      Future.traverse((1 to 200).toList)(number => Future(Await.result(Future(number), 5.seconds))).map(_.sum)
    }

    assertEquals(sum, 20100)
  }

  test("a Future completed by another thread ends the wait, and its callbacks run on the calling thread") {
    val lane = Thread.currentThread

    val ranOn = RunLoop.run { implicit context =>
      val promise = Promise[Int]()
      new Thread(() => promise.success(7)).start()
      promise.future.map(_ => Thread.currentThread)
    }

    assert(ranOn eq lane, ranOn)
  }

  test("an interrupt ends a wait that nothing else would end, with InterruptedException") {
    interruptOnceWaiting(Thread.currentThread)

    val thrown = thrownBy(RunLoop.run(_ => Promise[Int]().future))

    assertEquals(thrown.getClass.getName, classOf[InterruptedException].getName)
  }

  test("an interrupt ends a chain of tasks that would never end, with InterruptedException") {
    def again()(implicit context: ExecutionContext): Future[Int] = Future.unit.flatMap(_ => again())

    val thrown = thrownBy(RunLoop.run { implicit context =>
      Future(Thread.currentThread.interrupt())
      again()
    })

    assertEquals(thrown.getClass.getName, classOf[InterruptedException].getName)
  }

  test("an interrupt ends a wait inside a task, with InterruptedException") {
    interruptOnceWaiting(Thread.currentThread)

    val thrown = thrownBy(RunLoop.run(implicit context => Future(Await.result(Promise[Int]().future, Duration.Inf))))

    assertEquals(thrown.getClass.getName, classOf[InterruptedException].getName)
  }

  test("the steps of a run are in the order the handler gave them, a wait running what is queued first") {
    assertEquals(
      stepsOfOneRun(),
      List("lookup-a", "lookup-b", "lookup-c", "inside-a-wait", "reserve", "quote")
    )
  }

  test("the same handler run a thousand times gives one order of steps") {
    val orders = List.fill(1000)(stepsOfOneRun()).distinct

    assertEquals(orders.size, 1)
  }

  test("a loop is of one run: the tasks of a run that failed do not run in the next") {
    var ranLater = false
    thrownBy(RunLoop.run { context =>
      context.execute(() => throw new Broken)
      context.execute(() => ranLater = true)
      Future.unit
    })

    RunLoop.run(_ => Future.unit)

    assert(!ranLater)
  }

  test("a task given to the loop of a run that ended is refused with IllegalStateException") {
    var kept = Option.empty[ExecutionContext]
    RunLoop.run { context =>
      kept = Some(context)
      Future.unit
    }

    val thrown = thrownBy(kept.get.execute(() => ()))

    assertEquals(thrown.getClass.getName, classOf[IllegalStateException].getName)
  }

  test("a run whose handler kept the loop of an earlier run fails at once and does not wait") {
    var kept = Option.empty[ExecutionContext]
    def handle(context: ExecutionContext): Future[Int] = {
      val first = kept.getOrElse(context)
      kept = Some(first)
      Future(1)(first)
    }
    val firstRun = RunLoop.run(handle)

    val thrown = thrownBy(RunLoop.run(handle))

    assertEquals((firstRun, thrown.getClass.getName), (1, classOf[IllegalStateException].getName))
  }

  test("a task another thread gives after the run ended is refused on that thread") {
    var kept = Option.empty[ExecutionContext]
    RunLoop.run { context =>
      kept = Some(context)
      Future.unit
    }
    val refused = Promise[Throwable]()

    new Thread(() => refused.success(thrownBy(kept.get.execute(() => ())))).start()

    assertEquals(Await.result(refused.future, 5.seconds).getClass.getName, classOf[IllegalStateException].getName)
  }
}
