package replay.tool.database

import java.sql.{SQLException, SQLTransientException}

/** Errors of the database after which the same transaction may well succeed. */
object PassingFault:

  /** Connection lost, transaction rolled back by the server, out of resources, and the server shutting down. */
  private val classes = Set("08", "40", "53")

  /** Statement timeout, lock timeout, and a server that is stopping or not up yet. */
  private val states = Set("57014", "55P03", "57P01", "57P02", "57P03")

  def is(error: Throwable): Boolean = error match
    // The pool's own word that it had no connection to give.
    case _: SQLTransientException => true
    case refused: SQLException =>
      Option(refused.getSQLState).exists(state => classes(state.take(2)) || states(state))
    case _ => false
