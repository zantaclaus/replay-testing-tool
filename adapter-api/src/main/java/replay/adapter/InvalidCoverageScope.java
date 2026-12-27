package replay.adapter;

/**
 * A {@link CoverageScope} that cannot be one: it includes nothing, or holds an entry that is no
 * class-name pattern. A class of its own, because the image build names what an adapter threw by
 * its class.
 */
public final class InvalidCoverageScope extends IllegalArgumentException {

  private static final long serialVersionUID = 1L;

  InvalidCoverageScope(String message) {
    super(message);
  }
}
