package replay.adapter;

/**
 * A {@link Rule} that cannot be one: a pattern of another form, or no kind, pattern or reason. A
 * class of its own, because the image build names what an adapter threw by its class. The message
 * says what to write.
 */
public final class InvalidRule extends IllegalArgumentException {

  private static final long serialVersionUID = 1L;

  InvalidRule(String message) {
    super(message);
  }
}
