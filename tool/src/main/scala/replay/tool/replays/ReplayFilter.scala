package replay.tool.replays

import replay.tool.vocabulary.ReplayStatus

/** Which replays the list shows. A filter left out lets every replay through.
  *
  * @param handler
  *   the handler's whole name
  * @param q
  *   the start of an id or of a commit, or any part of a handler's name; case does not matter
  */
final case class ReplayFilter(
    status: Option[ReplayStatus] = None,
    handler: Option[String] = None,
    q: Option[String] = None
)
