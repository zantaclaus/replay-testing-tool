package replay.tool.images

import replay.domain.PullRequest

/** What an engineer may write to name an image. Only a pin names the same image for ever. */
enum ImageReference:

  /** The first 8 to 40 characters of the commit an image was built from, in lower case. */
  case CommitPrefix(hex: String)

  /** The tag of a pull request, which moves with every push to it. */
  case Tag(pullRequest: PullRequest)

  case Pinned(pin: ImagePin)

object ImageReference:

  private val commitPrefix = "[0-9a-fA-F]{8,40}".r

  def parse(text: String): Option[ImageReference] = text match
    case commitPrefix() => Some(CommitPrefix(text.toLowerCase))
    case _ => PullRequest.ofTag(text).map(Tag(_)).orElse(ImagePin.parse(text).map(Pinned(_)))
