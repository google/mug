/*****************************************************************************
 * ------------------------------------------------------------------------- *
 * Licensed under the Apache License, Version 2.0 (the "License");           *
 * you may not use this file except in compliance with the License.          *
 * You may obtain a copy of the License at                                   *
 *                                                                           *
 * http://www.apache.org/licenses/LICENSE-2.0                                *
 *                                                                           *
 * Unless required by applicable law or agreed to in writing, software       *
 * distributed under the License is distributed on an "AS IS" BASIS,         *
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  *
 * See the License for the specific language governing permissions and       *
 * limitations under the License.                                            *
 *****************************************************************************/
package com.google.common.labs.regex;

import static com.google.common.labs.regex.InternalUtils.checkArgument;
import static com.google.mu.util.CharPredicate.range;
import static com.google.mu.util.stream.BiStream.adjacentPairsFrom;
import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.collectingAndThen;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toUnmodifiableList;
import static java.util.stream.Collectors.toUnmodifiableSet;

import com.google.common.labs.parse.Parser;
import com.google.mu.annotations.ImmutableInstance;
import com.google.mu.annotations.ParametersMustMatchByName;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collector;
import java.util.stream.Stream;

/**
 * Defines the Abstract Syntax Tree (AST) for a regular expression.
 *
 * <p>This AST is used to represent parsed regular expressions, as a basis to enable static analysis
 * of regexes.
 */
public sealed interface RegexPattern {

  /**
   * Common metadata shared by all regex patterns.
   *
   * @param minSize the minimum match size of this pattern in UTF-16 code units (chars).
   *     Particularly, optional patterns like {@code .?}, {@code .*}, {@code c*}, <code>foo{,2}
   *     </code> will return 0.
   * @param maxSize the maximum match size of this pattern in UTF-16 code units (chars), or {@link
   *     Integer#MAX_VALUE} if it can match infinitely long strings (e.g. {@code .*}, {@code \d+},
   *     <code>foo{1,}</code> etc).
   * @since 10.9
   */
  record Metadata(int minSize, int maxSize) {
    @ParametersMustMatchByName
    public Metadata {
      checkArgument(minSize >= 0, "minSize cannot be negative: %s", minSize);
      checkArgument(
          maxSize >= minSize, "maxSize (%s) cannot be less than minSize (%s)", maxSize, minSize);
    }
  }

  /**
   * Returns this pattern's metadata that may be useful for static analysis.
   *
   * @since 10.9
   */
  Metadata metadata();

  /** Returns a {@link Sequence} of the given elements. */
  static Sequence sequence(RegexPattern... elements) {
    return new Sequence(List.of(elements));
  }

  /**
   * A collector that collects the input {@code RegexPattern} as a sequence. Nested sequences are
   * flattened and adjacent literals are concatenated as a single literal.
   */
  static Collector<RegexPattern, ?, RegexPattern> inSequence() {
    class Builder {
      private final List<RegexPattern> elements = new ArrayList<>();
      private RegexPattern top;

      void add(RegexPattern pattern) {
        if (pattern instanceof Literal literal && top instanceof Literal prev) {
          top = new Literal(prev.value() + literal.value());
          elements.set(elements.size() - 1, top);
        } else if (pattern instanceof Sequence seq) {
          seq.elements().forEach(this::add);
        } else {
          top = pattern;
          elements.add(pattern);
        }
      }

      Builder addAll(Builder that) {
        that.elements.forEach(this::add);
        return this;
      }

      RegexPattern build() {
        return elements.size() == 1 ? elements.get(0) : new Sequence(elements);
      }
    }
    return Collector.of(Builder::new, Builder::add, Builder::addAll, Builder::build);
  }

  /** Returns an {@link Alternation} of the given alternatives. */
  static Alternation alternation(RegexPattern... alternatives) {
    return new Alternation(List.of(alternatives));
  }

  /** A collector that collects the input {@code RegexPattern} as an alternation. */
  static Collector<RegexPattern, ?, RegexPattern> asAlternation() {
    return collectingAndThen(
        toUnmodifiableList(), list -> list.size() == 1 ? list.get(0) : new Alternation(list));
  }

  /** Returns a {@link CharacterSet} of the given elements. */
  static CharacterSet.AnyOf anyOf(CharSetElement... elements) {
    return anyOf(List.of(elements));
  }

  /** Returns a {@link CharacterSet} of the given elements. */
  static CharacterSet.AnyOf anyOf(Collection<? extends CharSetElement> elements) {
    return new CharacterSet.AnyOf(List.copyOf(elements));
  }

  /** Returns a negated {@link CharacterSet} of the given elements. */
  static CharacterSet.NoneOf noneOf(CharSetElement... elements) {
    return noneOf(List.of(elements));
  }

  /** Returns a negated {@link CharacterSet} of the given elements. */
  static CharacterSet.NoneOf noneOf(Collection<? extends CharSetElement> elements) {
    return new CharacterSet.NoneOf(List.copyOf(elements));
  }

  /** Returns a character set intersection of the given character sets. */
  static CharacterSet.Intersection intersection(CharacterSet... operands) {
    return intersection(List.of(operands));
  }

  /** Returns a character set intersection of the given character sets. */
  static CharacterSet.Intersection intersection(Collection<? extends CharacterSet> operands) {
    return new CharacterSet.Intersection(List.copyOf(operands));
  }

  /** A collector that collects the input {@code CharacterSet} as an intersection. */
  static Collector<CharacterSet, ?, CharacterSet> asIntersection() {
    return collectingAndThen(
        toUnmodifiableList(),
        list -> list.size() == 1 ? list.get(0) : new CharacterSet.Intersection(list));
  }

  /**
   * Returns a pattern that matches {@code this} only if it is preceded by {@code prefix}.
   * Equivalent to {@code (?<=prefix)this}.
   */
  default RegexPattern precededBy(RegexPattern prefix) {
    return sequence(new Lookaround.Lookbehind(prefix), this);
  }

  /**
   * Returns a pattern that matches {@code this} only if it is followed by {@code suffix}.
   * Equivalent to {@code this(?=suffix)}.
   */
  default RegexPattern followedBy(RegexPattern suffix) {
    return sequence(this, new Lookaround.Lookahead(suffix));
  }

  /**
   * Returns a pattern that matches {@code this} only if it is NOT preceded by {@code prefix}.
   * Equivalent to {@code (?<!prefix)this}.
   */
  default RegexPattern notPrecededBy(RegexPattern prefix) {
    return sequence(new Lookaround.NegativeLookbehind(prefix), this);
  }

  /**
   * Returns a pattern that matches {@code this} only if it is NOT followed by {@code suffix}.
   * Equivalent to {@code this(?!suffix)}.
   */
  default RegexPattern notFollowedBy(RegexPattern suffix) {
    return sequence(this, new Lookaround.NegativeLookahead(suffix));
  }

  /** Represents a sequence of regex patterns that must match consecutively. */
  record Sequence(List<RegexPattern> elements) implements RegexPattern {
    public Sequence {
      elements = flatten(elements);
      checkArgument(elements.size() > 0, "elements cannot be empty");
    }

    private static List<RegexPattern> flatten(List<RegexPattern> elements) {
      if (!hasNestedSequence(elements)) {
        return List.copyOf(elements);
      }
      // A nested sequence was flattened by its own constructor, so one level suffices.
      return elements.stream()
          .flatMap(e -> e instanceof Sequence seq ? seq.elements().stream() : Stream.of(e))
          .collect(toUnmodifiableList());
    }

    // a plain loop: this runs for every sequence the parser builds, and a stream costs more than
    // the two or three elements it usually inspects
    private static boolean hasNestedSequence(List<RegexPattern> elements) {
      for (RegexPattern element : elements) {
        if (element instanceof Sequence) {
          return true;
        }
      }
      return false;
    }

    @Override public Metadata metadata() {
      return elements.stream()
          .map(RegexPattern::metadata)
          .reduce((a, b) -> new Metadata(
              SafeMath.saturatedAdd(a.minSize(), b.minSize()),
              SafeMath.saturatedAdd(a.maxSize(), b.maxSize())))
          .orElseThrow();
    }

    @Override public String toString() {
      int last = elements.size() - 1;
      // Java scopes a directive's flags to the end of the enclosing group, so an alternation that
      // ends the sequence behind nothing but modifier directives needs no parentheses: `(?i)a|b`,
      // which is the shape a leading `(?i)` with a top-level `|` parses to.
      if (elements.get(last) instanceof Alternation
          && elements.subList(0, last).stream().allMatch(ModifierDirective.class::isInstance)) {
        return elements.stream().map(Object::toString).collect(joining());
      }
      return grouped(elements.get(0))
          + adjacentPairsFrom(elements).mapToObj(Sequence::render).collect(joining());
    }

    /** `|` binds loosest, so a nested alternation is grouped to stay one element. */
    private static String grouped(RegexPattern element) {
      return element instanceof Alternation ? "(?:" + element + ")" : element.toString();
    }

    /** `\1` followed by `0` must not render as `\10`, which reads back as group 10. */
    private static String render(RegexPattern previous, RegexPattern element) {
      String rendered = grouped(element);
      return previous instanceof Backreference.Numbered && range('0', '9').isPrefixOf(rendered)
          ? "\\x3" + rendered
          : rendered;
    }
  }

  /** Represents a choice between multiple alternative regex patterns. */
  record Alternation(List<RegexPattern> alternatives) implements RegexPattern {
    public Alternation {
      alternatives = List.copyOf(alternatives);
      checkArgument(alternatives.size() > 0, "alternatives cannot be empty");
    }

    @Override public Metadata metadata() {
      return alternatives.stream()
          .map(RegexPattern::metadata)
          .reduce((a, b) ->
              new Metadata(Math.min(a.minSize(), b.minSize()), Math.max(a.maxSize(), b.maxSize())))
          .orElseThrow();
    }

    @Override public String toString() {
      return alternatives.stream().map(Object::toString).collect(joining("|"));
    }
  }

  /** Represents a regex pattern that is modified by a quantifier. */
  record Quantified(RegexPattern element, Quantifier quantifier) implements RegexPattern {
    @Override public Metadata metadata() {
      Metadata elementMetadata = element.metadata();
      int elementMin = elementMetadata.minSize();
      int minSize =
          elementMin == 0
              ? 0
              : switch (quantifier) {
                case AtLeast atLeast -> SafeMath.saturatedMultiply(elementMin, atLeast.min());
                case AtMost atMost -> 0;
                case Limited limited -> SafeMath.saturatedMultiply(elementMin, limited.min());
              };
      int elementMax = elementMetadata.maxSize();
      int maxSize =
          elementMax == 0
              ? 0
              : switch (quantifier) {
                case AtLeast atLeast -> Integer.MAX_VALUE;
                case AtMost atMost -> SafeMath.saturatedMultiply(elementMax, atMost.max());
                case Limited limited -> SafeMath.saturatedMultiply(elementMax, limited.max());
              };
      return new Metadata(minSize, maxSize);
    }

    @Override public String toString() {
      return element instanceof Sequence || element instanceof Alternation
              || element instanceof Quantified
              // a quantifier binds to the last code point, which can be a surrogate pair
              || (element instanceof Literal lit && !isSingleCodePoint(lit.value()))
          ? "(?:" + element + ")" + quantifier
          : element.toString() + quantifier;
    }

    private static boolean isSingleCodePoint(String value) {
      return value.codePointCount(0, value.length()) == 1;
    }
  }

  /** Base interface for all quantifier types. */
  sealed interface Quantifier extends UnaryOperator<RegexPattern> {
    boolean isReluctant();
    boolean isPossessive();
    Quantifier reluctant();
    Quantifier possessive();

    /**
     * Returns the minimum number of repetitions matched by this quantifier.
     *
     * @since 10.9
     */
    int min();

    /**
     * Returns the maximum number of repetitions matched by this quantifier, or {@link
     * Integer#MAX_VALUE} if unbounded.
     *
     * @since 10.9
     */
    int max();

    @Override default Quantified apply(RegexPattern pattern) {
      return new Quantified(pattern, this);
    }

    static AtLeast atLeast(int n) {
      checkArgument(n >= 0, "min must be non-negative");
      return new AtLeast(n, false, false);
    }

    static AtMost atMost(int n) {
      checkArgument(n >= 0, "max must be non-negative");
      return new AtMost(n, false, false);
    }

    static AtLeast repeated() {
      return new AtLeast(0, false, false);
    }

    static Quantifier repeated(int times) {
      return repeated(times, times);
    }

    static Quantifier repeated(int min, int max) {
      checkArgument(min >= 0, "min must be non-negative");
      checkArgument(max >= min, "max must be at least min");
      // Unbounded first: {0,} is `*`, not {0,Integer.MAX_VALUE}. But `{n}` is an exact count even
      // when n happens to be Integer.MAX_VALUE, so the sentinel only applies above the min.
      if (max == Integer.MAX_VALUE && max > min) {
        return atLeast(min);
      }
      if (min == 0) {
        return atMost(max);
      }
      return new Limited(min, max, false, false);
    }
  }

  /** Represents a quantifier with a minimum bound, like {@code {min,}}, {@code *}, or {@code +}. */
  record AtLeast(int min, boolean isReluctant, boolean isPossessive) implements Quantifier {
    public AtLeast {
      checkArgument(min >= 0, "min must be non-negative");
      checkArgument(!(isReluctant && isPossessive), "cannot be both reluctant and possessive");
    }

    @Override public AtLeast reluctant() {
      return new AtLeast(min, true, false);
    }

    @Override public AtLeast possessive() {
      return new AtLeast(min, false, true);
    }

    @Override public int max() {
      return Integer.MAX_VALUE;
    }

    @Override public String toString() {
      StringBuilder builder =
          new StringBuilder((min == 0) ? "*" : (min == 1) ? "+" : "{" + min + ",}");
      if (isReluctant) {
        builder.append('?');
      }
      if (isPossessive) {
        builder.append('+');
      }
      return builder.toString();
    }
  }

  /**
   * Represents a quantifier with a maximum bound and a minimum of 0, like {@code {0,max}} or {@code
   * ?}.
   */
  record AtMost(int max, boolean isReluctant, boolean isPossessive) implements Quantifier {
    public AtMost {
      checkArgument(max >= 0, "max must be non-negative");
      checkArgument(!(isReluctant && isPossessive), "cannot be both reluctant and possessive");
    }

    @Override public AtMost reluctant() {
      return new AtMost(max, true, false);
    }

    @Override public AtMost possessive() {
      return new AtMost(max, false, true);
    }

    @Override public int min() {
      return 0;
    }

    @Override public String toString() {
      StringBuilder builder = new StringBuilder((max == 1) ? "?" : "{0," + max + "}");
      if (isReluctant) {
        builder.append('?');
      }
      if (isPossessive) {
        builder.append('+');
      }
      return builder.toString();
    }
  }

  /**
   * Represents a quantifier with both minimum and maximum bounds, like {@code {n}} or {@code
   * {min,max}}.
   */
  record Limited(int min, int max, boolean isReluctant, boolean isPossessive)
      implements Quantifier {
    public Limited {
      checkArgument(min >= 0, "min must be non-negative");
      checkArgument(max >= min, "max must be at least min");
      checkArgument(!(isReluctant && isPossessive), "cannot be both reluctant and possessive");
    }

    @Override public Limited reluctant() {
      return new Limited(min, max, true, false);
    }

    @Override public Limited possessive() {
      return new Limited(min, max, false, true);
    }

    @Override public String toString() {
      StringBuilder builder =
          new StringBuilder((min == max) ? "{" + min + "}" : "{" + min + "," + max + "}");
      if (isReluctant) {
        builder.append('?');
      }
      if (isPossessive) {
        builder.append('+');
      }
      return builder.toString();
    }
  }

  /**
   * Regex modifiers corresponding to {@link Pattern} flags (most of which can also be enabled or
   * disabled inline via {@code (?...)}).
   */
  enum ModifierFlag {
    /** Enables case-insensitive matching ({@code i}). */
    CASE_INSENSITIVE("i", Pattern.CASE_INSENSITIVE),
    /**
     * Enables Unix lines mode ({@code d}), where only {@code '\n'} is recognized as a line
     * terminator.
     */
    UNIX_LINES("d", Pattern.UNIX_LINES),
    /**
     * Enables multiline mode ({@code m}), where {@code ^} and {@code $} match at the beginning and
     * end of each line.
     */
    MULTILINE("m", Pattern.MULTILINE),
    /**
     * Enables dotall mode ({@code s}), where {@code .} matches any character including line
     * terminators.
     */
    DOTALL("s", Pattern.DOTALL),
    /** Enables Unicode-aware case folding ({@code u}). */
    UNICODE_CASE("u", Pattern.UNICODE_CASE),
    /** Permits comments and ignores unescaped whitespace in the pattern ({@code x}). */
    COMMENTS("x", Pattern.COMMENTS),
    /**
     * Enables Unicode character class support ({@code U}); also implies {@link #UNICODE_CASE}.
     */
    UNICODE_CHARACTER_CLASS("U", Pattern.UNICODE_CHARACTER_CLASS),
    /**
     * Enables canonical equivalence matching ({@code c}, corresponding to {@link Pattern#CANON_EQ};
     * note that {@link Pattern} itself has no inline flag syntax for {@code CANON_EQ}).
     */
    CANONICAL_EQUIVALENCE("c", Pattern.CANON_EQ);

    private final String shortName;
    private final int flag;

    ModifierFlag(String shortName, int flag) {
      this.shortName = shortName;
      this.flag = flag;
    }

    /** The modifiers enabled by {@code flags} of {@link Pattern#compile(String, int)}. */
    static Set<ModifierFlag> fromFlags(int flags) {
      int unknown = flags & ~Pattern.LITERAL;
      Set<ModifierFlag> enabled = EnumSet.noneOf(ModifierFlag.class);
      for (ModifierFlag modifier : values()) {
        if ((flags & modifier.flag) != 0) {
          enabled.add(modifier);
        }
        unknown &= ~modifier.flag;
      }
      if (unknown != 0) {
        throw new IllegalArgumentException("Unknown flag 0x" + Integer.toHexString(unknown));
      }
      return enabled;
    }

    @Override public String toString() {
      return shortName;
    }
  }

  /** Represents a grouping construct in a regex. */
  sealed interface Group extends RegexPattern {
    RegexPattern content();

    @Override default Metadata metadata() {
      return content().metadata();
    }

    /** A capturing group, like {@code (a)}. */
    record Capturing(RegexPattern content) implements Group {
      @Override public String toString() {
        return "(" + content + ")";
      }
    }

    /** A non-capturing group, like {@code (?:a)}. */
    record NonCapturing(
        RegexPattern content, List<ModifierFlag> enabledModifierFlags,
        List<ModifierFlag> disabledModifierFlags)
        implements Group {
      public NonCapturing {
        enabledModifierFlags = List.copyOf(enabledModifierFlags);
        disabledModifierFlags = List.copyOf(disabledModifierFlags);
      }

      public NonCapturing(RegexPattern content) {
        this(content, List.of(), List.of());
      }

      @Override public String toString() {
        return "(?" + formatFlags(enabledModifierFlags, disabledModifierFlags) + ":" + content
            + ")";
      }
    }

    /** A named capturing group, like {@code (?<name>a)}. */
    record Named(String name, RegexPattern content) implements Group {
      @Override public String toString() {
        return "(?<" + name + ">" + content + ")";
      }
    }

    /** An atomic group, like {@code (?>a)}. */
    record Atomic(RegexPattern content) implements Group {
      @Override public String toString() {
        return "(?>" + content + ")";
      }
    }
  }

  /**
   * A standalone modifier directive, like {@code (?i)} or {@code (?is-m)}, which turns flags on or
   * off for the remainder of the enclosing group. Unlike {@code (?i:)}, whose flags are scoped to
   * the (empty) group content, a directive affects everything that follows it.
   */
  record ModifierDirective(
      List<ModifierFlag> enabledModifierFlags, List<ModifierFlag> disabledModifierFlags)
      implements RegexPattern {
    public ModifierDirective {
      enabledModifierFlags = List.copyOf(enabledModifierFlags);
      disabledModifierFlags = List.copyOf(disabledModifierFlags);
    }

    @Override public Metadata metadata() {
      return new Metadata(/* minSize= */ 0, /* maxSize= */ 0);
    }

    @Override public String toString() {
      return "(?" + formatFlags(enabledModifierFlags, disabledModifierFlags) + ")";
    }
  }

  private static String formatFlags(
      List<ModifierFlag> enabledModifierFlags, List<ModifierFlag> disabledModifierFlags) {
    String enabled = enabledModifierFlags.stream().map(Object::toString).collect(joining());
    if (disabledModifierFlags.isEmpty()) {
      return enabled;
    }
    return enabled + "-" + disabledModifierFlags.stream().map(Object::toString).collect(joining());
  }

  /** Represents a literal string to be matched. */
  record Literal(String value) implements RegexPattern {
    @Override public Metadata metadata() {
      return new Metadata(/* minSize= */ value.length(), /* maxSize= */ value.length());
    }

    @Override public String toString() {
      StringBuilder sb = new StringBuilder();
      value
          .codePoints()
          .forEach(cp -> {
            switch (cp) {
              case '\n' -> sb.append("\\n");
              case '\r' -> sb.append("\\r");
              case '\t' -> sb.append("\\t");
              case '\f' -> sb.append("\\f");
              // ' ' and '#' are only special under free spacing, but escaping them unconditionally
              // keeps the rendering correct regardless of the flags in effect.
              case '.',
                  '[',
                  ']',
                  '{',
                  '}',
                  '(',
                  ')',
                  '*',
                  '+',
                  '-',
                  '?',
                  '^',
                  '$',
                  '|',
                  '\\',
                  ' ',
                  '#' ->
                  sb.append('\\').append((char) cp);
              default -> {
                if (cp < 0x20 || cp == 0x7F
                    || (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE)) {
                  sb.append(String.format("\\u%04X", cp));
                } else {
                  sb.appendCodePoint(cp);
                }
              }
            }
          });
      return sb.toString();
    }
  }

  /** Represents a backreference to a capturing group. */
  sealed interface Backreference extends RegexPattern {
    @Override default Metadata metadata() {
      return new Metadata(/* minSize= */ 0, /* maxSize= */ Integer.MAX_VALUE);
    }

    /**
     * A backreference to a capturing group by number, like {@code \1}.
     *
     * <p>{@link RegexPattern#of} parses only single-digit backreferences ({@code \1} through {@code
     * \9}). A multi-digit sequence like {@code \12} is rejected rather than being resolved against
     * the number of capturing groups seen so far, which is what {@link java.util.regex.Pattern}
     * does.
     */
    record Numbered(int groupNumber) implements Backreference {
      public Numbered {
        checkArgument(groupNumber > 0, "group number must be positive: %s", groupNumber);
      }

      @Override public String toString() {
        return "\\" + groupNumber;
      }
    }

    record Named(String groupName) implements Backreference {
      @Override public String toString() {
        return "\\k<" + groupName + ">";
      }
    }
  }

  /** Represents a predefined character class like {@code \d} or {@code \w}. */
  enum PredefinedCharClass implements RegexPattern, CharSetElement {
    ANY_CHAR("."),
    DIGIT("\\d"),
    NON_DIGIT("\\D"),
    WHITESPACE("\\s"),
    NON_WHITESPACE("\\S"),
    WORD("\\w"),
    NON_WORD("\\W"),
    HORIZONTAL_WHITESPACE("\\h"),
    NON_HORIZONTAL_WHITESPACE("\\H"),
    VERTICAL_WHITESPACE("\\v"),
    NON_VERTICAL_WHITESPACE("\\V"),
    LINEBREAK("\\R"),
    EXTENDED_GRAPHEME_CLUSTER("\\X");

    private final String pattern;

    PredefinedCharClass(String pattern) {
      this.pattern = pattern;
    }

    @Override public Metadata metadata() {
      return this == EXTENDED_GRAPHEME_CLUSTER
          ? new Metadata(/* minSize= */ 1, /* maxSize= */ Integer.MAX_VALUE)
          : new Metadata(/* minSize= */ 1, /* maxSize= */ 2);
    }

    @Override public String toString() {
      return pattern;
    }
  }

  /** Represents a custom character class, like {@code [a-z]} or {@code [^0-9]}. */
  sealed interface CharacterSet extends RegexPattern, CharSetElement {
    @Override default Metadata metadata() {
      return new Metadata(/* minSize= */ 1, /* maxSize= */ 2);
    }

    default String elementString() {
      return toString();
    }

    /** A positive character class, like {@code [a-z]}. */
    record AnyOf(List<CharSetElement> elements) implements CharacterSet {
      public AnyOf {
        elements = List.copyOf(elements);
        checkArgument(elements.size() > 0, "elements cannot be empty");
      }

      @Override public String elementString() {
        return elements.stream().map(Object::toString).collect(joining());
      }

      @Override public String toString() {
        return "[" + elementString() + "]";
      }
    }

    /** A negated character class, like {@code [^a-z]}. */
    record NoneOf(List<CharSetElement> elements) implements CharacterSet {
      public NoneOf {
        elements = List.copyOf(elements);
        checkArgument(elements.size() > 0, "elements cannot be empty");
      }

      @Override public String toString() {
        return "[^" + elements.stream().map(Object::toString).collect(joining()) + "]";
      }
    }

    /** An intersection of character classes, like {@code [a-z&&[^bc]]}. */
    record Intersection(List<CharacterSet> operands) implements CharacterSet {
      public Intersection {
        operands = List.copyOf(operands);
        checkArgument(operands.size() > 0, "operands cannot be empty");
      }

      @Override public String elementString() {
        return operands.stream().map(CharacterSet::elementString).collect(joining("&&"));
      }

      @Override public String toString() {
        return "[" + elementString() + "]";
      }
    }
  }

  /** Base interface for elements within a {@link CharacterSet}. */
  sealed interface CharSetElement {}

  /** Represents a single literal character or code point within a character class. */
  record LiteralChar(int codePoint) implements CharSetElement {
    public LiteralChar {
      checkArgument(Character.isValidCodePoint(codePoint), "not a valid code point: %s", codePoint);
    }

    @Override public String toString() {
      return switch (codePoint) {
        case '\n' -> "\\n";
        case '\r' -> "\\r";
        case '\t' -> "\\t";
        case '\f' -> "\\f";
        // Characters that are special inside character classes. ' ' and '#' are only special under
        // free spacing, but escaping them unconditionally keeps the rendering correct regardless of
        // the flags in effect.
        case '[', ']', '\\', '^', '&', '-', ' ', '#' -> "\\" + (char) codePoint;
        default -> {
          if (codePoint < 0x20 || codePoint == 0x7F
              || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)) {
            yield String.format("\\u%04X", codePoint);
          }
          yield Character.toString(codePoint);
        }
      };
    }
  }

  /** Represents a range of characters within a character class, e.g., 'a-z'. */
  record CharRange(int start, int end) implements CharSetElement {
    public CharRange {
      checkArgument(Character.isValidCodePoint(start), "not a valid start code point: %s", start);
      checkArgument(Character.isValidCodePoint(end), "not a valid end code point: %s", end);
      checkArgument(
          start <= end, "invalid range %s-%s", Character.toString(start), Character.toString(end));
    }

    public CharRange(char start, char end) {
      this((int) start, (int) end);
    }

    @Override public String toString() {
      return new LiteralChar(start) + "-" + new LiteralChar(end);
    }
  }

  /** Represents a character property, like {@code \p{Lower}} or {@code \P{Lower}}. */
  sealed interface CharacterProperty extends CharSetElement, RegexPattern {
    String propertyName();

    @Override default Metadata metadata() {
      return new Metadata(/* minSize= */ 1, /* maxSize= */ 2);
    }

    default Negated negated() {
      return new Negated(this);
    }

    /** Represents a negated character property, like {@code \P{Lower}}. */
    record Negated(CharacterProperty property) implements CharSetElement, RegexPattern {

      @Override public Metadata metadata() {
        return new Metadata(/* minSize= */ 1, /* maxSize= */ 2);
      }

      @Override public String toString() {
        return "\\P{" + property.propertyName() + "}";
      }
    }
  }

  /** Represents a POSIX character class inside a CharacterSet: e.g. \p{Lower} */
  enum PosixCharClass implements CharacterProperty {
    LOWER("Lower", "lower"),
    UPPER("Upper", "upper"),
    ASCII("ASCII", "ASCII"),
    ALPHA("Alpha", "alpha"),
    DIGIT("Digit", "digit"),
    ALNUM("Alnum", "alnum"),
    PUNCT("Punct", "punct"),
    GRAPH("Graph", "graph"),
    PRINT("Print", "print"),
    BLANK("Blank", "blank"),
    CNTRL("Cntrl", "cntrl"),
    XDIGIT("XDigit", "xdigit"),
    SPACE("Space", "space");

    private final String posixName;
    private final String javaStyleName;

    PosixCharClass(String name, String alias) {
      this.posixName = name;
      this.javaStyleName = alias;
    }

    @Override public String propertyName() {
      return posixName;
    }

    /** Returns alternative name for this class, such as "lower" for "Lower". */
    public String javaStyleName() {
      return javaStyleName;
    }

    @ImmutableInstance
    public Set<String> names() {
      return Stream.of(posixName, javaStyleName).collect(toUnmodifiableSet());
    }

    @Override public String toString() {
      return "\\p{" + posixName + "}";
    }
  }

  /** Represents a Unicode property class: e.g. \p{Nd} */
  record UnicodeProperty(String propertyName) implements CharacterProperty {
    @Override public String toString() {
      return "\\p{" + propertyName + "}";
    }
  }

  /** Represents an anchor, which matches a position like start or end of a line. */
  enum Anchor implements RegexPattern {
    BEGINNING("^"),
    END("$"),
    DOC_BEGINNING("\\A"),
    DOC_END("\\Z"),
    DOC_ABSOLUTE_END("\\z"),
    PREVIOUS_MATCH_END("\\G"),
    GRAPHEME_CLUSTER_BOUNDARY("\\b{g}"),
    WORD_BOUNDARY("\\b"),
    NON_WORD_BOUNDARY("\\B");

    private final String pattern;

    Anchor(String pattern) {
      this.pattern = pattern;
    }

    @Override public Metadata metadata() {
      return new Metadata(/* minSize= */ 0, /* maxSize= */ 0);
    }

    @Override public String toString() {
      return pattern;
    }
  }

  /**
   * Represents a lookaround assertion: {@code (?=...)}, {@code (?!...)}, {@code (?<=...)}, {@code
   * (?<!...)}.
   */
  sealed interface Lookaround extends RegexPattern {
    @Override default Metadata metadata() {
      return new Metadata(/* minSize= */ 0, /* maxSize= */ 0);
    }

    /** Returns the AST node representing the pattern inside the lookaround. */
    RegexPattern target();

    /** Positive lookahead: {@code (?=pattern)}. */
    record Lookahead(RegexPattern target) implements Lookaround {
      @Override public String toString() {
        return "(?=" + target + ")";
      }
    }

    /** Negative lookahead: {@code (?!pattern)}. */
    record NegativeLookahead(RegexPattern target) implements Lookaround {
      @Override public String toString() {
        return "(?!" + target + ")";
      }
    }

    /** Positive lookbehind: {@code (?<=pattern)}. */
    record Lookbehind(RegexPattern target) implements Lookaround {
      @Override public String toString() {
        return "(?<=" + target + ")";
      }
    }

    /** Negative lookbehind: {@code (?<!pattern)}. */
    record NegativeLookbehind(RegexPattern target) implements Lookaround {
      @Override public String toString() {
        return "(?<!" + target + ")";
      }
    }
  }

  /**
   * Parses the given regular expression string and returns its {@link RegexPattern} representation.
   *
   * <p>Validation is syntactic. Constraints that depend on the pattern as a whole are not enforced,
   * so unlike {@link java.util.regex.Pattern} this accepts duplicate group names, a {@code
   * \k<name>} that names no group, and a backreference to a group that is defined later or not at
   * all. Callers that need those guarantees should check the parsed tree.
   *
   * @throws Parser.ParseException if the regex pattern is malformed
   * @throws IllegalArgumentException if the regex pattern is invalid
   * @since 10.8
   */
  static RegexPattern of(String regex) {
    return of(regex, 0);
  }

  /**
   * Parses {@code regex} as {@link Pattern#compile(String, int)} reads it with {@code flags}, using
   * the same syntactic validation as {@link #of(String)}.
   *
   * <p>When {@code flags} is {@code 0}, this is equivalent to {@link #of(String)}. Otherwise, the
   * enabled flags become a leading {@link ModifierDirective}, so {@code of("a b",
   * Pattern.COMMENTS)} equals {@code of("(?x)a b")}. Note that {@link Pattern#CANON_EQ} renders as
   * {@code (?c)}, which {@link Pattern#compile(String)} does not accept as an inline modifier.
   *
   * <p>Under {@link Pattern#LITERAL}, {@code regex} is treated as a {@link Literal} rather than
   * parsed as regex syntax. Only flags that still affect literal matching ({@link
   * Pattern#CASE_INSENSITIVE}, {@link Pattern#UNICODE_CASE}, and {@link
   * Pattern#UNICODE_CHARACTER_CLASS}) are kept in a leading {@link ModifierDirective}; if none of
   * those flags are set, a bare {@link Literal} is returned, and if {@code regex} is empty with one
   * or more of those flags set, only the {@link ModifierDirective} is returned.
   *
   * @throws Parser.ParseException if the regex pattern is malformed
   * @throws IllegalArgumentException if the regex pattern is invalid, or if {@code flags} has a bit
   *     that isn't a {@link Pattern} flag
   * @since 11.4
   */
  static RegexPattern of(String regex, int flags) {
    requireNonNull(regex);
    Set<ModifierFlag> enabled = ModifierFlag.fromFlags(flags);
    if ((flags & Pattern.LITERAL) != 0) {
      return RegexParsers.literalWithFlags(regex, enabled);
    }
    return RegexParsers.parseWithFlags(regex, enabled);
  }
}
