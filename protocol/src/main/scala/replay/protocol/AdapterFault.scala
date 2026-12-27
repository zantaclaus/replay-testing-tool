package replay.protocol

import io.circe.Codec
import replay.domain.FixedWord

/** What is wrong with an image's adapters. Reported as the word and the adapter's class name; see [[DescribeFailure]].
  */
enum AdapterFault(val word: String):
  case UnreadableImage extends AdapterFault("unreadable image")

  /** No adapter is registered, or none for the handler asked for. */
  case NoAdapter extends AdapterFault("no adapter")

  /** Nothing on the class path of an image build states the version of the contract the handlers were built against. */
  case NoContract extends AdapterFault("no replay-adapter-api jar on the class path")

  /** The registered class is not on the class path. */
  case AdapterClassNotFound extends AdapterFault("adapter class not found")
  case NotAnAdapter extends AdapterFault("not a ReplayAdapter")

  /** The class threw when it was loaded, made or asked about itself. A class it needs that is missing shows here. */
  case AdapterThrew extends AdapterFault("adapter threw")
  case NoPublicConstructor extends AdapterFault("no public no-argument constructor")

  /** The handler's name is not a letter or underscore, then up to 63 letters, digits, underscores or hyphens. */
  case InvalidHandlerName extends AdapterFault("invalid handler name")
  case DuplicateHandler extends AdapterFault("duplicate handler name")
  case InvalidRulePattern extends AdapterFault("invalid rule pattern")

  /** The scope includes nothing, or holds an entry the JaCoCo agent cannot be given. */
  case UnusableCoverageScope extends AdapterFault("unusable coverage scope")
  case ScopeMatchesNoClass extends AdapterFault("coverage scope matches no class")

object AdapterFault:
  given Codec[AdapterFault] = FixedWord.codec(values)(_.word)
