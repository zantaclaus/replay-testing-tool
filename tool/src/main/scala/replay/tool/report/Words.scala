package replay.tool.report

import io.circe.derivation.Configuration

private[report] object Words:

  /** A closed set of shapes is written as an object whose `discriminator` holds the shape's name in plain words:
    * `NotMeasured` is `"not measured"`.
    */
  def configuration(discriminator: String): Configuration =
    Configuration.default
      .withDiscriminator(discriminator)
      .withTransformConstructorNames(_.replaceAll("(?<=[a-z])(?=[A-Z])", " ").toLowerCase)
