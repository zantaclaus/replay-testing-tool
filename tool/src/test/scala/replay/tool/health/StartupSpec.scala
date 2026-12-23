package replay.tool.health

import cats.effect.IO
import munit.CatsEffectSuite

class StartupSpec extends CatsEffectSuite:

  test("an instance has not started before its migrations are applied"):
    assertIO(Startup.create.flatMap(_.started), false)

  test("an instance has started once its migrations are applied"):
    assertIO(Startup.create.flatMap(startup => startup.after(IO.unit) *> startup.started), true)

  test("an instance whose migration fails has not started"):
    val failing = IO.raiseError[Unit](new IllegalStateException)

    assertIO(Startup.create.flatMap(startup => startup.after(failing).attempt *> startup.started), false)
