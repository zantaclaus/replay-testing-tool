package replay.domain

/** The number of the pull request an image was built for. The image is pushed under its tag, `PR-<number>`, which moves
  * with every push to the pull request.
  */
final case class PullRequest private (number: Int):
  def tag: String = s"PR-$number"

object PullRequest:

  private val number = "[1-9][0-9]{0,8}".r

  def parse(text: String): Option[PullRequest] = Option.when(number.matches(text))(PullRequest(text.toInt))

  def ofTag(tag: String): Option[PullRequest] = tag match
    case s"PR-$number" => parse(number)
    case _ => None
