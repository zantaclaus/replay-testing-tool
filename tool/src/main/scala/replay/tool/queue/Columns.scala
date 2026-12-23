package replay.tool.queue

import doobie.Meta
import replay.domain.Hour

private[queue] object Columns:

  given Meta[Hour] = Meta[String].tiemap(text => Hour.parse(text).toRight("not an hour"))(_.text)
