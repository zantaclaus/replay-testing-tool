package replay.imagebuild

import java.nio.file.Path

/** A folder of the handler's sources, and the path the image keeps it under in its sources layer. */
final case class SourceRoot(folder: Path, name: String)
