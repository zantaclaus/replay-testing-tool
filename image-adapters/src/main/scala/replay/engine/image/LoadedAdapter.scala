package replay.engine.image

import replay.adapter.ReplayAdapter
import replay.domain.Description

/** An adapter class that can be used: what it says about itself, and how to make an instance for a lane.
  *
  * @param make
  *   runs the adapter's constructor, which is the image's code and may throw anything
  */
private[engine] final case class LoadedAdapter(
    className: String,
    description: Description,
    loader: ClassLoader,
    make: () => ReplayAdapter[?]
)
