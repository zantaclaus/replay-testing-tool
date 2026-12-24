package replay.tool.database

import doobie.implicits.*

/** A suite whose every test starts with no replay and no instance. */
trait EmptyDatabase extends PostgresSuite:

  override def beforeEach(context: BeforeEach): Unit =
    super.beforeEach(context)
    sql"TRUNCATE replay, instance CASCADE".update.run.transact(transactor).void.unsafeRunSync()
