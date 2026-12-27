package replay.kit

import scala.concurrent.{ExecutionContext, Future}

trait AsyncClient {
  def ask(question: Ask): Future[Told]
  def tell(told: Told): Future[Unit]
  def askTwice(question: Ask)(implicit context: ExecutionContext): Future[Told] =
    ask(question).flatMap(_ => ask(question))
}

trait PlainClient {
  def ask(question: Ask): Told
  def note(told: Told): Unit
  def pair(first: Ask, count: Int): Told
  def latest(): Told
  def size(question: Ask): Int
  def within(question: Ask)(implicit context: ExecutionContext): Told
  def send(unwritable: Unwritable): Told
  def shout(question: Ask): Told = Told(ask(question).text.toUpperCase)
  def refuse(question: Ask): Told = throw new Fixtures.NotJson(question.text)
}

trait FirstParent { def ask(question: Ask): Told }
trait SecondParent { def ask(question: Ask): Told }
trait TwoParentsClient extends FirstParent with SecondParent

trait WideClient { def ask(question: Ask): Any }
trait NarrowingClient extends WideClient { def ask(question: Ask): Told }

trait Named { def name: String }
trait NamedQuota { def name: String = "quota" }
trait ImplementedElsewhereClient extends Named with NamedQuota { def ask(question: Ask): Told }

abstract class NotAClient { def ask(question: Ask): Told }
trait FieldClient { val retries: Int = 3; def ask(question: Ask): Told }
trait CountingClient { def count(question: Ask): Future[Int] }
trait GenericClient { def get[A](question: Ask): A }
trait OverloadedClient { def ask(question: Ask): Told; def ask(told: Told): Told }
trait SymbolClient { def +(question: Ask): Told }
trait HexClient { def deadbeef(question: Ask): Told }
trait OptionClient { def find(question: Ask): Option[Told] }
trait LetterClient { def post(letter: Letter): Told }
trait AnyArgumentClient { def put(value: Any): Told }
trait GenericArgumentClient { def put[A](value: A): Told }
trait ByNameClient { def cached(question: Ask)(load: => Told): Told }
