package replay.tool.api

import cats.effect.IO
import org.http4s.{HttpApp, Method, Request}
import org.typelevel.ci.*

import java.util.Locale

/** Keeps the pages of other sites from starting and stopping replays through the browser of someone who can reach the
  * tool. A browser sends such a POST without asking the tool first, and says on it which site it comes from.
  */
private[api] object CrossSite:

  /** Every change is a POST. A POST that says nothing of a site comes from no browser, and is let through. */
  def refused(app: HttpApp[IO]): HttpApp[IO] = HttpApp: request =>
    if request.method == Method.POST && isFromAnotherSite(request) then Answers.failed(ErrorWord.CrossSiteRequest)
    else app.run(request)

  /** A browser leaves `Sec-Fetch-Site` out when the tool is reached over plain HTTP, and still sends `Origin`. */
  private def isFromAnotherSite(request: Request[IO]): Boolean =
    def sent(name: CIString) = request.headers.get(name).map(_.head.value.toLowerCase(Locale.ROOT))
    sent(ci"Sec-Fetch-Site") match
      case Some(site) => site != "same-origin" && site != "none"
      case None => sent(ci"Origin").exists(origin => !sent(ci"Host").contains(origin.replaceFirst("^https?://", "")))
