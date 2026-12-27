package replay.tool.images

import munit.FunSuite
import replay.tool.images.ImageFailure.*

class ImageFailureSpec extends FunSuite:

  private val mayPassLater = List(
    RegistryFailed(RegistryFault.Unreachable("java.net.ConnectException")),
    RegistryFailed(RegistryFault.Status(408)),
    RegistryFailed(RegistryFault.Status(429)),
    RegistryFailed(RegistryFault.Status(500)),
    RegistryFailed(RegistryFault.Status(503)),
    RegistryFailed(RegistryFault.LayerUnreadable("java.io.IOException")),
    RegistryFailed(RegistryFault.NotStored("java.io.IOException")),
    RegistryFailed(RegistryFault.FolderUnreadable)
  )

  private val staysThatWay = List(
    UnknownImage,
    AmbiguousCommit,
    NotAReplayImage,
    RegistryFailed(RegistryFault.Status(401)),
    RegistryFailed(RegistryFault.Malformed),
    RegistryFailed(RegistryFault.DigestMismatch),
    RegistryFailed(RegistryFault.TooLarge),
    RegistryFailed(RegistryFault.UnsafeEntry)
  )

  for failure <- mayPassLater do
    test(s"$failure may pass when the image is asked for again"):
      assert(failure.retryable)

  for failure <- staysThatWay do
    test(s"$failure does not pass by asking again"):
      assert(!failure.retryable)
