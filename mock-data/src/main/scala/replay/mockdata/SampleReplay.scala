package replay.mockdata

/** A replay of one handler from one image of the sample handler. */
private[mockdata] final case class SampleReplay(image: SampleImage, handler: SampleHandler)

private[mockdata] object SampleReplay:

  val all: List[SampleReplay] =
    for
      image <- SampleImage.values.toList
      handler <- SampleHandler.values.toList
    yield SampleReplay(image, handler)
