package replay.registryauth

import munit.FunSuite

import java.net.URI

class OriginSpec extends FunSuite:

  private val registry = Origin.of(URI.create("https://registry.example.com"))

  for same <- List(
      "https://registry.example.com/v2/replay/orders/blobs/uploads/7?state=a",
      "https://registry.example.com:443/v2/",
      "HTTPS://Registry.Example.com/v2/"
    )
  do
    test(s"$same is at the registry"):
      assertEquals(Origin.of(URI.create(same)), registry)

  for other <- List(
      "https://blobs.example.com/v2/",
      "https://registry.example.com.evil.test/v2/",
      "https://registry.example.com:8443/v2/",
      "http://registry.example.com/v2/",
      "/v2/"
    )
  do
    test(s"$other is somewhere else"):
      assertNotEquals(Origin.of(URI.create(other)), registry)
