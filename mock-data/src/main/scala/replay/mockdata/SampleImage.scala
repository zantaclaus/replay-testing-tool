package replay.mockdata

import replay.domain.RulePattern

/** The images of the sample handler a replay can run, by tag. */
private[mockdata] enum SampleImage(val tag: String):
  case V1 extends SampleImage("v1")
  case V2 extends SampleImage("v2")
  case V2Approved extends SampleImage("v2-approved")

  /** The planted changes its code has. */
  def changes: Set[PlantedChange] = this match
    case V1 => Set.empty
    case V2 | V2Approved => PlantedChange.values.toSet

  /** The patterns of its approved `expected` rules, as its `AllocateOrderRules` lists them. */
  def expected: Set[RulePattern] = this match
    case V1 => Set.empty
    case V2 => SampleImage.rename
    case V2Approved => SampleImage.rename + SampleImage.total

private[mockdata] object SampleImage:
  private val rename = Set(pattern("state:/lines/*/warehouse"), pattern("state:/lines/*/warehouseId"))
  private val total = pattern("state:/lines/*/total")

  private def pattern(text: String): RulePattern = RulePattern.parse(text).get
