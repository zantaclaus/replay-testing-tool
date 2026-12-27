package replay.tool.images

import cats.effect.IO
import org.http4s.Response

/** Reads the answers that are held in memory whole: a manifest, a page of tags, a token. */
private[images] object SmallBody:

  /** Far more than any of them takes, and the largest manifest a registry has to accept. */
  val Limit: Int = 4 * 1024 * 1024

  /** None when the answer is larger. No more of it is read than shows that. */
  def of(answer: Response[IO]): IO[Option[Array[Byte]]] =
    answer.body.take(Limit + 1L).compile.to(Array).map(body => Option.when(body.length <= Limit)(body))
