package replay.adapter;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The code under test: the classes coverage is measured for.
 *
 * <p>Both lists hold class-name patterns as the JaCoCo agent reads them: a fully qualified name
 * where {@code *} stands for any characters and {@code ?} for one, for example
 * {@code com.example.allocation.*}. Most adapters never build one: the default scope of
 * {@link ReplayAdapter#coverage()} is the adapter's own package.
 *
 * <pre>{@code
 * CoverageScope.packages("com.example.allocation", "com.example.pricing")
 *     .withClasses("com.example.shared.Money")
 *     .excluding("com.example.allocation.generated.*")
 * }</pre>
 *
 * @param includes the classes to measure; at least one pattern
 * @param excludes the classes to leave out of those
 */
public record CoverageScope(List<String> includes, List<String> excludes) {

  private static final Pattern ENTRY = Pattern.compile("[A-Za-z0-9_.$*?]+");

  /**
   * Checks the scope.
   *
   * @throws IllegalArgumentException when there is no include, or a pattern holds a character other
   *     than letters, digits, {@code _}, {@code .}, {@code $}, {@code *} and {@code ?}
   */
  public CoverageScope {
    includes = List.copyOf(includes);
    excludes = List.copyOf(excludes);
    if (includes.isEmpty()) {
      throw new IllegalArgumentException("a coverage scope includes at least one pattern");
    }
    Stream.concat(includes.stream(), excludes.stream())
        .filter(entry -> !ENTRY.matcher(entry).matches())
        .findFirst()
        .ifPresent(
            entry -> {
              throw new IllegalArgumentException("not a class-name pattern: " + entry);
            });
  }

  /**
   * The package of a class and its sub-packages.
   *
   * @param type a class in the package to measure
   * @return the scope
   */
  public static CoverageScope packageOf(Class<?> type) {
    return packages(type.getPackageName());
  }

  /**
   * The named packages and their sub-packages.
   *
   * @param names package names, for example {@code "com.example.allocation"}
   * @return the scope
   */
  public static CoverageScope packages(String... names) {
    return new CoverageScope(Stream.of(names).map(name -> name + ".*").toList(), List.of());
  }

  /**
   * This scope and also the named classes.
   *
   * @param classNames fully qualified class names, for example {@code "com.example.shared.Money"}
   * @return the wider scope
   */
  public CoverageScope withClasses(String... classNames) {
    return new CoverageScope(concat(includes, classNames), excludes);
  }

  /**
   * This scope without the classes the patterns match.
   *
   * @param patterns class-name patterns, for example {@code "com.example.allocation.generated.*"}
   * @return the narrower scope
   */
  public CoverageScope excluding(String... patterns) {
    return new CoverageScope(includes, concat(excludes, patterns));
  }

  private static List<String> concat(List<String> existing, String... added) {
    return Stream.concat(existing.stream(), Stream.of(added)).toList();
  }
}
