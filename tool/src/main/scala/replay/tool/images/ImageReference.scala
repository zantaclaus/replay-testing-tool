package replay.tool.images

/** What an engineer may write to name an image. Only a pin names the same image for ever. */
enum ImageReference:

  /** The first 8 to 40 characters of the commit an image was built from, in lower case. */
  case CommitPrefix(hex: String)

  /** The `PR-<n>` tag, which moves with every push to the pull request. */
  case PullRequest(number: Int)

  case Pinned(pin: ImagePin)

object ImageReference:

  private val commitPrefix = "[0-9a-fA-F]{8,40}".r
  private val pullRequest = "PR-([1-9][0-9]{0,8})".r

  def parse(text: String): Option[ImageReference] = text match
    case commitPrefix() => Some(CommitPrefix(text.toLowerCase))
    case pullRequest(number) => Some(PullRequest(number.toInt))
    case _ => ImagePin.parse(text).map(Pinned(_))

  extension (reference: PullRequest) def tag: String = s"PR-${reference.number}"

  private[images] def pullRequestOf(tag: String): Option[PullRequest] = tag match
    case pullRequest(number) => Some(PullRequest(number.toInt))
    case _ => None
