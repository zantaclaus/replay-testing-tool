package replay.adapter;

import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * A statement about a known difference between the new code and production, on a path pattern.
 *
 * <p>The comparison names every difference by a path:
 *
 * <pre>
 *   state:/&lt;segments&gt;                               in the output
 *   call:&lt;service&gt;.&lt;operation&gt;:request/&lt;segments&gt;   in the request of a call
 *   call:&lt;service&gt;.&lt;operation&gt;                     a recorded call the new code no longer makes
 * </pre>
 *
 * <p>A pattern has the same three forms. A segment is a field name, {@code *} (exactly one segment)
 * or {@code **} (any number of segments, also none). {@code <service>} and {@code <operation>} are
 * a name or {@code *}. What a name is, {@link Name} says.
 *
 * <p>List indexes, ids and any other segment that is not a name are shown as {@code *} in every
 * path, so that one difference across many runs is one group. A pattern that named one would never
 * match and is refused: write <code>state:/lines/&#42;/total</code>, not
 * {@code state:/lines/0/total}, and <code>state:/member/&#42;</code> for a field
 * {@code address-line-1}.
 *
 * <p>Rules are made in two steps, so that none exists without saying whether it is approved and
 * why:
 *
 * <pre>
 *   Rule.ignore("call:*.*:request/traceId").approved("a trace id is generated per run")
 *   Rule.expected("state:/lines/&#42;/total").proposed("v2 rounds half-even, waiting for finance")
 * </pre>
 *
 * @param kind what the rule does with a difference
 * @param pattern the paths it applies to
 * @param approved whether it changes verdicts; a rule that is not approved is only counted
 * @param why the reason a reviewer reads in the report
 */
public record Rule(Kind kind, String pattern, boolean approved, String why) {

  /** What a rule does with the differences at its pattern. */
  public enum Kind {
    /** Drops every difference at or under the path, also when matching calls. */
    IGNORE,
    /** Compares presence only: a changed value or type is no difference. */
    PRESENCE,
    /** Hides the value: a changed value is no difference, also when matching calls. */
    MASK,
    /** Accepts the differences at the path as an Expected mismatch. */
    EXPECTED
  }

  private static final String NAME = "[A-Za-z_][A-Za-z0-9_-]{0,63}";
  private static final String NAME_OR_ANY = "(" + NAME + "|\\*)";
  private static final String SEGMENTS = "(/(" + NAME + "|\\*{1,2}))+";
  private static final Pattern PATTERN =
      Pattern.compile(
          "state:" + SEGMENTS + "|call:" + NAME_OR_ANY + "\\." + NAME_OR_ANY + "(:request" + SEGMENTS + ")?");

  private static final String FORMS =
      " (a pattern is state:/a/*/b, call:<service>.<operation>:request/a/*/b or"
          + " call:<service>.<operation>; a list index is written *)";

  /**
   * Checks the rule. Prefer the factories {@link #ignore}, {@link #presence}, {@link #mask} and
   * {@link #expected}.
   *
   * @throws InvalidRule when the kind is missing, the pattern is missing, not one of the three forms
   *     or names what is not a name, or the reason is missing or blank. Rules are constants, so this
   *     stops the image build and never a replay
   */
  public Rule {
    if (kind == null) {
      throw new InvalidRule(
          "a rule needs a kind: make it with Rule.ignore, Rule.presence, Rule.mask or Rule.expected");
    }
    if (pattern == null) {
      throw new InvalidRule("a rule needs a pattern" + FORMS);
    }
    if (!PATTERN.matcher(pattern).matches()) {
      throw new InvalidRule("not a rule pattern: " + pattern + FORMS);
    }
    Stream.of(pattern.split("[:/.]"))
        .filter(part -> !part.isEmpty() && !part.startsWith("*") && !Name.isName(part))
        .findFirst()
        .ifPresent(
            part -> {
              throw new InvalidRule(
                  "not a rule pattern: " + pattern + " (" + part + " looks like an id, which a path shows as *:"
                      + " write * in its place)");
            });
    if (why == null || why.isBlank()) {
      throw new InvalidRule(
          "the rule on " + pattern + " needs a reason: say why in approved(...) or proposed(...)");
    }
  }

  /**
   * Drops every difference at or under the path. Requests are also matched to recorded calls
   * without it. For values that are different in every run by design, such as a generated id.
   *
   * @param pattern the paths to ignore
   * @return a draft to approve or propose
   */
  public static Draft ignore(String pattern) {
    return new Draft(Kind.IGNORE, pattern);
  }

  /**
   * Compares presence only: the value or its JSON type may change, but the field may not appear or
   * disappear.
   *
   * @param pattern the paths to compare by presence
   * @return a draft to approve or propose
   */
  public static Draft presence(String pattern) {
    return new Draft(Kind.PRESENCE, pattern);
  }

  /**
   * Hides the value: a changed value is no difference, also when requests are matched to recorded
   * calls. A changed JSON type, a missing field and an added field still are differences.
   *
   * @param pattern the paths whose values to hide
   * @return a draft to approve or propose
   */
  public static Draft mask(String pattern) {
    return new Draft(Kind.MASK, pattern);
  }

  /**
   * Accepts the differences at the path. A run whose differences are all accepted by approved rules
   * is an Expected mismatch, not a Mismatch.
   *
   * @param pattern the paths where a difference is expected
   * @return a draft to approve or propose
   */
  public static Draft expected(String pattern) {
    return new Draft(Kind.EXPECTED, pattern);
  }

  /**
   * A rule that does not yet say whether it is approved.
   *
   * @param kind what the rule will do
   * @param pattern the paths it will apply to
   */
  public record Draft(Kind kind, String pattern) {

    /**
     * The rule, changing verdicts from now on.
     *
     * @param why who agreed to the difference, or why it is harmless
     * @return the approved rule
     */
    public Rule approved(String why) {
      return new Rule(kind, pattern, true, why);
    }

    /**
     * The rule, changing no verdict: the report counts the runs it would apply to, which shows what
     * approving it would do.
     *
     * @param why what the difference is and who has to agree
     * @return the proposed rule
     */
    public Rule proposed(String why) {
      return new Rule(kind, pattern, false, why);
    }
  }
}
