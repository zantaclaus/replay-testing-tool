package replay.adapter;

/**
 * The version of this contract. Handler code never needs it.
 *
 * <p>The contract only ever gains default methods and static factories, and the version goes up by
 * one each time it does. An image records the version it was compiled against, and a tool refuses
 * an image whose version is higher than its own.
 *
 * <p>The same number is in the resource {@value #VERSION_RESOURCE} as {@code version=<number>}, for
 * a build step that has the jar but must not load its classes.
 */
public final class AdapterApi {

  /** The version of the contract in this jar. */
  public static final int VERSION = 1;

  /** The class-path resource that states {@link #VERSION} as a property named {@code version}. */
  public static final String VERSION_RESOURCE = "META-INF/replay-adapter-api.properties";

  private AdapterApi() {}
}
