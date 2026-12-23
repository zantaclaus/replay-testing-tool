package replay.engine.image

import io.circe.Codec
import replay.domain.FixedWord

/** What is wrong with an image's adapters. Reported as the word and the adapter's class name. */
enum AdapterFault(val word: String):
  case UnreadableImage extends AdapterFault("unreadable image")

  /** No adapter is registered, or none for the handler asked for. */
  case NoAdapter extends AdapterFault("no adapter")

  /** The class is missing, is not an adapter, or threw when it was made or asked about itself. */
  case AdapterNotLoaded extends AdapterFault("adapter not loaded")
  case NoPublicConstructor extends AdapterFault("no public no-argument constructor")
  case DuplicateHandler extends AdapterFault("duplicate handler name")
  case InvalidRulePattern extends AdapterFault("invalid rule pattern")

  /** The scope includes nothing, or holds an entry the JaCoCo agent cannot be given. */
  case UnusableCoverageScope extends AdapterFault("unusable coverage scope")
  case ScopeMatchesNoClass extends AdapterFault("coverage scope matches no class")

object AdapterFault:
  given Codec[AdapterFault] = FixedWord.codec(values)(_.word)
