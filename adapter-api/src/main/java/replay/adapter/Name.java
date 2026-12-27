package replay.adapter;

import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The shape of a name the tool stores and shows: a service, an operation, a field.
 *
 * <p>A name is a letter or underscore, then up to 63 letters, digits, underscores or hyphens. None
 * of its hyphen-separated parts starts with a digit or is eight or more hex digits: such a part
 * looks like an id, which is a recorded value. {@code stock-release}, {@code lookupV2} and
 * {@code address_line_1} are names; {@code order-2026}, {@code address-line-1}, {@code charge-3ds}
 * and {@code deadbeef} are not.
 */
public final class Name {

  private static final Pattern SHAPE = Pattern.compile("[A-Za-z_][A-Za-z0-9_-]{0,63}");
  private static final Pattern PART_OF_AN_ID = Pattern.compile("[0-9].*|[0-9A-Fa-f]{8,}");

  private Name() {}

  /**
   * Whether the tool takes this text for a name.
   *
   * @param text a service, an operation or a field
   * @return false also when a part of the text looks like an id
   */
  public static boolean isName(String text) {
    return SHAPE.matcher(text).matches()
        && Stream.of(text.split("-")).noneMatch(part -> PART_OF_AN_ID.matcher(part).matches());
  }
}
