package replay.kit

import replay.adapter.{CoverageScope, Rule}

/** What an adapter says about its handler, in the words of the contract. The kit checks none of it; the image build
  * does.
  *
  * @param handler
  *   the handler's name as the pages show it, unique within an image
  * @param states
  *   the recorded final states the handler knows; a run recorded in any other state is out of scope
  * @param rules
  *   the known differences between the new code and production
  * @param taskTypes
  *   the recorded task types that belong to the handler; none for the contract's default, the one named like the
  *   handler
  * @param coverage
  *   the code coverage is measured for; none for the contract's default, the adapter's own package
  */
final case class Description(
    handler: String,
    states: Set[String],
    rules: Seq[Rule] = Nil,
    taskTypes: Option[Set[String]] = None,
    coverage: Option[CoverageScope] = None
)
