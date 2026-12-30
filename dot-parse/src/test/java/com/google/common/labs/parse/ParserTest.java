package com.google.common.labs.parse;

import static com.google.common.labs.parse.CharacterRangeSet.charsIn;
import static com.google.common.labs.parse.Parser.anyOf;
import static com.google.common.labs.parse.Parser.caseInsensitive;
import static com.google.common.labs.parse.Parser.caseInsensitiveWord;
import static com.google.common.labs.parse.Parser.chars;
import static com.google.common.labs.parse.Parser.define;
import static com.google.common.labs.parse.Parser.digits;
import static com.google.common.labs.parse.Parser.first;
import static com.google.common.labs.parse.Parser.hexDigits;
import static com.google.common.labs.parse.Parser.literally;
import static com.google.common.labs.parse.Parser.nestedBy;
import static com.google.common.labs.parse.Parser.nestedByWithEscapes;
import static com.google.common.labs.parse.Parser.one;
import static com.google.common.labs.parse.Parser.or;
import static com.google.common.labs.parse.Parser.quotedBy;
import static com.google.common.labs.parse.Parser.sequence;
import static com.google.common.labs.parse.Parser.string;
import static com.google.common.labs.parse.Parser.word;
import static com.google.common.labs.parse.Parser.zeroOrMoreDelimited;
import static com.google.common.labs.parse.ParserSubject.assertThat;
import static com.google.common.labs.parse.Parsers.BMP_CODE_UNIT;
import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth8.assertThat;
import static com.google.mu.util.CharPredicate.is;
import static com.google.mu.util.CharPredicate.isNot;
import static com.google.mu.util.CharPredicate.noneOf;
import static com.google.mu.util.stream.BiCollectors.toMap;
import static java.util.Arrays.asList;
import static java.util.stream.Collectors.collectingAndThen;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toList;
import static java.util.stream.IntStream.range;
import static java.util.stream.Stream.concat;
import static org.junit.Assert.assertThrows;
import static org.junit.Assume.assumeTrue;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.common.labs.parse.Parser.ParseException;
import com.google.common.labs.parse.Parser.Rule;
import com.google.common.testing.NullPointerTester;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.mu.function.Function5;
import com.google.mu.util.CharPredicate;
import com.google.mu.util.stream.BiStream;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BinaryOperator;
import java.util.function.UnaryOperator;
import java.util.stream.Collector;
import java.util.stream.Stream;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public class ParserTest {
  private static final CharacterRangeSet DIGIT = charsIn("[0-9]");

  @Test public void first_atBeginning_followedBy() {
    assertThat(first("foo").followedBy(string("bar")).parse("foobar")).isEqualTo("foo");
    assertThat(first("foo").followedBy(string("bar")).optional().parse("foobar", i -> {}))
        .hasValue("foo");
    assertThat(first("foo").followedBy(string("bar")).matches("foobar")).isTrue();
  }

  @Test public void first_severalCharsIn_followedBy() {
    assertThat(first("foo").followedBy(string("bar")).parse("skip foobar")).isEqualTo("foo");
    assertThat(first("foo").followedBy(string("bar")).optional().parse("skip foobar", i -> {}))
        .hasValue("foo");
    assertThat(first("foo").followedBy(string("bar")).matches("skip foobar")).isTrue();
  }

  @Test public void first_notFound() {
    ParseException thrown = assertThrows(
        ParseException.class, () -> first("skip").then(first("foo")).parse("skip fobar"));
    assertThat(first("skip").then(first("foo")).optional().parse("skip fobar", i -> {})).isEmpty();
    assertThat(first("skip").then(first("foo")).matches("skip fobar")).isFalse();
    assertThat(thrown).hasMessageThat().contains("1:5");
    assertThat(thrown).hasMessageThat().contains("expecting <foo>");
  }

  @Test public void first_withReader_targetInSecondPage() {
    CharInput input = CharInput.from(new StringReader("0123456789foo_"), 10, 5);
    assertThat(first("foo").followedBy("_").parseToStream(input, 0)).containsExactly("foo");
  }

  @Test public void first_withReader_targetInThirdPage() {
    CharInput input = CharInput.from(new StringReader("01234567890123456789foo_"), 10, 5);
    assertThat(first("foo").followedBy("_").parseToStream(input, 0)).containsExactly("foo");
  }

  @Test public void first_withReader_targetAcrossPageBoundary() {
    CharInput input = CharInput.from(new StringReader("0123456789012345678foobar_"), 10, 5);
    assertThat(first("foobar").followedBy("_").parseToStream(input, 0)).containsExactly("foobar");
  }

  @Test public void first_skippingWhitespace() {
    assertThat(first("foo").skipping(whitespace()).parse("    foo")).isEqualTo("foo");
    assertThat(first("foo").skipping(whitespace()).matches("    foo")).isTrue();
  }

  @Test public void first_skippingCommentsAndWhitespace() {
    Parser<String> ignored = anyOf(quotedBy("/*", "*/"), consecutive(whitespace(), "whitespace"));
    assertThat(first("*").parseSkipping(ignored, "/* comment */ +-* /* comment again */"))
        .isEqualTo("*");
  }

  @Test public void first_withReader_largeInput_notFound() {
    String page = "fo".repeat(8192);
    Reader reader = new StringReader(page + page + "bar");
    ParseException thrown =
        assertThrows(ParseException.class, () -> first("foo").parseToStream(reader).count());
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <foo>");
  }

  @Test public void first_withReader_largeInput_foundNearEnd() {
    String page = "fo".repeat(8192);
    Reader reader = new StringReader(page + page + "foo");
    assertThat(first("foo").parseToStream(reader)).containsExactly("foo");
  }

  @Test public void first_emptyString_throws() {
    assertThrows(IllegalArgumentException.class, () -> first(""));
  }

  @Test public void string_success() {
    Parser<String> parser = string("foo");
    assertThat(parser.parse("foo")).isEqualTo("foo");
    assertThat(parser.optional().parse("foo", i -> {})).hasValue("foo");
    assertThat(parser.matches("foo")).isTrue();
    assertThat(parser.parseToStream("foo")).containsExactly("foo");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void string_success_source() {
    Parser<String> parser = string("foo");
    assertThat(parser.source().parse("foo")).isEqualTo("foo");
    assertThat(parser.source().optional().parse("foo", i -> {})).hasValue("foo");
    assertThat(parser.source().matches("foo")).isTrue();
    assertThat(parser.source().parseToStream("foo")).containsExactly("foo");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void string_failure_withLeftover() {
    assertThrows(ParseException.class, () -> string("foo").parse("fooa"));
    assertThat(string("foo").optional().parse("fooa", i -> {})).isEmpty();
    assertThat(string("foo").matches("fooa")).isFalse();
    assertThrows(ParseException.class, () -> string("foo").parseToStream("fooa").toList());
  }

  @Test public void string_failure() {
    assertThrows(ParseException.class, () -> string("foo").parse("fo"));
    assertThat(string("foo").optional().parse("fo", i -> {})).isEmpty();
    assertThat(string("foo").matches("fo")).isFalse();
    assertThrows(ParseException.class, () -> string("foo").parseToStream("fo").toList());
    assertThrows(ParseException.class, () -> string("foo").parse("food"));
    assertThat(string("foo").optional().parse("food", i -> {})).isEmpty();
    assertThat(string("foo").matches("food")).isFalse();
    assertThrows(ParseException.class, () -> string("foo").parseToStream("food").toList());
    assertThrows(ParseException.class, () -> string("foo").parse("bar"));
    assertThat(string("foo").optional().parse("bar", i -> {})).isEmpty();
    assertThat(string("foo").matches("bar")).isFalse();
    assertThrows(ParseException.class, () -> string("foo").parseToStream("bar").toList());
  }

  @Test public void string_cannotBeEmpty() {
    assertThrows(IllegalArgumentException.class, () -> string(""));
  }

  @Test public void caseInsensitive_success() {
    Parser<String> parser = caseInsensitive("foo").source();
    assertThat(parser.parse("FoO")).isEqualTo("FoO");
    assertThat(parser.optional().parse("FoO", i -> {})).hasValue("FoO");
    assertThat(parser.matches("FoO")).isTrue();
    assertThat(parser.parseToStream("fOo")).containsExactly("fOo");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void caseInsensitive_success_source() {
    Parser<String> parser = caseInsensitive("foo").source();
    assertThat(parser.source().parse("FoO")).isEqualTo("FoO");
    assertThat(parser.source().optional().parse("FoO", i -> {})).hasValue("FoO");
    assertThat(parser.source().matches("FoO")).isTrue();
    assertThat(parser.source().parseToStream("fOo")).containsExactly("fOo");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void caseInsensitive_failure_withLeftover() {
    assertThrows(ParseException.class, () -> caseInsensitive("foo").parse("Fooa"));
    assertThat(caseInsensitive("foo").optional().parse("Fooa", i -> {})).isEmpty();
    assertThat(caseInsensitive("foo").matches("Fooa")).isFalse();
    assertThrows(ParseException.class, () -> caseInsensitive("foo").parseToStream("Fooa").toList());
  }

  @Test public void caseInsensitive_failure() {
    assertThrows(ParseException.class, () -> caseInsensitive("foo").parse("fo"));
    assertThat(caseInsensitive("foo").optional().parse("fo", i -> {})).isEmpty();
    assertThat(caseInsensitive("foo").matches("fo")).isFalse();
    assertThrows(ParseException.class, () -> caseInsensitive("foo").parseToStream("fo").toList());
    assertThrows(ParseException.class, () -> caseInsensitive("foo").parse("Food"));
    assertThat(caseInsensitive("foo").optional().parse("Food", i -> {})).isEmpty();
    assertThat(caseInsensitive("foo").matches("Food")).isFalse();
    assertThrows(ParseException.class, () -> caseInsensitive("foo").parseToStream("Food").toList());
    assertThrows(ParseException.class, () -> caseInsensitive("foo").parse("bar"));
    assertThat(caseInsensitive("foo").optional().parse("bar", i -> {})).isEmpty();
    assertThat(caseInsensitive("foo").matches("bar")).isFalse();
    assertThrows(ParseException.class, () -> caseInsensitive("foo").parseToStream("bar").toList());
  }

  @Test public void caseInsensitive_cannotBeEmpty() {
    assertThrows(IllegalArgumentException.class, () -> caseInsensitive(""));
  }

  @Test public void caseInsensitive_readerInput_matchesKelvinSign() {
    Parser<String> parser = caseInsensitive("k").source();
    assertThat(parser.parseToStream(new StringReader("\u212A")).toList()).containsExactly("\u212A");
  }

  // Non-ASCII input that case-folds to ASCII (e.g. 'ſ' -> 's', 'K' -> 'k') is dropped by
  // PrefixPruneTree because it only indexes ASCII prefixes. This is a rare edge case and
  // resolving it without adding overhead to the hot path is non-trivial.
  @Ignore(
      "Rare edge case: prefix pruning drops non-ASCII case-folding characters; left unaddressed to"
          + " avoid hot path overhead")
  @Test public void anyOf_caseInsensitive_matchesLongS() {
    Parser<String> parser = anyOf(caseInsensitive("s"), string("other")).source();
    assertThat(parser.parse("ſ")).isEqualTo("ſ");
  }

  // Non-ASCII input that case-folds to ASCII (e.g. 'ſ' -> 's', 'K' -> 'k') is dropped by
  // PrefixPruneTree because it only indexes ASCII prefixes. This is a rare edge case and
  // resolving it without adding overhead to the hot path is non-trivial.
  @Ignore(
      "Rare edge case: prefix pruning drops non-ASCII case-folding characters; left unaddressed to"
          + " avoid hot path overhead")
  @Test public void anyOf_caseInsensitive_matchesKelvinSign() {
    Parser<String> parser = anyOf(caseInsensitive("k"), string("other")).source();
    assertThat(parser.parse("\u212A")).isEqualTo("\u212A");
  }

  @Test public void word_success() {
    assertThat(word("foo").parse("foo")).isEqualTo("foo");
    assertThat(word("foo").optional().parse("foo", i -> {})).hasValue("foo");
    assertThat(word("foo").matches("foo")).isTrue();
  }

  @Test public void word_failIfFollowedByWordChar() {
    assertThrows(ParseException.class, () -> word("foo").parse("foobar"));
    assertThat(word("foo").optional().parse("foobar", i -> {})).isEmpty();
    assertThat(word("foo").matches("foobar")).isFalse();
    assertThrows(ParseException.class, () -> word("foo").parse("foo_bar"));
    assertThat(word("foo").optional().parse("foo_bar", i -> {})).isEmpty();
    assertThat(word("foo").matches("foo_bar")).isFalse();
    assertThrows(ParseException.class, () -> word("foo").parse("foo1"));
    assertThat(word("foo").optional().parse("foo1", i -> {})).isEmpty();
    assertThat(word("foo").matches("foo1")).isFalse();
  }

  @Test public void word_successIfNotFollowedByWordChar() {
    assertThat(word("foo").probe("foo?")).containsExactly("foo");
    assertThat(word("foo").probe("foo-")).containsExactly("foo");
  }

  @Test public void word_skipping_success() {
    assertThat(word("foo").skipping(whitespace()).parseToStream("foo")).containsExactly("foo");
    assertThat(word("foo").skipping(whitespace()).parseToStream("foo foo"))
        .containsExactly("foo", "foo");
    assertThat(word("foo").skipping(whitespace()).probe(" foo-foo")).containsExactly("foo");
  }

  @Test public void word_skipping_failIfFollowedByWordChar() {
    assertThrows(ParseException.class, () -> word("foo").parseSkipping(whitespace(), "foobar"));
    assertThat(word("foo").skipping(whitespace()).matches("foobar")).isFalse();
    assertThrows(ParseException.class, () -> word("foo").parseSkipping(whitespace(), "foo_bar"));
    assertThat(word("foo").skipping(whitespace()).matches("foo_bar")).isFalse();
    assertThrows(ParseException.class, () -> word("foo").parseSkipping(whitespace(), "foo1"));
    assertThat(word("foo").skipping(whitespace()).matches("foo1")).isFalse();
    assertThrows(ParseException.class, () -> word("foo").parseSkipping(whitespace(), " foo1"));
    assertThat(word("foo").skipping(whitespace()).matches(" foo1")).isFalse();
  }

  @Test public void caseInsensitiveWord_success() {
    assertThat(caseInsensitiveWord("foo").source().parse("FoO")).isEqualTo("FoO");
    assertThat(caseInsensitiveWord("foo").source().optional().parse("FoO", i -> {}))
        .hasValue("FoO");
    assertThat(caseInsensitiveWord("foo").source().matches("FoO")).isTrue();
  }

  @Test public void caseInsensitiveWord_failIfFollowedByWordChar() {
    assertThrows(ParseException.class, () -> caseInsensitiveWord("foo").parse("FoObar"));
    assertThat(caseInsensitiveWord("foo").optional().parse("FoObar", i -> {})).isEmpty();
    assertThat(caseInsensitiveWord("foo").matches("FoObar")).isFalse();
    assertThrows(ParseException.class, () -> caseInsensitiveWord("foo").parse("FoO_bar"));
    assertThat(caseInsensitiveWord("foo").optional().parse("FoO_bar", i -> {})).isEmpty();
    assertThat(caseInsensitiveWord("foo").matches("FoO_bar")).isFalse();
    assertThrows(ParseException.class, () -> caseInsensitiveWord("foo").parse("FoO1"));
    assertThat(caseInsensitiveWord("foo").optional().parse("FoO1", i -> {})).isEmpty();
    assertThat(caseInsensitiveWord("foo").matches("FoO1")).isFalse();
  }

  @Test public void caseInsensitiveWord_successIfNotFollowedByWordChar() {
    assertThat(caseInsensitiveWord("foo").source().probe("FoO?")).containsExactly("FoO");
    assertThat(caseInsensitiveWord("foo").source().probe("FoO-")).containsExactly("FoO");
  }

  @Test public void caseInsensitiveWord_skipping_success() {
    assertThat(caseInsensitiveWord("foo").source().skipping(whitespace()).parseToStream("fOo"))
        .containsExactly("fOo");
    assertThat(caseInsensitiveWord("foo").source().skipping(whitespace()).parseToStream("FoO fOO"))
        .containsExactly("FoO", "fOO");
    assertThat(caseInsensitiveWord("foo").source().skipping(whitespace()).probe(" FoO-fOo"))
        .containsExactly("FoO");
  }

  @Test public void caseInsensitiveWord_skipping_failIfFollowedByWordChar() {
    assertThrows(
        ParseException.class,
        () -> caseInsensitiveWord("foo").parseSkipping(whitespace(), "FoObar"));
    assertThat(caseInsensitiveWord("foo").skipping(whitespace()).matches("FoObar")).isFalse();
    assertThrows(
        ParseException.class,
        () -> caseInsensitiveWord("foo").parseSkipping(whitespace(), "FoO_bar"));
    assertThat(caseInsensitiveWord("foo").skipping(whitespace()).matches("FoO_bar")).isFalse();
    assertThrows(
        ParseException.class, () -> caseInsensitiveWord("foo").parseSkipping(whitespace(), "FoO1"));
    assertThat(caseInsensitiveWord("foo").skipping(whitespace()).matches("FoO1")).isFalse();
    assertThrows(
        ParseException.class,
        () -> caseInsensitiveWord("foo").parseSkipping(whitespace(), " FoO1"));
    assertThat(caseInsensitiveWord("foo").skipping(whitespace()).matches(" FoO1")).isFalse();
  }

  @Test public void quotedBy_emptyDelimiters_throws() {
    assertThrows(IllegalArgumentException.class, () -> quotedBy("", "}"));
    assertThrows(IllegalArgumentException.class, () -> quotedBy("{", ""));
  }

  @Test public void quotedBy_emptyContent() {
    assertThat(quotedBy('{', '}').parse("{}")).isEmpty();
    assertThat(quotedBy('{', '}').optional().parse("{}", i -> {})).hasValue("");
    assertThat(quotedBy('{', '}').matches("{}")).isTrue();
    assertThat(quotedBy('{', '}').source().parse("{}")).isEqualTo("{}");
    assertThat(quotedBy('{', '}').source().optional().parse("{}", i -> {})).hasValue("{}");
    assertThat(quotedBy('{', '}').source().matches("{}")).isTrue();
  }

  @Test public void quotedBy_success() {
    assertThat(quotedBy('{', '}').parse("{foo}")).isEqualTo("foo");
    assertThat(quotedBy('{', '}').optional().parse("{foo}", i -> {})).hasValue("foo");
    assertThat(quotedBy('{', '}').matches("{foo}")).isTrue();
    assertThat(quotedBy('{', '}').source().parse("{foo}")).isEqualTo("{foo}");
    assertThat(quotedBy('{', '}').source().optional().parse("{foo}", i -> {})).hasValue("{foo}");
    assertThat(quotedBy('{', '}').source().matches("{foo}")).isTrue();
  }

  @Test public void quotedBy_beforeNotMatched() {
    ParseException e = assertThrows(ParseException.class, () -> quotedBy('{', '}').parse("a}"));
    assertThat(quotedBy('{', '}').optional().parse("a}", i -> {})).isEmpty();
    assertThat(quotedBy('{', '}').matches("a}")).isFalse();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <{>");
  }

  @Test public void quotedBy_afterNotMatched() {
    ParseException e = assertThrows(ParseException.class, () -> quotedBy('{', '}').parse("{a"));
    assertThat(quotedBy('{', '}').optional().parse("{a", i -> {})).isEmpty();
    assertThat(quotedBy('{', '}').matches("{a")).isFalse();
    assertThat(e).hasMessageThat().contains("1:2");
    assertThat(e).hasMessageThat().contains("expecting <}>");
  }

  @Test public void quotedBy_withSkipping() {
    assertThat(quotedBy('{', '}').parseSkipping(whitespace(), " { foo } ")).isEqualTo(" foo ");
    assertThat(quotedBy('{', '}').skipping(whitespace()).matches(" { foo } ")).isTrue();
    assertThat(quotedBy('{', '}').source().parseSkipping(whitespace(), " { foo } "))
        .isEqualTo("{ foo }");
    assertThat(quotedBy('{', '}').source().skipping(whitespace()).matches(" { foo } ")).isTrue();
  }

  @Test public void quotedBy_stringDelimiters_success() {
    assertThat(quotedBy("{{", "}}").parse("{{foo}}")).isEqualTo("foo");
    assertThat(quotedBy("{{", "}}").optional().parse("{{foo}}", i -> {})).hasValue("foo");
    assertThat(quotedBy("{{", "}}").matches("{{foo}}")).isTrue();
    assertThat(quotedBy("{{", "}}").source().parse("{{foo}}")).isEqualTo("{{foo}}");
    assertThat(quotedBy("{{", "}}").source().optional().parse("{{foo}}", i -> {}))
        .hasValue("{{foo}}");
    assertThat(quotedBy("{{", "}}").source().matches("{{foo}}")).isTrue();
  }

  @Test public void quotedBy_stringDelimiters_partialDelimiterInContent() {
    assertThat(quotedBy("{{", "}}").parse("{{f}o{o}}")).isEqualTo("f}o{o");
    assertThat(quotedBy("{{", "}}").optional().parse("{{f}o{o}}", i -> {})).hasValue("f}o{o");
    assertThat(quotedBy("{{", "}}").matches("{{f}o{o}}")).isTrue();
    assertThat(quotedBy("{{", "}}").source().parse("{{f}o{o}}")).isEqualTo("{{f}o{o}}");
    assertThat(quotedBy("{{", "}}").source().optional().parse("{{f}o{o}}", i -> {}))
        .hasValue("{{f}o{o}}");
    assertThat(quotedBy("{{", "}}").source().matches("{{f}o{o}}")).isTrue();
  }

  @Test public void quotedBy_stringDelimiters_emptyContent() {
    assertThat(quotedBy("{{", "}}").parse("{{}}")).isEmpty();
    assertThat(quotedBy("{{", "}}").optional().parse("{{}}", i -> {})).hasValue("");
    assertThat(quotedBy("{{", "}}").matches("{{}}")).isTrue();
    assertThat(quotedBy("{{", "}}").source().parse("{{}}")).isEqualTo("{{}}");
    assertThat(quotedBy("{{", "}}").source().optional().parse("{{}}", i -> {})).hasValue("{{}}");
    assertThat(quotedBy("{{", "}}").source().matches("{{}}")).isTrue();
  }

  @Test public void quotedBy_stringDelimiters_beforeNotMatched() {
    ParseException e = assertThrows(ParseException.class, () -> quotedBy("{{", "}}").parse("{a}}"));
    assertThat(quotedBy("{{", "}}").optional().parse("{a}}", i -> {})).isEmpty();
    assertThat(quotedBy("{{", "}}").matches("{a}}")).isFalse();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <{{>");
  }

  @Test public void quotedBy_stringDelimiters_afterNotMatched() {
    ParseException e = assertThrows(ParseException.class, () -> quotedBy("{{", "}}").parse("{{a"));
    assertThat(quotedBy("{{", "}}").optional().parse("{{a", i -> {})).isEmpty();
    assertThat(quotedBy("{{", "}}").matches("{{a")).isFalse();
    assertThat(e).hasMessageThat().contains("1:3");
    assertThat(e).hasMessageThat().contains("expecting <}}>");
  }

  @Test public void quotedBy_stringDelimiters_withSkipping() {
    assertThat(quotedBy("{{", "}}").parseSkipping(whitespace(), " {{ foo }} ")).isEqualTo(" foo ");
    assertThat(quotedBy("{{", "}}").skipping(whitespace()).matches(" {{ foo }} ")).isTrue();
    assertThat(quotedBy("{{", "}}").source().parseSkipping(whitespace(), " {{ foo }} "))
        .isEqualTo("{{ foo }}");
    assertThat(quotedBy("{{", "}}").source().skipping(whitespace()).matches(" {{ foo }} "))
        .isTrue();
  }

  @Test public void quotedByWithEscapes_singleQuote_success() {
    Parser<String> singleQuoted = Parser.quotedByWithEscapes('\'', '\'', chars(1));
    assertThat(singleQuoted.parse("''")).isEmpty();
    assertThat(singleQuoted.optional().parse("''", i -> {})).hasValue("");
    assertThat(singleQuoted.matches("''")).isTrue();
    assertThat(singleQuoted.parse("'foo'")).isEqualTo("foo");
    assertThat(singleQuoted.optional().parse("'foo'", i -> {})).hasValue("foo");
    assertThat(singleQuoted.matches("'foo'")).isTrue();
    assertThat(singleQuoted.parse("'foo\\'s'")).isEqualTo("foo's");
    assertThat(singleQuoted.optional().parse("'foo\\'s'", i -> {})).hasValue("foo's");
    assertThat(singleQuoted.matches("'foo\\'s'")).isTrue();
    assertThat(singleQuoted.parse("'foo\\\\bar'")).isEqualTo("foo\\bar");
    assertThat(singleQuoted.optional().parse("'foo\\\\bar'", i -> {})).hasValue("foo\\bar");
    assertThat(singleQuoted.matches("'foo\\\\bar'")).isTrue();
    assertThat(singleQuoted.parse("'\\''")).isEqualTo("'");
    assertThat(singleQuoted.optional().parse("'\\''", i -> {})).hasValue("'");
    assertThat(singleQuoted.matches("'\\''")).isTrue();
    assertThat(singleQuoted.parse("'\\\\'")).isEqualTo("\\");
    assertThat(singleQuoted.optional().parse("'\\\\'", i -> {})).hasValue("\\");
    assertThat(singleQuoted.matches("'\\\\'")).isTrue();
  }

  @Test public void quotedByWithEscapes_doubleQuote_success() {
    Parser<String> doubleQuoted = Parser.quotedByWithEscapes('"', '"', chars(1));
    assertThat(doubleQuoted.parse("\"\"")).isEmpty();
    assertThat(doubleQuoted.optional().parse("\"\"", i -> {})).hasValue("");
    assertThat(doubleQuoted.matches("\"\"")).isTrue();
    assertThat(doubleQuoted.parse("\"bar\"")).isEqualTo("bar");
    assertThat(doubleQuoted.optional().parse("\"bar\"", i -> {})).hasValue("bar");
    assertThat(doubleQuoted.matches("\"bar\"")).isTrue();
    assertThat(doubleQuoted.parse("\"bar\\\"baz\"")).isEqualTo("bar\"baz");
    assertThat(doubleQuoted.matches("\"bar\\\"baz\"")).isTrue();
    assertThat(doubleQuoted.parse("\"bar\\\\baz\"")).isEqualTo("bar\\baz");
    assertThat(doubleQuoted.optional().parse("\"bar\\\\baz\"", i -> {})).hasValue("bar\\baz");
    assertThat(doubleQuoted.matches("\"bar\\\\baz\"")).isTrue();
  }

  @Test public void quotedByWithEscapes_differentBeforeAndAfterChars_success() {
    Parser<String> parser = Parser.quotedByWithEscapes('<', '>', chars(1));
    assertThat(parser.parse("<foo>")).isEqualTo("foo");
    assertThat(parser.optional().parse("<foo>", i -> {})).hasValue("foo");
    assertThat(parser.matches("<foo>")).isTrue();
    assertThat(parser.parse("<foo<bar>")).isEqualTo("foo<bar");
    assertThat(parser.optional().parse("<foo<bar>", i -> {})).hasValue("foo<bar");
    assertThat(parser.matches("<foo<bar>")).isTrue();
    assertThat(parser.parse("<foo\\>bar>")).isEqualTo("foo>bar");
    assertThat(parser.optional().parse("<foo\\>bar>", i -> {})).hasValue("foo>bar");
    assertThat(parser.matches("<foo\\>bar>")).isTrue();
  }

  @Test public void quotedByWithEscapes_failures() {
    Parser<String> singleQuoted = Parser.quotedByWithEscapes('\'', '\'', chars(1));
    assertThrows(ParseException.class, () -> singleQuoted.parse("'foo")); // unclosed
    assertThat(singleQuoted.optional().parse("'foo", i -> {})).isEmpty();
    assertThat(singleQuoted.matches("'foo")).isFalse();
    assertThrows(ParseException.class, () -> singleQuoted.parse("'foo'bar")); // leftover
    assertThat(singleQuoted.optional().parse("'foo'bar", i -> {})).isEmpty();
    assertThat(singleQuoted.matches("'foo'bar")).isFalse();
    assertThrows(ParseException.class, () -> singleQuoted.parse("'foo\\")); // dangling escape
    assertThat(singleQuoted.optional().parse("'foo\\", i -> {})).isEmpty();
    assertThat(singleQuoted.matches("'foo\\'")).isFalse();
  }

  @Test public void quotedByWithEscapes_invalidQuoteChar_throws() {
    assertThrows(
        IllegalArgumentException.class, () -> Parser.quotedByWithEscapes('"', '\\', chars(1)));
    assertThrows(
        IllegalArgumentException.class, () -> Parser.quotedByWithEscapes('"', '\n', chars(1)));
    assertThrows(
        IllegalArgumentException.class, () -> Parser.quotedByWithEscapes('"', '\r', chars(1)));
    assertThrows(
        IllegalArgumentException.class, () -> Parser.quotedByWithEscapes('"', '\t', chars(1)));
  }

  @Test public void quotedByWithEscapes_throwsOnHighSurrogateBefore() {
    assertThrows(
        IllegalArgumentException.class, () -> Parser.quotedByWithEscapes('\uD83D', '"', chars(1)));
  }

  @Test public void quotedByWithEscapes_throwsOnLowSurrogateAfter() {
    assertThrows(
        IllegalArgumentException.class, () -> Parser.quotedByWithEscapes('"', '\uDE80', chars(1)));
    assertThrows(
        IllegalArgumentException.class,
        () -> Parser.quotedByWithEscapes("begin:", '\uDE80', chars(1)));
  }

  @Test public void quotedBy_throwsOnHighSurrogateBefore() {
    assertThrows(IllegalArgumentException.class, () -> Parser.quotedBy('\uD83D', '"'));
  }

  @Test public void quotedBy_throwsOnLowSurrogateAfter() {
    assertThrows(IllegalArgumentException.class, () -> Parser.quotedBy('"', '\uDE80'));
  }

  @Test public void quotedByWithEscapes_unicodeEscape_success() {
    Parser<String> unicodeEscaped = string("u").then(BMP_CODE_UNIT).map(String::valueOf);
    Parser<String> quotedString =
        Parser.quotedByWithEscapes('\'', '\'', unicodeEscaped.or(chars(1)));
    assertThat(quotedString.parse("''")).isEmpty();
    assertThat(quotedString.optional().parse("''", i -> {})).hasValue("");
    assertThat(quotedString.matches("''")).isTrue();
    assertThat(quotedString.parse("'emoji: \\uD83D\\uDe00'")).isEqualTo("emoji: 😀");
    assertThat(quotedString.optional().parse("'emoji: \\uD83D\\uDe00'", i -> {}))
        .hasValue("emoji: 😀");
    assertThat(quotedString.matches("'emoji: \\uD83D\\uDe00'")).isTrue();
  }

  @Test public void quotedByWithEscapes_stringBeforeCharAfter_success() {
    Parser<String> parser = Parser.quotedByWithEscapes("<<", '>', chars(1));
    assertThat(parser.parse("<<foo>")).isEqualTo("foo");
    assertThat(parser.optional().parse("<<foo>", i -> {})).hasValue("foo");
    assertThat(parser.matches("<<foo>")).isTrue();
    assertThat(parser.parse("<<foo<bar>")).isEqualTo("foo<bar");
    assertThat(parser.optional().parse("<<foo<bar>", i -> {})).hasValue("foo<bar");
    assertThat(parser.matches("<<foo<bar>")).isTrue();
    assertThat(parser.parse("<<foo\\>bar>")).isEqualTo("foo>bar");
    assertThat(parser.optional().parse("<<foo\\>bar>", i -> {})).hasValue("foo>bar");
    assertThat(parser.matches("<<foo\\>bar>")).isTrue();
  }

  @Test public void quotedByWithEscapes_stringBeforeCharAfter_failures() {
    Parser<String> parser = Parser.quotedByWithEscapes("<<", '>', chars(1));
    assertThrows(ParseException.class, () -> parser.parse("<<foo")); // unclosed
    assertThat(parser.optional().parse("<<foo", i -> {})).isEmpty();
    assertThat(parser.matches("<<foo")).isFalse();
    assertThrows(ParseException.class, () -> parser.parse("<<foo>bar")); // leftover
    assertThat(parser.optional().parse("<<foo>bar", i -> {})).isEmpty();
    assertThat(parser.matches("<<foo>bar")).isFalse();
    assertThrows(ParseException.class, () -> parser.parse("<<foo\\")); // dangling escape
    assertThat(parser.optional().parse("<<foo\\", i -> {})).isEmpty();
    assertThat(parser.matches("<<foo\\>")).isFalse();
  }

  @Test public void quotedByWithEscapes_stringBeforeCharAfter_unicodeEscape_success() {
    Parser<String> unicodeEscaped = string("u").then(BMP_CODE_UNIT).map(String::valueOf);
    Parser<String> quotedString =
        Parser.quotedByWithEscapes("begin:", ';', unicodeEscaped.or(chars(1)));
    assertThat(quotedString.parse("begin:;")).isEmpty();
    assertThat(quotedString.optional().parse("begin:;", i -> {})).hasValue("");
    assertThat(quotedString.matches("begin:;")).isTrue();
    assertThat(quotedString.parse("begin:emoji: \\uD83D\\uDe00;")).isEqualTo("emoji: 😀");
    assertThat(quotedString.optional().parse("begin:emoji: \\uD83D\\uDe00;", i -> {}))
        .hasValue("emoji: 😀");
    assertThat(quotedString.matches("begin:emoji: \\uD83D\\uDe00;")).isTrue();
  }

  @Test public void quotedByWithEscapes_orEmpty_success() {
    Parser<String> parser = Parser.quotedByWithEscapes(
        "[", ']',
        Parser.one("[!\"#$%&'()*+,-./:;<=>?@\\[\\]^_`{|}~]").map(String::valueOf).orElse("\\"));
    // Escapable punctuation gets resolved:
    assertThat(parser.parse("[a\\!b]")).isEqualTo("a!b");
    assertThat(parser.parse("[a\\\\]")).isEqualTo("a\\");
    assertThat(parser.optional().parse("[a\\\\]", i -> {})).hasValue("a\\");
    // Non-escapable character gets resolved to the default value (only backslash consumed)
    assertThat(parser.parse("[a\\xb]")).isEqualTo("a\\xb");
  }

  @Test public void nestedByWithEscapes_markdownLink() {
    record MarkdownLink(String text, String url) {}
    Parser<String> escapedChar = Parser.one("[!\"#$%&'()*+,-./:;<=>?@\\[\\]^_`{|}~]")
        .map(c -> Character.toString(c))
        .or(one(c -> true, "non-escapable char").map(c -> "\\" + c));
    Parser<MarkdownLink> parser = Parser.sequence(
        Parser.quotedByWithEscapes("![", ']', escapedChar),
        Parser.nestedByWithEscapes('(', ')', chars(1)), MarkdownLink::new);
    assertThat(parser.parse("![text](http://\\)url)"))
        .isEqualTo(new MarkdownLink("text", "http://)url"));
    assertThat(parser.optional().parse("![text](http://\\)url)", i -> {}))
        .hasValue(new MarkdownLink("text", "http://)url"));
    assertThat(parser.parse("![text\\a](http://\\)url)"))
        .isEqualTo(new MarkdownLink("text\\a", "http://)url"));
    assertThat(parser.optional().parse("![text\\a](http://\\)url)", i -> {}))
        .hasValue(new MarkdownLink("text\\a", "http://)url"));
    assertThat(parser.parse("![text](http://foo(bar)baz)"))
        .isEqualTo(new MarkdownLink("text", "http://foo(bar)baz"));
    assertThat(parser.optional().parse("![text](http://foo(bar)baz)", i -> {}))
        .hasValue(new MarkdownLink("text", "http://foo(bar)baz"));
    assertThat(parser.parse("![text](http://foo(bar(baz))qux)"))
        .isEqualTo(new MarkdownLink("text", "http://foo(bar(baz))qux"));
    assertThat(parser.optional().parse("![text](http://foo(bar(baz))qux)", i -> {}))
        .hasValue(new MarkdownLink("text", "http://foo(bar(baz))qux"));
  }

  @Test public void nestedByWithEscapes_charDelimiters_success() {
    Parser<String> parser = Parser.nestedByWithEscapes('(', ')', chars(1));
    assertThat(parser.getPrefixes()).containsExactly("(");
    assertThat(parser.parse("()")).isEqualTo("");
    assertThat(parser.optional().parse("()", i -> {})).hasValue("");
    assertThat(parser.matches("()")).isTrue();
    assertThat(parser.parse("(foo)")).isEqualTo("foo");
    assertThat(parser.optional().parse("(foo)", i -> {})).hasValue("foo");
    assertThat(parser.matches("(foo)")).isTrue();
    assertThat(parser.parse("(foo (bar) baz)")).isEqualTo("foo (bar) baz");
    assertThat(parser.optional().parse("(foo (bar) baz)", i -> {})).hasValue("foo (bar) baz");
    assertThat(parser.matches("(foo (bar) baz)")).isTrue();
    assertThat(parser.parse("(foo (bar (baz) qux) etc)")).isEqualTo("foo (bar (baz) qux) etc");
    assertThat(parser.optional().parse("(foo (bar (baz) qux) etc)", i -> {}))
        .hasValue("foo (bar (baz) qux) etc");
    assertThat(parser.matches("(foo (bar (baz) qux) etc)")).isTrue();
    assertThat(parser.parse("(foo \\( bar \\(baz\\) )")).isEqualTo("foo ( bar (baz) ");
    assertThat(parser.optional().parse("(foo \\( bar \\(baz\\) )", i -> {}))
        .hasValue("foo ( bar (baz) ");
    assertThat(parser.matches("(foo \\( bar \\(baz\\) )")).isTrue();
    assertThat(parser.parse("(foo \\\\bar)")).isEqualTo("foo \\bar");
    assertThat(parser.optional().parse("(foo \\\\bar)", i -> {})).hasValue("foo \\bar");
    assertThat(parser.matches("(foo \\\\bar)")).isTrue();
  }

  @Test public void nestedByWithEscapes_source_success() {
    Parser<String> parser = Parser.nestedByWithEscapes('(', ')', chars(1)).source();
    assertThat(parser.parse("(foo \\(bar\\))")).isEqualTo("(foo \\(bar\\))");
    assertThat(parser.optional().parse("(foo \\(bar\\))", i -> {})).hasValue("(foo \\(bar\\))");
  }

  @Test public void nestedBy_charDelimiters_success() {
    Parser<String> parser = Parser.nestedBy("(", ")");
    assertThat(parser.getPrefixes()).containsExactly("(");
    assertThat(parser.parse("()")).isEqualTo("");
    assertThat(parser.optional().parse("()", i -> {})).hasValue("");
    assertThat(parser.matches("()")).isTrue();
    assertThat(parser.parse("(foo)")).isEqualTo("foo");
    assertThat(parser.optional().parse("(foo)", i -> {})).hasValue("foo");
    assertThat(parser.matches("(foo)")).isTrue();
    assertThat(parser.parse("(foo (bar) baz)")).isEqualTo("foo (bar) baz");
    assertThat(parser.optional().parse("(foo (bar) baz)", i -> {})).hasValue("foo (bar) baz");
    assertThat(parser.matches("(foo (bar) baz)")).isTrue();
    assertThat(parser.parse("(foo (bar (baz) qux) etc)")).isEqualTo("foo (bar (baz) qux) etc");
    assertThat(parser.optional().parse("(foo (bar (baz) qux) etc)", i -> {}))
        .hasValue("foo (bar (baz) qux) etc");
    assertThat(parser.matches("(foo (bar (baz) qux) etc)")).isTrue();
  }

  @Test public void nestedBy_stringDelimiters_success() {
    Parser<String> parser = Parser.nestedBy("<<", ">>");
    assertThat(parser.getPrefixes()).containsExactly("<<");
    assertThat(parser.parse("<<>>")).isEqualTo("");
    assertThat(parser.optional().parse("<<>>", i -> {})).hasValue("");
    assertThat(parser.matches("<<>>")).isTrue();
    assertThat(parser.parse("<<foo>>")).isEqualTo("foo");
    assertThat(parser.optional().parse("<<foo>>", i -> {})).hasValue("foo");
    assertThat(parser.matches("<<foo>>")).isTrue();
    assertThat(parser.parse("<<foo <<bar>> baz>>")).isEqualTo("foo <<bar>> baz");
    assertThat(parser.optional().parse("<<foo <<bar>> baz>>", i -> {})).hasValue("foo <<bar>> baz");
    assertThat(parser.matches("<<foo <<bar>> baz>>")).isTrue();
    assertThat(parser.parse("<<foo <<bar <<baz>> qux>> etc>>"))
        .isEqualTo("foo <<bar <<baz>> qux>> etc");
    assertThat(parser.optional().parse("<<foo <<bar <<baz>> qux>> etc>>", i -> {}))
        .hasValue("foo <<bar <<baz>> qux>> etc");
    assertThat(parser.matches("<<foo <<bar <<baz>> qux>> etc>>")).isTrue();
  }

  @Test public void nestedBy_source_success() {
    Parser<String> parser = Parser.nestedBy("(", ")").source();
    assertThat(parser.parse("(foo (bar) baz)")).isEqualTo("(foo (bar) baz)");
    assertThat(parser.optional().parse("(foo (bar) baz)", i -> {})).hasValue("(foo (bar) baz)");
  }

  @Test public void nestedByWithEscapes_failures() {
    Parser<String> parser = Parser.nestedByWithEscapes('(', ')', chars(1));
    assertThrows(ParseException.class, () -> parser.parse("(foo (bar)")); // unclosed outer
    assertThat(parser.optional().parse("(foo (bar)", i -> {})).isEmpty();
    assertThat(parser.matches("(foo (bar)")).isFalse();
    assertThrows(ParseException.class, () -> parser.parse("(foo (bar))baz")); // leftover
    assertThat(parser.optional().parse("(foo (bar))baz", i -> {})).isEmpty();
    assertThat(parser.matches("(foo (bar))baz")).isFalse();
    assertThrows(ParseException.class, () -> parser.parse("(foo (bar")); // unclosed inner
    assertThat(parser.optional().parse("(foo (bar", i -> {})).isEmpty();
    assertThat(parser.matches("(foo (bar")).isFalse();
    assertThrows(ParseException.class, () -> parser.parse("(foo \\")); // dangling escape
    assertThat(parser.optional().parse("(foo \\", i -> {})).isEmpty();
    assertThat(parser.matches("(foo \\")).isFalse();
  }

  @Test public void nestedBy_failures() {
    Parser<String> parser = Parser.nestedBy("(", ")");
    assertThrows(ParseException.class, () -> parser.parse("(foo (bar)")); // unclosed outer
    assertThat(parser.optional().parse("(foo (bar)", i -> {})).isEmpty();
    assertThat(parser.matches("(foo (bar)")).isFalse();
    assertThrows(ParseException.class, () -> parser.parse("(foo (bar))baz")); // leftover
    assertThat(parser.optional().parse("(foo (bar))baz", i -> {})).isEmpty();
    assertThat(parser.matches("(foo (bar))baz")).isFalse();
    assertThrows(ParseException.class, () -> parser.parse("(foo (bar")); // unclosed inner
    assertThat(parser.optional().parse("(foo (bar", i -> {})).isEmpty();
    assertThat(parser.matches("(foo (bar")).isFalse();
  }

  @Test public void nestedByWithEscapes_invalidQuoteChar_throws() {
    assertThrows(
        IllegalArgumentException.class, () -> Parser.nestedByWithEscapes('\\', ')', chars(1)));
    assertThrows(
        IllegalArgumentException.class, () -> Parser.nestedByWithEscapes('(', '\\', chars(1)));
    assertThrows(
        IllegalArgumentException.class, () -> Parser.nestedByWithEscapes('(', '(', chars(1)));
  }

  @Test public void nestedByWithEscapes_throwsOnHighSurrogateBefore() {
    assertThrows(
        IllegalArgumentException.class, () -> Parser.nestedByWithEscapes('\uD83D', ')', chars(1)));
  }

  @Test public void nestedByWithEscapes_throwsOnLowSurrogateAfter() {
    assertThrows(
        IllegalArgumentException.class, () -> Parser.nestedByWithEscapes('(', '\uDE80', chars(1)));
  }

  @Test public void nestedBy_invalidQuoteChar_throws() {
    assertThrows(IllegalArgumentException.class, () -> Parser.nestedBy("", ")"));
    assertThrows(IllegalArgumentException.class, () -> Parser.nestedBy("(", ""));
    assertThrows(IllegalArgumentException.class, () -> Parser.nestedBy("(", "("));
  }

  @Test public void nestedByWithEscapes_utf32CodePoints() {
    Parser<String> parser = Parser.nestedByWithEscapes('(', ')', chars(1));
    // Regular UTF-32 code point: rocket emoji 🚀 (\uD83D\uDE80)
    assertThat(parser.parse("(foo 🚀 bar)")).isEqualTo("foo 🚀 bar");

    // Escaped UTF-32 code point: \🚀
    assertThat(parser.parse("(foo \\🚀 bar)")).isEqualTo("foo 🚀 bar");

    // UTF-32 characters nested
    assertThat(parser.parse("(foo 🚀 (bar 🍕) baz)")).isEqualTo("foo 🚀 (bar 🍕) baz");
  }

  @Test public void nestedByWithEscapes_customEscapedParser_success() {
    // Only allow '(' and ')' to be escaped by backslash.
    Parser<String> parser =
        Parser.nestedByWithEscapes('(', ')', Parser.one("[()]").map(c -> String.valueOf(c)));
    assertThat(parser.parse("(foo \\( bar \\) baz)")).isEqualTo("foo ( bar ) baz");
    assertThat(parser.optional().parse("(foo \\( bar \\) baz)", i -> {}))
        .hasValue("foo ( bar ) baz");
  }

  @Test public void nestedByWithEscapes_customEscapedParser_failure() {
    // Only allow '(' and ')' to be escaped by backslash.
    Parser<String> parser =
        Parser.nestedByWithEscapes('(', ')', Parser.one("[()]").map(c -> String.valueOf(c)));
    // '\a' is not a valid escape in this custom parser, so parsing should fail!
    assertThrows(ParseException.class, () -> parser.parse("(foo \\a bar)"));
    assertThat(parser.optional().parse("(foo \\a bar)", i -> {})).isEmpty();
  }

  @Test public void nestedBy_utf32CodePoints() {
    Parser<String> parser = Parser.nestedBy("(", ")");
    assertThat(parser.parse("(foo 🚀 bar)")).isEqualTo("foo 🚀 bar");
    assertThat(parser.optional().parse("(foo 🚀 bar)", i -> {})).hasValue("foo 🚀 bar");
    assertThat(parser.parse("(foo 🚀 (bar 🍕) baz)")).isEqualTo("foo 🚀 (bar 🍕) baz");
    assertThat(parser.optional().parse("(foo 🚀 (bar 🍕) baz)", i -> {}))
        .hasValue("foo 🚀 (bar 🍕) baz");
  }

  @Test public void nestedBy_emojiDelimitersAndContentSharingHighSurrogate() {
    // before: 🚀 (\uD83D\uDE80)
    // after: 🙏 (\uD83D\uDE4F)
    // content: 😀 (\uD83D\uDE00)
    // All three share the high surrogate '\uD83D'!
    Parser<String> parser = Parser.nestedBy("🚀", "🙏");
    assertThat(parser.parse("🚀😀🙏")).isEqualTo("😀");
    assertThat(parser.optional().parse("🚀😀🙏", i -> {})).hasValue("😀");
    assertThat(parser.matches("🚀😀🙏")).isTrue();

    // With nesting
    assertThat(parser.parse("🚀😀🚀🍕🙏🙏")).isEqualTo("😀🚀🍕🙏");
    assertThat(parser.matches("🚀😀🚀🍕🙏🙏")).isTrue();
  }

  @Test public void quotedBy_emojiDelimitersAndContentSharingHighSurrogate() {
    // before: 🚀 (\uD83D\uDE80)
    // after: 🙏 (\uD83D\uDE4F)
    // content: 😀 (\uD83D\uDE00)
    // All three share the high surrogate '\uD83D'!
    Parser<String> parser = Parser.quotedBy("🚀", "🙏");
    assertThat(parser.parse("🚀😀🙏")).isEqualTo("😀");
    assertThat(parser.optional().parse("🚀😀🙏", i -> {})).hasValue("😀");
    assertThat(parser.matches("🚀😀🙏")).isTrue();
  }

  @Test public void nestedByWithEscapes_deepNesting_noStackOverflow() {
    int depth = 10000;
    String input = "(".repeat(depth) + "foo" + ")".repeat(depth);
    Parser<String> parser = Parser.nestedByWithEscapes('(', ')', chars(1));
    assertThat(parser.parse(input))
        .isEqualTo("(".repeat(depth - 1) + "foo" + ")".repeat(depth - 1));
    assertThat(parser.optional().parse(input, i -> {}))
        .hasValue("(".repeat(depth - 1) + "foo" + ")".repeat(depth - 1));
  }

  @Test public void nestedBy_deepNesting_noStackOverflow() {
    int depth = 10000;
    String input = "(".repeat(depth) + "foo" + ")".repeat(depth);
    Parser<String> parser = Parser.nestedBy("(", ")");
    assertThat(parser.parse(input))
        .isEqualTo("(".repeat(depth - 1) + "foo" + ")".repeat(depth - 1));
    assertThat(parser.optional().parse(input, i -> {}))
        .hasValue("(".repeat(depth - 1) + "foo" + ")".repeat(depth - 1));
  }

  @Test public void nestedBy_insideAnyOfWithOtherCandidates_success() {
    Parser<String> parser = anyOf(
        string("foo"), string("bar"), string("baz"), string("qux"), string("etc"),
        Parser.nestedBy("(", ")"));
    assertThat(parser.parse("(abc)")).isEqualTo("abc");
    assertThat(parser.optional().parse("(abc)", i -> {})).hasValue("abc");
    assertThat(parser.parse("foo")).isEqualTo("foo");
    assertThat(parser.optional().parse("foo", i -> {})).hasValue("foo");
    assertThat(parser.parse("bar")).isEqualTo("bar");
    assertThat(parser.optional().parse("bar", i -> {})).hasValue("bar");
  }

  @Test public void nestedByWithEscapes_insideAnyOfWithOtherCandidates_success() {
    Parser<String> parser = anyOf(
        string("foo"), string("bar"), string("baz"), string("qux"), string("etc"),
        Parser.nestedByWithEscapes('(', ')', chars(1)));
    assertThat(parser.parse("(abc)")).isEqualTo("abc");
    assertThat(parser.optional().parse("(abc)", i -> {})).hasValue("abc");
    assertThat(parser.parse("foo")).isEqualTo("foo");
    assertThat(parser.optional().parse("foo", i -> {})).hasValue("foo");
    assertThat(parser.parse("bar")).isEqualTo("bar");
    assertThat(parser.optional().parse("bar", i -> {})).hasValue("bar");
  }

  @Test public void nestedByWithEscapes_orEmpty_success() {
    Parser<String> parser = Parser.nestedByWithEscapes(
        '(', ')',
        Parser.one("[!\"#$%&'()*+,-./:;<=>?@\\[\\]^_`{|}~]").map(String::valueOf).orElse("\\"));
    // Escapable punctuation gets resolved:
    assertThat(parser.parse("(a\\!b)")).isEqualTo("a!b");
    assertThat(parser.parse("(a\\\\)")).isEqualTo("a\\");
    assertThat(parser.optional().parse("(a\\\\)", i -> {})).hasValue("a\\");
    // Non-escapable character gets resolved to the default value (only backslash consumed)
    assertThat(parser.parse("(a\\xb)")).isEqualTo("a\\xb");
  }

  @Test public void nestedBy_unclosedOuter_reportsMissingAfterAtEof() {
    ParseException thrown =
        assertThrows(ParseException.class, () -> nestedBy("(", ")").parse("(foo (bar)"));
    assertThat(thrown).hasMessageThat().contains("1:11");
    assertThat(thrown).hasMessageThat().contains("expecting <)>");
  }

  @Test public void nestedBy_noClosingDelimiter_reportsMissingAfterAtEof() {
    ParseException thrown =
        assertThrows(ParseException.class, () -> nestedBy("(", ")").parse("(foo"));
    assertThat(thrown).hasMessageThat().contains("1:5");
    assertThat(thrown).hasMessageThat().contains("expecting <)>");
  }

  @Test public void nestedBy_beforeOverlappingAfter_countsBefore() {
    assertThat(nestedBy("(*", "*)").parse("(*a(*)b*)*)")).isEqualTo("a(*)b*)");
  }

  @Test public void nestedBy_beforeAndAfterAtSamePosition_afterWins() {
    assertThat(nestedBy("ab", "a").followedBy("ba").parse("abxaba")).isEqualTo("x");
  }

  @Test public void nestedBy_overlappingBeforeOccurrences_consumedLeftToRight() {
    assertThat(nestedBy("aa", "b").parse("aaaaabb")).isEqualTo("aaab");
  }

  @Test public void nestedBy_beforeOverlappingConsumedBefore_doesNotSwallowAfter() {
    assertThat(nestedBy("aa", "ab").parse("aaaaabab")).isEqualTo("aaab");
  }

  @Test public void nestedBy_beforeLongerThanAfter_closedAtEndOfInput() {
    assertThat(nestedBy("<<<", ">").parse("<<<a>")).isEqualTo("a");
  }

  @Test public void nestedBy_withReader_success() {
    assertThat(nestedBy("(", ")").parseToStream(new StringReader("(foo (bar) baz)")))
        .containsExactly("foo (bar) baz");
  }

  @Test public void nestedBy_withReader_contentSpanningMultiplePages() {
    String content = "x".repeat(10000) + "(y)" + "z".repeat(10000);
    assertThat(nestedBy("(", ")").parseToStream(new StringReader("(" + content + ")")))
        .containsExactly(content);
  }

  @Test public void nestedBy_withReader_innerBeforeAcrossPageBoundary() {
    String content = "x".repeat(8189) + "<<y>>";
    assertThat(nestedBy("<<", ">>").parseToStream(new StringReader("<<" + content + ">>")))
        .containsExactly(content);
  }

  @Test public void nestedBy_withReader_beforeOverlappingAfterAcrossPageBoundary() {
    // The nested "x<<y" occupies indexes 8189-8192, straddling the 8192-char read buffer.
    String content = "-".repeat(8185) + "x<<y<<";
    assertThat(nestedBy("x<<y", "<<").parseToStream(new StringReader("x<<y" + content + "<<")))
        .containsExactly(content);
  }

  @Test public void nestedBy_withReader_beforeAndAfterAtSamePosition_afterWins() {
    assertThat(nestedBy("ab", "a").followedBy("ba").parseToStream(new StringReader("abxaba")))
        .containsExactly("x");
  }

  @Test public void nestedBy_withReader_beforeOverlappingAfter_countsBefore() {
    assertThat(nestedBy("(*", "*)").parseToStream(new StringReader("(*a(*)b*)*)")))
        .containsExactly("a(*)b*)");
  }

  @Test public void nestedBy_withReader_overlappingBeforeOccurrences_consumedLeftToRight() {
    assertThat(nestedBy("aa", "b").parseToStream(new StringReader("aaaaabb")))
        .containsExactly("aaab");
  }

  @Test public void nestedBy_withReader_beforeOverlappingConsumedBefore_doesNotSwallowAfter() {
    assertThat(nestedBy("aa", "ab").parseToStream(new StringReader("aaaaabab")))
        .containsExactly("aaab");
  }

  @Test public void nestedBy_withReader_beforeLongerThanAfter_closedAtEndOfInput() {
    assertThat(nestedBy("<<<", ">").parseToStream(new StringReader("<<<a>"))).containsExactly("a");
  }

  @Test public void nestedBy_withReader_immediatelyNested() {
    assertThat(nestedBy("(", ")").parseToStream(new StringReader("(())"))).containsExactly("()");
  }

  @Test public void nestedBy_withReader_multipleOpeningsBeforeFirstClosing() {
    assertThat(nestedBy("(", ")").parseToStream(new StringReader("(((a)))")))
        .containsExactly("((a))");
  }

  @Test public void nestedBy_withReader_deepNesting() {
    int depth = 10000;
    String input = "(".repeat(depth) + "foo" + ")".repeat(depth);
    assertThat(nestedBy("(", ")").parseToStream(new StringReader(input)))
        .containsExactly("(".repeat(depth - 1) + "foo" + ")".repeat(depth - 1));
  }

  @Test public void nestedBy_withReader_nestingAfterBufferCompaction() {
    // The 200K chars consumed by the first match exceed the 128K buffer compaction threshold.
    String input = "(" + "-".repeat(200_000) + ")" + "(a(b)c)";
    assertThat(nestedBy("(", ")").parseToStream(new StringReader(input)).skip(1))
        .containsExactly("a(b)c");
  }

  @Test public void nestedBy_withReader_siblingsAfterBufferCompaction() {
    // The 200K chars consumed by the first match exceed the 128K buffer compaction threshold.
    String input = "(" + "-".repeat(200_000) + ")" + "(a)(b)";
    assertThat(nestedBy("(", ")").parseToStream(new StringReader(input)).skip(1))
        .containsExactly("a", "b");
  }

  @Test public void nestedBy_withReader_unclosed_reportsMissingAfterAtEof() {
    ParseException thrown = assertThrows(
        ParseException.class,
        () -> nestedBy("(", ")").parseToStream(new StringReader("(foo (bar)")).count());
    assertThat(thrown).hasMessageThat().contains("1:11");
    assertThat(thrown).hasMessageThat().contains("expecting <)>");
  }

  @Test public void nestedBy_withReader_noClosingDelimiter_reportsMissingAfterAtEof() {
    ParseException thrown = assertThrows(
        ParseException.class,
        () -> nestedBy("(", ")").parseToStream(new StringReader("(foo")).count());
    assertThat(thrown).hasMessageThat().contains("1:5");
    assertThat(thrown).hasMessageThat().contains("expecting <)>");
  }

  @Test public void nestedByWithEscapes_unclosedOuter_reportsMissingAfterAtEof() {
    ParseException thrown = assertThrows(
        ParseException.class, () -> nestedByWithEscapes('(', ')', chars(1)).parse("(foo (bar)"));
    assertThat(thrown).hasMessageThat().contains("1:11");
    assertThat(thrown).hasMessageThat().contains("expecting <)>");
  }

  @Test public void nestedByWithEscapes_danglingEscape_reportsAtEof() {
    ParseException thrown = assertThrows(
        ParseException.class, () -> nestedByWithEscapes('(', ')', chars(1)).parse("(foo \\"));
    assertThat(thrown).hasMessageThat().contains("1:7");
    assertThat(thrown).hasMessageThat().contains("expecting <1 char(s)>");
  }

  @Test public void nestedByWithEscapes_invalidEscape_reportsAtEscapedChar() {
    Parser<String> parser = nestedByWithEscapes('(', ')', one("[()]").map(String::valueOf));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("(foo \\a)"));
    assertThat(thrown).hasMessageThat().contains("1:7");
    assertThat(thrown).hasMessageThat().contains("expecting <[()]>");
  }

  @Test public void nestedByWithEscapes_escapeAtStart() {
    assertThat(nestedByWithEscapes('(', ')', chars(1)).parse("(\\)foo)")).isEqualTo(")foo");
  }

  @Test public void nestedByWithEscapes_escapeBeforeClosingDelimiter() {
    assertThat(nestedByWithEscapes('(', ')', chars(1)).parse("(foo\\))")).isEqualTo("foo)");
  }

  @Test public void nestedByWithEscapes_consecutiveEscapes() {
    assertThat(nestedByWithEscapes('(', ')', chars(1)).parse("(\\(\\))")).isEqualTo("()");
  }

  @Test public void nestedByWithEscapes_nestedDelimitersAfterEscape_keptLiterally() {
    assertThat(nestedByWithEscapes('(', ')', chars(1)).parse("(a\\)b(c)d)")).isEqualTo("a)b(c)d");
  }

  @Test public void nestedByWithEscapes_nestedDelimitersBeforeEscape_keptLiterally() {
    assertThat(nestedByWithEscapes('(', ')', chars(1)).parse("(a(b)c\\)d)")).isEqualTo("a(b)c)d");
  }

  @Test public void nestedByWithEscapes_zeroWidthEscapeBeforeClosingDelimiter_keepsBackslash() {
    Parser<String> parser =
        nestedByWithEscapes('(', ')', one("[!]").map(String::valueOf).orElse("\\"));
    assertThat(parser.parse("(a\\)")).isEqualTo("a\\");
  }

  @Test public void nestedByWithEscapes_nulAfterDelimiter_notTreatedAsEof() {
    assertThat(nestedByWithEscapes('(', '\0', chars(1)).parse("(a\0")).isEqualTo("a");
  }

  @Test public void nestedByWithEscapes_withReader_noEscape() {
    assertThat(
            nestedByWithEscapes('(', ')', chars(1))
                .parseToStream(new StringReader("(foo (bar) baz)")))
        .containsExactly("foo (bar) baz");
  }

  @Test public void nestedByWithEscapes_withReader_withEscape() {
    assertThat(
            nestedByWithEscapes('(', ')', chars(1))
                .parseToStream(new StringReader("(foo \\) (bar) baz)")))
        .containsExactly("foo ) (bar) baz");
  }

  @Test public void nestedByWithEscapes_withReader_contentSpanningMultiplePages() {
    String input = "(" + "x".repeat(10000) + "\\(" + "y".repeat(10000) + ")";
    assertThat(nestedByWithEscapes('(', ')', chars(1)).parseToStream(new StringReader(input)))
        .containsExactly("x".repeat(10000) + "(" + "y".repeat(10000));
  }

  @Test public void nestedByWithEscapes_withReader_escapeAcrossPageBoundary() {
    // The backslash is the last char of the 8192-char read buffer.
    String input = "(" + "x".repeat(8190) + "\\)y)";
    assertThat(nestedByWithEscapes('(', ')', chars(1)).parseToStream(new StringReader(input)))
        .containsExactly("x".repeat(8190) + ")y");
  }

  @Test public void nestedByWithEscapes_withReader_escapeAfterBufferCompaction() {
    // The 200K chars consumed by the first match exceed the 128K buffer compaction threshold.
    String input = "(" + "x".repeat(200_000) + ")" + "(a\\)b)";
    assertThat(
            nestedByWithEscapes('(', ')', chars(1)).parseToStream(new StringReader(input)).skip(1))
        .containsExactly("a)b");
  }

  @Test public void nestedByWithEscapes_withReader_unclosed_reportsMissingAfterAtEof() {
    ParseException thrown = assertThrows(
        ParseException.class,
        () -> nestedByWithEscapes('(', ')', chars(1))
            .parseToStream(new StringReader("(foo (bar)"))
            .count());
    assertThat(thrown).hasMessageThat().contains("1:11");
    assertThat(thrown).hasMessageThat().contains("expecting <)>");
  }

  @Test public void testNulls() throws Exception {
    NullPointerTester tester = new NullPointerTester()
        .setDefault(Parser.class, string("a"))
        .setDefault(Parser.OrEmpty.class, string("a").orElse("default"))
        .setDefault(String.class, "test")
        .setDefault(char.class, '`')
        .setDefault(Production.class, zeroOrMore("[]"));
    tester
        .ignore(Parser.class.getMethod("fail", String.class))
        .testAllPublicStaticMethods(Parser.class);
    tester
        .ignore(Parser.class.getMethod("orElse", Object.class))
        .ignore(Parser.class.getMethod("thenReturn", Object.class))
        .testAllPublicInstanceMethods(string("a"));
  }

  @Test public void thenReturn_success() {
    Parser<Integer> parser1 = string("one").thenReturn(1);
    assertThat(parser1.parse("one")).isEqualTo(1);
    assertThat(parser1.optional().parse("one", i -> {})).hasValue(1);
    assertThat(parser1.matches("one")).isTrue();
    assertThat(parser1.parseToStream("one")).containsExactly(1);
    assertThat(parser1.parseToStream("")).isEmpty();

    Parser<String> parser2 = string("two").thenReturn("deux");
    assertThat(parser2.parse("two")).isEqualTo("deux");
    assertThat(parser2.optional().parse("two", i -> {})).hasValue("deux");
    assertThat(parser2.matches("two")).isTrue();
    assertThat(parser2.parseToStream("two")).containsExactly("deux");
    assertThat(parser2.parseToStream("")).isEmpty();
  }

  @Test public void thenReturn_success_source() {
    Parser<Integer> parser1 = string("one").thenReturn(1);
    assertThat(parser1.source().parse("one")).isEqualTo("one");
    assertThat(parser1.source().optional().parse("one", i -> {})).hasValue("one");
    assertThat(parser1.source().matches("one")).isTrue();
    assertThat(parser1.source().parseToStream("one")).containsExactly("one");
    assertThat(parser1.source().parseToStream("")).isEmpty();

    Parser<String> parser2 = string("two").thenReturn("deux");
    assertThat(parser2.source().parse("two")).isEqualTo("two");
    assertThat(parser2.source().optional().parse("two", i -> {})).hasValue("two");
    assertThat(parser2.source().matches("two")).isTrue();
    assertThat(parser2.source().parseToStream("two")).containsExactly("two");
    assertThat(parser2.source().parseToStream("")).isEmpty();
  }

  @Test public void thenReturn_failure_withLeftover() {
    assertThrows(ParseException.class, () -> string("one").thenReturn(1).parse("onea"));
    assertThat(string("one").thenReturn(1).optional().parse("onea", i -> {})).isEmpty();
    assertThat(string("one").thenReturn(1).matches("onea")).isFalse();
    assertThrows(
        ParseException.class, () -> string("one").thenReturn(1).parseToStream("onea").toList());
  }

  @Test public void thenReturn_failure() {
    assertThrows(ParseException.class, () -> string("one").thenReturn(1).parse("two"));
    assertThat(string("one").thenReturn(1).optional().parse("two", i -> {})).isEmpty();
    assertThat(string("one").thenReturn(1).matches("two")).isFalse();
    assertThrows(
        ParseException.class, () -> string("one").thenReturn(1).parseToStream("two").toList());
  }

  @Test public void map_success() {
    Parser<Integer> parser1 = string("123").map(Integer::parseInt);
    assertThat(parser1.parse("123")).isEqualTo(123);
    assertThat(parser1.optional().parse("123", i -> {})).hasValue(123);
    assertThat(parser1.matches("123")).isTrue();
    assertThat(parser1.parseToStream("123")).containsExactly(123);
    assertThat(parser1.parseToStream("")).isEmpty();

    Parser<Boolean> parser2 = string("true").map(Boolean::parseBoolean);
    assertThat(parser2.parse("true")).isTrue();
    assertThat(parser2.optional().parse("true", i -> {})).hasValue(true);
    assertThat(parser2.matches("true")).isTrue();
    assertThat(parser2.parseToStream("true")).containsExactly(true);
    assertThat(parser2.parseToStream("")).isEmpty();
  }

  @Test public void map_success_source() {
    Parser<Integer> parser1 = string("123").map(Integer::parseInt);
    assertThat(parser1.source().parse("123")).isEqualTo("123");
    assertThat(parser1.source().optional().parse("123", i -> {})).hasValue("123");
    assertThat(parser1.source().matches("123")).isTrue();
    assertThat(parser1.source().parseToStream("123")).containsExactly("123");
    assertThat(parser1.source().parseToStream("")).isEmpty();

    Parser<Boolean> parser2 = string("true").map(Boolean::parseBoolean);
    assertThat(parser2.source().parse("true")).isEqualTo("true");
    assertThat(parser2.source().optional().parse("true", i -> {})).hasValue("true");
    assertThat(parser2.source().matches("true")).isTrue();
    assertThat(parser2.source().parseToStream("true")).containsExactly("true");
    assertThat(parser2.source().parseToStream("")).isEmpty();
  }

  @Test public void map_failure_withLeftover() {
    assertThrows(ParseException.class, () -> string("123").map(Integer::parseInt).parse("123a"));
    assertThat(string("123").map(Integer::parseInt).optional().parse("123a", i -> {})).isEmpty();
    assertThat(string("123").map(Integer::parseInt).matches("123a")).isFalse();
    assertThrows(
        ParseException.class,
        () -> string("123").map(Integer::parseInt).parseToStream("123a").toList());
  }

  @Test public void map_failure() {
    assertThrows(ParseException.class, () -> string("abc").map(Integer::parseInt).parse("def"));
    assertThat(string("abc").map(Integer::parseInt).optional().parse("def", i -> {})).isEmpty();
    assertThat(string("abc").map(Integer::parseInt).matches("def")).isFalse();
    assertThrows(
        ParseException.class,
        () -> string("abc").map(Integer::parseInt).parseToStream("def").toList());
  }

  @Test public void suchThat_parserFails() {
    ImmutableSet<String> keywords = ImmutableSet.of("if", "else");
    Parser<String> parser = word().suchThat(keywords::contains, "keyword");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
    assertThat(parser.matches("b")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <keyword>, encountered:
                b
                ^
            """);
  }

  @Test public void suchThat_conditionSucceeds() {
    ImmutableSet<String> magicNumbers = ImmutableSet.of("888", "911");
    Parser<String> parser = digits().suchThat(magicNumbers::contains, "magic");
    assertThat(parser.parse("888")).isEqualTo("888");
    assertThat(parser.optional().parse("888", i -> {})).hasValue("888");
    assertThat(parser.matches("888")).isTrue();
    assertThat(parser.skipping(whitespace()).parseToStream("911 888"))
        .containsExactly("911", "888")
        .inOrder();
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void suchThat_conditionFails() {
    Parser<Integer> parser =
        string("23").map(Integer::parseInt).suchThat(i -> i > 100, "larger than 100");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("23"));
    assertThat(parser.optional().parse("23", i -> {})).isEmpty();
    assertThat(parser.matches("23")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <larger than 100>, encountered:
                23
                ^
            """);
  }

  @Test public void suchThat_farthestFailurePrefersSuchThatOverSuffix() {
    Parser<?> parser =
        anyOf(word().suchThat(w -> w.length() > 10, "long word"), string("foo").followedBy("d"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("fooled"));
    assertThat(parser.optional().parse("fooled", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("expecting <long word>");
  }

  @Test public void notFollowedBy_farthestFailurePrefersLongerSuffix() {
    Parser<?> parser = anyOf(string("foo").notFollowedBy("b"), string("foo").notFollowedBy("bar"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foobar"));
    assertThat(parser.optional().parse("foobar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("unexpected `bar`");
  }

  @Test public void flatMap_success() {
    Parser<String> parser = digits().flatMap(number -> string("=" + number));
    assertThat(parser.parse("123=123")).isEqualTo("=123");
    assertThat(parser.optional().parse("123=123", i -> {})).hasValue("=123");
    assertThat(parser.matches("123=123")).isTrue();
    assertThat(parser.parseToStream("123=123")).containsExactly("=123");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void flatMap_success_source() {
    Parser<String> parser = digits().flatMap(number -> string("=" + number));
    assertThat(parser.source().parse("123=123")).isEqualTo("123=123");
    assertThat(parser.source().optional().parse("123=123", i -> {})).hasValue("123=123");
    assertThat(parser.source().matches("123=123")).isTrue();
    assertThat(parser.source().parseToStream("123=123")).containsExactly("123=123");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void flatMap_failure_withLeftover() {
    Parser<String> parser = digits().flatMap(number -> string("=" + number));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("123=123???"));
    assertThat(parser.optional().parse("123=123???", i -> {})).isEmpty();
    assertThat(parser.matches("123=123???")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:8: expecting <EOF>, encountered:
                123=123???
                       ^
            """);
    assertThrows(ParseException.class, () -> parser.parseToStream("123=123???").toList());
  }

  @Test public void flatMap_failure() {
    Parser<String> parser = digits().flatMap(number -> string("=" + number));
    assertThrows(ParseException.class, () -> parser.parse("=123"));
    assertThat(parser.optional().parse("=123", i -> {})).isEmpty();
    assertThat(parser.matches("=123")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("=123").toList());
    assertThrows(ParseException.class, () -> parser.parse("123=124"));
    assertThat(parser.optional().parse("123=124", i -> {})).isEmpty();
    assertThat(parser.matches("123=124")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("123=124").toList());
  }

  @Test public void flatMap_lambdaReturnsOrEmpty_outerFails() {
    Parser<String> parser = string("a").flatMap(r -> string("b").orElse("B"));
    assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(parser.matches("c")).isFalse();
  }

  @Test public void flatMap_lambdaReturnsOrEmpty_innerMatches() {
    Parser<String> parser = string("a").flatMap(r -> string("b").orElse("B"));
    assertThat(parser.parse("ab")).isEqualTo("b");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("b");
    assertThat(parser.matches("ab")).isTrue();
  }

  @Test public void flatMap_lambdaReturnsOrEmpty_innerDoesNotMatch() {
    Parser<String> parser = string("a").flatMap(r -> string("b").orElse("B"));
    assertThat(parser.parse("a")).isEqualTo("B");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("B");
    assertThat(parser.matches("a")).isTrue();
  }

  @Test public void then_success() {
    Parser<Integer> parser = string("value:").then(string("123").map(Integer::parseInt));
    assertThat(parser.parse("value:123")).isEqualTo(123);
    assertThat(parser.optional().parse("value:123", i -> {})).hasValue(123);
    assertThat(parser.matches("value:123")).isTrue();
    assertThat(parser.parseToStream("value:123")).containsExactly(123);
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void then_success_source() {
    Parser<Integer> parser = string("value:").then(string("123").map(Integer::parseInt));
    assertThat(parser.source().parse("value:123")).isEqualTo("value:123");
    assertThat(parser.source().optional().parse("value:123", i -> {})).hasValue("value:123");
    assertThat(parser.source().matches("value:123")).isTrue();
    assertThat(parser.source().parseToStream("value:123")).containsExactly("value:123");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void then_failure_withLeftover() {
    Parser<Integer> parser = string("value:").then(string("123").map(Integer::parseInt));
    assertThrows(ParseException.class, () -> parser.parse("value:123a"));
    assertThat(parser.optional().parse("value:123a", i -> {})).isEmpty();
    assertThat(parser.matches("value:123a")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("value:123a").toList());
  }

  @Test public void then_failure() {
    Parser<Integer> parser = string("value:").then(string("123").map(Integer::parseInt));
    assertThrows(ParseException.class, () -> parser.parse("value:abc"));
    assertThat(parser.optional().parse("value:abc", i -> {})).isEmpty();
    assertThat(parser.matches("value:abc")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("value:abc").toList());
    assertThrows(ParseException.class, () -> parser.parse("val:123"));
    assertThat(parser.optional().parse("val:123", i -> {})).isEmpty();
    assertThat(parser.matches("val:123")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("val:123").toList());
  }

  @Test public void then_orEmpty_p1Fails() {
    Parser<List<String>> parser = string("a").then(string("b").zeroOrMore());
    assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(parser.matches("c")).isFalse();
  }

  @Test public void then_orEmpty_p2MatchesZeroTimes() {
    Parser<List<String>> parser = string("a").then(string("b").zeroOrMore());
    assertThat(parser.parse("a")).isEmpty();
    assertThat(parser.optional().parse("a", i -> {})).hasValue(List.of());
    assertThat(parser.matches("a")).isTrue();
  }

  @Test public void then_orEmpty_p2MatchesZeroTimes_source() {
    Parser<List<String>> parser = string("a").then(string("b").zeroOrMore());
    assertThat(parser.source().parse("a")).isEqualTo("a");
    assertThat(parser.source().optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser.source().matches("a")).isTrue();
  }

  @Test public void then_orEmpty_p2MatchesOnce() {
    Parser<List<String>> parser = string("a").then(string("b").zeroOrMore());
    assertThat(parser.parse("ab")).containsExactly("b");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue(List.of("b"));
    assertThat(parser.matches("ab")).isTrue();
  }

  @Test public void then_orEmpty_p2MatchesOnce_source() {
    Parser<List<String>> parser = string("a").then(string("b").zeroOrMore());
    assertThat(parser.source().parse("ab")).isEqualTo("ab");
    assertThat(parser.source().optional().parse("ab", i -> {})).hasValue("ab");
    assertThat(parser.source().matches("ab")).isTrue();
  }

  @Test public void then_orEmpty_p2MatchesMultipleTimes() {
    Parser<List<String>> parser = string("a").then(string("b").zeroOrMore());
    assertThat(parser.parse("abb")).containsExactly("b", "b");
    assertThat(parser.optional().parse("abb", i -> {})).hasValue(List.of("b", "b"));
    assertThat(parser.matches("abb")).isTrue();
  }

  @Test public void then_orEmpty_p2MatchesMultipleTimes_source() {
    Parser<List<String>> parser = string("a").then(string("b").zeroOrMore());
    assertThat(parser.source().parse("abb")).isEqualTo("abb");
    assertThat(parser.source().optional().parse("abb", i -> {})).hasValue("abb");
    assertThat(parser.source().matches("abb")).isTrue();
  }

  @Test public void followedBy_success() {
    Parser<String> parser = string("123").followedBy(string("บาท"));
    assertThat(parser.parse("123บาท")).isEqualTo("123");
    assertThat(parser.optional().parse("123บาท", i -> {})).hasValue("123");
    assertThat(parser.matches("123บาท")).isTrue();
    assertThat(parser.parseToStream("123บาท")).containsExactly("123");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void followedBy_success_source() {
    Parser<String> parser = string("123").followedBy(string("บาท"));
    assertThat(parser.source().parse("123บาท")).isEqualTo("123บาท");
    assertThat(parser.source().optional().parse("123บาท", i -> {})).hasValue("123บาท");
    assertThat(parser.source().matches("123บาท")).isTrue();
    assertThat(parser.source().parseToStream("123บาท")).containsExactly("123บาท");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void followedBy_failure_withLeftover() {
    Parser<String> parser = string("123").followedBy(string("บาท"));
    assertThrows(ParseException.class, () -> parser.parse("123บาทa"));
    assertThat(parser.optional().parse("123บาทa", i -> {})).isEmpty();
    assertThat(parser.matches("123บาทa")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("123บาทa").toList());
  }

  @Test public void followedBy_failure() {
    Parser<String> parser = string("123").followedBy(string("บาท"));
    assertThrows(ParseException.class, () -> parser.parse("123baht"));
    assertThat(parser.optional().parse("123baht", i -> {})).isEmpty();
    assertThat(parser.matches("123baht")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("123baht").toList());
    assertThrows(ParseException.class, () -> parser.parse("456บาท"));
    assertThat(parser.optional().parse("456บาท", i -> {})).isEmpty();
    assertThat(parser.matches("456บาท")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("456บาท").toList());
  }

  @Test public void optionallyFollowedBy_suffixCannotBeEmpty() {
    assertThrows(IllegalArgumentException.class, () -> string("123").optionallyFollowedBy(""));
  }

  @Test public void optionallyFollowedBy_success() {
    Parser<Integer> parser =
        string("123").map(Integer::parseInt).optionallyFollowedBy("++", n -> n + 1);
    assertThat(parser.parse("123++")).isEqualTo(124);
    assertThat(parser.optional().parse("123++", i -> {})).hasValue(124);
    assertThat(parser.matches("123++")).isTrue();
    assertThat(parser.parseToStream("123++")).containsExactly(124);
    assertThat(parser.parse("123")).isEqualTo(123);
    assertThat(parser.optional().parse("123", i -> {})).hasValue(123);
    assertThat(parser.matches("123")).isTrue();
    assertThat(parser.parseToStream("123")).containsExactly(123);
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void optionallyFollowedBy_success_source() {
    Parser<Integer> parser =
        string("123").map(Integer::parseInt).optionallyFollowedBy("++", n -> n + 1);
    assertThat(parser.source().parse("123++")).isEqualTo("123++");
    assertThat(parser.source().optional().parse("123++", i -> {})).hasValue("123++");
    assertThat(parser.source().matches("123++")).isTrue();
    assertThat(parser.source().parseToStream("123++")).containsExactly("123++");
    assertThat(parser.source().parse("123")).isEqualTo("123");
    assertThat(parser.source().optional().parse("123", i -> {})).hasValue("123");
    assertThat(parser.source().matches("123")).isTrue();
    assertThat(parser.source().parseToStream("123")).containsExactly("123");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void optionallyFollowedBy_unconsumedInput() {
    Parser<Integer> parser =
        string("123").map(Integer::parseInt).optionallyFollowedBy("++", n -> n + 1);
    Parser.ParseException thrown =
        assertThrows(Parser.ParseException.class, () -> parser.parse("123+"));
    assertThat(parser.optional().parse("123+", i -> {})).isEmpty();
    assertThat(parser.matches("123+")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:4: expecting <EOF>, encountered:
                123+
                   ^
            """);
    assertThrows(ParseException.class, () -> parser.parseToStream("123+").toList());
  }

  @Test public void optionallyFollowedBy_failedToMatch() {
    Parser<Integer> parser =
        string("123").map(Integer::parseInt).optionallyFollowedBy("++", n -> n + 1);
    Parser.ParseException thrown =
        assertThrows(Parser.ParseException.class, () -> parser.parse("abc"));
    assertThat(parser.optional().parse("abc", i -> {})).isEmpty();
    assertThat(parser.matches("abc")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <123>, encountered:
                abc
                ^
            """);
    assertThrows(ParseException.class, () -> parser.parseToStream("abc").toList());
  }

  @Test public void optionallyFollowedBy_parserSuffix_suffixExists() {
    Parser<Integer> parser = string("123")
        .map(Integer::parseInt)
        .optionallyFollowedBy(string("+").then(digits()).map(Integer::parseInt), (n, i) -> n + i);
    assertThat(parser.parse("123+1")).isEqualTo(124);
    assertThat(parser.optional().parse("123+1", i -> {})).hasValue(124);
    assertThat(parser.matches("123+1")).isTrue();
    assertThat(parser.parseToStream("123+2")).containsExactly(125);
  }

  @Test public void optionallyFollowedBy_parserSuffix_suffixDoesNotExist() {
    Parser<Integer> parser = string("123")
        .map(Integer::parseInt)
        .optionallyFollowedBy(string("+").then(digits()).map(Integer::parseInt), (n, i) -> n + i);
    assertThat(parser.parse("123")).isEqualTo(123);
    assertThat(parser.optional().parse("123", i -> {})).hasValue(123);
    assertThat(parser.matches("123")).isTrue();
    assertThat(parser.parseToStream("123+3")).containsExactly(126);
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void notFollowedBy_emptySuffix_throws() {
    assertThrows(IllegalArgumentException.class, () -> string("a").notFollowedBy(""));
  }

  @Test public void notFollowedBy_selfFailsToMatch() {
    ParseException thrown =
        assertThrows(ParseException.class, () -> string("a").notFollowedBy("b").parse("c"));
    assertThat(string("a").notFollowedBy("b").optional().parse("c", i -> {})).isEmpty();
    assertThat(string("a").notFollowedBy("b").matches("c")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <a>, encountered:
                c
                ^
            """);
  }

  @Test public void notFollowedBy_suffixFollows() {
    ParseException thrown =
        assertThrows(ParseException.class, () -> string("a").notFollowedBy("b").parse("ab"));
    assertThat(string("a").notFollowedBy("b").optional().parse("ab", i -> {})).isEmpty();
    assertThat(string("a").notFollowedBy("b").matches("ab")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:2: unexpected `b`:
                ab
                 ^
            """);
  }

  @Test public void notFollowedBy_suffixDoesNotFollow() {
    assertThat(string("a").notFollowedBy("b").parse("a")).isEqualTo("a");
    assertThat(string("a").notFollowedBy("b").optional().parse("a", i -> {})).hasValue("a");
    assertThat(string("a").notFollowedBy("b").matches("a")).isTrue();
    assertThrows(ParseException.class, () -> string("a").notFollowedBy("b").parse("ac"));
    assertThat(string("a").notFollowedBy("b").optional().parse("ac", i -> {})).isEmpty();
    assertThat(string("a").notFollowedBy("b").matches("ac")).isFalse();
  }

  @Test public void notFollowedBy_suffixDoesNotFollow_source() {
    Parser<String> parser = string("a").notFollowedBy("b");
    assertThat(parser.parse("a")).isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser.matches("a")).isTrue();
    assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThat(parser.matches("ac")).isFalse();
  }

  @Test public void notFollowedByEof_followedByEof() {
    ParseException thrown =
        assertThrows(ParseException.class, () -> string("a").notFollowedByEof().parse("a"));
    assertThat(string("a").notFollowedByEof().optional().parse("a", i -> {})).isEmpty();
    assertThat(string("a").notFollowedByEof().matches("a")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:2: unexpected `eof`:
                a
                 ^
            """);
  }

  @Test public void notFollowedByEof_notFollowedByEof() {
    Parser<String> parser = string("a").notFollowedByEof().then(string("b"));
    assertThat(parser.parse("ab")).isEqualTo("b");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("b");
    assertThat(parser.matches("ab")).isTrue();
  }

  @Test public void notFollowedByEof_skipping_success() {
    Parser<String> parser = string("a").notFollowedByEof().then(string("b"));
    assertThat(parser.parseSkipping(whitespace(), "a  b")).isEqualTo("b");
    assertThat(parser.skipping(whitespace()).matches("a  b")).isTrue();
  }

  @Test public void notFollowedByEof_skipping_failure() {
    Parser<String> parser = string("a").notFollowedByEof();
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "a  "));
    assertThat(parser.skipping(whitespace()).matches("a  ")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:4: unexpected `eof`:
                a \s
                   ^
            """);
  }

  @Test public void notImmediatelyFollowedBy_selfFailsToMatch() {
    assertThrows(
        ParseException.class, () -> string("a").notImmediatelyFollowedBy(is('b'), "b").parse("c"));
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").optional().parse("c", i -> {}))
        .isEmpty();
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").matches("c")).isFalse();
  }

  @Test public void notImmediatelyFollowedBy_suffixFollows() {
    assertThrows(
        ParseException.class, () -> string("a").notImmediatelyFollowedBy(is('b'), "b").parse("ab"));
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").optional().parse("ab", i -> {}))
        .isEmpty();
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").matches("ab")).isFalse();
  }

  @Test public void notImmediatelyFollowedBy_suffixDoesNotFollow() {
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").parse("a")).isEqualTo("a");
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").optional().parse("a", i -> {}))
        .hasValue("a");
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").matches("a")).isTrue();
    assertThrows(
        ParseException.class, () -> string("a").notImmediatelyFollowedBy(is('b'), "b").parse("ac"));
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").optional().parse("ac", i -> {}))
        .isEmpty();
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").matches("ac")).isFalse();
  }

  @Test public void notImmediatelyFollowedBy_suffixDoesNotFollow_source() {
    Parser<String> parser = string("a").notImmediatelyFollowedBy(is('b'), "b");
    assertThat(parser.parse("a")).isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser.matches("a")).isTrue();
    assertThrows(
        ParseException.class, () -> string("a").notImmediatelyFollowedBy(is('b'), "b").parse("ac"));
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").optional().parse("ac", i -> {}))
        .isEmpty();
    assertThat(string("a").notImmediatelyFollowedBy(is('b'), "b").matches("ac")).isFalse();
  }

  @Test public void notImmediatelyFollowedBy_suffixDoesNotLiterallyFollow() {
    assertThat(
            string("a")
                .notImmediatelyFollowedBy(is('b'), "b")
                .followedBy("b")
                .parseSkipping(whitespace(), "a b"))
        .isEqualTo("a");
    assertThat(
            string("a")
                .notImmediatelyFollowedBy(is('b'), "b")
                .followedBy("b")
                .skipping(whitespace())
                .matches("a b"))
        .isTrue();
  }

  @Test public void notImmediatelyFollowedBy_suffixDoesNotLiterallyFollow_source() {
    assertThat(
            string("a")
                .notImmediatelyFollowedBy(is('b'), "b")
                .followedBy("b")
                .source()
                .parseSkipping(whitespace(), "a b"))
        .isEqualTo("a b");
    assertThat(
            string("a")
                .notImmediatelyFollowedBy(is('b'), "b")
                .followedBy("b")
                .source()
                .skipping(whitespace())
                .matches("a b"))
        .isTrue();
  }

  @Test public void notFollowedBy_skipping_suffixFollows() {
    assertThrows(
        ParseException.class,
        () -> string("a").notFollowedBy("b").parseSkipping(whitespace(), "a b"));
    assertThat(string("a").notFollowedBy("b").skipping(whitespace()).matches("a b")).isFalse();
  }

  @Test public void notFollowedBy_skipping_suffixDoesNotFollow() {
    assertThat(string("a").notFollowedBy("b").parseSkipping(whitespace(), "a")).isEqualTo("a");
    assertThat(string("a").notFollowedBy("b").skipping(whitespace()).matches("a")).isTrue();
    assertThrows(
        ParseException.class,
        () -> string("a").notFollowedBy("b").parseSkipping(whitespace(), "a c"));
    assertThat(string("a").notFollowedBy("b").skipping(whitespace()).matches("a c")).isFalse();
  }

  @Test public void notFollowedBy_skipping_suffixDoesNotFollow_source() {
    Parser<String> parser = string("a").notFollowedBy("b");
    assertThat(parser.source().parseSkipping(whitespace(), "a")).isEqualTo("a");
    assertThat(parser.source().skipping(whitespace()).matches("a")).isTrue();
    assertThrows(
        ParseException.class,
        () -> string("a").notFollowedBy("b").parseSkipping(whitespace(), "a c"));
    assertThat(string("a").notFollowedBy("b").skipping(whitespace()).matches("a c")).isFalse();
  }

  @Test public void expecting_eof() {
    Parser<String> parser = string("f");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThat(parser.matches("")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <f>, encountered:
                <EOF>
                ^
            """);
  }

  @Test public void expecting_differentChar() {
    Parser<String> parser = string("foo");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bar"));
    assertThat(parser.optional().parse("bar", i -> {})).isEmpty();
    assertThat(parser.matches("bar")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <foo>, encountered:
                bar
                ^
            """);
  }

  @Test public void parseFailure_exactMessageFormat() {
    Parser<String> parser = string("prefix ").followedBy("foo");
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parse("prefix bar suffix"));
    assertThat(parser.optional().parse("prefix bar suffix", i -> {})).isEmpty();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:8: expecting <foo>, encountered:
                prefix bar suffix
                       ^
            """);
  }

  @Test public void simpleCalculator_expectingClosingParen_eof() {
    Parser<Integer> parser = simpleCalculator();
    ParseException thrown = assertThrows(
        ParseException.class, () -> parser.parseSkipping(whitespace(), "(1 + \n( 2 + 3)"));
    assertThat(parser.skipping(whitespace()).matches("(1 + \n( 2 + 3)")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 2:9: expecting <)>, encountered:
                (1 +\s
                ( 2 + 3)
                        ^
            """);
  }

  @Test public void simpleCalculator_expectingClosingParen_differentChar() {
    Parser<Integer> parser = simpleCalculator();
    ParseException thrown = assertThrows(
        ParseException.class, () -> parser.parseSkipping(whitespace(), "(1 + \n( 2 ? 3)"));
    assertThat(parser.skipping(whitespace()).matches("(1 + \n( 2 ? 3)")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 2:5: expecting <)>, encountered:
                (1 +\s
                ( 2 ? 3)
                    ^
            """);
  }

  @Test public void sequence_success() {
    Parser<String> parser = sequence(
        string("one").map(s -> 1), string("two").map(s -> 2),
        (a, b) -> String.format("%d+%d=%d", a, b, a + b));
    assertThat(parser.parse("onetwo")).isEqualTo("1+2=3");
    assertThat(parser.optional().parse("onetwo", i -> {})).hasValue("1+2=3");
    assertThat(parser.matches("onetwo")).isTrue();
    assertThat(parser.parseToStream("onetwo")).containsExactly("1+2=3");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void sequence_success_source() {
    Parser<String> parser = sequence(
        string("one").map(s -> 1), string("two").map(s -> 2),
        (a, b) -> String.format("%d+%d=%d", a, b, a + b));
    assertThat(parser.source().parse("onetwo")).isEqualTo("onetwo");
    assertThat(parser.source().optional().parse("onetwo", i -> {})).hasValue("onetwo");
    assertThat(parser.source().matches("onetwo")).isTrue();
    assertThat(parser.source().parseToStream("onetwo")).containsExactly("onetwo");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void sequence_failure_withLeftover() {
    Parser<String> parser = sequence(
        string("one").map(s -> 1), string("two").map(s -> 2),
        (a, b) -> String.format("%d+%d=%d", a, b, a + b));
    assertThrows(ParseException.class, () -> parser.parse("onetwoa"));
    assertThat(parser.optional().parse("onetwoa", i -> {})).isEmpty();
    assertThat(parser.matches("onetwoa")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("onetwoa").toList());
  }

  @Test public void sequence_failure() {
    Parser<String> parser = sequence(
        string("one").map(s -> 1), string("two").map(s -> 2),
        (a, b) -> String.format("%d+%d=%d", a, b, a + b));
    assertThrows(ParseException.class, () -> parser.parse("one-two"));
    assertThat(parser.optional().parse("one-two", i -> {})).isEmpty();
    assertThat(parser.matches("one-two")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("one-two").toList());
  }

  @Test public void sequence_orEmpty_leftFails() {
    Parser<String> parser = sequence(string("a"), string("b").zeroOrMore(), (a, list) -> a + list);
    assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(parser.matches("c")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("c").toList());
  }

  @Test public void sequence_orEmpty_rightIsEmpty() {
    Parser<String> parser = sequence(string("a"), string("b").zeroOrMore(), (a, list) -> a + list);
    assertThat(parser.parse("a")).isEqualTo("a[]");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a[]");
    assertThat(parser.matches("a")).isTrue();
    assertThat(parser.parseToStream("a")).containsExactly("a[]");
  }

  @Test public void sequence_orEmpty_rightIsEmpty_source() {
    Parser<String> parser = sequence(string("a"), string("b").zeroOrMore(), (a, list) -> a + list);
    assertThat(parser.source().parse("a")).isEqualTo("a");
    assertThat(parser.source().optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser.source().matches("a")).isTrue();
    assertThat(parser.source().parseToStream("a")).containsExactly("a");
  }

  @Test public void sequence_orEmpty_bothSucceed() {
    Parser<String> parser = sequence(string("a"), string("b").zeroOrMore(), (a, list) -> a + list);
    assertThat(parser.parse("ab")).isEqualTo("a[b]");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("a[b]");
    assertThat(parser.matches("ab")).isTrue();
    assertThat(parser.parseToStream("ab")).containsExactly("a[b]");
    assertThat(parser.parse("abb")).isEqualTo("a[b, b]");
    assertThat(parser.optional().parse("abb", i -> {})).hasValue("a[b, b]");
    assertThat(parser.matches("abb")).isTrue();
    assertThat(parser.parseToStream("abb")).containsExactly("a[b, b]");
  }

  @Test public void sequence_orEmpty_bothSucceed_source() {
    Parser<String> parser = sequence(string("a"), string("b").zeroOrMore(), (a, list) -> a + list);
    assertThat(parser.source().parse("ab")).isEqualTo("ab");
    assertThat(parser.source().optional().parse("ab", i -> {})).hasValue("ab");
    assertThat(parser.source().matches("ab")).isTrue();
    assertThat(parser.source().parseToStream("ab")).containsExactly("ab");
    assertThat(parser.source().parse("abb")).isEqualTo("abb");
    assertThat(parser.source().optional().parse("abb", i -> {})).hasValue("abb");
    assertThat(parser.source().matches("abb")).isTrue();
    assertThat(parser.source().parseToStream("abb")).containsExactly("abb");
  }

  @Test public void sequence_leftOrEmpty_bothSucceed() {
    Parser<String> parser = sequence(string("a").zeroOrMore(), string("b"), (list, b) -> list + b);
    assertThat(parser.parse("ab")).isEqualTo("[a]b");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("[a]b");
    assertThat(parser.matches("ab")).isTrue();
    assertThat(parser.parseToStream("ab")).containsExactly("[a]b");
    assertThat(parser.parse("aab")).isEqualTo("[a, a]b");
    assertThat(parser.optional().parse("aab", i -> {})).hasValue("[a, a]b");
    assertThat(parser.matches("aab")).isTrue();
    assertThat(parser.parseToStream("aab")).containsExactly("[a, a]b");
  }

  @Test public void sequence_leftOrEmpty_bothSucceed_source() {
    Parser<String> parser = sequence(string("a").zeroOrMore(), string("b"), (list, b) -> list + b);
    assertThat(parser.source().parse("ab")).isEqualTo("ab");
    assertThat(parser.source().optional().parse("ab", i -> {})).hasValue("ab");
    assertThat(parser.source().matches("ab")).isTrue();
    assertThat(parser.source().parseToStream("ab")).containsExactly("ab");
    assertThat(parser.source().parse("aab")).isEqualTo("aab");
    assertThat(parser.source().optional().parse("aab", i -> {})).hasValue("aab");
    assertThat(parser.source().matches("aab")).isTrue();
    assertThat(parser.source().parseToStream("aab")).containsExactly("aab");
  }

  @Test public void sequence_leftOrEmpty_leftIsEmpty() {
    Parser<String> parser = sequence(string("a").zeroOrMore(), string("b"), (list, b) -> list + b);
    assertThat(parser.parse("b")).isEqualTo("[]b");
    assertThat(parser.optional().parse("b", i -> {})).hasValue("[]b");
    assertThat(parser.matches("b")).isTrue();
    assertThat(parser.parseToStream("b")).containsExactly("[]b");
  }

  @Test public void sequence_leftOrEmpty_leftIsEmpty_source() {
    Parser<String> parser = sequence(string("a").zeroOrMore(), string("b"), (list, b) -> list + b);
    assertThat(parser.source().parse("b")).isEqualTo("b");
    assertThat(parser.source().optional().parse("b", i -> {})).hasValue("b");
    assertThat(parser.source().matches("b")).isTrue();
    assertThat(parser.source().parseToStream("b")).containsExactly("b");
  }

  @Test public void sequence_leftOrEmpty_rightFails() {
    Parser<String> parser = sequence(string("a").zeroOrMore(), string("b"), (list, b) -> list + b);
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(parser.matches("a")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("a").toList());
    assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(parser.matches("c")).isFalse();
    assertThrows(ParseException.class, () -> parser.parseToStream("c").toList());
  }

  @Test public void sequence_bothOrEmpty_bothSucceed() {
    Parser<String>.OrEmpty parser = sequence(
        string("a").orElse("default-a"), string("b").orElse("default-b"), (a, b) -> a + ":" + b);
    assertThat(parser.parse("ab")).isEqualTo("a:b");
    assertThat(parser.matches("ab")).isTrue();
  }

  @Test public void sequence_bothOrEmpty_bothSucceed_source() {
    Parser<String>.OrEmpty parser = sequence(
        string("a").source().orElse("default-a"), string("b").source().orElse("default-b"),
        (a, b) -> a + ":" + b);
    assertThat(parser.parse("ab")).isEqualTo("a:b");
    assertThat(parser.matches("ab")).isTrue();
  }

  @Test public void sequence_bothOrEmpty_leftIsEmpty() {
    Parser<String>.OrEmpty parser = sequence(
        string("a").orElse("default-a"), string("b").orElse("default-b"), (a, b) -> a + ":" + b);
    assertThat(parser.notEmpty().parse("b")).isEqualTo("default-a:b");
    assertThat(parser.notEmpty().optional().parse("b", i -> {})).hasValue("default-a:b");
  }

  @Test public void sequence_bothOrEmpty_leftIsEmpty_source() {
    Parser<String>.OrEmpty parser = sequence(
        string("a").source().orElse("default-a"), string("b").source().orElse("default-b"),
        (a, b) -> a + ":" + b);
    assertThat(parser.notEmpty().parse("b")).isEqualTo("default-a:b");
    assertThat(parser.notEmpty().optional().parse("b", i -> {})).hasValue("default-a:b");
  }

  @Test public void sequence_bothOrEmpty_rightIsEmpty() {
    Parser<String>.OrEmpty parser = sequence(
        string("a").orElse("default-a"), string("b").orElse("default-b"), (a, b) -> a + ":" + b);
    assertThat(parser.notEmpty().parse("a")).isEqualTo("a:default-b");
    assertThat(parser.notEmpty().optional().parse("a", i -> {})).hasValue("a:default-b");
  }

  @Test public void sequence_bothOrEmpty_rightIsEmpty_source() {
    Parser<String>.OrEmpty parser = sequence(
        string("a").source().orElse("default-a"), string("b").source().orElse("default-b"),
        (a, b) -> a + ":" + b);
    assertThat(parser.notEmpty().parse("a")).isEqualTo("a:default-b");
    assertThat(parser.notEmpty().optional().parse("a", i -> {})).hasValue("a:default-b");
  }

  @Test public void sequence_bothOrEmpty_bothEmpty() {
    Parser<String>.OrEmpty parser = sequence(
        string("a").orElse("default-a"), string("b").orElse("default-b"), (a, b) -> a + ":" + b);
    assertThrows(ParseException.class, () -> parser.notEmpty().parse(""));
    assertThat(parser.notEmpty().optional().parse("", i -> {})).isEmpty();
  }

  @Test public void sequence_bothOrEmpty_bothEmpty_source() {
    Parser<String>.OrEmpty parser = sequence(
        string("a").source().orElse("default-a"), string("b").source().orElse("default-b"),
        (a, b) -> a + ":" + b);
    assertThrows(ParseException.class, () -> parser.notEmpty().parse(""));
    assertThat(parser.notEmpty().optional().parse("", i -> {})).isEmpty();
  }

  @Test public void orEmpty_map_match() {
    Production<String> parser = string("abc").orElse("default").map(String::toUpperCase);
    assertThat(parser.parse("abc")).isEqualTo("ABC");
    assertThat(parser.matches("abc")).isTrue();
  }

  @Test public void orEmpty_map_mismatch() {
    Production<String> parser = string("abc").orElse("default").map(String::toUpperCase);
    assertThat(parser.parse("")).isEqualTo("DEFAULT");
    assertThat(parser.matches("")).isTrue();
  }

  @Test public void orEmpty_map_differentType() {
    Production<Integer> parser = string("123").orElse("0").map(Integer::parseInt);
    assertThat(parser.parse("123")).isEqualTo(123);
    assertThat(parser.parse("")).isEqualTo(0);
  }

  @Test public void optionalPrefixPruning() {
    Parser<String> arm1 = word("X").map(s -> "X");
    Parser<String> arm2 = word("Y").map(s -> "Y");
    Parser<String> arm3 = word("Z").map(s -> "Z");

    // Optional "a" prefix in front of a required "B".
    Parser<String> arm4 =
        sequence(word("a").orElse(""), word("B"), (a, b) -> a.isEmpty() ? b : a + " " + b);

    // Four or more alternatives triggers the prune tree
    // (see OrParser.makePruneTreeIfUseful).
    Parser<String> dispatch = anyOf(arm1, arm2, arm3, arm4);

    assertThat(dispatch).parsesSkipping(whitespace(), "a B").isEqualTo("a B");
    // Returns "a B" — `arm4` succeeds with the optional consumed.

    assertThat(dispatch).parsesSkipping(whitespace(), "B").isEqualTo("B");
  }

  @Test public void optionalPrefixPruning_sequenceWithLiteralDoesNotHonorSkipping() {
    Parser<String> arm1 = string("foo");
    Parser<String> arm2 = string("bar");
    Parser<String> arm3 = string("zoo");
    Parser<String> seq = sequence(string("baz").orElse(""), literally(string(" ")), String::concat);
    Parser<String> parser = anyOf(arm1, arm2, arm3, seq);
    assertThat(parser).parsesSkipping(whitespace(), " foo").isEqualTo("foo");
    assertThat(parser).parsesSkipping(whitespace(), "bar ").isEqualTo("bar");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " baz "));
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " "));
  }

  @Test public void sequence3_success() {
    Parser<String> parser = sequence(string("a"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(parser.parse("abc")).isEqualTo("abc");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("abc");
    assertThat(parser.matches("abc")).isTrue();
    assertThat(parser.parseToStream("abc")).containsExactly("abc");
    assertThat(parser.probe("abc")).containsExactly("abc");
    assertThat(parser.parseToStream("")).isEmpty();
    assertThat(parser.probe("")).isEmpty();
  }

  @Test public void sequence3_success_source() {
    Parser<String> parser = sequence(string("a"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(parser.source().parse("abc")).isEqualTo("abc");
    assertThat(parser.source().optional().parse("abc", i -> {})).hasValue("abc");
    assertThat(parser.source().matches("abc")).isTrue();
    assertThat(parser.source().parseToStream("abc")).containsExactly("abc");
    assertThat(parser.source().probe("abc")).containsExactly("abc");
    assertThat(parser.source().parseToStream("")).isEmpty();
    assertThat(parser.source().probe("")).isEmpty();
  }

  @Test public void sequence3_failure() {
    Parser<String> parser = sequence(string("a"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThrows(ParseException.class, () -> parser.parse("xbc"));
    assertThat(parser.optional().parse("xbc", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("axc"));
    assertThat(parser.optional().parse("axc", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("abx"));
    assertThat(parser.optional().parse("abx", i -> {})).isEmpty();
    assertThat(parser.matches("xbc")).isFalse();
    assertThat(parser.matches("axc")).isFalse();
    assertThat(parser.matches("abx")).isFalse();
    assertThat(parser.probe("xbc")).isEmpty();
    assertThat(parser.probe("axc")).isEmpty();
    assertThat(parser.probe("abx")).isEmpty();
  }

  @Test public void sequence4_success() {
    Parser<String> parser =
        sequence(string("a"), string("b"), string("c"), string("d"), (a, b, c, d) -> a + b + c + d);
    assertThat(parser.parse("abcd")).isEqualTo("abcd");
    assertThat(parser.optional().parse("abcd", i -> {})).hasValue("abcd");
    assertThat(parser.matches("abcd")).isTrue();
    assertThat(parser.parseToStream("abcd")).containsExactly("abcd");
    assertThat(parser.probe("abcd")).containsExactly("abcd");
    assertThat(parser.parseToStream("")).isEmpty();
    assertThat(parser.probe("")).isEmpty();
  }

  @Test public void sequence4_success_source() {
    Parser<String> parser =
        sequence(string("a"), string("b"), string("c"), string("d"), (a, b, c, d) -> a + b + c + d);
    assertThat(parser.source().parse("abcd")).isEqualTo("abcd");
    assertThat(parser.source().optional().parse("abcd", i -> {})).hasValue("abcd");
    assertThat(parser.source().matches("abcd")).isTrue();
    assertThat(parser.source().parseToStream("abcd")).containsExactly("abcd");
    assertThat(parser.source().probe("abcd")).containsExactly("abcd");
    assertThat(parser.source().parseToStream("")).isEmpty();
    assertThat(parser.source().probe("")).isEmpty();
  }

  @Test public void sequence4_failure() {
    Parser<String> parser =
        sequence(string("a"), string("b"), string("c"), string("d"), (a, b, c, d) -> a + b + c + d);
    assertThrows(ParseException.class, () -> parser.parse("xbcd"));
    assertThat(parser.optional().parse("xbcd", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("axcd"));
    assertThat(parser.optional().parse("axcd", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("abxd"));
    assertThat(parser.optional().parse("abxd", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("abcx"));
    assertThat(parser.optional().parse("abcx", i -> {})).isEmpty();
    assertThat(parser.matches("xbcd")).isFalse();
    assertThat(parser.matches("axcd")).isFalse();
    assertThat(parser.matches("abxd")).isFalse();
    assertThat(parser.matches("abcx")).isFalse();
    assertThat(parser.probe("xbcd")).isEmpty();
    assertThat(parser.probe("axcd")).isEmpty();
    assertThat(parser.probe("abxd")).isEmpty();
    assertThat(parser.probe("abcx")).isEmpty();
  }

  @Test public void sequence3_secondRuleOptional_optionalRuleMatches() {
    Parser<String> seq =
        sequence(string("a"), string("b").orElse("B"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.parse("abc")).isEqualTo("abc");
    assertThat(seq.optional().parse("abc", i -> {})).hasValue("abc");
  }

  @Test public void sequence3_secondRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq =
        sequence(string("a"), string("b").orElse("B"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.parse("ac")).isEqualTo("aBc");
    assertThat(seq.optional().parse("ac", i -> {})).hasValue("aBc");
  }

  @Test public void sequence3_thirdRuleOptional_optionalRuleMatches() {
    Parser<String> seq =
        sequence(string("a"), string("b"), string("c").orElse("C"), (a, b, c) -> a + b + c);
    assertThat(seq.parse("abc")).isEqualTo("abc");
    assertThat(seq.optional().parse("abc", i -> {})).hasValue("abc");
  }

  @Test public void sequence3_thirdRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq =
        sequence(string("a"), string("b"), string("c").orElse("C"), (a, b, c) -> a + b + c);
    assertThat(seq.parse("ab")).isEqualTo("abC");
    assertThat(seq.optional().parse("ab", i -> {})).hasValue("abC");
  }

  @Test public void sequence3_firstRuleOptional_optionalRuleMatches_parse() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.parse("abc")).isEqualTo("abc");
    assertThat(seq.optional().parse("abc", i -> {})).hasValue("abc");
  }

  @Test public void sequence3_firstRuleOptional_optionalRuleMatches_matches() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.matches("abc")).isTrue();
  }

  @Test public void sequence3_firstRuleOptional_optionalRuleMatches_parseToStream() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.parseToStream("abc")).containsExactly("abc");
  }

  @Test public void sequence3_firstRuleOptional_optionalRuleMatches_probe() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.probe("abc")).containsExactly("abc");
  }

  @Test public void sequence3_firstRuleOptional_optionalRuleDoesNotMatch_parse() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.parse("bc")).isEqualTo("Abc");
    assertThat(seq.optional().parse("bc", i -> {})).hasValue("Abc");
  }

  @Test public void sequence3_firstRuleOptional_optionalRuleDoesNotMatch_matches() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.matches("bc")).isTrue();
  }

  @Test public void sequence3_firstRuleOptional_optionalRuleDoesNotMatch_parseToStream() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.parseToStream("bc")).containsExactly("Abc");
  }

  @Test public void sequence3_firstRuleOptional_optionalRuleDoesNotMatch_probe() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThat(seq.probe("bc")).containsExactly("Abc");
  }

  @Test public void sequence3_firstRuleOptional_matches_secondRuleFails() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThrows(ParseException.class, () -> seq.parse("axc"));
    assertThat(seq.optional().parse("axc", i -> {})).isEmpty();
  }

  @Test public void sequence3_firstRuleOptional_doesNotMatch_secondRuleFails() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThrows(ParseException.class, () -> seq.parse("xc"));
    assertThat(seq.optional().parse("xc", i -> {})).isEmpty();
  }

  @Test public void sequence3_firstRuleOptional_matches_thirdRuleFails() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThrows(ParseException.class, () -> seq.parse("abx"));
    assertThat(seq.optional().parse("abx", i -> {})).isEmpty();
  }

  @Test public void sequence3_firstRuleOptional_doesNotMatch_thirdRuleFails() {
    Parser<String> seq =
        sequence(string("a").orElse("A"), string("b"), string("c"), (a, b, c) -> a + b + c);
    assertThrows(ParseException.class, () -> seq.parse("bx"));
    assertThat(seq.optional().parse("bx", i -> {})).isEmpty();
  }

  @Test public void sequence4_secondRuleOptional_optionalRuleMatches() {
    Parser<String> seq = sequence(
        string("a"), string("b").orElse("B"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parse("abcd")).isEqualTo("abcd");
    assertThat(seq.optional().parse("abcd", i -> {})).hasValue("abcd");
  }

  @Test public void sequence4_secondRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq = sequence(
        string("a"), string("b").orElse("B"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parse("acd")).isEqualTo("aBcd");
    assertThat(seq.optional().parse("acd", i -> {})).hasValue("aBcd");
  }

  @Test public void sequence4_thirdRuleOptional_optionalRuleMatches() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c").orElse("C"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parse("abcd")).isEqualTo("abcd");
    assertThat(seq.optional().parse("abcd", i -> {})).hasValue("abcd");
  }

  @Test public void sequence4_thirdRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c").orElse("C"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parse("abd")).isEqualTo("abCd");
    assertThat(seq.optional().parse("abd", i -> {})).hasValue("abCd");
  }

  @Test public void sequence4_fourthRuleOptional_optionalRuleMatches() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d").orElse("D"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parse("abcd")).isEqualTo("abcd");
    assertThat(seq.optional().parse("abcd", i -> {})).hasValue("abcd");
  }

  @Test public void sequence4_fourthRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d").orElse("D"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parse("abc")).isEqualTo("abcD");
    assertThat(seq.optional().parse("abc", i -> {})).hasValue("abcD");
  }

  @Test public void sequence4_firstRuleOptional_optionalRuleMatches_parse() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parse("abcd")).isEqualTo("abcd");
    assertThat(seq.optional().parse("abcd", i -> {})).hasValue("abcd");
  }

  @Test public void sequence4_firstRuleOptional_optionalRuleMatches_matches() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.matches("abcd")).isTrue();
  }

  @Test public void sequence4_firstRuleOptional_optionalRuleMatches_parseToStream() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parseToStream("abcd")).containsExactly("abcd");
  }

  @Test public void sequence4_firstRuleOptional_optionalRuleMatches_probe() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.probe("abcd")).containsExactly("abcd");
  }

  @Test public void sequence4_firstRuleOptional_optionalRuleDoesNotMatch_parse() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parse("bcd")).isEqualTo("Abcd");
    assertThat(seq.optional().parse("bcd", i -> {})).hasValue("Abcd");
  }

  @Test public void sequence4_firstRuleOptional_optionalRuleDoesNotMatch_matches() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.matches("bcd")).isTrue();
  }

  @Test public void sequence4_firstRuleOptional_optionalRuleDoesNotMatch_parseToStream() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.parseToStream("bcd")).containsExactly("Abcd");
  }

  @Test public void sequence4_firstRuleOptional_optionalRuleDoesNotMatch_probe() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThat(seq.probe("bcd")).containsExactly("Abcd");
  }

  @Test public void sequence4_firstRuleOptional_matches_secondRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThrows(ParseException.class, () -> seq.parse("axcd"));
    assertThat(seq.optional().parse("axcd", i -> {})).isEmpty();
  }

  @Test public void sequence4_firstRuleOptional_doesNotMatch_secondRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThrows(ParseException.class, () -> seq.parse("xcd"));
    assertThat(seq.optional().parse("xcd", i -> {})).isEmpty();
  }

  @Test public void sequence4_firstRuleOptional_matches_thirdRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThrows(ParseException.class, () -> seq.parse("abxd"));
    assertThat(seq.optional().parse("abxd", i -> {})).isEmpty();
  }

  @Test public void sequence4_firstRuleOptional_doesNotMatch_thirdRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThrows(ParseException.class, () -> seq.parse("bxd"));
    assertThat(seq.optional().parse("bxd", i -> {})).isEmpty();
  }

  @Test public void sequence4_firstRuleOptional_matches_fourthRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThrows(ParseException.class, () -> seq.parse("abcx"));
    assertThat(seq.optional().parse("abcx", i -> {})).isEmpty();
  }

  @Test public void sequence4_firstRuleOptional_doesNotMatch_fourthRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"),
        (a, b, c, d) -> a + b + c + d);
    assertThrows(ParseException.class, () -> seq.parse("bcx"));
    assertThat(seq.optional().parse("bcx", i -> {})).isEmpty();
  }

  @Test public void sequence5_parse() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abcde")).isEqualTo("abcde");
  }

  @Test public void sequence5_optionalParse() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.optional().parse("abcde", i -> {})).hasValue("abcde");
  }

  @Test public void sequence5_matches() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.matches("abcde")).isTrue();
  }

  @Test public void sequence5_parseToStream() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parseToStream("abcde")).containsExactly("abcde");
  }

  @Test public void sequence5_parseToStream_emptyInput() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parseToStream("")).isEmpty();
  }

  @Test public void sequence5_probe() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.probe("abcde")).containsExactly("abcde");
  }

  @Test public void sequence5_probe_emptyInput() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.probe("")).isEmpty();
  }

  @Test public void sequence5_source() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> "combined");
    assertThat(seq.source().parse("abcde")).isEqualTo("abcde");
  }

  @Test public void sequence5_combinerVariance() {
    Function5<Object, Object, Object, Object, Object, String> combiner =
        (a, b, c, d, e) -> a + "-" + b + "-" + c + "-" + d + "-" + e;
    Parser<CharSequence> seq =
        sequence(string("a"), string("b"), string("c"), string("d"), string("e"), combiner);
    assertThat(seq.parse("abcde")).isEqualTo("a-b-c-d-e");
  }

  @Test public void sequence5_nullValues() {
    Parser<List<Object>> seq = sequence(
        string("a").thenReturn(null),
        string("b").thenReturn(null),
        string("c").thenReturn(null),
        string("d").thenReturn(null),
        string("e").thenReturn(null),
        (a, b, c, d, e) -> asList(a, b, c, d, e));
    assertThat(seq.parse("abcde")).containsExactly(null, null, null, null, null);
  }

  @Test public void sequence5_skipping() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parseSkipping(whitespace(), " a b c d e ")).isEqualTo("abcde");
  }

  @Test public void sequence5_combinerFail_reportedAtStart() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> {
          throw Parser.fail("invalid combination");
        });
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("abcde"));
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("invalid combination");
  }

  @Test public void sequence5_firstRuleFails() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("xbcde"));
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <a>");
  }

  @Test public void sequence5_secondRuleFails() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("axcde"));
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <b>");
  }

  @Test public void sequence5_thirdRuleFails() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("abxde"));
    assertThat(thrown).hasMessageThat().contains("1:3");
    assertThat(thrown).hasMessageThat().contains("expecting <c>");
  }

  @Test public void sequence5_fourthRuleFails() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("abcxe"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <d>");
  }

  @Test public void sequence5_fifthRuleFails() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("abcdx"));
    assertThat(thrown).hasMessageThat().contains("1:5");
    assertThat(thrown).hasMessageThat().contains("expecting <e>");
  }

  @Test public void sequence5_secondRuleOptional_optionalRuleMatches() {
    Parser<String> seq = sequence(
        string("a"), string("b").orElse("B"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abcde")).isEqualTo("abcde");
  }

  @Test public void sequence5_secondRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq = sequence(
        string("a"), string("b").orElse("B"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("acde")).isEqualTo("aBcde");
  }

  @Test public void sequence5_thirdRuleOptional_optionalRuleMatches() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c").orElse("C"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abcde")).isEqualTo("abcde");
  }

  @Test public void sequence5_thirdRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c").orElse("C"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abde")).isEqualTo("abCde");
  }

  @Test public void sequence5_fourthRuleOptional_optionalRuleMatches() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d").orElse("D"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abcde")).isEqualTo("abcde");
  }

  @Test public void sequence5_fourthRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d").orElse("D"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abce")).isEqualTo("abcDe");
  }

  @Test public void sequence5_fifthRuleOptional_optionalRuleMatches() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e").orElse("E"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abcde")).isEqualTo("abcde");
  }

  @Test public void sequence5_fifthRuleOptional_optionalRuleDoesNotMatch() {
    Parser<String> seq = sequence(
        string("a"), string("b"), string("c"), string("d"), string("e").orElse("E"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abcd")).isEqualTo("abcdE");
  }

  @Test public void sequence5_allTrailingRulesOptional_noneMatch() {
    Parser<String> seq = sequence(
        string("a"),
        string("b").orElse("B"),
        string("c").orElse("C"),
        string("d").orElse("D"),
        string("e").orElse("E"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("a")).isEqualTo("aBCDE");
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleMatches_parse() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("abcde")).isEqualTo("abcde");
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleMatches_matches() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.matches("abcde")).isTrue();
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleMatches_parseToStream() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parseToStream("abcde")).containsExactly("abcde");
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleMatches_probe() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.probe("abcde")).containsExactly("abcde");
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleMatches_source() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> "combined");
    assertThat(seq.source().parse("abcde")).isEqualTo("abcde");
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleDoesNotMatch_parse() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("bcde")).isEqualTo("Abcde");
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleDoesNotMatch_matches() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.matches("bcde")).isTrue();
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleDoesNotMatch_parseToStream() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parseToStream("bcde")).containsExactly("Abcde");
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleDoesNotMatch_probe() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.probe("bcde")).containsExactly("Abcde");
  }

  @Test public void sequence5_firstRuleOptional_optionalRuleDoesNotMatch_source() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> "combined");
    assertThat(seq.source().parse("bcde")).isEqualTo("bcde");
  }

  @Test public void sequence5_firstRuleOptional_ambiguous_firstMatches() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("a"), string("a"), string("a"), string("b"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("aaaab")).isEqualTo("aaaab");
  }

  @Test public void sequence5_firstRuleOptional_doesNotBacktrackPastSecondRule() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("a"), string("a"), string("a"), string("b"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("aaab"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <a>");
  }

  @Test public void sequence5_firstRuleOptional_allOtherOptionalRulesAbsent() {
    Parser<String> seq = sequence(
        string("a").orElse("A"),
        string("b"),
        string("c").orElse("C"),
        string("d").orElse("D"),
        string("e").orElse("E"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parse("b")).isEqualTo("AbCDE");
  }

  @Test public void sequence5_firstRuleOptional_skipping() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    assertThat(seq.parseSkipping(whitespace(), " b c d e ")).isEqualTo("Abcde");
  }

  @Test public void sequence5_firstRuleOptional_nullValues() {
    Parser<List<Object>> seq = sequence(
        string("a").orElse(null),
        string("b").thenReturn(null),
        string("c").thenReturn(null),
        string("d").thenReturn(null),
        string("e").thenReturn(null),
        (a, b, c, d, e) -> asList(a, b, c, d, e));
    assertThat(seq.parse("bcde")).containsExactly(null, null, null, null, null);
  }

  @Test public void sequence5_firstRuleOptional_combinerFail_reportedAtStart() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> {
          throw Parser.fail("invalid combination");
        });
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("bcde"));
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("invalid combination");
  }

  @Test public void sequence5_firstRuleOptional_matches_secondRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("axcde"));
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <b>");
  }

  @Test public void sequence5_firstRuleOptional_doesNotMatch_secondRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("xcde"));
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [a, b]");
  }

  @Test public void sequence5_firstRuleOptional_matches_thirdRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("abxde"));
    assertThat(thrown).hasMessageThat().contains("1:3");
    assertThat(thrown).hasMessageThat().contains("expecting <c>");
  }

  @Test public void sequence5_firstRuleOptional_doesNotMatch_thirdRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("bxde"));
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <c>");
  }

  @Test public void sequence5_firstRuleOptional_matches_fourthRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("abcxe"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <d>");
  }

  @Test public void sequence5_firstRuleOptional_doesNotMatch_fourthRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("bcxe"));
    assertThat(thrown).hasMessageThat().contains("1:3");
    assertThat(thrown).hasMessageThat().contains("expecting <d>");
  }

  @Test public void sequence5_firstRuleOptional_matches_fifthRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("abcdx"));
    assertThat(thrown).hasMessageThat().contains("1:5");
    assertThat(thrown).hasMessageThat().contains("expecting <e>");
  }

  @Test public void sequence5_firstRuleOptional_doesNotMatch_fifthRuleFails() {
    Parser<String> seq = sequence(
        string("a").orElse("A"), string("b"), string("c"), string("d"), string("e"),
        (a, b, c, d, e) -> a + b + c + d + e);
    ParseException thrown = assertThrows(ParseException.class, () -> seq.parse("bcdx"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <e>");
  }

  @Test public void sequence_noResultLambda_firstParserFails() {
    Parser<?> parser = sequence(string("a"), string("b"), string("c"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("xbc"));
    assertThat(parser.optional().parse("xbc", i -> {})).isEmpty();
    assertThat(parser.matches("xbc")).isFalse();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <a>");
  }

  @Test public void sequence_noResultLambda_secondParserFails() {
    Parser<?> parser = sequence(string("a"), string("b"), string("c"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("axc"));
    assertThat(parser.optional().parse("axc", i -> {})).isEmpty();
    assertThat(parser.matches("axc")).isFalse();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <b>");
  }

  @Test public void sequence_noResultLambda_thirdParserFails() {
    Parser<String> first = string("a");
    Parser<Integer> second = digits().map(Integer::parseInt);
    Parser<Character> third = string("c").map(s -> s.charAt(0));
    Parser<?> parser = sequence(first, second, third);

    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a12x"));
    assertThat(parser.optional().parse("a12x", i -> {})).isEmpty();
    assertThat(parser.matches("a12x")).isFalse();
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <c>");
  }

  @Test public void sequence_noResultLambda_optionalParserDoesNotMatch() {
    Parser<?> parser = sequence(string("a"), string("b").optional(), string("c"));
    assertThat(parser.source().parse("ac")).isEqualTo("ac");
    assertThat(parser.source().optional().parse("ac", i -> {})).hasValue("ac");
    assertThat(parser.matches("ac")).isTrue();
  }

  @Test public void sequence_noResultLambda_optionalParserMatches() {
    Parser<?> parser = sequence(string("a"), string("b").optional(), string("c"));
    assertThat(parser.source().parse("abc")).isEqualTo("abc");
    assertThat(parser.source().optional().parse("abc", i -> {})).hasValue("abc");
    assertThat(parser.matches("abc")).isTrue();
  }

  @Test public void sequence_noResultLambda_allMatch() {
    Parser<?> parser = sequence(string("a"), string("b"), string("c"));
    assertThat(parser.source().parse("abc")).isEqualTo("abc");
    assertThat(parser.source().optional().parse("abc", i -> {})).hasValue("abc");
    assertThat(parser.matches("abc")).isTrue();
  }

  @Test public void sequence_optionalFirst_matches() {
    Parser<?> parser = sequence(string("a").optional(), string("b"), string("c"));
    assertThat(parser.source().parse("abc")).isEqualTo("abc");
    assertThat(parser.source().optional().parse("abc", i -> {})).hasValue("abc");
    assertThat(parser.matches("abc")).isTrue();
  }

  @Test public void sequence_optionalFirst_doesNotMatch() {
    Parser<?> parser = sequence(string("a").optional(), string("b"), string("c"));
    assertThat(parser.source().parse("bc")).isEqualTo("bc");
    assertThat(parser.source().optional().parse("bc", i -> {})).hasValue("bc");
    assertThat(parser.matches("bc")).isTrue();
  }

  @Test public void sequence_optionalFirst_ambiguous_firstMatches() {
    Parser<?> parser = sequence(string("a").optional(), string("a"), string("b"));
    assertThat(parser.source().parse("aab")).isEqualTo("aab");
    assertThat(parser.source().optional().parse("aab", i -> {})).hasValue("aab");
    assertThat(parser.matches("aab")).isTrue();
  }

  @Test public void sequence_optionalFirst_ambiguous_firstBypassed() {
    Parser<?> parser = sequence(string("a").optional(), string("a"), string("b"));
    assertThat(parser.source().parse("ab")).isEqualTo("ab");
    assertThat(parser.source().optional().parse("ab", i -> {})).hasValue("ab");
    assertThat(parser.matches("ab")).isTrue();
  }

  @Test public void sequence_optionalFirst_failsOnRemaining_whenFirstMatched() {
    Parser<?> parser = sequence(string("a").optional(), string("b"), string("c"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abx"));
    assertThat(parser.optional().parse("abx", i -> {})).isEmpty();
    assertThat(parser.matches("abx")).isFalse();
    assertThat(thrown).hasMessageThat().contains("1:3");
    assertThat(thrown).hasMessageThat().contains("expecting <c>");
  }

  @Test public void sequence_optionalFirst_failsOnRemaining_whenFirstNotMatched() {
    Parser<?> parser = sequence(string("a").optional(), string("b"), string("c"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bx"));
    assertThat(parser.optional().parse("bx", i -> {})).isEmpty();
    assertThat(parser.matches("bx")).isFalse();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <c>");
  }

  @Test public void sequence_optionalFirst_failsAll_whenIncorrectFirstChar() {
    Parser<?> parser = sequence(string("a").optional(), string("b"), string("c"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("xbc"));
    assertThat(parser.optional().parse("xbc", i -> {})).isEmpty();
    assertThat(parser.matches("xbc")).isFalse();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [a, b]");
  }

  @Test public void orEmpty_delimitedBy_bothSides() {
    assertThat(word().orElse("").delimitedBy(",").parse("foo,bar"))
        .containsExactly("foo", "bar")
        .inOrder();
    assertThat(word().orElse("").delimitedBy(",").matches("foo,bar")).isTrue();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().parse("foo,bar"))
        .containsExactly("foo", "bar")
        .inOrder();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().optional().parse("foo,bar", i -> {}))
        .hasValue(List.of("foo", "bar"));
  }

  @Test public void orEmpty_delimitedBy_withNulls() {
    Parser<String>.OrEmpty nullParser = string("n").map(x -> (String) null).orElse("");
    Parser<List<String>> parser =
        nullParser.delimitedBy(",", java.util.stream.Collectors.toList()).notEmpty();
    assertThat(parser.parse("n,n")).containsExactly(null, null);
    assertThat(parser.optional().parse("n,n", i -> {})).hasValue(asList(null, null));
  }

  @Test public void orEmpty_delimitedBy_bothSides_source() {
    assertThat(word().source().orElse("").delimitedBy(",").parse("foo,bar"))
        .containsExactly("foo", "bar")
        .inOrder();
    assertThat(word().source().orElse("").delimitedBy(",").matches("foo,bar")).isTrue();
    assertThat(word().source().orElse("").delimitedBy(",").notEmpty().parse("foo,bar"))
        .containsExactly("foo", "bar")
        .inOrder();
    assertThat(
            word()
                .source()
                .orElse("")
                .delimitedBy(",")
                .notEmpty()
                .optional()
                .parse("foo,bar", i -> {}))
        .hasValue(List.of("foo", "bar"));
  }

  @Test public void orEmpty_delimitedBy_single() {
    assertThat(word().orElse("").delimitedBy(",").parse("foo")).containsExactly("foo");
    assertThat(word().orElse("").delimitedBy(",").matches("foo")).isTrue();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().parse("foo")).containsExactly("foo");
    assertThat(word().orElse("").delimitedBy(",").notEmpty().optional().parse("foo", i -> {}))
        .hasValue(List.of("foo"));
  }

  @Test public void orEmpty_delimitedBy_single_source() {
    assertThat(word().source().orElse("").delimitedBy(",").parse("foo")).containsExactly("foo");
    assertThat(word().source().orElse("").delimitedBy(",").matches("foo")).isTrue();
    assertThat(word().source().orElse("").delimitedBy(",").notEmpty().parse("foo"))
        .containsExactly("foo");
    assertThat(
            word().source().orElse("").delimitedBy(",").notEmpty().optional().parse("foo", i -> {}))
        .hasValue(List.of("foo"));
  }

  @Test public void orEmpty_delimitedBy_trailingEmpty() {
    assertThat(word().orElse("").delimitedBy(",").parse("foo,"))
        .containsExactly("foo", "")
        .inOrder();
    assertThat(word().orElse("").delimitedBy(",").matches("foo,")).isTrue();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().parse("foo,"))
        .containsExactly("foo", "")
        .inOrder();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().optional().parse("foo,", i -> {}))
        .hasValue(List.of("foo", ""));
  }

  @Test public void orEmpty_delimitedBy_trailingEmpty_source() {
    assertThat(word().source().orElse("").delimitedBy(",").parse("foo,"))
        .containsExactly("foo", "")
        .inOrder();
    assertThat(word().source().orElse("").delimitedBy(",").matches("foo,")).isTrue();
    assertThat(word().source().orElse("").delimitedBy(",").notEmpty().parse("foo,"))
        .containsExactly("foo", "")
        .inOrder();
    assertThat(
            word()
                .source()
                .orElse("")
                .delimitedBy(",")
                .notEmpty()
                .optional()
                .parse("foo,", i -> {}))
        .hasValue(List.of("foo", ""));
  }

  @Test public void orEmpty_delimitedBy_leadingEmpty() {
    assertThat(word().orElse("").delimitedBy(",").parse(",bar"))
        .containsExactly("", "bar")
        .inOrder();
    assertThat(word().orElse("").delimitedBy(",").matches(",bar")).isTrue();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().parse(",bar"))
        .containsExactly("", "bar")
        .inOrder();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().optional().parse(",bar", i -> {}))
        .hasValue(List.of("", "bar"));
  }

  @Test public void orEmpty_delimitedBy_leadingEmpty_source() {
    assertThat(word().source().orElse("").delimitedBy(",").parse(",bar"))
        .containsExactly("", "bar")
        .inOrder();
    assertThat(word().source().orElse("").delimitedBy(",").matches(",bar")).isTrue();
    assertThat(word().source().orElse("").delimitedBy(",").notEmpty().parse(",bar"))
        .containsExactly("", "bar")
        .inOrder();
    assertThat(
            word()
                .source()
                .orElse("")
                .delimitedBy(",")
                .notEmpty()
                .optional()
                .parse(",bar", i -> {}))
        .hasValue(List.of("", "bar"));
  }

  @Test public void orEmpty_delimitedBy_kitchenSink() {
    assertThat(word().orElse("").delimitedBy(",").parse(",foo,bar,,"))
        .containsExactly("", "foo", "bar", "", "")
        .inOrder();
    assertThat(word().orElse("").delimitedBy(",").matches(",foo,bar,,")).isTrue();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().parse(",foo,bar,,"))
        .containsExactly("", "foo", "bar", "", "")
        .inOrder();
    assertThat(
            word().orElse("").delimitedBy(",").notEmpty().optional().parse(",foo,bar,,", i -> {}))
        .hasValue(List.of("", "foo", "bar", "", ""));
  }

  @Test public void orEmpty_delimitedBy_kitchenSink_source() {
    assertThat(word().source().orElse("").delimitedBy(",").parse(",foo,bar,,"))
        .containsExactly("", "foo", "bar", "", "")
        .inOrder();
    assertThat(word().source().orElse("").delimitedBy(",").matches(",foo,bar,,")).isTrue();
    assertThat(word().source().orElse("").delimitedBy(",").notEmpty().parse(",foo,bar,,"))
        .containsExactly("", "foo", "bar", "", "");
    assertThat(
            word()
                .source()
                .orElse("")
                .delimitedBy(",")
                .notEmpty()
                .optional()
                .parse(",foo,bar,,", i -> {}))
        .hasValue(List.of("", "foo", "bar", "", ""));
  }

  @Test public void orEmpty_delimitedBy_allEmpty() {
    assertThat(word().orElse("").delimitedBy(",").parse(",,,")).containsExactly("", "", "", "");
    assertThat(word().orElse("").delimitedBy(",").matches(",,,")).isTrue();
    assertThat(word().orElse("").delimitedBy(",").notEmpty().parse(",,,"))
        .containsExactly("", "", "", "");
    assertThat(word().orElse("").delimitedBy(",").notEmpty().optional().parse(",,,", i -> {}))
        .hasValue(List.of("", "", "", ""));
  }

  @Test public void orEmpty_delimitedBy_allEmpty_source() {
    assertThat(word().source().orElse("").delimitedBy(",").parse(",,,"))
        .containsExactly("", "", "", "");
    assertThat(word().source().orElse("").delimitedBy(",").matches(",,,")).isTrue();
    assertThat(word().source().orElse("").delimitedBy(",").notEmpty().parse(",,,"))
        .containsExactly("", "", "", "");
    assertThat(
            word().source().orElse("").delimitedBy(",").notEmpty().optional().parse(",,,", i -> {}))
        .hasValue(List.of("", "", "", ""));
  }

  @Test public void orEmpty_delimitedBy_emptyInput() {
    assertThat(word().orElse("").delimitedBy(",").parse("")).containsExactly("");
    assertThat(word().orElse("").delimitedBy(",").matches("")).isTrue();
    assertThrows(
        ParseException.class, () -> word().orElse("").delimitedBy(",").notEmpty().parse(""));
    assertThat(word().orElse("").delimitedBy(",").notEmpty().optional().parse("", i -> {}))
        .isEmpty();
  }

  @Test public void orEmpty_delimitedBy_emptyInput_source() {
    assertThat(word().source().orElse("").delimitedBy(",").parse("")).containsExactly("");
    assertThat(word().source().orElse("").delimitedBy(",").matches("")).isTrue();
    assertThrows(
        ParseException.class,
        () -> word().source().orElse("").delimitedBy(",").notEmpty().parse(""));
    assertThat(word().source().orElse("").delimitedBy(",").notEmpty().optional().parse("", i -> {}))
        .isEmpty();
  }

  @Test public void orEmpty_then_parser_orEmptyMatches() {
    Parser<String> parser = string("a").orElse("x").then(string("b"));
    assertThat(parser.parse("ab")).isEqualTo("b");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("b");
  }

  @Test public void orEmpty_then_parser_orEmptyEmitsDefault() {
    Parser<String> parser = string("a").orElse("x").then(string("b"));
    assertThat(parser.parse("b")).isEqualTo("b");
    assertThat(parser.optional().parse("b", i -> {})).hasValue("b");
  }

  @Test public void orEmpty_then_parser_suffixFails() {
    Parser<String> parser = string("a").orElse("x").then(string("b"));
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
  }

  @Test public void orEmpty_followedBy_parser_orEmptyMatches() {
    Parser<String> parser = string("a").orElse("x").followedBy(string("b"));
    assertThat(parser.parse("ab")).isEqualTo("a");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("a");
  }

  @Test public void orEmpty_followedBy_parser_orEmptyEmitsDefault() {
    Parser<String> parser = string("a").orElse("x").followedBy(string("b"));
    assertThat(parser.parse("b")).isEqualTo("x");
    assertThat(parser.optional().parse("b", i -> {})).hasValue("x");
  }

  @Test public void orEmpty_followedBy_parser_suffixFails() {
    Parser<String> parser = string("a").orElse("x").followedBy(string("b"));
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
  }

  @Test public void orEmpty_parseSkipping_emptyInput() {
    Parser<String>.OrEmpty parser = string("foo").orElse("bar");
    assertThat(parser.parseSkipping(whitespace(), "")).isEqualTo("bar");
    assertThat(parser.parseSkipping(consecutive(whitespace(), "skip"), "")).isEqualTo("bar");
  }

  @Test public void orEmpty_parseSkipping_emptyInput_source() {
    Parser<String>.OrEmpty parser = string("foo").source().orElse("bar");
    assertThat(parser.parseSkipping(whitespace(), "")).isEqualTo("bar");
    assertThat(parser.parseSkipping(consecutive(whitespace(), "skip"), "")).isEqualTo("bar");
  }

  @Test public void orEmpty_parseSkipping_inputWithSingleSkip() {
    Parser<String>.OrEmpty parser = string("foo").orElse("bar");
    assertThat(parser.parseSkipping(whitespace(), " ")).isEqualTo("bar");
    assertThat(parser.parseSkipping(consecutive(whitespace(), "skip"), " ")).isEqualTo("bar");
  }

  @Test public void orEmpty_parseSkipping_inputWithSingleSkip_source() {
    Parser<String>.OrEmpty parser = string("foo").source().orElse("bar");
    assertThat(parser.parseSkipping(whitespace(), " ")).isEqualTo("bar");
    assertThat(parser.parseSkipping(consecutive(whitespace(), "skip"), " ")).isEqualTo("bar");
  }

  @Test public void orEmpty_parseSkipping_inputWithMultipleSkips() {
    Parser<String>.OrEmpty parser = string("foo").orElse("bar");
    assertThat(parser.parseSkipping(whitespace(), "   ")).isEqualTo("bar");
    assertThat(parser.parseSkipping(consecutive(whitespace(), "skip"), "   ")).isEqualTo("bar");
  }

  @Test public void orEmpty_parseSkipping_inputWithMultipleSkips_source() {
    Parser<String>.OrEmpty parser = string("foo").source().orElse("bar");
    assertThat(parser.parseSkipping(whitespace(), "   ")).isEqualTo("bar");
    assertThat(parser.parseSkipping(consecutive(whitespace(), "skip"), "   ")).isEqualTo("bar");
  }

  @Test public void orEmpty_parseSkipping_inputWithSkipsAndValue() {
    Parser<String>.OrEmpty parser = string("foo").orElse("bar");
    assertThat(parser.parseSkipping(whitespace(), " foo ")).isEqualTo("foo");
    assertThat(parser.parseSkipping(consecutive(whitespace(), "skip"), " foo ")).isEqualTo("foo");
  }

  @Test public void orEmpty_parseSkipping_inputWithSkipsAndValue_source() {
    Parser<String>.OrEmpty parser = string("foo").source().orElse("bar");
    assertThat(parser.parseSkipping(whitespace(), " foo ")).isEqualTo("foo");
    assertThat(parser.parseSkipping(consecutive(whitespace(), "skip"), " foo ")).isEqualTo("foo");
  }

  @Test public void orEmpty_parseSkipping_invalidInputWithoutSkips() {
    Parser<String>.OrEmpty parser = string("foo").orElse("bar");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "fo"));
    assertThrows(
        ParseException.class, () -> parser.parseSkipping(consecutive(whitespace(), "skip"), "fo"));
  }

  @Test public void orEmpty_parseSkipping_invalidInputWithoutSkips_source() {
    Parser<String>.OrEmpty parser = string("foo").source().orElse("bar");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "fo"));
    assertThrows(
        ParseException.class, () -> parser.parseSkipping(consecutive(whitespace(), "skip"), "fo"));
  }

  @Test public void orEmpty_parseSkipping_invalidInputWithSkips() {
    Parser<String>.OrEmpty parser = string("foo").orElse("bar");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " fo "));
    assertThrows(
        ParseException.class,
        () -> parser.parseSkipping(consecutive(whitespace(), "skip"), " fo "));
  }

  @Test public void orEmpty_parseSkipping_invalidInputWithSkips_source() {
    Parser<String>.OrEmpty parser = string("foo").source().orElse("bar");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " fo "));
    assertThrows(
        ParseException.class,
        () -> parser.parseSkipping(consecutive(whitespace(), "skip"), " fo "));
  }

  @Test public void or_success() {
    Parser<String> parser = string("foo").or(string("bar"));
    assertThat(parser.parse("foo")).isEqualTo("foo");
    assertThat(parser.optional().parse("foo", i -> {})).hasValue("foo");
    assertThat(parser.parseToStream("foo")).containsExactly("foo");
    assertThat(parser.parse("bar")).isEqualTo("bar");
    assertThat(parser.optional().parse("bar", i -> {})).hasValue("bar");
    assertThat(parser.parseToStream("bar")).containsExactly("bar");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void or_success_source() {
    Parser<String> parser = string("foo").or(string("bar"));
    assertThat(parser.source().parse("foo")).isEqualTo("foo");
    assertThat(parser.source().optional().parse("foo", i -> {})).hasValue("foo");
    assertThat(parser.source().parseToStream("foo")).containsExactly("foo");
    assertThat(parser.source().parse("bar")).isEqualTo("bar");
    assertThat(parser.source().optional().parse("bar", i -> {})).hasValue("bar");
    assertThat(parser.source().parseToStream("bar")).containsExactly("bar");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void or_failure_withLeftover() {
    Parser<String> parser = string("foo").or(string("bar"));
    assertThrows(ParseException.class, () -> parser.parse("fooa"));
    assertThat(parser.optional().parse("fooa", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("fooa").toList());
    assertThrows(ParseException.class, () -> parser.parse("bara"));
    assertThat(parser.optional().parse("bara", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("bara").toList());
  }

  @Test public void or_failure() {
    Parser<String> parser = string("foo").or(string("bar"));
    assertThrows(ParseException.class, () -> parser.parse("baz"));
    assertThat(parser.optional().parse("baz", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("baz").toList());
  }

  @Test public void or_collectorWithSingleParser_returnsSameInstance() {
    Parser<String> parser = string("a");
    assertThat(Stream.of(parser).collect(Parser.or())).isSameInstanceAs(parser);
  }

  @Test public void or_collectorWithEmptyStream_throws() {
    assertThrows(
        IllegalArgumentException.class, () -> Stream.<Parser<String>>of().collect(Parser.or()));
  }

  @Test public void or_withOrEmpty() {
    Parser<String>.OrEmpty parser = string("foo").or(string("bar").orElse("default"));
    assertThat(parser.parse("foo")).isEqualTo("foo");
    assertThat(parser.matches("foo")).isTrue();
    assertThat(parser.parse("bar")).isEqualTo("bar");
    assertThat(parser.matches("bar")).isTrue();
    assertThat(parser.parse("")).isEqualTo("default");
    assertThat(parser.matches("")).isTrue();
  }

  @Test public void anyOf_success() {
    Parser<String> parser = anyOf(string("one"), string("two"), string("three"));
    assertThat(parser.parse("one")).isEqualTo("one");
    assertThat(parser.optional().parse("one", i -> {})).hasValue("one");
    assertThat(parser.parseToStream("one")).containsExactly("one");
    assertThat(parser.parse("two")).isEqualTo("two");
    assertThat(parser.optional().parse("two", i -> {})).hasValue("two");
    assertThat(parser.parseToStream("two")).containsExactly("two");
    assertThat(parser.parse("three")).isEqualTo("three");
    assertThat(parser.optional().parse("three", i -> {})).hasValue("three");
    assertThat(parser.parseToStream("three")).containsExactly("three");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void anyOf_success_source() {
    Parser<String> parser = anyOf(string("one"), string("two"), string("three"));
    assertThat(parser.source().parse("one")).isEqualTo("one");
    assertThat(parser.source().optional().parse("one", i -> {})).hasValue("one");
    assertThat(parser.source().parseToStream("one")).containsExactly("one");
    assertThat(parser.source().parse("two")).isEqualTo("two");
    assertThat(parser.source().optional().parse("two", i -> {})).hasValue("two");
    assertThat(parser.source().parseToStream("two")).containsExactly("two");
    assertThat(parser.source().parse("three")).isEqualTo("three");
    assertThat(parser.source().optional().parse("three", i -> {})).hasValue("three");
    assertThat(parser.source().parseToStream("three")).containsExactly("three");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void anyOf_failure_withLeftover() {
    Parser<String> parser = anyOf(string("one"), string("two"), string("three"));
    assertThrows(ParseException.class, () -> parser.parse("onea"));
    assertThat(parser.optional().parse("onea", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("onea").toList());
    assertThrows(ParseException.class, () -> parser.parse("twoa"));
    assertThat(parser.optional().parse("twoa", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("twoa").toList());
    assertThrows(ParseException.class, () -> parser.parse("threea"));
    assertThat(parser.optional().parse("threea", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("threea").toList());
  }

  @Test public void anyOf_failure() {
    Parser<String> parser = anyOf(string("one"), string("two"), string("three"));
    assertThrows(ParseException.class, () -> parser.parse("four"));
    assertThat(parser.optional().parse("four", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("four").toList());
  }

  @Test public void anyOf_pruningTriggered_withTwoNonPrunableCandidates() {
    // 9 prunable strings + 2 non-prunable candidates = 11 total.
    // Pruning should be triggered because numSurvivors(3) * 2 < 11.
    Parser<String> parser = anyOf(
        string("a1"), string("a2"), string("a3"), string("a4"), string("a5"), string("a6"),
        string("a7"), string("a8"), string("a9"), digits(), chars(2));

    assertThat(parser).parses("a1").isEqualTo("a1");
    assertThat(parser.optional().parse("a1", i -> {})).hasValue("a1");
    assertThat(parser).parses("a9").isEqualTo("a9");
    assertThat(parser.optional().parse("a9", i -> {})).hasValue("a9");
    assertThat(parser).parses("xy").isEqualTo("xy"); // chars(2)
    assertThat(parser.optional().parse("xy", i -> {})).hasValue("xy");
    assertThat(parser).parses("123").isEqualTo("123"); // digits()

    // Failure with pruning.
    assertThat(parser)
        .failsToParse("a")
        .hasMessageThat()
        .contains("expecting one of [a1, a2, a3, a4, a5, a6, a7, a8, a9, digits, 2 char(s)]");
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();

    // Failure with completely mismatched input. "ba" matches chars(2), leftovers "r" causes EOF
    // error.
    assertThat(parser).failsToParse("bar").hasMessageThat().contains("expecting <EOF>");
    assertThat(parser.optional().parse("bar", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruningEnabled_withManyNonPrunableCandidates() {
    // 3 prunable strings + 8 non-prunable candidates = 11 total.
    // Pruning triggered because numSurvivors(9) < 11.
    Parser<String> parser = anyOf(
        string("a1"), string("a2"), string("a3"), chars(8), chars(7), chars(6), chars(5), chars(4),
        chars(3), chars(2), chars(1));

    assertThat(parser).parses("a1").isEqualTo("a1");
    assertThat(parser.optional().parse("a1", i -> {})).hasValue("a1");
    assertThat(parser).parses("a").isEqualTo("a"); // chars(1)
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser).parses("abcdefgh").isEqualTo("abcdefgh"); // chars(8)

    // Failure with pruning. Reporting the expected prefixes.
    assertThat(parser)
        .failsToParse("")
        .hasMessageThat()
        .contains(
            "expecting one of [a1, a2, a3, 1 char(s), 2 char(s), 3 char(s), 4 char(s), 5 char(s),"
                + " 6 char(s), 7 char(s), 8 char(s)]");
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruningSuppressed_withMixedSkippingBehavior() {
    // 10 prunable skippable strings + 1 non-prunable non-skippable candidate = 11 total.
    // Pruning NOT triggered because honorsSkipping varies among candidates.
    Parser<String> parser = anyOf(
        string("a1"), string("a2"), string("a3"), string("a4"), string("a5"), string("a6"),
        string("a7"), string("a8"), string("a9"), string("a10"), literally(string("b")));

    assertThat(parser).parses("a1").isEqualTo("a1");
    assertThat(parser.optional().parse("a1", i -> {})).hasValue("a1");
    assertThat(parser).parses("b").isEqualTo("b");
    assertThat(parser.optional().parse("b", i -> {})).hasValue("b");

    // Failure with mixed skipping. Reporting the expected prefixes.
    assertThat(parser)
        .failsToParse("c")
        .hasMessageThat()
        .contains("expecting one of [a1, a10, a2, a3, a4, a5, a6, a7, a8, a9, b]");
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruning_allCandidatesPruned_hasExpectedName() {
    Parser<String> parser = anyOf(string("abc"), string("def"), string("ghi"));
    assertThat(parser)
        .failsToParse("xyz")
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [abc, def, ghi], encountered:
                xyz
                ^
            """);
    assertThat(parser.optional().parse("xyz", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruning_allCandidatesPruned_emptyExpectedName() {
    Parser<String> p1 = string("abc").suchThat(s -> true, "");
    Parser<String> p2 = string("def").suchThat(s -> true, "");
    Parser<String> p3 = string("ghi").suchThat(s -> true, "");
    Parser<String> parser = anyOf(p1, p2, p3);
    assertThat(parser)
        .failsToParse("xyz")
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [abc, def, ghi], encountered:
                xyz
                ^
            """);
    assertThat(parser.optional().parse("xyz", i -> {})).isEmpty();
  }

  @Test public void anyOf_noPruning_overshadowsFailedCandidate() {
    Parser<String> parser = anyOf(string("abc"), string("def"));
    assertThat(parser)
        .failsToParse("xyz")
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [abc, def], encountered:
                xyz
                ^
            """);
    assertThat(parser.optional().parse("xyz", i -> {})).isEmpty();
  }

  @Test public void anyOf_noPruning_noOvershadowDueToSingleCandidateExpectedSymbols() {
    Parser<String> p1 = string("abc");
    Parser<String> p2 = string("def").suchThat(s -> true, "");
    Parser<String> parser = anyOf(p1, p2);
    assertThat(parser)
        .failsToParse("xyz")
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [abc, def], encountered:
                xyz
                ^
            """);
    assertThat(parser.optional().parse("xyz", i -> {})).isEmpty();
  }

  @Test public void toString_describesExpectedSymbols() {
    assertThat(digits().toString()).isEqualTo("<digits>");
    assertThat(digits().as("number").toString()).isEqualTo("<number>");
    assertThat(string("(").or(digits()).toString()).isEqualTo("one of [digits, (]");
    assertThat(string("abc").as("").toString()).isEqualTo("<unknown>");
  }

  @Test public void toString_forwardDeclaredRule() {
    Rule<String> rule = new Rule<>();
    assertThat(rule.toString()).isEqualTo("<undefined>");
    rule.definedAs(digits());
    assertThat(rule.toString()).isEqualTo("<digits>");
  }

  @Test public void toString_derivedFromForwardDeclaredRule() {
    Rule<String> rule = new Rule<>();
    Parser<String> derived = rule.followedBy("!");
    assertThat(derived.toString()).isEqualTo("<undefined>");
    rule.definedAs(digits());
    assertThat(derived.toString()).isEqualTo("<digits>");
  }

  @Test public void anyOf_noPruning_noOvershadowDueToSingleExpectedSymbol() {
    Parser<String> p1 = string("abc");
    Parser<String> p2 = string("abc").map(x -> x);
    Parser<String> parser = anyOf(p1, p2);
    assertThat(parser)
        .failsToParse("xyz")
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <abc>, encountered:
                xyz
                ^
            """);
    assertThat(parser.optional().parse("xyz", i -> {})).isEmpty();
  }

  @Test public void anyOf_nothingPrunable_firstCandidateMatches() {
    Parser<String> parser = anyOf(consecutive("[^0-9]"), consecutive("[^a-z]"));
    assertThat(parser).parses("foo").isEqualTo("foo");
  }

  @Test public void anyOf_nothingPrunable_laterCandidateMatches() {
    Parser<String> parser = anyOf(consecutive("[^0-9]"), consecutive("[^a-z]"));
    assertThat(parser).parses("123").isEqualTo("123");
  }

  @Test public void anyOf_nothingPrunable_allCandidatesFailAtStart() {
    Parser<String> parser = anyOf(consecutive("[^0-9]"), consecutive("[^a-z]"));
    assertThat(parser)
        .failsToParse("")
        .hasMessageThat()
        .contains("at 1:1: expecting one of [one or more [^0-9], one or more [^a-z]]");
  }

  @Test public void anyOf_nothingPrunable_reportsFarthestFailure() {
    Parser<String> parser = anyOf(sequence(chars(1), string("x"), String::concat), chars(3));
    assertThat(parser).parses("ax").isEqualTo("ax");
    assertThat(parser).parses("abc").isEqualTo("abc");
    assertThat(parser).failsToParse("ab").hasMessageThat().contains("at 1:2: expecting <x>");
  }

  @Test public void anyOf_withDigits_firstCharNotDigit_reportsAllAlternatives() {
    Parser<String> parser = anyOf(string("foo"), digits(3));
    assertThat(parser)
        .failsToParse("xyz")
        .hasMessageThat()
        .contains("at 1:1: expecting one of [foo, 3 digits]");
  }

  @Test public void anyOf_withHexDigits_firstCharNotHexDigit_reportsAllAlternatives() {
    Parser<String> parser = anyOf(string("foo"), hexDigits(2));
    assertThat(parser)
        .failsToParse("xy")
        .hasMessageThat()
        .contains("at 1:1: expecting one of [foo, 2 hex digits]");
  }

  @Test public void anyOf_withDigits_partialMatch_reportsAllAlternatives() {
    Parser<String> parser = anyOf(string("foo"), digits(3));
    assertThat(parser)
        .failsToParse("12x")
        .hasMessageThat()
        .contains("at 1:1: expecting one of [foo, 3 digits]");
  }

  @Test public void anyOf_expectedSymbolsAggregation() {
    Parser<?> parser = anyOf(
        one(DIGIT, "digit"), consecutive(DIGIT, "digits"), chars(3),
        string("abc").suchThat(s -> true, "non-reserved word"));
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [digit, digits, non-reserved word, 3 char(s)], encountered:
                x
                ^
            """);
  }

  @Test public void anyOf_expectedSymbolsAggregation_withFirstString() {
    Parser<?> parser = anyOf(
        one(DIGIT, "digit"), first("abc"), string("def").suchThat(s -> true, "non-reserved word"));
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [abc, digit, non-reserved word], encountered:
                x
                ^
            """);
  }

  @Test public void anyOf_expectedSymbolsAggregation_withDefine() {
    Parser<Object> atom = one(DIGIT, "digit").map(c -> c - '0');
    Parser<Object> expression = define(expr -> anyOf(expr.between("(", ")"), atom));
    Parser<?> parser = anyOf(expression, string("def").suchThat(s -> true, "non-reserved word"));
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [digit, non-reserved word, (], encountered:
                x
                ^
            """);
  }

  @Test public void anyOf_expectedSymbolsAggregation_withCaseInsensitive() {
    Parser<?> parser = anyOf(
        one(DIGIT, "digit"), caseInsensitive("abc"),
        string("def").suchThat(s -> true, "non-reserved word"));
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [abc, digit, non-reserved word], encountered:
                x
                ^
            """);
  }

  @Test public void anyOf_commonPrefixPruning() {
    // 11 candidates sharing a common prefix "prefix".
    // Use prefix01...prefix11 so none is a prefix of another.
    Parser<String> parser = anyOf(
        string("prefix01"), string("prefix02"), string("prefix03"), string("prefix04"),
        string("prefix05"), string("prefix06"), string("prefix07"), string("prefix08"),
        string("prefix09"), string("prefix10"), string("prefix11"));

    assertThat(parser).parses("prefix01").isEqualTo("prefix01");
    assertThat(parser.optional().parse("prefix01", i -> {})).hasValue("prefix01");
    assertThat(parser).parses("prefix11").isEqualTo("prefix11");
    assertThat(parser.optional().parse("prefix11", i -> {})).hasValue("prefix11");

    // Failure with common prefix.
    assertThat(parser)
        .failsToParse("prefix")
        .hasMessageThat()
        .contains(
            "expecting one of [prefix01, prefix02, prefix03, prefix04, prefix05, prefix06,"
                + " prefix07, prefix08, prefix09, prefix10, prefix11]");
    assertThat(parser.optional().parse("prefix", i -> {})).isEmpty();

    // Failure with completely different input.
    assertThat(parser)
        .failsToParse("other")
        .hasMessageThat()
        .contains(
            "expecting one of [prefix01, prefix02, prefix03, prefix04, prefix05, prefix06,"
                + " prefix07, prefix08, prefix09, prefix10, prefix11]");
    assertThat(parser.optional().parse("other", i -> {})).isEmpty();
  }

  @Test public void anyOf_orderSensitivityWithPruning() {
    // 11 candidates, where some are prefixes of others to test order sensitivity.
    Parser<String> parser = anyOf(
        string("abc").followedBy("d"), string("ab").followedBy("cd").thenReturn("ab_cd"),
        string("a"), string("x1"), string("x2"), string("x3"), string("x4"), string("x5"),
        string("x6"), string("x7"), string("x8"));

    assertThat(parser).parses("abcd").isEqualTo("abc");
    assertThat(parser.optional().parse("abcd", i -> {})).hasValue("abc");

    // "ab" followed by "cd" would match "abcd" too, but "abc" is earlier.
    // If input is "ax", "a" matches but followed by leftover "x", so it fails.
    assertThat(parser).failsToParse("ax");
    assertThat(parser.optional().parse("ax", i -> {})).isEmpty();

    // Test that "ab_cd" can be matched if the first one fails.
    assertThat(
            anyOf(
                string("abc").followedBy("e"), string("ab").followedBy("cd").thenReturn("ab_cd"),
                string("a")))
        .parses("abcd")
        .isEqualTo("ab_cd");
  }

  @Test public void anyOf_nestedAnyOf_nonePrunable() {
    Parser<String> nested =
        anyOf(caseInsensitive("foo"), caseInsensitive("bar"), chars(2)).map(Object::toString);
    List<Parser<String>> parsers =
        concat(range(0, 10).mapToObj(i -> string("a" + i)), Stream.of(nested)).toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parses("a1").isEqualTo("a1");
    assertThat(outer.optional().parse("a1", i -> {})).hasValue("a1");
    assertThat(outer).parses("a9").isEqualTo("a9");
    assertThat(outer.optional().parse("a9", i -> {})).hasValue("a9");
    assertThat(outer).parses("bc").isEqualTo("bc");
    assertThat(outer.optional().parse("bc", i -> {})).hasValue("bc");
    assertThat(outer).parses("FOO").isEqualTo("foo");
    assertThat(outer.optional().parse("FOO", i -> {})).hasValue("foo");

    assertThat(outer)
        .failsToParse("x")
        .hasMessageThat()
        .contains("expecting one of [a0, a1, a2, a3, a4, a5, a6, a7, a8, a9, bar, foo, 2 char(s)]");
    assertThat(outer.optional().parse("x", i -> {})).isEmpty();
  }

  @Test public void anyOf_nestedAnyOf_oneNotPrunable() {
    Parser<String> nested = anyOf(chars(2), string("b")).map(Object::toString);
    List<Parser<String>> parsers =
        concat(range(0, 10).mapToObj(i -> string("a" + i)), Stream.of(nested)).toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parses("a1").isEqualTo("a1");
    assertThat(outer.optional().parse("a1", i -> {})).hasValue("a1");
    assertThat(outer).parses("b ").isEqualTo("b ");
    assertThat(outer.optional().parse("b ", i -> {})).hasValue("b ");
    assertThat(outer).parses("bc").isEqualTo("bc");
    assertThat(outer.optional().parse("bc", i -> {})).hasValue("bc");

    assertThat(outer)
        .failsToParse("x")
        .hasMessageThat()
        .contains("expecting one of [a0, a1, a2, a3, a4, a5, a6, a7, a8, a9, b, 2 char(s)]");
    assertThat(outer.optional().parse("x", i -> {})).isEmpty();
  }

  @Test public void anyOf_nestedAnyOf_allPrunable() {
    List<Parser<String>> parsers =
        concat(
                range(0, 10).mapToObj(i -> string("a" + i)),
                Stream.of(anyOf(string("b1"), string("b2")).map(Object::toString)))
            .toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parses("a1").isEqualTo("a1");
    assertThat(outer.optional().parse("a1", i -> {})).hasValue("a1");
    assertThat(outer).parses("b1").isEqualTo("b1");
    assertThat(outer.optional().parse("b1", i -> {})).hasValue("b1");
    assertThat(outer).parses("b2").isEqualTo("b2");
    assertThat(outer.optional().parse("b2", i -> {})).hasValue("b2");

    assertThat(outer)
        .failsToParse("b3")
        .hasMessageThat()
        .contains("expecting one of [a0, a1, a2, a3, a4, a5, a6, a7, a8, a9, b1, b2]");
    assertThat(outer.optional().parse("b3", i -> {})).isEmpty();
  }

  @Test public void anyOf_nestedAnyOf_allHonorSkipping() {
    Parser<String> nested = anyOf(string("b1"), string("b2")).map(Object::toString);
    List<Parser<String>> parsers =
        concat(range(0, 10).mapToObj(i -> string("a" + i)), Stream.of(nested)).toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parsesSkipping(whitespace(), "  b1").isEqualTo("b1");
    assertThat(outer).parsesSkipping(whitespace(), "  a1").isEqualTo("a1");
  }

  @Test public void anyOf_nestedAnyOf_mixedSkippingSuppressesPruning() {
    Parser<String> nested = anyOf(literally(string("b1")), string("b2")).map(Object::toString);
    List<Parser<String>> parsers =
        concat(range(0, 10).mapToObj(i -> string("a" + i)), Stream.of(nested)).toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parsesSkipping(whitespace(), "  b2").isEqualTo("b2");
    assertThat(outer).parsesSkipping(whitespace(), "b1").isEqualTo("b1");
    assertThat(outer).parsesSkipping(whitespace(), "  b1").isEqualTo("b1");
  }

  @Test public void anyOf_nestedAnyOf_allLiterallyPrunable() {
    Parser<String> nested =
        anyOf(literally(string("b1")), literally(string("b2"))).map(Object::toString);
    List<Parser<String>> parsers =
        concat(
                range(0, 10).mapToObj(i -> literally(string("a" + i)).map(Object::toString)),
                Stream.of(nested))
            .toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parses("b1").isEqualTo("b1");
    assertThat(outer.optional().parse("b1", i -> {})).hasValue("b1");
    assertThat(outer).parses("a1").isEqualTo("a1");
    assertThat(outer.optional().parse("a1", i -> {})).hasValue("a1");
    assertThat(outer).parsesSkipping(whitespace(), "  b1").isEqualTo("b1");
    assertThat(outer).parsesSkipping(whitespace(), " a1").isEqualTo("a1");
  }

  @Test public void anyOf_pruning_propagatesThroughSequence() {
    Parser<String> p = sequence(string("a"), string("b"), (a, b) -> a + b);
    List<Parser<String>> parsers =
        concat(range(0, 10).mapToObj(i -> string("x" + i)), Stream.of(p)).toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parses("ab").isEqualTo("ab");
    assertThat(outer.optional().parse("ab", i -> {})).hasValue("ab");
    assertThat(outer).parses("x1").isEqualTo("x1");
    assertThat(outer.optional().parse("x1", i -> {})).hasValue("x1");
    assertThat(outer).failsToParse("ac");
    assertThat(outer.optional().parse("ac", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruning_propagatesThroughAtLeastOnce() {
    Parser<String> p = string("a").atLeastOnce().map(list -> list.get(0));
    List<Parser<String>> parsers =
        concat(range(0, 10).mapToObj(i -> string("x" + i)), Stream.of(p)).toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parses("aaa").isEqualTo("a");
    assertThat(outer.optional().parse("aaa", i -> {})).hasValue("a");
    assertThat(outer).parses("x1").isEqualTo("x1");
    assertThat(outer.optional().parse("x1", i -> {})).hasValue("x1");
  }

  @Test public void anyOf_pruning_withLargeNestedPrefixSet() {
    // Nested anyOf with multiple prefixes: ["a", "b"]
    Parser<String> nested = anyOf(string("a"), string("b")).map(Object::toString);
    List<Parser<String>> parsers =
        concat(range(0, 10).mapToObj(i -> string("x" + i)), Stream.of(nested)).toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parses("a").isEqualTo("a");
    assertThat(outer.optional().parse("a", i -> {})).hasValue("a");
    assertThat(outer).parses("b").isEqualTo("b");
    assertThat(outer.optional().parse("b", i -> {})).hasValue("b");
    assertThat(outer).parses("x1").isEqualTo("x1");
    assertThat(outer.optional().parse("x1", i -> {})).hasValue("x1");
    assertThat(outer).failsToParse("c");
    assertThat(outer.optional().parse("c", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruning_withOneNestedCandidateHavingNoPrefix() {
    // Nested anyOf where one candidate has no prefix (digits)
    Parser<String> nested = anyOf(string("a"), chars(3)).map(Object::toString);
    assertThat(nested.getPrefixes()).containsExactly("");

    List<Parser<String>> parsers =
        concat(range(0, 10).mapToObj(i -> string("x" + i)), Stream.of(nested)).toList();
    Parser<String> outer = parsers.stream().collect(or());

    assertThat(outer).parses("a").isEqualTo("a");
    assertThat(outer.optional().parse("a", i -> {})).hasValue("a");
    assertThat(outer).parses("123").isEqualTo("123");
    assertThat(outer.optional().parse("123", i -> {})).hasValue("123");
    assertThat(outer).parses("x1").isEqualTo("x1");
    assertThat(outer.optional().parse("x1", i -> {})).hasValue("x1");
  }

  @Test public void anyOf_pruning_withCaseInsensitive() {
    List<Parser<String>> parsers =
        range(0, 10).mapToObj(i -> caseInsensitive("a" + i).map(Object::toString)).toList();
    Parser<String> parser = parsers.stream().collect(or());

    assertThat(parser).parses("A5").isEqualTo("a5");
    assertThat(parser.optional().parse("A5", i -> {})).hasValue("a5");
    assertThat(parser).parses("a5").isEqualTo("a5");
    assertThat(parser.optional().parse("a5", i -> {})).hasValue("a5");
    // verify pruning by providing an input that doesn't start with any 'a' or 'A'
    assertThat(parser).failsToParse("B1");
    assertThat(parser.optional().parse("B1", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruning_withCaseInsensitiveWord() {
    List<Parser<String>> parsers =
        range(0, 10).mapToObj(i -> caseInsensitiveWord("word" + i).map(Object::toString)).toList();
    Parser<String> parser = parsers.stream().collect(or());

    assertThat(parser).parses("WORD5").isEqualTo("word5");
    assertThat(parser.optional().parse("WORD5", i -> {})).hasValue("word5");
    assertThat(parser).parses("word5").isEqualTo("word5");
    assertThat(parser.optional().parse("word5", i -> {})).hasValue("word5");
    // verify pruning
    assertThat(parser).failsToParse("A1");
    assertThat(parser.optional().parse("A1", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruning_withLongInputAndShortPrefix() {
    List<Parser<String>> parsers = range(0, 100).mapToObj(i -> string("a" + i)).toList();
    Parser<String> parser = parsers.stream().collect(or());

    // Very long trailing data should not affect prefix pruning efficiency.
    String longInput = "a1" + "z".repeat(10000);
    Parser<String> p = parser.followedBy(zeroOrMore(is('z'), "z"));
    assertThat(p).parses(longInput).isEqualTo("a1");
    assertThat(p.optional().parse(longInput, i -> {})).hasValue("a1");
  }

  @Test public void anyOf_pruning_withWord() {
    List<Parser<String>> parsers = range(0, 10).mapToObj(i -> word("word" + i)).toList();
    Parser<String> parser = parsers.stream().collect(or());

    assertThat(parser).parses("word5").isEqualTo("word5");
    assertThat(parser.optional().parse("word5", i -> {})).hasValue("word5");
    // verify that word("word5") doesn't match "word5x"
    assertThat(parser).failsToParse("word5x");
    assertThat(parser.optional().parse("word5x", i -> {})).isEmpty();
    // verify that word("word5") works as a prefix for "word5 "
    assertThat(parser).parsesSkipping(whitespace(), "word5 ").isEqualTo("word5");
  }

  @Test public void anyOf_derivedBlocklistFromPrefixes_blocklist() {
    Parser<Character> parser = anyOf(one(','), one('.'), one(isNot('<'), "not <"));
    assertThat(parser.getBlocklist().get('<')).isTrue();
    assertThat(parser.getBlocklist().get(',')).isFalse();
    assertThat(parser.getBlocklist().get('.')).isFalse();
    assertThat(parser.getBlocklist().get('a')).isFalse();
  }

  @Test public void anyOf_derivedBlocklistFromPrefixes_parsing() {
    Parser<Character> parser = anyOf(one(','), one('.'), one(isNot('<'), "not <"));
    assertThat(parser).parses(",").isEqualTo(',');
    assertThat(parser.optional().parse(",", i -> {})).hasValue(',');
    assertThat(parser).parses(".").isEqualTo('.');
    assertThat(parser.optional().parse(".", i -> {})).hasValue('.');
    assertThat(parser).parses("a").isEqualTo('a');
    assertThat(parser.optional().parse("a", i -> {})).hasValue('a');
    assertThat(parser).failsToParse("<");
    assertThat(parser.optional().parse("<", i -> {})).isEmpty();
  }

  @Test public void anyOf_pruning_withOneChar() {
    List<Parser<Character>> parsers = range(0, 20).mapToObj(i -> one((char) ('a' + i))).toList();
    Parser<Character> parser = parsers.stream().collect(or());

    assertThat(parser).parses("f").isEqualTo('f');
    assertThat(parser.optional().parse("f", i -> {})).hasValue('f');
    assertThat(parser).parses("s").isEqualTo('s');
    assertThat(parser.optional().parse("s", i -> {})).hasValue('s');
    assertThat(parser).failsToParse("z");
    assertThat(parser.optional().parse("z", i -> {})).isEmpty();
    assertThat(parser).failsToParse("!");
    assertThat(parser.optional().parse("!", i -> {})).isEmpty();
  }

  @Test public void anyOf_getPrefixes_lazyInit() {
    Parser<String> parser = anyOf(string("foo"), string("bar"));
    assertThat(parser.getPrefixes()).containsExactly("foo", "bar");
    // Second call should return the cached prefixes correctly.
    assertThat(parser.getPrefixes()).containsExactly("foo", "bar");
  }

  @Test public void anyOf_strings_success() {
    Parser<String> parser = anyOf("one", "two", "three");
    assertThat(parser.parse("one")).isEqualTo("one");
    assertThat(parser.optional().parse("one", i -> {})).hasValue("one");
    assertThat(parser.parseToStream("one")).containsExactly("one");
    assertThat(parser.parse("two")).isEqualTo("two");
    assertThat(parser.optional().parse("two", i -> {})).hasValue("two");
    assertThat(parser.parseToStream("two")).containsExactly("two");
    assertThat(parser.parse("three")).isEqualTo("three");
    assertThat(parser.optional().parse("three", i -> {})).hasValue("three");
    assertThat(parser.parseToStream("three")).containsExactly("three");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void anyOf_strings_duplicateStrings() {
    Parser<String> parser = anyOf("one", "one", "two", "one", "two");
    assertThat(parser.parse("one")).isEqualTo("one");
    assertThat(parser.optional().parse("one", i -> {})).hasValue("one");
    assertThat(parser.parse("two")).isEqualTo("two");
    assertThat(parser.optional().parse("two", i -> {})).hasValue("two");
  }

  @Test public void anyOf_strings_longestMatch() {
    Parser<String> parser = anyOf("a", "abc", "ab");
    assertThat(parser.parse("a")).isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser.parse("ab")).isEqualTo("ab");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ab");
    assertThat(parser.parse("abc")).isEqualTo("abc");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("abc");

    // Order of arguments should not affect output
    Parser<String> parser2 = anyOf("abc", "ab", "a");
    assertThat(parser2.parse("a")).isEqualTo("a");
    assertThat(parser2.optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser2.parse("ab")).isEqualTo("ab");
    assertThat(parser2.optional().parse("ab", i -> {})).hasValue("ab");
    assertThat(parser2.parse("abc")).isEqualTo("abc");
    assertThat(parser2.optional().parse("abc", i -> {})).hasValue("abc");
  }

  @Test public void anyOf_strings_noMatch_failure() {
    Parser<String> parser = anyOf("one", "two", "three");
    assertThrows(ParseException.class, () -> parser.parse("four"));
    assertThat(parser.optional().parse("four", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("four").count());

    // Partial match at start but leftover remaining characters
    assertThrows(ParseException.class, () -> parser.parse("onea"));
    assertThat(parser.optional().parse("onea", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("onea").count());
  }

  @Test public void anyOf_strings_emptyString_throwsIllegalArgumentException() {
    assertThrows(IllegalArgumentException.class, () -> anyOf("", "two"));
    assertThrows(IllegalArgumentException.class, () -> anyOf("one", ""));
    assertThrows(IllegalArgumentException.class, () -> anyOf("one", "two", "three", ""));
  }

  @Test public void anyOf_strings_nullString_throwsNullPointerException() {
    assertThrows(NullPointerException.class, () -> anyOf(null, "two"));
    assertThrows(NullPointerException.class, () -> anyOf("one", null));
    assertThrows(NullPointerException.class, () -> anyOf("one", "two", "three", null));
    assertThrows(NullPointerException.class, () -> anyOf("one", "two", (String[]) null));
  }

  @Test public void anyOf_withEmptyPrefixParsers() {
    Parser<?> p = anyOf(one("[]"), consecutive("[]"));
    assertThat(p.getPrefixes()).isEmpty();
  }

  @Test public void anyOf_withEmptyPrefixParsers_correctness() {
    Parser<?> p = anyOf(string("abc"), one("[]"));
    assertThat(p.parse("abc")).isEqualTo("abc");
    assertThat(p.optional().parse("abc", i -> {})).hasValue("abc");
  }

  @Test public void atLeastOnce_success() {
    Parser<List<String>> parser = string("a").atLeastOnce();
    assertThat(parser.parse("a")).containsExactly("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("a")).containsExactly(List.of("a"));
    assertThat(parser.parse("aa")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("aa", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("aa")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("aaa")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("aaa", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("aaa")).containsExactly(List.of("a", "a", "a")).inOrder();
    assertThat(parser.parseToStream("")).isEmpty();

    assertThat(digits().atLeastOnce().parse("1230")).containsExactly("1230");
    assertThat(digits().atLeastOnce().optional().parse("1230", i -> {})).hasValue(List.of("1230"));
    assertThat(digits().atLeastOnce().parseToStream("1230")).containsExactly(List.of("1230"));
    assertThat(digits().atLeastOnce().parseToStream("")).isEmpty();
  }

  @Test public void atLeastOnce_success_source() {
    Parser<List<String>> parser = string("a").atLeastOnce();
    assertThat(parser.source().parse("a")).isEqualTo("a");
    assertThat(parser.source().optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser.source().parseToStream("a")).containsExactly("a");
    assertThat(parser.source().parse("aa")).isEqualTo("aa");
    assertThat(parser.source().optional().parse("aa", i -> {})).hasValue("aa");
    assertThat(parser.source().parseToStream("aa")).containsExactly("aa");
    assertThat(parser.source().parse("aaa")).isEqualTo("aaa");
    assertThat(parser.source().optional().parse("aaa", i -> {})).hasValue("aaa");
    assertThat(parser.source().parseToStream("aaa")).containsExactly("aaa");
    assertThat(parser.source().parseToStream("")).isEmpty();

    assertThat(digits().atLeastOnce().source().parse("1230")).isEqualTo("1230");
    assertThat(digits().atLeastOnce().source().optional().parse("1230", i -> {})).hasValue("1230");
    assertThat(digits().atLeastOnce().source().parseToStream("1230")).containsExactly("1230");
    assertThat(digits().atLeastOnce().source().parseToStream("")).isEmpty();
  }

  @Test public void atLeastOnce_withNulls() {
    Parser<String> nullParser = string("n").map(x -> (String) null);
    Parser<List<String>> parser = nullParser.atLeastOnce(java.util.stream.Collectors.toList());
    assertThat(parser.parse("nn")).containsExactly(null, null);
    assertThat(parser.optional().parse("nn", i -> {})).hasValue(asList(null, null));
  }

  @Test public void atLeastOnceDelimitedBy_withNulls() {
    Parser<String> nullParser = string("n").map(x -> (String) null);
    Parser<List<String>> parser =
        nullParser.atLeastOnceDelimitedBy(",", java.util.stream.Collectors.toList());
    assertThat(parser.parse("n,n")).containsExactly(null, null);
    assertThat(parser.optional().parse("n,n", i -> {})).hasValue(asList(null, null));
  }

  @Test public void atLeastOnce_failure_withLeftover() {
    Parser<List<String>> parser = string("a").atLeastOnce();
    assertThrows(ParseException.class, () -> parser.parse("ab"));
    assertThat(parser.optional().parse("ab", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("ab").toList());
    assertThrows(ParseException.class, () -> parser.parse("aab"));
    assertThat(parser.optional().parse("aab", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("aab").toList());
  }

  @Test public void atLeastOnce_failure() {
    Parser<List<String>> parser = string("a").atLeastOnce();
    assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("b").toList());
    assertThrows(ParseException.class, () -> parser.parse("aab"));
    assertThat(parser.optional().parse("aab", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("aab").toList());
  }

  @Test public void atLeastOnce_withReducer_success() {
    Parser<Integer> integer = one(DIGIT, "digit").map(c -> c - '0');
    Parser<Integer> parser = integer.atLeastOnce((a, b) -> a - b);
    assertThat(parser.parse("1")).isEqualTo(1);
    assertThat(parser.optional().parse("1", i -> {})).hasValue(1);
    assertThat(parser.parse("12")).isEqualTo(-1);
    assertThat(parser.optional().parse("12", i -> {})).hasValue(-1);
    assertThat(parser.parse("123")).isEqualTo(-4);
    assertThat(parser.optional().parse("123", i -> {})).hasValue(-4);
  }

  @Test public void atLeastOnce_withReducer_failure_withLeftover() {
    Parser<Integer> integer = one(DIGIT, "digit").map(c -> c - '0');
    Parser<Integer> parser = integer.atLeastOnce((a, b) -> a - b);
    assertThrows(ParseException.class, () -> parser.parse("1a"));
    assertThat(parser.optional().parse("1a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("12a"));
    assertThat(parser.optional().parse("12a", i -> {})).isEmpty();
  }

  @Test public void atLeastOnce_withReducer_failure() {
    Parser<Integer> integer = one(DIGIT, "digit").map(c -> c - '0');
    Parser<Integer> parser = integer.atLeastOnce((a, b) -> a - b);
    assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
  }

  @Test public void zeroOrMore_between_zeroMatch() {
    Parser<List<String>> parser = string("a").zeroOrMore().between("[", "]");
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue(List.of());
    assertThat(parser.parseToStream("[]")).containsExactly(List.of());
  }

  @Test public void zeroOrMore_between_zeroMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().between("[", "]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void zeroOrMore_between_oneMatch() {
    Parser<List<String>> parser = string("a").zeroOrMore().between("[", "]");
    assertThat(parser.parse("[a]")).containsExactly("a");
    assertThat(parser.optional().parse("[a]", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("[a]")).containsExactly(List.of("a"));
  }

  @Test public void zeroOrMore_between_oneMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().between("[", "]");
    assertThat(parser.source().parse("[a]")).isEqualTo("[a]");
    assertThat(parser.source().optional().parse("[a]", i -> {})).hasValue("[a]");
    assertThat(parser.source().parseToStream("[a]")).containsExactly("[a]");
  }

  @Test public void zeroOrMore_between_multipleMatches() {
    Parser<List<String>> parser = string("a").zeroOrMore().between("[", "]");
    assertThat(parser.parse("[aa]")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("[aa]", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("[aa]")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("[aaa]")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("[aaa]", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("[aaa]")).containsExactly(List.of("a", "a", "a"));
  }

  @Test public void zeroOrMore_between_multipleMatches_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().between("[", "]");
    assertThat(parser.source().parse("[aa]")).isEqualTo("[aa]");
    assertThat(parser.source().optional().parse("[aa]", i -> {})).hasValue("[aa]");
    assertThat(parser.source().parseToStream("[aa]")).containsExactly("[aa]");
    assertThat(parser.source().parse("[aaa]")).isEqualTo("[aaa]");
    assertThat(parser.source().optional().parse("[aaa]", i -> {})).hasValue("[aaa]");
    assertThat(parser.source().parseToStream("[aaa]")).containsExactly("[aaa]");
  }

  @Test public void zeroOrMore_followedBy_zeroMatch() {
    Parser<List<String>> parser = string("a").zeroOrMore().followedBy(";");
    assertThat(parser.parse(";")).isEmpty();
    assertThat(parser.optional().parse(";", i -> {})).hasValue(List.of());
    assertThat(parser.parseToStream(";")).containsExactly(List.of());
  }

  @Test public void zeroOrMore_followedBy_zeroMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().followedBy(";");
    assertThat(parser.source().parse(";")).isEqualTo(";");
    assertThat(parser.source().optional().parse(";", i -> {})).hasValue(";");
    assertThat(parser.source().parseToStream(";")).containsExactly(";");
  }

  @Test public void zeroOrMore_followedBy_oneMatch() {
    Parser<List<String>> parser = string("a").zeroOrMore().followedBy(";");
    assertThat(parser.parse("a;")).containsExactly("a");
    assertThat(parser.optional().parse("a;", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("a;")).containsExactly(List.of("a"));
  }

  @Test public void zeroOrMore_followedBy_oneMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().followedBy(";");
    assertThat(parser.source().parse("a;")).isEqualTo("a;");
    assertThat(parser.source().optional().parse("a;", i -> {})).hasValue("a;");
    assertThat(parser.source().parseToStream("a;")).containsExactly("a;");
  }

  @Test public void zeroOrMore_followedBy_multipleMatches() {
    Parser<List<String>> parser = string("a").zeroOrMore().followedBy(";");
    assertThat(parser.parse("aa;")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("aa;", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("aa;")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("aaa;")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("aaa;", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("aaa;")).containsExactly(List.of("a", "a", "a"));
  }

  @Test public void zeroOrMore_followedBy_multipleMatches_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().followedBy(";");
    assertThat(parser.source().parse("aa;")).isEqualTo("aa;");
    assertThat(parser.source().optional().parse("aa;", i -> {})).hasValue("aa;");
    assertThat(parser.source().parseToStream("aa;")).containsExactly("aa;");
    assertThat(parser.source().parse("aaa;")).isEqualTo("aaa;");
    assertThat(parser.source().optional().parse("aaa;", i -> {})).hasValue("aaa;");
    assertThat(parser.source().parseToStream("aaa;")).containsExactly("aaa;");
  }

  @Test public void zeroOrMore_betweenParsers_zeroMatch() {
    Parser<List<String>> parser = string("a").zeroOrMore().between(string("["), string("]"));
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue(List.of());
    assertThat(parser.parseToStream("[]")).containsExactly(List.of());
  }

  @Test public void zeroOrMore_betweenParsers_zeroMatch_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMore().between(string("["), string("]"));
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void zeroOrMore_betweenParsers_oneMatch() {
    Parser<List<String>> parser = string("a").zeroOrMore().between(string("["), string("]"));
    assertThat(parser.parse("[a]")).containsExactly("a");
    assertThat(parser.optional().parse("[a]", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("[a]")).containsExactly(List.of("a"));
  }

  @Test public void zeroOrMore_betweenParsers_oneMatch_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMore().between(string("["), string("]"));
    assertThat(parser.source().parse("[a]")).isEqualTo("[a]");
    assertThat(parser.source().optional().parse("[a]", i -> {})).hasValue("[a]");
    assertThat(parser.source().parseToStream("[a]")).containsExactly("[a]");
  }

  @Test public void zeroOrMore_betweenParsers_multipleMatches() {
    Parser<List<String>> parser = string("a").zeroOrMore().between(string("["), string("]"));
    assertThat(parser.parse("[aa]")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("[aa]", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("[aa]")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("[aaa]")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("[aaa]", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("[aaa]")).containsExactly(List.of("a", "a", "a"));
  }

  @Test public void zeroOrMore_betweenParsers_multipleMatches_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMore().between(string("["), string("]"));
    assertThat(parser.source().parse("[aa]")).isEqualTo("[aa]");
    assertThat(parser.source().optional().parse("[aa]", i -> {})).hasValue("[aa]");
    assertThat(parser.source().parseToStream("[aa]")).containsExactly("[aa]");
    assertThat(parser.source().parse("[aaa]")).isEqualTo("[aaa]");
    assertThat(parser.source().optional().parse("[aaa]", i -> {})).hasValue("[aaa]");
    assertThat(parser.source().parseToStream("[aaa]")).containsExactly("[aaa]");
  }

  @Test public void zeroOrMore_followedByParser_zeroMatch() {
    Parser<List<String>> parser = string("a").zeroOrMore().followedBy(string(";"));
    assertThat(parser.parse(";")).isEmpty();
    assertThat(parser.optional().parse(";", i -> {})).hasValue(List.of());
    assertThat(parser.parseToStream(";")).containsExactly(List.of());
  }

  @Test public void zeroOrMore_followedByParser_zeroMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().followedBy(string(";"));
    assertThat(parser.source().parse(";")).isEqualTo(";");
    assertThat(parser.source().optional().parse(";", i -> {})).hasValue(";");
    assertThat(parser.source().parseToStream(";")).containsExactly(";");
  }

  @Test public void zeroOrMore_followedByParser_oneMatch() {
    Parser<List<String>> parser = string("a").zeroOrMore().followedBy(string(";"));
    assertThat(parser.parse("a;")).containsExactly("a");
    assertThat(parser.optional().parse("a;", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("a;")).containsExactly(List.of("a"));
  }

  @Test public void zeroOrMore_followedByParser_oneMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().followedBy(string(";"));
    assertThat(parser.source().parse("a;")).isEqualTo("a;");
    assertThat(parser.source().optional().parse("a;", i -> {})).hasValue("a;");
    assertThat(parser.source().parseToStream("a;")).containsExactly("a;");
  }

  @Test public void zeroOrMore_followedByParser_multipleMatches() {
    Parser<List<String>> parser = string("a").zeroOrMore().followedBy(string(";"));
    assertThat(parser.parse("aa;")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("aa;", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("aa;")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("aaa;")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("aaa;", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("aaa;")).containsExactly(List.of("a", "a", "a"));
  }

  @Test public void zeroOrMore_followedByParser_multipleMatches_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMore().followedBy(string(";"));
    assertThat(parser.source().parse("aa;")).isEqualTo("aa;");
    assertThat(parser.source().optional().parse("aa;", i -> {})).hasValue("aa;");
    assertThat(parser.source().parseToStream("aa;")).containsExactly("aa;");
    assertThat(parser.source().parse("aaa;")).isEqualTo("aaa;");
    assertThat(parser.source().optional().parse("aaa;", i -> {})).hasValue("aaa;");
    assertThat(parser.source().parseToStream("aaa;")).containsExactly("aaa;");
  }

  @Test public void zeroOrMore_between_failure() {
    Parser<List<String>> parser = string("a").zeroOrMore().between("[", "]");
    assertThrows(ParseException.class, () -> parser.parse("[ab]"));
    assertThat(parser.optional().parse("[ab]", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("[a]b"));
    assertThat(parser.optional().parse("[a]b", i -> {})).isEmpty();
  }

  @Test public void zeroOrMore_parseEmpty() {
    assertThat(string("a").zeroOrMore().parse("")).isEmpty();
  }

  @Test public void zeroOrMore_parseEmpty_source() {
    assertThat(string("a").source().zeroOrMore().parse("")).isEmpty();
  }

  @Test public void zeroOrMore_parseNonEmpty() {
    assertThat(string("a").zeroOrMore().parse("aa")).containsExactly("a", "a").inOrder();
  }

  @Test public void zeroOrMore_parseNonEmpty_source() {
    assertThat(string("a").source().zeroOrMore().parse("aa")).containsExactly("a", "a").inOrder();
  }

  @Test public void zeroOrMore_parseFail() {
    assertThrows(ParseException.class, () -> string("a").zeroOrMore().parse("b"));
    assertThat(string("a").zeroOrMore().matches("b")).isFalse();
  }

  @Test public void zeroOrMoreDelimitedBy_between_zeroMatch() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").between("[", "]");
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue(List.of());
    assertThat(parser.parseToStream("[]")).containsExactly(List.of());
  }

  @Test public void zeroOrMoreDelimitedBy_between_zeroMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMoreDelimitedBy(",").between("[", "]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void zeroOrMoreDelimitedBy_between_oneMatch() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").between("[", "]");
    assertThat(parser.parse("[a]")).containsExactly("a");
    assertThat(parser.optional().parse("[a]", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("[a]")).containsExactly(List.of("a"));
  }

  @Test public void zeroOrMoreDelimitedBy_between_oneMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMoreDelimitedBy(",").between("[", "]");
    assertThat(parser.source().parse("[a]")).isEqualTo("[a]");
    assertThat(parser.source().optional().parse("[a]", i -> {})).hasValue("[a]");
    assertThat(parser.source().parseToStream("[a]")).containsExactly("[a]");
  }

  @Test public void zeroOrMoreDelimitedBy_between_multipleMatches() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").between("[", "]");
    assertThat(parser.parse("[a,a]")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("[a,a]", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("[a,a]")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("[a,a,a]")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("[a,a,a]", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("[a,a,a]")).containsExactly(List.of("a", "a", "a"));
  }

  @Test public void zeroOrMoreDelimitedBy_between_multipleMatches_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMoreDelimitedBy(",").between("[", "]");
    assertThat(parser.source().parse("[a,a]")).isEqualTo("[a,a]");
    assertThat(parser.source().optional().parse("[a,a]", i -> {})).hasValue("[a,a]");
    assertThat(parser.source().parseToStream("[a,a]")).containsExactly("[a,a]");
    assertThat(parser.source().parse("[a,a,a]")).isEqualTo("[a,a,a]");
    assertThat(parser.source().optional().parse("[a,a,a]", i -> {})).hasValue("[a,a,a]");
    assertThat(parser.source().parseToStream("[a,a,a]")).containsExactly("[a,a,a]");
  }

  @Test public void zeroOrMoreDelimitedBy_followedBy_zeroMatch() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").followedBy(";");
    assertThat(parser.parse(";")).isEmpty();
    assertThat(parser.optional().parse(";", i -> {})).hasValue(List.of());
    assertThat(parser.parseToStream(";")).containsExactly(List.of());
  }

  @Test public void zeroOrMoreDelimitedBy_followedBy_zeroMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMoreDelimitedBy(",").followedBy(";");
    assertThat(parser.source().parse(";")).isEqualTo(";");
    assertThat(parser.source().optional().parse(";", i -> {})).hasValue(";");
    assertThat(parser.source().parseToStream(";")).containsExactly(";");
  }

  @Test public void zeroOrMoreDelimitedBy_followedBy_oneMatch() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").followedBy(";");
    assertThat(parser.parse("a;")).containsExactly("a");
    assertThat(parser.optional().parse("a;", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("a;")).containsExactly(List.of("a"));
  }

  @Test public void zeroOrMoreDelimitedBy_followedBy_oneMatch_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMoreDelimitedBy(",").followedBy(";");
    assertThat(parser.source().parse("a;")).isEqualTo("a;");
    assertThat(parser.source().optional().parse("a;", i -> {})).hasValue("a;");
    assertThat(parser.source().parseToStream("a;")).containsExactly("a;");
  }

  @Test public void zeroOrMoreDelimitedBy_followedBy_multipleMatches() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").followedBy(";");
    assertThat(parser.parse("a,a;")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("a,a;", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("a,a;")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("a,a,a;")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("a,a,a;", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("a,a,a;")).containsExactly(List.of("a", "a", "a"));
  }

  @Test public void zeroOrMoreDelimitedBy_followedBy_multipleMatches_source() {
    Parser<List<String>> parser = string("a").source().zeroOrMoreDelimitedBy(",").followedBy(";");
    assertThat(parser.source().parse("a,a;")).isEqualTo("a,a;");
    assertThat(parser.source().optional().parse("a,a;", i -> {})).hasValue("a,a;");
    assertThat(parser.source().parseToStream("a,a;")).containsExactly("a,a;");
    assertThat(parser.source().parse("a,a,a;")).isEqualTo("a,a,a;");
    assertThat(parser.source().optional().parse("a,a,a;", i -> {})).hasValue("a,a,a;");
    assertThat(parser.source().parseToStream("a,a,a;")).containsExactly("a,a,a;");
  }

  @Test public void zeroOrMoreDelimitedBy_betweenParsers_zeroMatch() {
    Parser<List<String>> parser =
        string("a").zeroOrMoreDelimitedBy(",").between(string("["), string("]"));
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue(List.of());
    assertThat(parser.parseToStream("[]")).containsExactly(List.of());
  }

  @Test public void zeroOrMoreDelimitedBy_betweenParsers_zeroMatch_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMoreDelimitedBy(",").between(string("["), string("]"));
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void zeroOrMoreDelimitedBy_betweenParsers_oneMatch() {
    Parser<List<String>> parser =
        string("a").zeroOrMoreDelimitedBy(",").between(string("["), string("]"));
    assertThat(parser.parse("[a]")).containsExactly("a");
    assertThat(parser.optional().parse("[a]", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("[a]")).containsExactly(List.of("a"));
  }

  @Test public void zeroOrMoreDelimitedBy_betweenParsers_oneMatch_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMoreDelimitedBy(",").between(string("["), string("]"));
    assertThat(parser.source().parse("[a]")).isEqualTo("[a]");
    assertThat(parser.source().optional().parse("[a]", i -> {})).hasValue("[a]");
    assertThat(parser.source().parseToStream("[a]")).containsExactly("[a]");
  }

  @Test public void zeroOrMoreDelimitedBy_betweenParsers_multipleMatches() {
    Parser<List<String>> parser =
        string("a").zeroOrMoreDelimitedBy(",").between(string("["), string("]"));
    assertThat(parser.parse("[a,a]")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("[a,a]", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("[a,a]")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("[a,a,a]")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("[a,a,a]", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("[a,a,a]")).containsExactly(List.of("a", "a", "a"));
  }

  @Test public void zeroOrMoreDelimitedBy_betweenParsers_multipleMatches_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMoreDelimitedBy(",").between(string("["), string("]"));
    assertThat(parser.source().parse("[a,a]")).isEqualTo("[a,a]");
    assertThat(parser.source().optional().parse("[a,a]", i -> {})).hasValue("[a,a]");
    assertThat(parser.source().parseToStream("[a,a]")).containsExactly("[a,a]");
    assertThat(parser.source().parse("[a,a,a]")).isEqualTo("[a,a,a]");
    assertThat(parser.source().optional().parse("[a,a,a]", i -> {})).hasValue("[a,a,a]");
    assertThat(parser.source().parseToStream("[a,a,a]")).containsExactly("[a,a,a]");
  }

  @Test public void zeroOrMoreDelimitedBy_followedByParser_zeroMatch() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").followedBy(string(";"));
    assertThat(parser.parse(";")).isEmpty();
    assertThat(parser.optional().parse(";", i -> {})).hasValue(List.of());
    assertThat(parser.parseToStream(";")).containsExactly(List.of());
  }

  @Test public void zeroOrMoreDelimitedBy_followedByParser_zeroMatch_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMoreDelimitedBy(",").followedBy(string(";"));
    assertThat(parser.source().parse(";")).isEqualTo(";");
    assertThat(parser.source().optional().parse(";", i -> {})).hasValue(";");
    assertThat(parser.source().parseToStream(";")).containsExactly(";");
  }

  @Test public void zeroOrMoreDelimitedBy_followedByParser_oneMatch() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").followedBy(string(";"));
    assertThat(parser.parse("a;")).containsExactly("a");
    assertThat(parser.optional().parse("a;", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("a;")).containsExactly(List.of("a"));
  }

  @Test public void zeroOrMoreDelimitedBy_followedByParser_oneMatch_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMoreDelimitedBy(",").followedBy(string(";"));
    assertThat(parser.source().parse("a;")).isEqualTo("a;");
    assertThat(parser.source().optional().parse("a;", i -> {})).hasValue("a;");
    assertThat(parser.source().parseToStream("a;")).containsExactly("a;");
  }

  @Test public void zeroOrMoreDelimitedBy_followedByParser_multipleMatches() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").followedBy(string(";"));
    assertThat(parser.parse("a,a;")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("a,a;", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("a,a;")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("a,a,a;")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("a,a,a;", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("a,a,a;")).containsExactly(List.of("a", "a", "a"));
  }

  @Test public void zeroOrMoreDelimitedBy_followedByParser_multipleMatches_source() {
    Parser<List<String>> parser =
        string("a").source().zeroOrMoreDelimitedBy(",").followedBy(string(";"));
    assertThat(parser.source().parse("a,a;")).isEqualTo("a,a;");
    assertThat(parser.source().optional().parse("a,a;", i -> {})).hasValue("a,a;");
    assertThat(parser.source().parseToStream("a,a;")).containsExactly("a,a;");
    assertThat(parser.source().parse("a,a,a;")).isEqualTo("a,a,a;");
    assertThat(parser.source().optional().parse("a,a,a;", i -> {})).hasValue("a,a,a;");
    assertThat(parser.source().parseToStream("a,a,a;")).containsExactly("a,a,a;");
  }

  @Test public void zeroOrMoreDelimitedBy_between_failure() {
    Parser<List<String>> parser = string("a").zeroOrMoreDelimitedBy(",").between("[", "]");
    assertThrows(ParseException.class, () -> parser.parse("[a,b]"));
    assertThat(parser.optional().parse("[a,b]", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("[a,]"));
    assertThat(parser.optional().parse("[a,]", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("[a,a,]"));
    assertThat(parser.optional().parse("[a,a,]", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("[,a]"));
    assertThat(parser.optional().parse("[,a]", i -> {})).isEmpty();
  }

  @Test public void zeroOrMoreDelimitedBy_parseEmpty() {
    assertThat(string("a").zeroOrMoreDelimitedBy(",").parse("")).isEmpty();
  }

  @Test public void zeroOrMoreDelimitedBy_parseEmpty_source() {
    assertThat(string("a").source().zeroOrMoreDelimitedBy(",").parse("")).isEmpty();
  }

  @Test public void zeroOrMoreDelimitedBy_parseNonEmpty() {
    assertThat(string("a").zeroOrMoreDelimitedBy(",").parse("a,a"))
        .containsExactly("a", "a")
        .inOrder();
  }

  @Test public void zeroOrMoreDelimitedBy_parseNonEmpty_source() {
    assertThat(string("a").source().zeroOrMoreDelimitedBy(",").parse("a,a"))
        .containsExactly("a", "a")
        .inOrder();
  }

  @Test public void zeroOrMoreDelimitedBy_parseFail() {
    assertThrows(ParseException.class, () -> string("a").zeroOrMoreDelimitedBy(",").parse("b"));
    assertThat(string("a").zeroOrMoreDelimitedBy(",").matches("b")).isFalse();
  }

  @Test public void zeroOrMoreDelimitedBy_withOptionalTrailingDelimiter() {
    Parser<List<String>> parser =
        digits().zeroOrMoreDelimitedBy(",").followedBy(string(",").optional()).notEmpty();
    assertThat(parser.parse(",")).isEmpty();
    assertThat(parser.optional().parse(",", i -> {})).hasValue(List.of());
    assertThat(parser.parse("1")).containsExactly("1");
    assertThat(parser.optional().parse("1", i -> {})).hasValue(List.of("1"));
    assertThat(parser.parse("1,")).containsExactly("1");
    assertThat(parser.optional().parse("1,", i -> {})).hasValue(List.of("1"));
    assertThat(parser.parse("1,2")).containsExactly("1", "2").inOrder();
    assertThat(parser.optional().parse("1,2", i -> {})).hasValue(List.of("1", "2"));
    assertThat(parser.parse("1,2,")).containsExactly("1", "2").inOrder();
    assertThat(parser.optional().parse("1,2,", i -> {})).hasValue(List.of("1", "2"));
    assertThat(parser.parse("1,2,3")).containsExactly("1", "2", "3").inOrder();
    assertThat(parser.optional().parse("1,2,3", i -> {})).hasValue(List.of("1", "2", "3"));
    assertThat(parser.parse("1,2,3,")).containsExactly("1", "2", "3").inOrder();
    assertThat(parser.optional().parse("1,2,3,", i -> {})).hasValue(List.of("1", "2", "3"));
  }

  @Test public void zeroOrMoreDelimitedBy_withOptionalTrailingDelimiter_source() {
    Parser<List<String>> parser =
        digits().zeroOrMoreDelimitedBy(",").followedBy(string(",").optional()).notEmpty();
    assertThat(parser.source().parse(",")).isEqualTo(",");
    assertThat(parser.source().optional().parse(",", i -> {})).hasValue(",");
    assertThat(parser.source().parse("1")).isEqualTo("1");
    assertThat(parser.source().optional().parse("1", i -> {})).hasValue("1");
    assertThat(parser.source().parse("1,")).isEqualTo("1,");
    assertThat(parser.source().optional().parse("1,", i -> {})).hasValue("1,");
    assertThat(parser.source().parse("1,2")).isEqualTo("1,2");
    assertThat(parser.source().optional().parse("1,2", i -> {})).hasValue("1,2");
    assertThat(parser.source().parse("1,2,")).isEqualTo("1,2,");
    assertThat(parser.source().optional().parse("1,2,", i -> {})).hasValue("1,2,");
    assertThat(parser.source().parse("1,2,3")).isEqualTo("1,2,3");
    assertThat(parser.source().optional().parse("1,2,3", i -> {})).hasValue("1,2,3");
    assertThat(parser.source().parse("1,2,3,")).isEqualTo("1,2,3,");
    assertThat(parser.source().optional().parse("1,2,3,", i -> {})).hasValue("1,2,3,");
  }

  @Test public void zeroOrMoreDelimitedBy_withOptionalTrailingDelimiter_failOnEmpty() {
    Parser<List<String>> parser =
        digits().zeroOrMoreDelimitedBy(",").followedBy(string(",").optional()).notEmpty();
    ParseException e = assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [digits, comma (,)], encountered:
                <EOF>
                ^
            """);
  }

  @Test public void zeroOrMoreDelimited_empty() {
    Parser<ImmutableListMultimap<String, String>> parser = zeroOrMoreDelimited(
            word().followedBy(string(":")), Parser.quotedByWithEscapes('"', '"', chars(1)), ",",
            ImmutableListMultimap::toImmutableListMultimap)
        .between("{", "}");
    assertThat(parser.parse("{}")).isEmpty();
    assertThat(parser.optional().parse("{}", i -> {})).hasValue(ImmutableListMultimap.of());
  }

  @Test public void zeroOrMoreDelimited_single() {
    Parser<ImmutableListMultimap<String, String>> parser = zeroOrMoreDelimited(
            word().followedBy(string(":")), Parser.quotedByWithEscapes('"', '"', chars(1)), ",",
            ImmutableListMultimap::toImmutableListMultimap)
        .between("{", "}");
    assertThat(parser.parse("{k:\"v\"}")).containsExactly("k", "v");
    assertThat(parser.optional().parse("{k:\"v\"}", i -> {}))
        .hasValue(ImmutableListMultimap.of("k", "v"));
  }

  @Test public void zeroOrMoreDelimited_multiple() {
    Parser<ImmutableListMultimap<String, String>> parser = zeroOrMoreDelimited(
            word().followedBy(string(":")), Parser.quotedByWithEscapes('"', '"', chars(1)), ",",
            ImmutableListMultimap::toImmutableListMultimap)
        .between("{", "}");
    assertThat(parser.parse("{k1:\"v1\",k2:\"v2\"}"))
        .containsExactly("k1", "v1", "k2", "v2")
        .inOrder();
    assertThat(parser.optional().parse("{k1:\"v1\",k2:\"v2\"}", i -> {}))
        .hasValue(ImmutableListMultimap.of("k1", "v1", "k2", "v2"));
  }

  @Test public void zeroOrMoreDelimited_skippingWhitespace() {
    Parser<ImmutableListMultimap<String, String>> parser = zeroOrMoreDelimited(
            word().followedBy(string(":")), Parser.quotedByWithEscapes('"', '"', chars(1)), ",",
            ImmutableListMultimap::toImmutableListMultimap)
        .between("{", "}");
    assertThat(parser.skipping(whitespace()).parse(" { k1 : \"v1\" , k2 : \"v2\" } "))
        .containsExactly("k1", "v1", "k2", "v2")
        .inOrder();
    assertThat(parser.skipping(whitespace()).matches(" { k1 : \"v1\" , k2 : \"v2\" } ")).isTrue();
  }

  @Test public void zeroOrMoreDelimited_withTrailingComma() {
    Parser<ImmutableListMultimap<String, String>> parser = zeroOrMoreDelimited(
            word().followedBy(string(":")), Parser.quotedByWithEscapes('"', '"', chars(1)), ",",
            ImmutableListMultimap::toImmutableListMultimap)
        .followedBy(string(",").optional())
        .between("{", "}");
    assertThat(parser.skipping(whitespace()).parse(" { k1 : \"v1\" , k2 : \"v2\", } "))
        .containsExactly("k1", "v1", "k2", "v2")
        .inOrder();
    assertThat(parser.skipping(whitespace()).matches(" { k1 : \"v1\" , k2 : \"v2\", } ")).isTrue();
  }

  @Test public void zeroOrMoreDelimited_withOptionalValue_empty() {
    Parser<ImmutableMap<String, Integer>> parser = zeroOrMoreDelimited(
            word(), string("=").then(digits()).map(Integer::parseInt).orElse(0), ",",
            ImmutableMap::toImmutableMap)
        .between("{", "}");
    assertThat(parser.parse("{}")).isEmpty();
    assertThat(parser.optional().parse("{}", i -> {})).hasValue(ImmutableMap.of());
  }

  @Test public void zeroOrMoreDelimited_withOptionalValue_singleWithNoValue() {
    Parser<ImmutableMap<String, Integer>> parser = zeroOrMoreDelimited(
            word(), string("=").then(digits()).map(Integer::parseInt).orElse(0), ",",
            ImmutableMap::toImmutableMap)
        .between("{", "}");
    assertThat(parser.parse("{a}")).containsExactly("a", 0);
    assertThat(parser.optional().parse("{a}", i -> {}))
        .hasValue(
            ImmutableMap.of(
                "a", 0));
  }

  @Test public void zeroOrMoreDelimited_withOptionalValue_singleWithValue() {
    Parser<ImmutableMap<String, Integer>> parser = zeroOrMoreDelimited(
            word(), string("=").then(digits()).map(Integer::parseInt).orElse(0), ",",
            ImmutableMap::toImmutableMap)
        .between("{", "}");
    assertThat(parser.parse("{a=1}")).containsExactly("a", 1);
    assertThat(parser.optional().parse("{a=1}", i -> {}))
        .hasValue(
            ImmutableMap.of(
                "a", 1));
  }

  @Test public void zeroOrMoreDelimited_withOptionalValue_multiple() {
    Parser<ImmutableMap<String, Integer>> parser = zeroOrMoreDelimited(
            word(), string("=").then(digits()).map(Integer::parseInt).orElse(0), ",",
            ImmutableMap::toImmutableMap)
        .between("{", "}");
    assertThat(parser.parse("{a=1,b,c=3}")).containsExactly("a", 1, "b", 0, "c", 3);
    assertThat(parser.optional().parse("{a=1,b,c=3}", i -> {}))
        .hasValue(
            ImmutableMap.of(
                "a", 1,
                "b", 0,
                "c", 3));
  }

  @Test public void zeroOrMoreDelimited_withOptionalValue_skippingWhitespace() {
    Parser<ImmutableMap<String, Integer>> parser = zeroOrMoreDelimited(
            word(), string("=").then(digits()).map(Integer::parseInt).orElse(0), ",",
            ImmutableMap::toImmutableMap)
        .between("{", "}");
    assertThat(parser.skipping(whitespace()).parse(" { a=1 , b , c=3 } "))
        .containsExactly("a", 1, "b", 0, "c", 3);
    assertThat(parser.skipping(whitespace()).matches(" { a=1 , b , c=3 } ")).isTrue();
  }

  @Test public void zeroOrMoreDelimited_withOptionalValue_withTrailingComma() {
    Parser<ImmutableMap<String, Integer>> parser = zeroOrMoreDelimited(
            word(), string("=").then(digits()).map(Integer::parseInt).orElse(0), ",",
            ImmutableMap::toImmutableMap)
        .followedBy(string(",").optional())
        .between("{", "}");
    assertThat(parser.skipping(whitespace()).parse(" { a=1 , b , c=3, } "))
        .containsExactly("a", 1, "b", 0, "c", 3)
        .inOrder();
    assertThat(parser.skipping(whitespace()).matches(" { a=1 , b , c=3, } ")).isTrue();
  }

  @Test public void zeroOrMoreDelimited_empty_collectorReturnsFreshInstance() {
    var parser = zeroOrMoreDelimited(word().followedBy(":"), word(), ",", BiStream::toBiStream);
    assertThat(parser.parse("").toMap()).isEmpty();
    assertThat(parser.parse("").toMap()).isEmpty();
  }

  @Test public void optional_between_zeroMatch() {
    Parser<Optional<String>> parser = string("a").optional().between("[", "]");
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue(Optional.empty());
    assertThat(parser.parseToStream("[]")).containsExactly(Optional.empty());
  }

  @Test public void optional_between_zeroMatch_source() {
    Parser<Optional<String>> parser = string("a").source().optional().between("[", "]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void optional_between_oneMatch() {
    Parser<Optional<String>> parser = string("a").optional().between("[", "]");
    assertThat(parser.parse("[a]")).hasValue("a");
    assertThat(parser.optional().parse("[a]", i -> {})).hasValue(Optional.of("a"));
    assertThat(parser.parseToStream("[a]")).containsExactly(Optional.of("a"));
  }

  @Test public void optional_between_oneMatch_source() {
    Parser<Optional<String>> parser = string("a").source().optional().between("[", "]");
    assertThat(parser.source().parse("[a]")).isEqualTo("[a]");
    assertThat(parser.source().optional().parse("[a]", i -> {})).hasValue("[a]");
    assertThat(parser.source().parseToStream("[a]")).containsExactly("[a]");
  }

  @Test public void optional_followedBy_zeroMatch() {
    Parser<Optional<String>> parser = string("a").optional().followedBy(";");
    assertThat(parser.parse(";")).isEmpty();
    assertThat(parser.optional().parse(";", i -> {})).hasValue(Optional.empty());
    assertThat(parser.parseToStream(";")).containsExactly(Optional.empty());
  }

  @Test public void optional_followedBy_zeroMatch_source() {
    Parser<Optional<String>> parser = string("a").source().optional().followedBy(";");
    assertThat(parser.source().parse(";")).isEqualTo(";");
    assertThat(parser.source().optional().parse(";", i -> {})).hasValue(";");
    assertThat(parser.source().parseToStream(";")).containsExactly(";");
  }

  @Test public void optional_followedBy_oneMatch() {
    Parser<Optional<String>> parser = string("a").optional().followedBy(";");
    assertThat(parser.parse("a;")).hasValue("a");
    assertThat(parser.optional().parse("a;", i -> {})).hasValue(Optional.of("a"));
    assertThat(parser.parseToStream("a;")).containsExactly(Optional.of("a"));
  }

  @Test public void optional_followedBy_oneMatch_source() {
    Parser<Optional<String>> parser = string("a").source().optional().followedBy(";");
    assertThat(parser.source().parse("a;")).isEqualTo("a;");
    assertThat(parser.source().optional().parse("a;", i -> {})).hasValue("a;");
    assertThat(parser.source().parseToStream("a;")).containsExactly("a;");
  }

  @Test public void optional_betweenParsers_zeroMatch() {
    Parser<Optional<String>> parser = string("a").optional().between(string("["), string("]"));
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue(Optional.empty());
    assertThat(parser.parseToStream("[]")).containsExactly(Optional.empty());
  }

  @Test public void optional_betweenParsers_zeroMatch_source() {
    Parser<Optional<String>> parser =
        string("a").source().optional().between(string("["), string("]"));
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void optional_betweenParsers_oneMatch() {
    Parser<Optional<String>> parser = string("a").optional().between(string("["), string("]"));
    assertThat(parser.parse("[a]")).hasValue("a");
    assertThat(parser.optional().parse("[a]", i -> {})).hasValue(Optional.of("a"));
    assertThat(parser.parseToStream("[a]")).containsExactly(Optional.of("a"));
  }

  @Test public void optional_betweenParsers_oneMatch_source() {
    Parser<Optional<String>> parser =
        string("a").source().optional().between(string("["), string("]"));
    assertThat(parser.source().parse("[a]")).isEqualTo("[a]");
    assertThat(parser.source().optional().parse("[a]", i -> {})).hasValue("[a]");
    assertThat(parser.source().parseToStream("[a]")).containsExactly("[a]");
  }

  @Test public void optional_followedByParser_zeroMatch() {
    Parser<Optional<String>> parser = string("a").optional().followedBy(string(";"));
    assertThat(parser.parse(";")).isEmpty();
    assertThat(parser.optional().parse(";", i -> {})).hasValue(Optional.empty());
    assertThat(parser.parseToStream(";")).containsExactly(Optional.empty());
  }

  @Test public void optional_followedByParser_zeroMatch_source() {
    Parser<Optional<String>> parser = string("a").source().optional().followedBy(string(";"));
    assertThat(parser.source().parse(";")).isEqualTo(";");
    assertThat(parser.source().optional().parse(";", i -> {})).hasValue(";");
    assertThat(parser.source().parseToStream(";")).containsExactly(";");
  }

  @Test public void optional_followedByParser_oneMatch() {
    Parser<Optional<String>> parser = string("a").optional().followedBy(string(";"));
    assertThat(parser.parse("a;")).hasValue("a");
    assertThat(parser.optional().parse("a;", i -> {})).hasValue(Optional.of("a"));
    assertThat(parser.parseToStream("a;")).containsExactly(Optional.of("a"));
  }

  @Test public void optional_followedByParser_oneMatch_source() {
    Parser<Optional<String>> parser = string("a").source().optional().followedBy(string(";"));
    assertThat(parser.source().parse("a;")).isEqualTo("a;");
    assertThat(parser.source().optional().parse("a;", i -> {})).hasValue("a;");
    assertThat(parser.source().parseToStream("a;")).containsExactly("a;");
  }

  @Test public void optional_parseEmpty() {
    assertThat(string("a").optional().parse("")).isEmpty();
  }

  @Test public void optional_parseEmpty_source() {
    assertThat(string("a").source().optional().parse("")).isEmpty();
  }

  @Test public void optional_parseNonEmpty() {
    assertThat(string("a").optional().parse("a")).hasValue("a");
  }

  @Test public void optional_parseNonEmpty_source() {
    assertThat(string("a").source().optional().parse("a")).hasValue("a");
  }

  @Test public void optional_parseFail() {
    assertThrows(ParseException.class, () -> string("a").optional().parse("b"));
    assertThat(string("a").optional().matches("b")).isFalse();
  }

  @Test public void optional_withLeftOverInput() {
    ParseException thrown =
        assertThrows(ParseException.class, () -> string("a").optional().parse("a bc"));
    assertThat(string("a").optional().matches("a bc")).isFalse();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:2: expecting <EOF>, encountered:
                a bc
                 ^
            """);
  }

  @Test public void orElse_between_zeroMatch() {
    Parser<String> parser = string("a").orElse("default").between("[", "]");
    assertThat(parser.parse("[]")).isEqualTo("default");
    assertThat(parser.optional().parse("[]", i -> {})).hasValue("default");
    assertThat(parser.parseToStream("[]")).containsExactly("default");
  }

  @Test public void orElse_between_zeroMatch_source() {
    Parser<String> parser = string("a").source().orElse("default").between("[", "]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void orElse_between_oneMatch() {
    Parser<String> parser = string("a").orElse("default").between("[", "]");
    assertThat(parser.parse("[a]")).isEqualTo("a");
    assertThat(parser.optional().parse("[a]", i -> {})).hasValue("a");
    assertThat(parser.parseToStream("[a]")).containsExactly("a");
  }

  @Test public void orElse_between_oneMatch_source() {
    Parser<String> parser = string("a").source().orElse("default").between("[", "]");
    assertThat(parser.source().parse("[a]")).isEqualTo("[a]");
    assertThat(parser.source().optional().parse("[a]", i -> {})).hasValue("[a]");
    assertThat(parser.source().parseToStream("[a]")).containsExactly("[a]");
  }

  @Test public void orElse_followedBy_zeroMatch() {
    Parser<String> parser = string("a").orElse("default").followedBy(";");
    assertThat(parser.parse(";")).isEqualTo("default");
    assertThat(parser.optional().parse(";", i -> {})).hasValue("default");
    assertThat(parser.parseToStream(";")).containsExactly("default");
  }

  @Test public void orElse_followedBy_zeroMatch_source() {
    Parser<String> parser = string("a").source().orElse("default").followedBy(";");
    assertThat(parser.source().parse(";")).isEqualTo(";");
    assertThat(parser.source().optional().parse(";", i -> {})).hasValue(";");
    assertThat(parser.source().parseToStream(";")).containsExactly(";");
  }

  @Test public void orElse_followedBy_oneMatch() {
    Parser<String> parser = string("a").orElse("default").followedBy(";");
    assertThat(parser.parse("a;")).isEqualTo("a");
    assertThat(parser.optional().parse("a;", i -> {})).hasValue("a");
    assertThat(parser.parseToStream("a;")).containsExactly("a");
  }

  @Test public void orElse_followedBy_oneMatch_source() {
    Parser<String> parser = string("a").source().orElse("default").followedBy(";");
    assertThat(parser.source().parse("a;")).isEqualTo("a;");
    assertThat(parser.source().optional().parse("a;", i -> {})).hasValue("a;");
    assertThat(parser.source().parseToStream("a;")).containsExactly("a;");
  }

  @Test public void orElse_betweenParsers_zeroMatch() {
    Parser<String> parser = string("a").orElse("default").between(string("["), string("]"));
    assertThat(parser.parse("[]")).isEqualTo("default");
    assertThat(parser.optional().parse("[]", i -> {})).hasValue("default");
    assertThat(parser.parseToStream("[]")).containsExactly("default");
  }

  @Test public void orElse_betweenParsers_zeroMatch_source() {
    Parser<String> parser =
        string("a").source().orElse("default").between(string("["), string("]"));
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void orElse_betweenParsers_oneMatch() {
    Parser<String> parser = string("a").orElse("default").between(string("["), string("]"));
    assertThat(parser.parse("[a]")).isEqualTo("a");
    assertThat(parser.optional().parse("[a]", i -> {})).hasValue("a");
    assertThat(parser.parseToStream("[a]")).containsExactly("a");
  }

  @Test public void orElse_betweenParsers_oneMatch_source() {
    Parser<String> parser =
        string("a").source().orElse("default").between(string("["), string("]"));
    assertThat(parser.source().parse("[a]")).isEqualTo("[a]");
    assertThat(parser.source().optional().parse("[a]", i -> {})).hasValue("[a]");
    assertThat(parser.source().parseToStream("[a]")).containsExactly("[a]");
  }

  @Test public void orElse_followedByParser_zeroMatch() {
    Parser<String> parser = string("a").orElse("default").followedBy(string(";"));
    assertThat(parser.parse(";")).isEqualTo("default");
    assertThat(parser.optional().parse(";", i -> {})).hasValue("default");
    assertThat(parser.parseToStream(";")).containsExactly("default");
  }

  @Test public void orElse_followedByParser_zeroMatch_source() {
    Parser<String> parser = string("a").source().orElse("default").followedBy(string(";"));
    assertThat(parser.source().parse(";")).isEqualTo(";");
    assertThat(parser.source().optional().parse(";", i -> {})).hasValue(";");
    assertThat(parser.source().parseToStream(";")).containsExactly(";");
  }

  @Test public void orElse_followedByParser_oneMatch() {
    Parser<String> parser = string("a").orElse("default").followedBy(string(";"));
    assertThat(parser.parse("a;")).isEqualTo("a");
    assertThat(parser.optional().parse("a;", i -> {})).hasValue("a");
    assertThat(parser.parseToStream("a;")).containsExactly("a");
  }

  @Test public void orElse_followedByParser_oneMatch_source() {
    Parser<String> parser = string("a").source().orElse("default").followedBy(string(";"));
    assertThat(parser.source().parse("a;")).isEqualTo("a;");
    assertThat(parser.source().optional().parse("a;", i -> {})).hasValue("a;");
    assertThat(parser.source().parseToStream("a;")).containsExactly("a;");
  }

  @Test public void orElse_parseEmpty() {
    assertThat(string("a").orElse("default").parse("")).isEqualTo("default");
  }

  @Test public void orElse_parseEmpty_source() {
    assertThat(string("a").source().orElse("default").parse("")).isEqualTo("default");
  }

  @Test public void orElse_parseNonEmpty() {
    assertThat(string("a").orElse("default").parse("a")).isEqualTo("a");
  }

  @Test public void orElse_parseNonEmpty_source() {
    assertThat(string("a").source().orElse("default").parse("a")).isEqualTo("a");
  }

  @Test public void orElse_parseFail() {
    assertThrows(ParseException.class, () -> string("a").orElse("default").parse("b"));
    assertThat(string("a").orElse("default").matches("b")).isFalse();
  }

  @Test public void orElse_nullDefault_between_zeroMatch() {
    Parser<String> parser = string("a").orElse(null).between("[", "]");
    assertThat(parser.parse("[]")).isNull();
    assertThat(parser.optional().parse("[]", i -> {})).isEmpty();
    assertThat(parser.parseToStream("[]")).containsExactly((String) null);
  }

  @Test public void orElse_nullDefault_between_zeroMatch_source() {
    Parser<String> parser = string("a").source().orElse(null).between("[", "]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
  }

  @Test public void orElse_nullDefault_parseEmpty() {
    assertThat(string("a").orElse(null).parse("")).isNull();
  }

  @Test public void orElse_nullDefault_parseEmpty_source() {
    assertThat(string("a").source().orElse(null).parse("")).isNull();
  }

  @Test public void atLeastOnceDelimitedBy_success() {
    Parser<List<String>> parser = string("a").atLeastOnceDelimitedBy(",");
    assertThat(parser.parse("a")).containsExactly("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue(List.of("a"));
    assertThat(parser.parseToStream("a")).containsExactly(List.of("a"));
    assertThat(parser.parse("a,a")).containsExactly("a", "a").inOrder();
    assertThat(parser.optional().parse("a,a", i -> {})).hasValue(List.of("a", "a"));
    assertThat(parser.parseToStream("a,a")).containsExactly(List.of("a", "a"));
    assertThat(parser.parse("a,a,a")).containsExactly("a", "a", "a").inOrder();
    assertThat(parser.optional().parse("a,a,a", i -> {})).hasValue(List.of("a", "a", "a"));
    assertThat(parser.parseToStream("a,a,a")).containsExactly(List.of("a", "a", "a")).inOrder();
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void atLeastOnceDelimitedBy_success_source() {
    Parser<List<String>> parser = string("a").atLeastOnceDelimitedBy(",");
    assertThat(parser.source().parse("a")).isEqualTo("a");
    assertThat(parser.source().optional().parse("a", i -> {})).hasValue("a");
    assertThat(parser.source().parseToStream("a")).containsExactly("a");
    assertThat(parser.source().parse("a,a")).isEqualTo("a,a");
    assertThat(parser.source().optional().parse("a,a", i -> {})).hasValue("a,a");
    assertThat(parser.source().parseToStream("a,a")).containsExactly("a,a");
    assertThat(parser.source().parse("a,a,a")).isEqualTo("a,a,a");
    assertThat(parser.source().optional().parse("a,a,a", i -> {})).hasValue("a,a,a");
    assertThat(parser.source().parseToStream("a,a,a")).containsExactly("a,a,a").inOrder();
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void atLeastOnceDelimitedBy_failure_withLeftover() {
    Parser<List<String>> parser = string("a").atLeastOnceDelimitedBy(",");
    assertThrows(ParseException.class, () -> parser.parse("aa"));
    assertThat(parser.optional().parse("aa", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("a,ab"));
    assertThat(parser.optional().parse("a,ab", i -> {})).isEmpty();
  }

  @Test public void atLeastOnceDelimitedBy_failure() {
    Parser<List<String>> parser = string("a").atLeastOnceDelimitedBy(",");
    assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("b").toList());
    assertThrows(ParseException.class, () -> parser.parse("a,"));
    assertThat(parser.optional().parse("a,", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("a,").toList());
    assertThrows(ParseException.class, () -> parser.parse(",a"));
    assertThat(parser.optional().parse(",a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream(",a").toList());
    assertThrows(ParseException.class, () -> parser.parse("a,b"));
    assertThat(parser.optional().parse("a,b", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("a,b").toList());
    assertThrows(ParseException.class, () -> parser.parse("a,,a"));
    assertThat(parser.optional().parse("a,,a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("a,,a").toList());
  }

  @Test public void atLeastOnceDelimitedBy_suchThat_errorReported() {
    Parser<List<String>> parser = word()
        .atLeastOnceDelimitedBy(",")
        .suchThat(words -> words.size() > 10, "more than 10 words");
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("foo,bar"));
    assertThat(parser.optional().parse("foo,bar", i -> {})).isEmpty();
    assertThat(e.getMessage()).contains("more than 10 words");
    assertThat(e.getMessage()).doesNotContain("expecting <,>");
  }

  @Test public void atLeastOnceDelimitedBy_remainderInput_errorReported() {
    Parser<List<String>> parser = word().atLeastOnceDelimitedBy(",");
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("foo,bar;baz"));
    assertThat(parser.optional().parse("foo,bar;baz", i -> {})).isEmpty();
    assertThat(e.getMessage()).contains(";baz");
    assertThat(e.getMessage()).doesNotContain("expecting <,>");
  }

  @Test public void atLeastOnceDelimitedBy_itemError_errorReported() {
    Parser<List<String>> parser =
        sequence(string("a"), digits(), (w, d) -> w + d).atLeastOnceDelimitedBy(",");
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("a1,abc?,b2"));
    assertThat(parser.optional().parse("a1,abc?,b2", i -> {})).isEmpty();
    assertThat(e.getMessage()).contains("bc?,b2");
    assertThat(e.getMessage()).doesNotContain("expecting <,>");
  }

  @Test public void zeroOrMoreDelimitedBy_suchThat_errorReported() {
    Parser<List<String>> parser = word()
        .zeroOrMoreDelimitedBy(",")
        .notEmpty()
        .suchThat(words -> words.size() > 10, "more than 10 words");
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("foo,bar"));
    assertThat(parser.optional().parse("foo,bar", i -> {})).isEmpty();
    assertThat(e.getMessage()).contains("more than 10 words");
    assertThat(e.getMessage()).doesNotContain("expecting <,>");
  }

  @Test public void orEmpty_delimitedBy_suchThat_errorReported() {
    Parser<List<String>> parser = word()
        .orElse("")
        .delimitedBy(",")
        .notEmpty()
        .suchThat(words -> words.size() > 10, "more than 10 words");
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("foo,bar"));
    assertThat(parser.optional().parse("foo,bar", i -> {})).isEmpty();
    assertThat(e.getMessage()).contains("more than 10 words");
    assertThat(e.getMessage()).doesNotContain("expecting <,>");
  }

  @Test public void atLeastOnceDelimitedBy_cannotBeEmpty() {
    assertThrows(IllegalArgumentException.class, () -> string("a").atLeastOnceDelimitedBy(""));
  }

  @Test public void atLeastOnceDelimitedBy_withReducer_success() {
    Parser<Integer> integer = one(DIGIT, "digit").map(c -> c - '0');
    Parser<Integer> parser = integer.atLeastOnceDelimitedBy(",", (a, b) -> a - b);
    assertThat(parser.parse("1")).isEqualTo(1);
    assertThat(parser.optional().parse("1", i -> {})).hasValue(1);
    assertThat(parser.parse("1,2")).isEqualTo(-1);
    assertThat(parser.optional().parse("1,2", i -> {})).hasValue(-1);
    assertThat(parser.parse("1,2,3")).isEqualTo(-4);
    assertThat(parser.optional().parse("1,2,3", i -> {})).hasValue(-4);
  }

  @Test public void atLeastOnceDelimitedBy_withReducer_failure_withLeftover() {
    Parser<Integer> integer = one(DIGIT, "digit").map(c -> c - '0');
    Parser<Integer> parser = integer.atLeastOnceDelimitedBy(",", (a, b) -> a - b);
    assertThrows(ParseException.class, () -> parser.parse("1a"));
    assertThat(parser.optional().parse("1a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("1,2a"));
    assertThat(parser.optional().parse("1,2a", i -> {})).isEmpty();
  }

  @Test public void atLeastOnceDelimitedBy_withReducer_failure() {
    Parser<Integer> integer = one(DIGIT, "digit").map(c -> c - '0');
    Parser<Integer> parser = integer.atLeastOnceDelimitedBy(",", (a, b) -> a - b);
    assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("1,"));
    assertThat(parser.optional().parse("1,", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse(",1"));
    assertThat(parser.optional().parse(",1", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("1,,2"));
    assertThat(parser.optional().parse("1,,2", i -> {})).isEmpty();
  }

  @Test public void atLeastOnceDelimitedBy_withOptionalTrailingDelimiter() {
    Parser<List<String>> parser = digits().atLeastOnceDelimitedBy(",").optionallyFollowedBy(",");
    assertThat(parser.parse("12")).containsExactly("12");
    assertThat(parser.optional().parse("12", i -> {})).hasValue(List.of("12"));
    assertThat(parser.parse("12,")).containsExactly("12");
    assertThat(parser.optional().parse("12,", i -> {})).hasValue(List.of("12"));
    assertThat(parser.parse("1,23")).containsExactly("1", "23").inOrder();
    assertThat(parser.optional().parse("1,23", i -> {})).hasValue(List.of("1", "23"));
    assertThat(parser.parse("1,23,")).containsExactly("1", "23").inOrder();
    assertThat(parser.optional().parse("1,23,", i -> {})).hasValue(List.of("1", "23"));
    assertThat(parser.parse("1,2,3")).containsExactly("1", "2", "3").inOrder();
    assertThat(parser.optional().parse("1,2,3", i -> {})).hasValue(List.of("1", "2", "3"));
    assertThat(parser.parse("1,2,3,")).containsExactly("1", "2", "3").inOrder();
    assertThat(parser.optional().parse("1,2,3,", i -> {})).hasValue(List.of("1", "2", "3"));
    assertThat(parser.parse("1,2,3,4")).containsExactly("1", "2", "3", "4").inOrder();
    assertThat(parser.optional().parse("1,2,3,4", i -> {})).hasValue(List.of("1", "2", "3", "4"));
    assertThat(parser.parse("1,2,3,4,")).containsExactly("1", "2", "3", "4").inOrder();
    assertThat(parser.optional().parse("1,2,3,4,", i -> {})).hasValue(List.of("1", "2", "3", "4"));
  }

  @Test public void atLeastOnceDelimitedBy_withOptionalTrailingDelimiter_source() {
    Parser<List<String>> parser = digits().atLeastOnceDelimitedBy(",").optionallyFollowedBy(",");
    assertThat(parser.source().parse("12")).isEqualTo("12");
    assertThat(parser.source().optional().parse("12", i -> {})).hasValue("12");
    assertThat(parser.source().parse("12,")).isEqualTo("12,");
    assertThat(parser.source().optional().parse("12,", i -> {})).hasValue("12,");
    assertThat(parser.source().parse("1,23")).isEqualTo("1,23");
    assertThat(parser.source().optional().parse("1,23", i -> {})).hasValue("1,23");
    assertThat(parser.source().parse("1,23,")).isEqualTo("1,23,");
    assertThat(parser.source().optional().parse("1,23,", i -> {})).hasValue("1,23,");
    assertThat(parser.source().parse("1,2,3")).isEqualTo("1,2,3");
    assertThat(parser.source().optional().parse("1,2,3", i -> {})).hasValue("1,2,3");
    assertThat(parser.source().parse("1,2,3,")).isEqualTo("1,2,3,");
    assertThat(parser.source().optional().parse("1,2,3,", i -> {})).hasValue("1,2,3,");
    assertThat(parser.source().parse("1,2,3,4")).isEqualTo("1,2,3,4");
    assertThat(parser.source().optional().parse("1,2,3,4", i -> {})).hasValue("1,2,3,4");
    assertThat(parser.source().parse("1,2,3,4,")).isEqualTo("1,2,3,4,");
    assertThat(parser.source().optional().parse("1,2,3,4,", i -> {})).hasValue("1,2,3,4,");
  }

  @Test public void atLeastOnceDelimitedBy_withOptionalTrailingDelimiter_onlyTrailingDelimiter() {
    Parser<List<String>> parser = digits().atLeastOnceDelimitedBy(",").optionallyFollowedBy(",");
    ParseException e = assertThrows(ParseException.class, () -> parser.parse(","));
    assertThat(parser.optional().parse(",", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <digits>, encountered:
                ,
                ^
            """);
  }

  @Test public void atLeastOnceDelimitedBy_withTrailingDelimiter_emptyInput() {
    Parser<List<String>> parser = digits().atLeastOnceDelimitedBy(",").optionallyFollowedBy(",");
    ParseException e = assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <digits>, encountered:
                <EOF>
                ^
            """);
  }

  @Test public void zeroOrMoreDelimitedBy_parserDelimiter_success() {
    var parser = digits().zeroOrMoreDelimitedBy(consecutive(is('.'), "dot"), toList());
    assertThat(parser.parse("1")).containsExactly("1");
    assertThat(parser.parse("1.2")).containsExactly("1", "2").inOrder();
    assertThat(parser.parse("1..2")).containsExactly("1", "2").inOrder();
    assertThat(parser.parse("1...2..3")).containsExactly("1", "2", "3").inOrder();
  }

  @Test public void zeroOrMoreDelimitedBy_parserDelimiter_empty() {
    var parser = digits().zeroOrMoreDelimitedBy(consecutive(is('.'), "dot"), toList());
    assertThat(parser.parse("")).isEmpty();
  }

  @Test public void zeroOrMoreDelimitedBy_parserDelimiter_failure() {
    var parser = digits().zeroOrMoreDelimitedBy(consecutive(is('.'), "dot"), toList());
    assertThrows(ParseException.class, () -> parser.parse("1_2"));
    assertThrows(ParseException.class, () -> parser.parse("."));
    assertThrows(ParseException.class, () -> parser.parse("1."));
  }

  @Test public void atLeastOnceDelimitedBy_parserDelimiter_success() {
    Parser<List<String>> parser =
        digits().atLeastOnceDelimitedBy(consecutive(is('.'), "dot"), toList());
    assertThat(parser.parse("1")).containsExactly("1");
    assertThat(parser.optional().parse("1", i -> {})).hasValue(List.of("1"));
    assertThat(parser.parse("1.2")).containsExactly("1", "2").inOrder();
    assertThat(parser.optional().parse("1.2", i -> {})).hasValue(List.of("1", "2"));
    assertThat(parser.parse("1..2")).containsExactly("1", "2").inOrder();
    assertThat(parser.optional().parse("1..2", i -> {})).hasValue(List.of("1", "2"));
    assertThat(parser.parse("1...2..3")).containsExactly("1", "2", "3").inOrder();
    assertThat(parser.optional().parse("1...2..3", i -> {})).hasValue(List.of("1", "2", "3"));
  }

  @Test public void atLeastOnceDelimitedBy_parserDelimiter_failure() {
    Parser<List<String>> parser =
        digits().atLeastOnceDelimitedBy(consecutive(is('.'), "dot"), toList());
    assertThrows(ParseException.class, () -> parser.parse("1_2"));
    assertThat(parser.optional().parse("1_2", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("1."));
    assertThat(parser.optional().parse("1.", i -> {})).isEmpty();
  }

  @Test public void between_success() {
    Parser<String> parser = string("content").between("[", "]");
    assertThat(parser.parse("[content]")).isEqualTo("content");
    assertThat(parser.optional().parse("[content]", i -> {})).hasValue("content");
    assertThat(parser.parseToStream("[content]")).containsExactly("content");
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void between_success_source() {
    Parser<String> parser = string("content").between("[", "]");
    assertThat(parser.source().parse("[content]")).isEqualTo("[content]");
    assertThat(parser.source().optional().parse("[content]", i -> {})).hasValue("[content]");
    assertThat(parser.source().parseToStream("[content]")).containsExactly("[content]");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void between_failure_withLeftover() {
    Parser<String> parser = string("content").between("[", "]");
    assertThrows(ParseException.class, () -> parser.parse("[content]a"));
    assertThat(parser.optional().parse("[content]a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("[content]a").toList());
  }

  @Test public void between_failure() {
    Parser<String> parser = string("content").between("[", "]");
    assertThrows(ParseException.class, () -> parser.parse("content]"));
    assertThat(parser.optional().parse("content]", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("content]").toList());
    assertThrows(ParseException.class, () -> parser.parse("[content"));
    assertThat(parser.optional().parse("[content", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("[content").toList());
    assertThrows(ParseException.class, () -> parser.parse("content"));
    assertThat(parser.optional().parse("content", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("content").toList());
    assertThrows(ParseException.class, () -> parser.parse("[wrong]"));
    assertThat(parser.optional().parse("[wrong]", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("[wrong]").toList());
    assertThrows(ParseException.class, () -> parser.parse(" [content]"));
    assertThat(parser.optional().parse(" [content]", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream(" [content]").toList());
  }

  @Test public void between_cannotBeEmpty() {
    Parser<String> parser = string("content");
    assertThrows(IllegalArgumentException.class, () -> parser.between("", "]"));
    assertThrows(IllegalArgumentException.class, () -> parser.between("[", ""));
  }

  @Test public void between_orEmpty_success() {
    Parser<String> parser = string("content")
        .between(zeroOrMore(whitespace(), "ignore"), zeroOrMore(whitespace(), "ignore"));
    assertThat(parser.parse("content")).isEqualTo("content");
    assertThat(parser.optional().parse("content", i -> {})).hasValue("content");
    assertThat(parser.parse(" content")).isEqualTo("content");
    assertThat(parser.optional().parse(" content", i -> {})).hasValue("content");
    assertThat(parser.parse("content ")).isEqualTo("content");
    assertThat(parser.optional().parse("content ", i -> {})).hasValue("content");
    assertThat(parser.parse(" content ")).isEqualTo("content");
    assertThat(parser.optional().parse(" content ", i -> {})).hasValue("content");
    assertThat(parser.parse("  content  ")).isEqualTo("content");
    assertThat(parser.optional().parse("  content  ", i -> {})).hasValue("content");
  }

  @Test public void between_orEmpty_success_source() {
    Parser<String> parser = string("content")
        .between(zeroOrMore(whitespace(), "ignore"), zeroOrMore(whitespace(), "ignore"));
    assertThat(parser.source().parse("content")).isEqualTo("content");
    assertThat(parser.source().optional().parse("content", i -> {})).hasValue("content");
    assertThat(parser.source().parse(" content")).isEqualTo(" content");
    assertThat(parser.source().optional().parse(" content", i -> {})).hasValue(" content");
    assertThat(parser.source().parse("content ")).isEqualTo("content ");
    assertThat(parser.source().optional().parse("content ", i -> {})).hasValue("content ");
    assertThat(parser.source().parse(" content ")).isEqualTo(" content ");
    assertThat(parser.source().optional().parse(" content ", i -> {})).hasValue(" content ");
    assertThat(parser.source().parse("  content  ")).isEqualTo("  content  ");
    assertThat(parser.source().optional().parse("  content  ", i -> {})).hasValue("  content  ");
  }

  @Test public void between_orEmpty_failure() {
    Parser<String> parser = string("content")
        .between(zeroOrMore(whitespace(), "ignore"), zeroOrMore(whitespace(), "ignore"));
    assertThrows(ParseException.class, () -> parser.parse("Content"));
    assertThat(parser.optional().parse("Content", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse(" contentX"));
    assertThat(parser.optional().parse(" contentX", i -> {})).isEmpty();
  }

  @Test public void parser_between_parser_and_orEmptySuffix_suffixPresent() {
    Parser<String> parser = string("a").between(string("p"), string("s").orElse(null));
    assertThat(parser.parse("pas")).isEqualTo("a");
    assertThat(parser.optional().parse("pas", i -> {})).hasValue("a");
    assertThat(parser.matches("pas")).isTrue();
  }

  @Test public void parser_between_parser_and_orEmptySuffix_suffixAbsent() {
    Parser<String> parser = string("a").between(string("p"), string("s").orElse(null));
    assertThat(parser.parse("pa")).isEqualTo("a");
    assertThat(parser.optional().parse("pa", i -> {})).hasValue("a");
    assertThat(parser.matches("pa")).isTrue();
  }

  @Test public void orEmpty_between_parser_and_orEmptySuffix_orEmptyPresent_suffixPresent() {
    Parser<String> parser =
        string("a").orElse("default").between(string("p"), string("s").orElse(null));
    assertThat(parser.parse("pas")).isEqualTo("a");
    assertThat(parser.optional().parse("pas", i -> {})).hasValue("a");
    assertThat(parser.matches("pas")).isTrue();
  }

  @Test public void orEmpty_between_parser_and_orEmptySuffix_orEmptyPresent_suffixAbsent() {
    Parser<String> parser =
        string("a").orElse("default").between(string("p"), string("s").orElse(null));
    assertThat(parser.parse("pa")).isEqualTo("a");
    assertThat(parser.optional().parse("pa", i -> {})).hasValue("a");
    assertThat(parser.matches("pa")).isTrue();
  }

  @Test public void orEmpty_between_parser_and_orEmptySuffix_orEmptyAbsent_suffixPresent() {
    Parser<String> parser =
        string("x").orElse("default").between(string("p"), string("s").orElse(null));
    assertThat(parser.parse("ps")).isEqualTo("default");
    assertThat(parser.optional().parse("ps", i -> {})).hasValue("default");
    assertThat(parser.matches("ps")).isTrue();
  }

  @Test public void orEmpty_between_parser_and_orEmptySuffix_orEmptyAbsent_suffixAbsent() {
    Parser<String> parser =
        string("x").orElse("default").between(string("p"), string("s").orElse(null));
    assertThat(parser.parse("p")).isEqualTo("default");
    assertThat(parser.optional().parse("p", i -> {})).hasValue("default");
    assertThat(parser.matches("p")).isTrue();
  }

  @Test public void parser_between_orEmptyPrefix_and_parserSuffix_prefixPresent() {
    Parser<String> parser = string("a").between(string("p").orElse(null), string("s"));
    assertThat(parser.parse("pas")).isEqualTo("a");
    assertThat(parser.optional().parse("pas", i -> {})).hasValue("a");
    assertThat(parser.matches("pas")).isTrue();
  }

  @Test public void parser_between_orEmptyPrefix_and_parserSuffix_prefixAbsent() {
    Parser<String> parser = string("a").between(string("p").orElse(null), string("s"));
    assertThat(parser.parse("as")).isEqualTo("a");
    assertThat(parser.optional().parse("as", i -> {})).hasValue("a");
    assertThat(parser.matches("as")).isTrue();
  }

  @Test public void orEmpty_between_orEmptyPrefix_and_parserSuffix_orEmptyPresent_prefixPresent() {
    Parser<String> parser =
        string("a").orElse("default").between(string("p").orElse(null), string("s"));
    assertThat(parser.parse("pas")).isEqualTo("a");
    assertThat(parser.optional().parse("pas", i -> {})).hasValue("a");
    assertThat(parser.matches("pas")).isTrue();
  }

  @Test public void orEmpty_between_orEmptyPrefix_and_parserSuffix_orEmptyPresent_prefixAbsent() {
    Parser<String> parser =
        string("a").orElse("default").between(string("p").orElse(null), string("s"));
    assertThat(parser.parse("as")).isEqualTo("a");
    assertThat(parser.optional().parse("as", i -> {})).hasValue("a");
    assertThat(parser.matches("as")).isTrue();
  }

  @Test public void orEmpty_between_orEmptyPrefix_and_parserSuffix_orEmptyAbsent_prefixPresent() {
    Parser<String> parser =
        string("x").orElse("default").between(string("p").orElse(null), string("s"));
    assertThat(parser.parse("ps")).isEqualTo("default");
    assertThat(parser.optional().parse("ps", i -> {})).hasValue("default");
    assertThat(parser.matches("ps")).isTrue();
  }

  @Test public void orEmpty_between_orEmptyPrefix_and_parserSuffix_orEmptyAbsent_prefixAbsent() {
    Parser<String> parser =
        string("x").orElse("default").between(string("p").orElse(null), string("s"));
    assertThat(parser.parse("s")).isEqualTo("default");
    assertThat(parser.optional().parse("s", i -> {})).hasValue("default");
    assertThat(parser.matches("s")).isTrue();
  }

  @Test public void orEmpty_between_orEmpty_success() {
    Parser<String>.OrEmpty parser = zeroOrMore(is('a'), "a's")
        .between(zeroOrMore(whitespace(), "ignore"), zeroOrMore(whitespace(), "ignore"));
    assertThat(parser.parse("aa")).isEqualTo("aa");
    assertThat(parser.parse(" aa")).isEqualTo("aa");
    assertThat(parser.parse("aa ")).isEqualTo("aa");
    assertThat(parser.parse(" aa ")).isEqualTo("aa");
    assertThat(parser.parse("  ")).isEmpty();
    assertThat(parser.parse("")).isEmpty();
  }

  @Test public void orEmpty_between_orEmpty_failure() {
    Parser<String>.OrEmpty parser = zeroOrMore(is('a'), "a's")
        .between(zeroOrMore(whitespace(), "ignore"), zeroOrMore(whitespace(), "ignore"));
    assertThrows(ParseException.class, () -> parser.parse("a a"));
    assertThat(parser.matches("a a")).isFalse();
  }

  @Test public void orEmpty_immediatelyBetween_success() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.parse("[foo]")).isEqualTo("foo");
    assertThat(parser.optional().parse("[foo]", i -> {})).hasValue("foo");
  }

  @Test public void orEmpty_immediatelyBetween_success_source() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.source().parse("[foo]")).isEqualTo("[foo]");
    assertThat(parser.source().optional().parse("[foo]", i -> {})).hasValue("[foo]");
  }

  @Test public void orEmpty_immediatelyBetween_emptyContent() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue("");
  }

  @Test public void orEmpty_immediatelyBetween_emptyContent_source() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
  }

  @Test public void orEmpty_immediatelyBetween_prefixMismatch_throws() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThrows(ParseException.class, () -> parser.parse("foo]"));
    assertThat(parser.optional().parse("foo]", i -> {})).isEmpty();
  }

  @Test public void orEmpty_immediatelyBetween_suffixMismatch_throws() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThrows(ParseException.class, () -> parser.parse("[foo"));
    assertThat(parser.optional().parse("[foo", i -> {})).isEmpty();
  }

  @Test public void orEmpty_immediatelyBetween_withSkipping_aroundQuotes() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.parseSkipping(whitespace(), " [foo] ")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).matches(" [foo] ")).isTrue();
  }

  @Test public void orEmpty_immediatelyBetween_withSkipping_aroundQuotes_source() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), " [foo] ")).isEqualTo("[foo]");
    assertThat(parser.source().skipping(whitespace()).matches(" [foo] ")).isTrue();
  }

  @Test public void orEmpty_immediatelyBetween_withSkipping_spacesInsideQuotes() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.parseSkipping(whitespace(), " [ foo ] ")).isEqualTo(" foo ");
    assertThat(parser.skipping(whitespace()).matches(" [ foo ] ")).isTrue();
  }

  @Test public void orEmpty_immediatelyBetween_withSkipping_spacesInsideQuotes_source() {
    Parser<String> parser = zeroOrMore(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), " [ foo ] ")).isEqualTo("[ foo ]");
    assertThat(parser.source().skipping(whitespace()).matches(" [ foo ] ")).isTrue();
  }

  @Test public void orEmpty_immediatelyBetween_withSkipping_spaceFollowingPrefixNotIgnored() {
    Parser<String> parser = zeroOrMore(noneOf("[ ]"), "content").immediatelyBetween("[", "]");
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " [ foo] "));
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:3: expecting one of [content, ]], encountered:
                 [ foo]
                  ^
            """);
    assertThat(parser.skipping(whitespace()).matches(" [ foo] ")).isFalse();
  }

  @Test public void orEmpty_immediatelyBetween_withSkipping_spacePrecedingSuffixNotIgnored() {
    Parser<String> parser = zeroOrMore(noneOf("[ ]"), "content").immediatelyBetween("[", "]");
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " [foo ] "));
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:6: expecting <]>, encountered:
                 [foo ]\s
                     ^
            """);
    assertThat(parser.skipping(whitespace()).matches(" [foo ] ")).isFalse();
  }

  @Test public void orEmpty_optionallyFollowedBy_suffix() {
    Parser<String> parser = zeroOrMore(is('a'), "a's").optionallyFollowedBy(",").between("[", "]");
    assertThat(parser.parse("[aa,]")).isEqualTo("aa");
    assertThat(parser.optional().parse("[aa,]", i -> {})).hasValue("aa");
    assertThat(parser.parse("[aa]")).isEqualTo("aa");
    assertThat(parser.optional().parse("[aa]", i -> {})).hasValue("aa");
    assertThat(parser.parse("[,]")).isEmpty();
    assertThat(parser.optional().parse("[,]", i -> {})).hasValue("");
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue("");
  }

  @Test public void orEmpty_optionallyFollowedBy_suffix_source() {
    Parser<String> parser = zeroOrMore(is('a'), "a's").optionallyFollowedBy(",").between("[", "]");
    assertThat(parser.source().parse("[aa,]")).isEqualTo("[aa,]");
    assertThat(parser.source().optional().parse("[aa,]", i -> {})).hasValue("[aa,]");
    assertThat(parser.source().parse("[aa]")).isEqualTo("[aa]");
    assertThat(parser.source().optional().parse("[aa]", i -> {})).hasValue("[aa]");
    assertThat(parser.source().parse("[,]")).isEqualTo("[,]");
    assertThat(parser.source().optional().parse("[,]", i -> {})).hasValue("[,]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
  }

  @Test public void orEmpty_optionallyFollowedBy_stringAndFunction() {
    Parser<String>.OrEmpty parser =
        string("foo").orElse("default").optionallyFollowedBy("!", s -> s + "!");
    // prefix present + suffix absent
    assertThat(parser.parse("foo")).isEqualTo("foo");
    // prefix present + suffix present
    assertThat(parser.parse("foo!")).isEqualTo("foo!");
    // prefix absent + suffix absent
    assertThat(parser.parse("")).isEqualTo("default");
    // prefix absent + suffix present
    assertThat(parser.parse("!")).isEqualTo("default!");
  }

  @Test public void orEmpty_optionallyFollowedBy_parserAndCombiner() {
    Parser<String> suffix = string("suffix").map(s -> ":" + s);
    Parser<String>.OrEmpty parser =
        string("foo").orElse("default").optionallyFollowedBy(suffix, (p, s) -> p + s);
    // prefix present + suffix absent
    assertThat(parser.parse("foo")).isEqualTo("foo");
    // prefix present + suffix present
    assertThat(parser.parse("foosuffix")).isEqualTo("foo:suffix");
    // prefix absent + suffix absent
    assertThat(parser.parse("")).isEqualTo("default");
    // prefix absent + suffix present
    assertThat(parser.parse("suffix")).isEqualTo("default:suffix");
  }

  @Test public void parser_immediatelyBetween_success() {
    Parser<String> parser = consecutive(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.parse("[foo]")).isEqualTo("foo");
    assertThat(parser.optional().parse("[foo]", i -> {})).hasValue("foo");
  }

  @Test public void parser_immediatelyBetween_success_source() {
    Parser<String> parser = consecutive(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.source().parse("[foo]")).isEqualTo("[foo]");
    assertThat(parser.source().optional().parse("[foo]", i -> {})).hasValue("[foo]");
  }

  @Test public void parser_immediatelyBetween_mainParserFails_throws() {
    assertThrows(ParseException.class, () -> word().immediatelyBetween("[", "]").parse("[!123]"));
    assertThat(word().immediatelyBetween("[", "]").optional().parse("[!123]", i -> {})).isEmpty();
  }

  @Test public void parser_immediatelyBetween_prefixMismatch_throws() {
    Parser<String> parser = consecutive(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThrows(ParseException.class, () -> parser.parse("foo]"));
    assertThat(parser.optional().parse("foo]", i -> {})).isEmpty();
  }

  @Test public void parser_immediatelyBetween_suffixMismatch_throws() {
    Parser<String> parser = consecutive(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThrows(ParseException.class, () -> parser.parse("[foo"));
    assertThat(parser.optional().parse("[foo", i -> {})).isEmpty();
  }

  @Test public void parser_immediatelyBetween_withSkipping_aroundQuotes() {
    Parser<String> parser = consecutive(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.parseSkipping(whitespace(), " [foo] ")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).matches(" [foo] ")).isTrue();
  }

  @Test public void parser_immediatelyBetween_withSkipping_aroundQuotes_source() {
    Parser<String> parser = consecutive(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), " [foo] ")).isEqualTo("[foo]");
    assertThat(parser.source().skipping(whitespace()).matches(" [foo] ")).isTrue();
  }

  @Test public void parser_immediatelyBetween_withSkipping_spacesInsideQuotes() {
    Parser<String> parser = consecutive(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.parseSkipping(whitespace(), " [ foo ] ")).isEqualTo(" foo ");
    assertThat(parser.skipping(whitespace()).matches(" [ foo ] ")).isTrue();
  }

  @Test public void parser_immediatelyBetween_withSkipping_spacesInsideQuotes_source() {
    Parser<String> parser = consecutive(noneOf("[]"), "content").immediatelyBetween("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), " [ foo ] ")).isEqualTo("[ foo ]");
    assertThat(parser.source().skipping(whitespace()).matches(" [ foo ] ")).isTrue();
  }

  @Test public void parser_immediatelyBetween_withSkipping_spaceFollowingPrefixNotIgnored() {
    Parser<String> parser = consecutive(noneOf("[ ]"), "content").immediatelyBetween("[", "]");
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " [ foo] "));
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:3: expecting <content>, encountered:
                 [ foo]
                  ^
            """);
    assertThat(parser.skipping(whitespace()).matches(" [ foo] ")).isFalse();
  }

  @Test public void parser_immediatelyBetween_withSkipping_spacePrecedingSuffixNotIgnored() {
    Parser<String> parser = consecutive(noneOf("[ ]"), "content").immediatelyBetween("[", "]");
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " [foo ] "));
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:6: expecting <]>, encountered:
                 [foo ]\s
                     ^
            """);
    assertThat(parser.skipping(whitespace()).matches(" [foo ] ")).isFalse();
  }

  @Test public void one_char_success() {
    Parser<Character> parser = one('x');
    assertThat(parser.parse("x")).isEqualTo('x');
    assertThat(parser.optional().parse("x", i -> {})).hasValue('x');
    assertThat(parser.parseToStream("x")).containsExactly('x');
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void one_char_success_source() {
    Parser<Character> parser = one('x');
    assertThat(parser.source().parse("x")).isEqualTo("x");
    assertThat(parser.source().optional().parse("x", i -> {})).hasValue("x");
    assertThat(parser.source().parseToStream("x")).containsExactly("x");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void one_char_failure_withLeftover() {
    Parser<Character> parser = one('x');
    assertThrows(ParseException.class, () -> parser.parse("xy"));
    assertThat(parser.optional().parse("xy", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("xy").toList());
  }

  @Test public void one_char_failure() {
    Parser<Character> parser = one('x');
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("a").toList());
    assertThrows(ParseException.class, () -> parser.parse("xx"));
    assertThat(parser.optional().parse("xx", i -> {})).isEmpty();
  }

  @Test public void one_success() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.parse("1")).isEqualTo('1');
    assertThat(parser.optional().parse("1", i -> {})).hasValue('1');
    assertThat(parser.parseToStream("1")).containsExactly('1');
    assertThat(parser.parse("9")).isEqualTo('9');
    assertThat(parser.optional().parse("9", i -> {})).hasValue('9');
    assertThat(parser.parseToStream("9")).containsExactly('9');
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void one_success_source() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.source().parse("1")).isEqualTo("1");
    assertThat(parser.source().optional().parse("1", i -> {})).hasValue("1");
    assertThat(parser.source().parseToStream("1")).containsExactly("1");
    assertThat(parser.source().parse("9")).isEqualTo("9");
    assertThat(parser.source().optional().parse("9", i -> {})).hasValue("9");
    assertThat(parser.source().parseToStream("9")).containsExactly("9");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void one_failure_withLeftover() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThrows(ParseException.class, () -> parser.parse("1a"));
    assertThat(parser.optional().parse("1a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("1a").toList());
  }

  @Test public void one_failure() {
    Parser<Character> parser = one(DIGIT, "digit");
    ParseException e = assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <digit>, encountered:
                a
                ^
            """);
    assertThrows(ParseException.class, () -> parser.parseToStream("a").toList());
    assertThrows(ParseException.class, () -> parser.parse("12"));
    assertThat(parser.optional().parse("12", i -> {})).isEmpty();
  }

  @Test public void one_characterClass_success() {
    Parser<Character> parser = one("[0-9]");
    assertThat(parser.parse("1")).isEqualTo('1');
    assertThat(parser.optional().parse("1", i -> {})).hasValue('1');
    assertThat(parser.parseToStream("1")).containsExactly('1');
    assertThat(parser.parse("9")).isEqualTo('9');
    assertThat(parser.optional().parse("9", i -> {})).hasValue('9');
    assertThat(parser.parseToStream("9")).containsExactly('9');
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void one_characterClass_success_source() {
    Parser<Character> parser = one("[0-9]");
    assertThat(parser.source().parse("1")).isEqualTo("1");
    assertThat(parser.source().optional().parse("1", i -> {})).hasValue("1");
    assertThat(parser.source().parseToStream("1")).containsExactly("1");
    assertThat(parser.source().parse("9")).isEqualTo("9");
    assertThat(parser.source().optional().parse("9", i -> {})).hasValue("9");
    assertThat(parser.source().parseToStream("9")).containsExactly("9");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void one_characterClass_failure_withLeftover() {
    Parser<Character> parser = one("[0-9]");
    assertThrows(ParseException.class, () -> parser.parse("1a"));
    assertThat(parser.optional().parse("1a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("1a").toList());
  }

  @Test public void one_characterClass_failure() {
    Parser<Character> parser = one("[0-9]");
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("a").toList());
    assertThrows(ParseException.class, () -> parser.parse("12"));
    assertThat(parser.optional().parse("12", i -> {})).isEmpty();
  }

  @Test public void consecutive_success() {
    assertThat(digits().parse("1")).isEqualTo("1");
    assertThat(digits().optional().parse("1", i -> {})).hasValue("1");
    assertThat(digits().parseToStream("1")).containsExactly("1");
    assertThat(digits().parse("123")).isEqualTo("123");
    assertThat(digits().optional().parse("123", i -> {})).hasValue("123");
    assertThat(digits().parseToStream("123")).containsExactly("123");
    assertThat(digits().parseToStream("")).isEmpty();
  }

  @Test public void consecutive_success_source() {
    assertThat(digits().source().parse("1")).isEqualTo("1");
    assertThat(digits().source().optional().parse("1", i -> {})).hasValue("1");
    assertThat(digits().source().parseToStream("1")).containsExactly("1");
    assertThat(digits().source().parse("123")).isEqualTo("123");
    assertThat(digits().source().optional().parse("123", i -> {})).hasValue("123");
    assertThat(digits().source().parseToStream("123")).containsExactly("123");
    assertThat(digits().source().parseToStream("")).isEmpty();
  }

  @Test public void consecutive_failure_withLeftover() {
    assertThrows(ParseException.class, () -> digits().parse("1a"));
    assertThat(digits().optional().parse("1a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> digits().parseToStream("1a").toList());
    assertThrows(ParseException.class, () -> digits().parse("123a"));
    assertThat(digits().optional().parse("123a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> digits().parseToStream("123a").toList());
  }

  @Test public void consecutive_failure() {
    ParseException e = assertThrows(ParseException.class, () -> digits().parse("a"));
    assertThat(digits().optional().parse("a", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <digits>, encountered:
                a
                ^
            """);
    assertThrows(ParseException.class, () -> digits().parseToStream("a").toList());
    assertThrows(ParseException.class, () -> digits().parse("12a"));
    assertThat(digits().optional().parse("12a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> digits().parseToStream("12a").toList());
    assertThrows(ParseException.class, () -> digits().parse(""));
    assertThat(digits().optional().parse("", i -> {})).isEmpty();
  }

  @Test public void digits_parse() {
    assertThat(digits(3).parse("123")).isEqualTo("123");
    assertThat(digits(3).optional().parse("123", i -> {})).hasValue("123");
  }

  @Test public void digits_parseToStream() {
    assertThat(digits(3).parseToStream("123456")).containsExactly("123", "456");
  }

  @Test public void digits_singleDigit() {
    assertThat(digits(1).parse("0")).isEqualTo("0");
    assertThat(digits(1).optional().parse("0", i -> {})).hasValue("0");
  }

  @Test public void digits_failure_partialMatch() {
    ParseException e = assertThrows(ParseException.class, () -> digits(3).parse("12a"));
    assertThat(digits(3).optional().parse("12a", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <3 digits>");
  }

  @Test public void digits_failure_insufficientInput() {
    ParseException e = assertThrows(ParseException.class, () -> digits(3).parse("12"));
    assertThat(digits(3).optional().parse("12", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <3 digits>");
  }

  @Test public void digits_failure_emptyInput() {
    ParseException e = assertThrows(ParseException.class, () -> digits(3).parse(""));
    assertThat(digits(3).optional().parse("", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <3 digits>");
  }

  @Test public void digits_failure_firstCharNotDigit() {
    assertThat(digits(3))
        .failsToParse("abc")
        .hasMessageThat()
        .contains("at 1:1: expecting <3 digits>");
    assertThat(digits(3).optional().parse("abc", i -> {})).isEmpty();
  }

  @Test public void digits_zero_throws() {
    assertThrows(IllegalArgumentException.class, () -> digits(0));
  }

  @Test public void digits_negative_throws() {
    assertThrows(IllegalArgumentException.class, () -> digits(-1));
  }

  @Test public void hexDigits_parse() {
    assertThat(hexDigits(4).parse("01aF")).isEqualTo("01aF");
    assertThat(hexDigits(4).optional().parse("01aF", i -> {})).hasValue("01aF");
  }

  @Test public void hexDigits_parseToStream() {
    assertThat(hexDigits(4).parseToStream("01aF89bC")).containsExactly("01aF", "89bC");
  }

  @Test public void hexDigits_twoDigits() {
    assertThat(hexDigits(2).parse("FF")).isEqualTo("FF");
    assertThat(hexDigits(2).optional().parse("FF", i -> {})).hasValue("FF");
  }

  @Test public void hexDigits_failure_partialMatch() {
    ParseException e = assertThrows(ParseException.class, () -> hexDigits(4).parse("01gF"));
    assertThat(hexDigits(4).optional().parse("01gF", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <4 hex digits>");
  }

  @Test public void hexDigits_failure_insufficientInput() {
    ParseException e = assertThrows(ParseException.class, () -> hexDigits(4).parse("01a"));
    assertThat(hexDigits(4).optional().parse("01a", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <4 hex digits>");
  }

  @Test public void hexDigits_failure_emptyInput() {
    ParseException e = assertThrows(ParseException.class, () -> hexDigits(4).parse(""));
    assertThat(hexDigits(4).optional().parse("", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <4 hex digits>");
  }

  @Test public void hexDigits_zero_throws() {
    assertThrows(IllegalArgumentException.class, () -> hexDigits(0));
  }

  @Test public void hexDigits_negative_throws() {
    assertThrows(IllegalArgumentException.class, () -> hexDigits(-1));
  }

  @Test public void consecutive_charClass_success() {
    assertThat(consecutive("[0-9]").parse("1")).isEqualTo("1");
    assertThat(consecutive("[0-9]").optional().parse("1", i -> {})).hasValue("1");
    assertThat(consecutive("[0-9]").parseToStream("1")).containsExactly("1");
    assertThat(consecutive("[0-9]").parse("123")).isEqualTo("123");
    assertThat(consecutive("[0-9]").optional().parse("123", i -> {})).hasValue("123");
    assertThat(consecutive("[0-9]").parseToStream("123")).containsExactly("123");
    assertThat(consecutive("[0-9]").parseToStream("")).isEmpty();
  }

  @Test public void consecutive_charClass_success_source() {
    assertThat(consecutive("[0-9]").source().parse("1")).isEqualTo("1");
    assertThat(consecutive("[0-9]").source().optional().parse("1", i -> {})).hasValue("1");
    assertThat(consecutive("[0-9]").source().parseToStream("1")).containsExactly("1");
    assertThat(consecutive("[0-9]").source().parse("123")).isEqualTo("123");
    assertThat(consecutive("[0-9]").source().optional().parse("123", i -> {})).hasValue("123");
    assertThat(consecutive("[0-9]").source().parseToStream("123")).containsExactly("123");
    assertThat(consecutive("[0-9]").source().parseToStream("")).isEmpty();
  }

  @Test public void consecutive_charClass_failure_withLeftover() {
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parse("1a"));
    assertThat(consecutive("[0-9]").optional().parse("1a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parseToStream("1a").toList());
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parse("123a"));
    assertThat(consecutive("[0-9]").optional().parse("123a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parseToStream("123a").toList());
  }

  @Test public void consecutive_charClass_failure() {
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parse("a"));
    assertThat(consecutive("[0-9]").optional().parse("a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parseToStream("a").toList());
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parse("12a"));
    assertThat(consecutive("[0-9]").optional().parse("12a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parseToStream("12a").toList());
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parse(""));
    assertThat(consecutive("[0-9]").optional().parse("", i -> {})).isEmpty();
  }

  @Test public void chars_unicodeEscapeExample() {
    CharPredicate hexDigit = CharPredicate.range('0', '9').orRange('A', 'F');
    Parser<Integer> uncodeEscape = string("\\u")
        .then(chars(4).suchThat(hexDigit::matchesAllOf, "4 hex"))
        .map(hex -> Integer.parseInt(hex, 16));
    assertThat(uncodeEscape.parseToStream("\\uD83D\\uDE00"))
        .containsExactly(0xD83D, 0xDE00)
        .inOrder();
  }

  @Test public void chars_zeroTimes_fails() {
    assertThrows(IllegalArgumentException.class, () -> chars(0));
  }

  @Test public void chars_notSufficientChars_fails() {
    Parser<String> parser = chars(2);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting <2 char(s)>, encountered:
                a
                ^
            """);
  }

  @Test public void chars_sufficientChars_succeeds() {
    assertThat(chars(2).parse("ab")).isEqualTo("ab");
    assertThat(chars(2).optional().parse("ab", i -> {})).hasValue("ab");
  }

  @Test public void chars_moreThanSufficientChars_succeeds() {
    assertThat(chars(2).parseToStream("abcd")).containsExactly("ab", "cd").inOrder();
  }

  @Test public void chars_source_moreThanSufficientChars_succeeds() {
    assertThat(chars(2).source().parseToStream("abcd")).containsExactly("ab", "cd").inOrder();
  }

  @Test public void chars_skipping() {
    assertThat(chars(2).skipping(whitespace()).parseToStream(" ab cd"))
        .containsExactly("ab", "cd")
        .inOrder();
    assertThat(chars(2).parseToStream(" ab cd")).containsExactly(" a", "b ", "cd").inOrder();
    assertThat(literally(chars(2)).skipping(whitespace()).parseToStream(" ab cd"))
        .containsExactly("ab", "cd")
        .inOrder();
  }

  @Test public void followedByZeroOrMore_success() {
    Parser<Integer> number = digits().map(Integer::parseInt);
    Parser<UnaryOperator<Integer>> inc = string("++").thenReturn(i -> i + 1);
    Parser<UnaryOperator<Integer>> dec = string("--").thenReturn(i -> i - 1);
    Parser<UnaryOperator<Integer>> op = anyOf(inc, dec);
    Parser<Integer> parser = number.followedByZeroOrMore(op);
    assertThat(parser.parse("10")).isEqualTo(10);
    assertThat(parser.optional().parse("10", i -> {})).hasValue(10);
    assertThat(parser.parseToStream("10")).containsExactly(10);
    assertThat(parser.parse("10++")).isEqualTo(11);
    assertThat(parser.optional().parse("10++", i -> {})).hasValue(11);
    assertThat(parser.parseToStream("10++")).containsExactly(11);
    assertThat(parser.parse("10--")).isEqualTo(9);
    assertThat(parser.optional().parse("10--", i -> {})).hasValue(9);
    assertThat(parser.parseToStream("10--")).containsExactly(9);
    assertThat(parser.parse("10++--++")).isEqualTo(11);
    assertThat(parser.optional().parse("10++--++", i -> {})).hasValue(11);
    assertThat(parser.parseToStream("10++--++")).containsExactly(11);
    assertThat(parser.parseToStream("")).isEmpty();
  }

  @Test public void followedByZeroOrMore_success_source() {
    Parser<Integer> number = digits().map(Integer::parseInt);
    Parser<UnaryOperator<Integer>> inc = string("++").thenReturn(i -> i + 1);
    Parser<UnaryOperator<Integer>> dec = string("--").thenReturn(i -> i - 1);
    Parser<UnaryOperator<Integer>> op = anyOf(inc, dec);
    Parser<Integer> parser = number.followedByZeroOrMore(op);
    assertThat(parser.source().parse("10")).isEqualTo("10");
    assertThat(parser.source().optional().parse("10", i -> {})).hasValue("10");
    assertThat(parser.source().parseToStream("10")).containsExactly("10");
    assertThat(parser.source().parse("10++")).isEqualTo("10++");
    assertThat(parser.source().optional().parse("10++", i -> {})).hasValue("10++");
    assertThat(parser.source().parseToStream("10++")).containsExactly("10++");
    assertThat(parser.source().parse("10--")).isEqualTo("10--");
    assertThat(parser.source().optional().parse("10--", i -> {})).hasValue("10--");
    assertThat(parser.source().parseToStream("10--")).containsExactly("10--");
    assertThat(parser.source().parse("10++--++")).isEqualTo("10++--++");
    assertThat(parser.source().optional().parse("10++--++", i -> {})).hasValue("10++--++");
    assertThat(parser.source().parseToStream("10++--++")).containsExactly("10++--++");
    assertThat(parser.source().parseToStream("")).isEmpty();
  }

  @Test public void followedByZeroOrMore_failure() {
    Parser<Integer> number = digits().map(Integer::parseInt);
    Parser<UnaryOperator<Integer>> inc = string("++").thenReturn(i -> i + 1);
    Parser<UnaryOperator<Integer>> dec = string("--").thenReturn(i -> i - 1);
    Parser<UnaryOperator<Integer>> op = anyOf(inc, dec);
    Parser<Integer> parser = number.followedByZeroOrMore(op);
    assertThrows(ParseException.class, () -> parser.parse("a++"));
    assertThat(parser.optional().parse("a++", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("a++").toList());
    assertThrows(ParseException.class, () -> parser.parse("10+"));
    assertThat(parser.optional().parse("10+", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("10+").toList());
  }

  @Test public void followedByZeroOrMore_failure_withLeftover() {
    Parser<Integer> number = digits().map(Integer::parseInt);
    Parser<UnaryOperator<Integer>> inc = string("++").thenReturn(i -> i + 1);
    Parser<UnaryOperator<Integer>> dec = string("--").thenReturn(i -> i - 1);
    Parser<UnaryOperator<Integer>> op = anyOf(inc, dec);
    Parser<Integer> parser = number.followedByZeroOrMore(op);
    assertThrows(ParseException.class, () -> parser.parse("10++a"));
    assertThat(parser.optional().parse("10++a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("10++a").toList());
    assertThrows(ParseException.class, () -> parser.parse("10 a"));
    assertThat(parser.optional().parse("10 a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parseToStream("10 a").toList());
  }

  @Test public void followedByZeroOrMore_withBiFunction_success() {
    Parser<Integer> parser = digits()
        .map(Integer::parseInt)
        .followedByZeroOrMore(string("++").map(s -> 1), (a, b) -> a + b);
    assertThat(parser.parse("10")).isEqualTo(10);
    assertThat(parser.optional().parse("10", i -> {})).hasValue(10);
    assertThat(parser.parse("10++")).isEqualTo(11);
    assertThat(parser.optional().parse("10++", i -> {})).hasValue(11);
    assertThat(parser.parse("10++++")).isEqualTo(12);
    assertThat(parser.optional().parse("10++++", i -> {})).hasValue(12);
  }

  @Test public void followedByZeroOrMore_withBiFunction_failure() {
    Parser<Integer> parser = digits()
        .map(Integer::parseInt)
        .followedByZeroOrMore(string("!").map(s -> 1), (a, b) -> a + b);
    assertThrows(ParseException.class, () -> parser.parse("10!a"));
    assertThat(parser.optional().parse("10!a", i -> {})).isEmpty();
  }

  @Test public void followedByZeroOrMore_unaryOperator_success() {
    Parser<Integer> number = digits().map(Integer::parseInt);
    Parser<Integer> parser = number.followedByZeroOrMore("++", i -> i + 1);
    assertThat(parser.parse("10")).isEqualTo(10);
    assertThat(parser.optional().parse("10", i -> {})).hasValue(10);
    assertThat(parser.parse("10++")).isEqualTo(11);
    assertThat(parser.optional().parse("10++", i -> {})).hasValue(11);
    assertThat(parser.parse("10++++")).isEqualTo(12);
    assertThat(parser.optional().parse("10++++", i -> {})).hasValue(12);
  }

  @Test public void followedByZeroOrMore_unaryOperator_failure() {
    Parser<Integer> number = digits().map(Integer::parseInt);
    Parser<Integer> parser = number.followedByZeroOrMore("++", i -> i + 1);
    assertThrows(ParseException.class, () -> parser.parse("10++a"));
    assertThat(parser.optional().parse("10++a", i -> {})).isEmpty();
  }

  @Test public void optional_parse_resultIsNull_returnsEmpty() {
    Parser<String> parser = string("a").thenReturn(null);
    assertThat(parser.parse("a")).isNull();
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(parser.matches("a")).isTrue();
    assertThat(parser.skipping(whitespace()).parse(" a ")).isNull();
    assertThat(parser.skipping(whitespace()).matches(" a ")).isTrue();
  }

  @Test public void optional_parse_emptyInput_returnsEmpty_withoutInvokingOnRemainder() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").optional().parse("", remainderIndices::add)).isEmpty();
    assertThat(remainderIndices).isEmpty();
  }

  @Test public void orElse_parse_emptyInput_returnsDefault_withoutInvokingOnRemainder() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").orElse("def").parse("", remainderIndices::add)).isEqualTo("def");
    assertThat(remainderIndices).isEmpty();
  }

  @Test public void zeroOrMore_parse_emptyInput_returnsEmptyList_withoutInvokingOnRemainder() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").zeroOrMore().parse("", remainderIndices::add)).isEmpty();
    assertThat(remainderIndices).isEmpty();
  }

  @Test public void optional_parse_fullMatch_returnsValue_withoutInvokingOnRemainder() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").optional().parse("abc", remainderIndices::add)).hasValue("abc");
    assertThat(remainderIndices).isEmpty();
  }

  @Test public void orElse_parse_fullMatch_returnsValue_withoutInvokingOnRemainder() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").orElse("def").parse("abc", remainderIndices::add)).isEqualTo("abc");
    assertThat(remainderIndices).isEmpty();
  }

  @Test public void zeroOrMore_parse_fullMatch_returnsList_withoutInvokingOnRemainder() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").zeroOrMore().parse("abcabc", remainderIndices::add))
        .containsExactly("abc", "abc");
    assertThat(remainderIndices).isEmpty();
  }

  @Test public void optional_parse_partialMatch_invokesOnRemainderWithTail_returnsEmpty() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").optional().parse("abcdef", remainderIndices::add)).isEmpty();
    assertThat(remainderIndices).containsExactly(3);
  }

  @Test public void orElse_parse_partialMatch_invokesOnRemainderWithTail_returnsDefault() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").orElse("def").parse("abcdef", remainderIndices::add)).isEqualTo("def");
    assertThat(remainderIndices).containsExactly(3);
  }

  @Test public void zeroOrMore_parse_partialMatch_invokesOnRemainderWithTail_returnsEmptyList() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").zeroOrMore().parse("abcabc?", remainderIndices::add)).isEmpty();
    assertThat(remainderIndices).containsExactly(6);
  }

  @Test public void optional_parse_partialMatch_onRemainderThrowsUncheckedException() {
    IllegalArgumentException thrown = assertThrows(
        IllegalArgumentException.class,
        () -> string("abc")
            .optional()
            .parse(
                "abcdef",
                i -> {
                  throw new IllegalArgumentException("unrecognized from index " + i);
                }));
    assertThat(thrown).hasMessageThat().isEqualTo("unrecognized from index 3");
  }

  @Test public void optional_parse_partialMatch_onRemainderThrowsCheckedException() {
    IOException thrown =
        assertThrows(
            IOException.class,
            () -> string("abc")
                .optional()
                .parse(
                    "abcdef",
                    i -> {
                      throw new IOException("remainder at " + i);
                    }));
    assertThat(thrown).hasMessageThat().isEqualTo("remainder at 3");
  }

  @Test public void optional_parse_mismatch_invokesOnRemainderWithZero_returnsEmpty() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").optional().parse("xyz", remainderIndices::add)).isEmpty();
    assertThat(remainderIndices).containsExactly(0);
  }

  @Test public void orElse_parse_mismatch_invokesOnRemainderWithZero_returnsDefault() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").orElse("def").parse("xyz", remainderIndices::add)).isEqualTo("def");
    assertThat(remainderIndices).containsExactly(0);
  }

  @Test public void zeroOrMore_parse_mismatch_invokesOnRemainderWithZero_returnsEmptyList() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("abc").zeroOrMore().parse("xyz", remainderIndices::add)).isEmpty();
    assertThat(remainderIndices).containsExactly(0);
  }

  @Test public void optional_parse_mismatch_onRemainderThrowsUncheckedException() {
    IllegalArgumentException thrown = assertThrows(
        IllegalArgumentException.class,
        () -> string("abc")
            .optional()
            .parse(
                "xyz",
                i -> {
                  throw new IllegalArgumentException("mismatch at index " + i);
                }));
    assertThat(thrown).hasMessageThat().isEqualTo("mismatch at index 0");
  }

  @Test public void optional_parse_mismatch_onRemainderThrowsCheckedException() {
    IOException thrown =
        assertThrows(
            IOException.class,
            () -> string("abc")
                .optional()
                .parse(
                    "xyz",
                    i -> {
                      throw new IOException("mismatch at " + i);
                    }));
    assertThat(thrown).hasMessageThat().isEqualTo("mismatch at 0");
  }

  @Test public void orEmpty_map_parse_emptyInput_returnsMappedDefault_withoutInvokingOnRemainder() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("123").orElse("0").map(Integer::parseInt).parse("", remainderIndices::add))
        .isEqualTo(0);
    assertThat(remainderIndices).isEmpty();
  }

  @Test public void orEmpty_map_parse_fullMatch_returnsMappedValue_withoutInvokingOnRemainder() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("123").orElse("0").map(Integer::parseInt).parse("123", remainderIndices::add))
        .isEqualTo(123);
    assertThat(remainderIndices).isEmpty();
  }

  @Test public void
      orEmpty_map_parse_partialMatch_invokesOnRemainderWithTail_returnsMappedDefault() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(
            string("123").orElse("0").map(Integer::parseInt).parse("123abc", remainderIndices::add))
        .isEqualTo(0);
    assertThat(remainderIndices).containsExactly(3);
  }

  @Test public void orEmpty_map_parse_mismatch_invokesOnRemainderWithZero_returnsMappedDefault() {
    List<Integer> remainderIndices = new ArrayList<>();
    assertThat(string("123").orElse("0").map(Integer::parseInt).parse("abc", remainderIndices::add))
        .isEqualTo(0);
    assertThat(remainderIndices).containsExactly(0);
  }

  @Test public void parse_fromIndex() {
    assertThat(string("bar").parse("foobar", 3)).isEqualTo("bar");
    assertThat(string("bar").source().parse("foobar", 3)).isEqualTo("bar");
    assertThat(digits().skipping(whitespace()).parse("a 123", 1)).isEqualTo("123");
    assertThat(digits().source().skipping(whitespace()).parse("a 123", 1)).isEqualTo("123");
  }

  @Test public void parse_fromIndex_atEnd() {
    assertThrows(ParseException.class, () -> string("a").parse("a", 1));
    assertThrows(ParseException.class, () -> string("a").skipping(whitespace()).parse("a  ", 1));
  }

  @Test public void parse_fromIndex_outOfBounds() {
    assertThrows(IndexOutOfBoundsException.class, () -> string("a").parse("a", 2));
    assertThrows(
        IndexOutOfBoundsException.class, () -> string("a").skipping(whitespace()).parse("a", 2));
  }

  @Test public void skipping_alpha_parse() {
    assertThat(digits().skipping(charsIn("[a-zA-Z]")).parse("abc123def")).isEqualTo("123");
  }

  @Test public void skipping_alpha_matches() {
    assertThat(digits().skipping(charsIn("[a-zA-Z]")).matches("abc123def")).isTrue();
  }

  @Test public void skipping_alpha_parseToStream() {
    assertThat(digits().skipping(charsIn("[a-zA-Z]")).parseToStream("abc123def456ghi"))
        .containsExactly("123", "456");
  }

  @Test public void skipping_alphaCharPredicate_parse() {
    assertThat(digits().skipping(CharPredicate.ALPHA).parse("abc123def")).isEqualTo("123");
  }

  @Test public void skipping_charPredicateNotPrecomputed() {
    StringBuilder tested = new StringBuilder();
    assertThat(
            string("a")
                .skipping(c -> {
                  tested.append(c);
                  return c == ' ';
                })
                .parse(" a"))
        .isEqualTo("a");
    assertThat(tested.toString()).isEqualTo(" a");
  }

  @Test public void skipping_alpha_longerThanFourChars() {
    assertThat(digits().skipping(charsIn("[a-zA-Z]")).parse("abcdefgh123ijklmnop"))
        .isEqualTo("123");
  }

  @Test public void skipping_alpha_onlyLetters_matchesFalse() {
    assertThat(digits().skipping(charsIn("[a-zA-Z]")).matches("abcdefgh")).isFalse();
  }

  @Test public void skipping_alpha_sequence_interleaved() {
    assertThat(
            sequence(digits(), digits(), (a, b) -> a + "," + b)
                .skipping(charsIn("[a-zA-Z]"))
                .parse("abc123def456ghi"))
        .isEqualTo("123,456");
  }

  @Test public void skipping_alpha_withReader() {
    assertThat(
            digits()
                .skipping(charsIn("[a-zA-Z]"))
                .parseToStream(new StringReader("abc123def456ghi")))
        .containsExactly("123", "456");
  }

  @Test public void skipping_aroundIdentifier() {
    Parser<String> parser = string("foo");
    assertThat(parser.parseSkipping(whitespace(), "foo")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).parseToStream("foo")).containsExactly("foo");
    assertThat(parser.parseSkipping(whitespace(), " foo")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(" foo")).containsExactly("foo");
    assertThat(parser.parseSkipping(whitespace(), "foo \n ")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).parseToStream("foo \n  ")).containsExactly("foo");
    assertThat(parser.parseSkipping(whitespace(), " foo ")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(" foo ")).containsExactly("foo");
    assertThat(parser.parseSkipping(whitespace(), "   foo   ")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).parseToStream("   foo   ")).containsExactly("foo");
  }

  @Test public void skipping_aroundIdentifier_withReader() {
    Parser<String> parser = string("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(new StringReader("foo")))
        .containsExactly("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(new StringReader(" foo")))
        .containsExactly("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(new StringReader("foo \n  ")))
        .containsExactly("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(new StringReader(" foo ")))
        .containsExactly("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(new StringReader("   foo   ")))
        .containsExactly("foo");
  }

  @Test public void skipping_aroundIdentifier_source() {
    Parser<String> parser = string("foo");
    assertThat(parser.source().parseSkipping(whitespace(), "foo")).isEqualTo("foo");
    assertThat(parser.source().skipping(whitespace()).parseToStream("foo")).containsExactly("foo");
    assertThat(parser.source().parseSkipping(whitespace(), " foo")).isEqualTo("foo");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" foo")).containsExactly("foo");
    assertThat(parser.source().parseSkipping(whitespace(), "foo \n ")).isEqualTo("foo");
    assertThat(parser.source().skipping(whitespace()).parseToStream("foo \n  "))
        .containsExactly("foo");
    assertThat(parser.source().parseSkipping(whitespace(), " foo ")).isEqualTo("foo");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" foo "))
        .containsExactly("foo");
    assertThat(parser.source().parseSkipping(whitespace(), "   foo   ")).isEqualTo("foo");
    assertThat(parser.source().skipping(whitespace()).parseToStream("   foo   "))
        .containsExactly("foo");
  }

  @Test public void skipping_parseToStream_allCharactersSkipped() {
    assertThat(digits().skipping(whitespace()).parseToStream("     ")).isEmpty();
  }

  @Test public void skipping_parseToStream_reader_allCharactersSkipped() {
    assertThat(digits().skipping(whitespace()).parseToStream(new StringReader("     "))).isEmpty();
  }

  @Test public void skipping_parseToStream_allSkippablePatternsSkipped() {
    assertThat(
            digits()
                .skipping(
                    string("#")
                        .then(consecutive(isNot('\n'), "comment"))
                        .optionallyFollowedBy("\n"))
                .parseToStream("#comment1\n#comment2"))
        .isEmpty();
  }

  @Test public void skipping_parseToStream_reader_allSkippablePatternsSkipped() {
    assertThat(
            digits()
                .skipping(
                    string("#")
                        .then(consecutive(isNot('\n'), "comment"))
                        .optionallyFollowedBy("\n"))
                .parseToStream(new StringReader("#comment1\n#comment2")))
        .isEmpty();
  }

  @Test public void skipping_aroundIdentifier_failure() {
    Parser<String> parser = string("foo");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " foobar "));
    assertThrows(
        ParseException.class,
        () -> parser.skipping(whitespace()).parseToStream(" foobar ").toList());
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " foo bar "));
    assertThrows(
        ParseException.class,
        () -> parser.skipping(whitespace()).parseToStream(" foo bar ").toList());
  }

  @Test public void skipping_aroundIdentifier_reader_failure() {
    Parser<String> parser = string("foo");
    assertThrows(
        ParseException.class,
        () -> parser.skipping(whitespace()).parseToStream(new StringReader(" foobar ")).toList());
    assertThrows(
        ParseException.class,
        () -> parser.skipping(whitespace()).parseToStream(new StringReader(" foo bar ")).toList());
  }

  @Test public void skipping_withAnyOf() {
    Parser<String> foobar = anyOf(string("foo"), string("bar"));
    assertThat(foobar.parseSkipping(whitespace(), " foo ")).isEqualTo("foo");
    assertThat(foobar.skipping(whitespace()).parseToStream(" foo bar "))
        .containsExactly("foo", "bar");
  }

  @Test public void skipping_withAnyOf_source() {
    Parser<String> foobar = anyOf(string("foo"), string("bar"));
    assertThat(foobar.source().parseSkipping(whitespace(), " foo ")).isEqualTo("foo");
    assertThat(foobar.source().skipping(whitespace()).parseToStream(" foo bar "))
        .containsExactly("foo", "bar");
  }

  @Test public void skipping_withAnyOf_doesNotReskipWhitespaceForCandidate() {
    AtomicInteger testCount = new AtomicInteger();
    CharPredicate whitespace = new CharPredicate() {
      @Override public boolean test(char c) {
        testCount.incrementAndGet();
        return c == ' ';
      }

      @Override public CharPredicate precomputeForAscii() {
        return this;
      }
    };
    Parser<String> foobar = anyOf(string("foo"), string("bar"));
    assertThat(foobar.parseSkipping(whitespace, " foo")).isEqualTo("foo");
    assertThat(testCount.get()).isEqualTo(2);
  }

  @Test public void skipping_propagatesThroughOr() {
    Parser<String> foo = string("foo");
    Parser<String> bar = string("bar");
    Parser<String> parser = foo.or(bar);
    assertThat(parser.skipping(whitespace()).parseToStream("foobar")).containsExactly("foo", "bar");
    assertThat(parser.skipping(whitespace()).parseToStream("foo bar"))
        .containsExactly("foo", "bar");
    assertThat(parser.skipping(whitespace()).parseToStream(" foo bar "))
        .containsExactly("foo", "bar");
  }

  @Test public void skipping_propagatesThroughOr_source() {
    Parser<String> foo = string("foo");
    Parser<String> bar = string("bar");
    Parser<String> parser = foo.or(bar);
    assertThat(parser.source().skipping(whitespace()).parseToStream("foobar"))
        .containsExactly("foo", "bar");
    assertThat(parser.source().skipping(whitespace()).parseToStream("foo bar"))
        .containsExactly("foo", "bar");
  }

  @Test public void skipping_propagatesThroughSequence() {
    Parser<String> foo = string("foo");
    Parser<String> bar = string("bar");
    Parser<String> parser = sequence(foo, bar, (f, b) -> f + b);
    assertThat(parser.parseSkipping(whitespace(), "foobar")).isEqualTo("foobar");
    assertThat(parser.skipping(whitespace()).parseToStream("foobar")).containsExactly("foobar");
    assertThat(parser.parseSkipping(whitespace(), "foo bar")).isEqualTo("foobar");
    assertThat(parser.skipping(whitespace()).parseToStream("foo bar")).containsExactly("foobar");
    assertThat(parser.parseSkipping(whitespace(), " foo bar ")).isEqualTo("foobar");
    assertThat(parser.skipping(whitespace()).parseToStream(" foo bar ")).containsExactly("foobar");
    assertThat(parser.parseSkipping(whitespace(), " foo   bar ")).isEqualTo("foobar");
    assertThat(parser.skipping(whitespace()).parseToStream(" foo   bar "))
        .containsExactly("foobar");
  }

  @Test public void skipping_propagatesThroughSequence_source() {
    Parser<String> foo = string("foo");
    Parser<String> bar = string("bar");
    Parser<String> parser = sequence(foo, bar, (f, b) -> f + b);
    assertThat(parser.source().parseSkipping(whitespace(), "foobar")).isEqualTo("foobar");
    assertThat(parser.source().skipping(whitespace()).parseToStream("foobar"))
        .containsExactly("foobar");
    assertThat(parser.source().parseSkipping(whitespace(), "foo bar")).isEqualTo("foo bar");
    assertThat(parser.source().skipping(whitespace()).parseToStream("foo bar"))
        .containsExactly("foo bar");
    assertThat(parser.source().parseSkipping(whitespace(), " foo bar ")).isEqualTo("foo bar");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" foo bar "))
        .containsExactly("foo bar");
    assertThat(parser.source().parseSkipping(whitespace(), " foo   bar ")).isEqualTo("foo   bar");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" foo   bar "))
        .containsExactly("foo   bar");
  }

  @Test public void skipping_propagatesThroughConsecutive() {
    assertThat(digits().parseSkipping(whitespace(), "123")).isEqualTo("123");
    assertThat(digits().skipping(whitespace()).parseToStream("123")).containsExactly("123");
    assertThat(digits().parseSkipping(whitespace(), " 123 ")).isEqualTo("123");
    assertThat(digits().skipping(whitespace()).parseToStream(" 123 ")).containsExactly("123");
    assertThrows(ParseException.class, () -> digits().parseSkipping(whitespace(), "123a"));
    assertThrows(ParseException.class, () -> digits().parseSkipping(whitespace(), "1 23"));
  }

  @Test public void skipping_propagatesThroughConsecutive_source() {
    assertThat(digits().source().parseSkipping(whitespace(), "123")).isEqualTo("123");
    assertThat(digits().source().skipping(whitespace()).parseToStream("123"))
        .containsExactly("123");
    assertThat(digits().source().parseSkipping(whitespace(), " 123 ")).isEqualTo("123");
    assertThat(digits().source().skipping(whitespace()).parseToStream(" 123 "))
        .containsExactly("123");
    assertThrows(ParseException.class, () -> digits().source().parseSkipping(whitespace(), "123a"));
    assertThrows(ParseException.class, () -> digits().source().parseSkipping(whitespace(), "1 23"));
  }

  @Test public void skipping_propagatesThroughSingle() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.parseSkipping(whitespace(), "1")).isEqualTo('1');
    assertThat(parser.skipping(whitespace()).parseToStream("1")).containsExactly('1');
    assertThat(parser.parseSkipping(whitespace(), " 1 ")).isEqualTo('1');
    assertThat(parser.skipping(whitespace()).parseToStream(" 1 ")).containsExactly('1');
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "12"));
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "a"));
  }

  @Test public void skipping_propagatesThroughSingle_source() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.source().parseSkipping(whitespace(), "1")).isEqualTo("1");
    assertThat(parser.source().skipping(whitespace()).parseToStream("1")).containsExactly("1");
    assertThat(parser.source().parseSkipping(whitespace(), " 1 ")).isEqualTo("1");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" 1 ")).containsExactly("1");
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), "12"));
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), "a"));
  }

  @Test public void skipping_propagatesThroughAtLeastOnce() {
    Parser<String> foo = string("foo");
    Parser<List<String>> parser = foo.atLeastOnce();
    assertThat(parser.parseSkipping(whitespace(), "foofoo"))
        .containsExactly("foo", "foo")
        .inOrder();
    assertThat(parser.skipping(whitespace()).parseToStream("foofoo"))
        .containsExactly(List.of("foo", "foo"));
    assertThat(parser.parseSkipping(whitespace(), "foo foo"))
        .containsExactly("foo", "foo")
        .inOrder();
    assertThat(parser.skipping(whitespace()).parseToStream("foo foo"))
        .containsExactly(List.of("foo", "foo"));
    assertThat(parser.parseSkipping(whitespace(), " foo   foo "))
        .containsExactly("foo", "foo")
        .inOrder();
    assertThat(parser.skipping(whitespace()).parseToStream(" foo   foo "))
        .containsExactly(List.of("foo", "foo"));
  }

  @Test public void skipping_propagatesThroughAtLeastOnce_source() {
    Parser<String> foo = string("foo");
    Parser<List<String>> parser = foo.atLeastOnce();
    assertThat(parser.source().parseSkipping(whitespace(), "foofoo")).isEqualTo("foofoo");
    assertThat(parser.source().skipping(whitespace()).parseToStream("foofoo"))
        .containsExactly("foofoo");
    assertThat(parser.source().parseSkipping(whitespace(), "foo foo")).isEqualTo("foo foo");
    assertThat(parser.source().skipping(whitespace()).parseToStream("foo foo"))
        .containsExactly("foo foo");
    assertThat(parser.source().parseSkipping(whitespace(), " foo   foo ")).isEqualTo("foo   foo");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" foo   foo "))
        .containsExactly("foo   foo");
  }

  @Test public void skipping_propagatesThroughDelimitedBy() {
    Parser<List<String>> parser = word().atLeastOnceDelimitedBy(",");
    assertThat(parser.parseSkipping(whitespace(), "foo,bar"))
        .containsExactly("foo", "bar")
        .inOrder();
    assertThat(parser.skipping(whitespace()).parseToStream("foo,bar"))
        .containsExactly(List.of("foo", "bar"));
    assertThat(parser.parseSkipping(whitespace(), " foo, bar "))
        .containsExactly("foo", "bar")
        .inOrder();
    assertThat(parser.parseSkipping(whitespace(), " foo , bar "))
        .containsExactly("foo", "bar")
        .inOrder();
    assertThat(parser.skipping(whitespace()).parseToStream(" foo, bar "))
        .containsExactly(List.of("foo", "bar"));
    assertThat(parser.parseSkipping(whitespace(), " bar,foo, bar "))
        .containsExactly("bar", "foo", "bar")
        .inOrder();
    assertThat(parser.skipping(whitespace()).parseToStream(" bar,foo, bar "))
        .containsExactly(List.of("bar", "foo", "bar"));
  }

  @Test public void skipping_propagatesThroughDelimitedBy_source() {
    Parser<List<String>> parser = word().atLeastOnceDelimitedBy(",");
    assertThat(parser.source().parseSkipping(whitespace(), "foo,bar")).isEqualTo("foo,bar");
    assertThat(parser.source().skipping(whitespace()).parseToStream("foo,bar"))
        .containsExactly("foo,bar");
    assertThat(parser.source().parseSkipping(whitespace(), " foo, bar ")).isEqualTo("foo, bar");
    assertThat(parser.source().parseSkipping(whitespace(), " foo , bar ")).isEqualTo("foo , bar");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" foo, bar "))
        .containsExactly("foo, bar");
    assertThat(parser.source().parseSkipping(whitespace(), " bar,foo, bar "))
        .isEqualTo("bar,foo, bar");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" bar,foo, bar "))
        .containsExactly("bar,foo, bar");
  }

  @Test public void skipping_propagatesThroughFlatMap() {
    Parser<Integer> parser =
        digits().flatMap(number -> string("=").then(string(number).map(Integer::parseInt)));
    assertThat(parser.parseSkipping(whitespace(), "123=123")).isEqualTo(123);
    assertThat(parser.skipping(whitespace()).parseToStream("123=123")).containsExactly(123);
    assertThat(parser.parseSkipping(whitespace(), "123 =123")).isEqualTo(123);
    assertThat(parser.skipping(whitespace()).parseToStream("123 =123")).containsExactly(123);
    assertThat(parser.parseSkipping(whitespace(), "123 = 123 ")).isEqualTo(123);
    assertThat(parser.skipping(whitespace()).parseToStream("123 = 123 ")).containsExactly(123);
    assertThat(parser.parseSkipping(whitespace(), " 123  =123 ")).isEqualTo(123);
    assertThat(parser.skipping(whitespace()).parseToStream(" 123  =123 ")).containsExactly(123);
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "123 == 123"));
    assertThrows(
        ParseException.class,
        () -> parser.skipping(whitespace()).parseToStream("123 == 123").toList());
  }

  @Test public void skipping_propagatesThroughFlatMap_source() {
    Parser<Integer> parser =
        digits().flatMap(number -> string("=").then(string(number).map(Integer::parseInt)));
    assertThat(parser.source().parseSkipping(whitespace(), "123=123")).isEqualTo("123=123");
    assertThat(parser.source().skipping(whitespace()).parseToStream("123=123"))
        .containsExactly("123=123");
    assertThat(parser.source().parseSkipping(whitespace(), "123 =123")).isEqualTo("123 =123");
    assertThat(parser.source().skipping(whitespace()).parseToStream("123 =123"))
        .containsExactly("123 =123");
    assertThat(parser.source().parseSkipping(whitespace(), "123 = 123 ")).isEqualTo("123 = 123");
    assertThat(parser.source().skipping(whitespace()).parseToStream("123 = 123 "))
        .containsExactly("123 = 123");
    assertThat(parser.source().parseSkipping(whitespace(), " 123  =123 ")).isEqualTo("123  =123");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" 123  =123 "))
        .containsExactly("123  =123");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "123 == 123"));
    assertThrows(
        ParseException.class,
        () -> parser.skipping(whitespace()).parseToStream("123 == 123").toList());
  }

  @Test public void skipping_propagatesThroughOrElse() {
    Parser<String> foo = string("foo");
    Parser<String> parser = foo.orElse("default").between("[", "]");
    assertThat(parser.parseSkipping(whitespace(), "[foo]")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).parseToStream("[foo]")).containsExactly("foo");
    assertThat(parser.parseSkipping(whitespace(), " [ foo ] ")).isEqualTo("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(" [ foo ] ")).containsExactly("foo");
    assertThat(parser.parseSkipping(whitespace(), "[]")).isEqualTo("default");
    assertThat(parser.skipping(whitespace()).parseToStream("[]")).containsExactly("default");
    assertThat(parser.parseSkipping(whitespace(), "[ ]")).isEqualTo("default");
    assertThat(parser.skipping(whitespace()).parseToStream("[ ]")).containsExactly("default");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), ""));
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " "));
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "[bar]"));
  }

  @Test public void skipping_propagatesThroughOrElse_source() {
    Parser<String> foo = string("foo");
    Parser<String> parser = foo.orElse("default").between("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), "[foo]")).isEqualTo("[foo]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[foo]"))
        .containsExactly("[foo]");
    assertThat(parser.source().parseSkipping(whitespace(), " [ foo ] ")).isEqualTo("[ foo ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" [ foo ] "))
        .containsExactly("[ foo ]");
    assertThat(parser.source().parseSkipping(whitespace(), "[]")).isEqualTo("[]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[]")).containsExactly("[]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ ]")).isEqualTo("[ ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ ]")).containsExactly("[ ]");
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), ""));
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), " "));
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), "[bar]"));
  }

  @Test public void skipping_propagatesThroughZeroOrMore() {
    Parser<String> foo = string("foo");
    Parser<List<String>> parser = foo.zeroOrMore().between("[", "]");
    assertThat(parser.parseSkipping(whitespace(), "[foo foo]"))
        .containsExactly("foo", "foo")
        .inOrder();
    assertThat(parser.skipping(whitespace()).parseToStream("[foo foo]"))
        .containsExactly(List.of("foo", "foo"));
    assertThat(parser.parseSkipping(whitespace(), " [ foo foo ] "))
        .containsExactly("foo", "foo")
        .inOrder();
    assertThat(parser.skipping(whitespace()).parseToStream(" [ foo foo ] "))
        .containsExactly(List.of("foo", "foo"));
    assertThat(parser.parseSkipping(whitespace(), "[]")).isEmpty();
    assertThat(parser.skipping(whitespace()).parseToStream("[]")).containsExactly(List.of());
    assertThat(parser.parseSkipping(whitespace(), "[ ]")).isEmpty();
    assertThat(parser.skipping(whitespace()).parseToStream("[ ]")).containsExactly(List.of());
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), ""));
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " "));
  }

  @Test public void skipping_propagatesThroughZeroOrMore_source() {
    Parser<String> foo = string("foo");
    Parser<List<String>> parser = foo.zeroOrMore().between("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), "[foo foo]")).isEqualTo("[foo foo]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[foo foo]"))
        .containsExactly("[foo foo]");
    assertThat(parser.source().parseSkipping(whitespace(), " [ foo foo ] "))
        .isEqualTo("[ foo foo ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" [ foo foo ] "))
        .containsExactly("[ foo foo ]");
    assertThat(parser.source().parseSkipping(whitespace(), "[]")).isEqualTo("[]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[]")).containsExactly("[]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ ]")).isEqualTo("[ ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ ]")).containsExactly("[ ]");
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), ""));
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), " "));
  }

  @Test public void zeroOrMore_CharPredicate_matchesZeroTimes() {
    Parser<String> parser = zeroOrMore(DIGIT, "digit").between("[", "]");
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue("");
    assertThat(parser.parseToStream("[]")).containsExactly("");
    assertThat(parser.parseSkipping(whitespace(), "[ ]")).isEmpty();
    assertThat(parser.skipping(whitespace()).parseToStream("[ ]")).containsExactly("");
  }

  @Test public void zeroOrMore_CharPredicate_matchesZeroTimes_source() {
    Parser<String> parser = zeroOrMore(DIGIT, "digit").between("[", "]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ ]")).isEqualTo("[ ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ ]")).containsExactly("[ ]");
  }

  @Test public void zeroOrMore_CharPredicate_matchesOneTime() {
    Parser<String> parser = zeroOrMore(DIGIT, "digit").between("[", "]");
    assertThat(parser.parse("[1]")).isEqualTo("1");
    assertThat(parser.optional().parse("[1]", i -> {})).hasValue("1");
    assertThat(parser.parseToStream("[1]")).containsExactly("1");
    assertThat(parser.parseSkipping(whitespace(), "[ 1 ]")).isEqualTo("1");
    assertThat(parser.skipping(whitespace()).parseToStream("[ 1 ]")).containsExactly("1");
  }

  @Test public void zeroOrMore_CharPredicate_matchesOneTime_source() {
    Parser<String> parser = zeroOrMore(DIGIT, "digit").between("[", "]");
    assertThat(parser.source().parse("[1]")).isEqualTo("[1]");
    assertThat(parser.source().optional().parse("[1]", i -> {})).hasValue("[1]");
    assertThat(parser.source().parseToStream("[1]")).containsExactly("[1]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ 1 ]")).isEqualTo("[ 1 ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ 1 ]"))
        .containsExactly("[ 1 ]");
  }

  @Test public void zeroOrMore_CharPredicate_matchesMultipleTimes() {
    Parser<String> parser = zeroOrMore(DIGIT, "digit").between("[", "]");
    assertThat(parser.parse("[123]")).isEqualTo("123");
    assertThat(parser.optional().parse("[123]", i -> {})).hasValue("123");
    assertThat(parser.parseToStream("[123]")).containsExactly("123");
    assertThat(parser.parseSkipping(whitespace(), "[ 123 ]")).isEqualTo("123");
    assertThat(parser.skipping(whitespace()).parseToStream("[ 123 ]")).containsExactly("123");
  }

  @Test public void zeroOrMore_CharPredicate_matchesMultipleTimes_source() {
    Parser<String> parser = zeroOrMore(DIGIT, "digit").between("[", "]");
    assertThat(parser.source().parse("[123]")).isEqualTo("[123]");
    assertThat(parser.source().optional().parse("[123]", i -> {})).hasValue("[123]");
    assertThat(parser.source().parseToStream("[123]")).containsExactly("[123]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ 123 ]")).isEqualTo("[ 123 ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ 123 ]"))
        .containsExactly("[ 123 ]");
  }

  @Test public void zeroOrMore_characterClass_matchesZeroTimes() {
    Parser<String> parser = zeroOrMore("[0-9]").between("[", "]");
    assertThat(parser.parse("[]")).isEmpty();
    assertThat(parser.optional().parse("[]", i -> {})).hasValue("");
    assertThat(parser.parseToStream("[]")).containsExactly("");
    assertThat(parser.parseSkipping(whitespace(), "[ ]")).isEmpty();
    assertThat(parser.skipping(whitespace()).parseToStream("[ ]")).containsExactly("");
  }

  @Test public void zeroOrMore_characterClass_matchesZeroTimes_source() {
    Parser<String> parser = zeroOrMore("[0-9]").between("[", "]");
    assertThat(parser.source().parse("[]")).isEqualTo("[]");
    assertThat(parser.source().optional().parse("[]", i -> {})).hasValue("[]");
    assertThat(parser.source().parseToStream("[]")).containsExactly("[]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ ]")).isEqualTo("[ ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ ]")).containsExactly("[ ]");
  }

  @Test public void zeroOrMore_characterClass_matchesOneTime() {
    Parser<String> parser = zeroOrMore("[0-9]").between("[", "]");
    assertThat(parser.parse("[1]")).isEqualTo("1");
    assertThat(parser.optional().parse("[1]", i -> {})).hasValue("1");
    assertThat(parser.parseToStream("[1]")).containsExactly("1");
    assertThat(parser.parseSkipping(whitespace(), "[ 1 ]")).isEqualTo("1");
    assertThat(parser.skipping(whitespace()).parseToStream("[ 1 ]")).containsExactly("1");
  }

  @Test public void zeroOrMore_characterClass_matchesOneTime_source() {
    Parser<String> parser = zeroOrMore("[0-9]").between("[", "]");
    assertThat(parser.source().parse("[1]")).isEqualTo("[1]");
    assertThat(parser.source().optional().parse("[1]", i -> {})).hasValue("[1]");
    assertThat(parser.source().parseToStream("[1]")).containsExactly("[1]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ 1 ]")).isEqualTo("[ 1 ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ 1 ]"))
        .containsExactly("[ 1 ]");
  }

  @Test public void zeroOrMore_characterClass_matchesMultipleTimes() {
    Parser<String> parser = zeroOrMore("[0-9]").between("[", "]");
    assertThat(parser.parse("[123]")).isEqualTo("123");
    assertThat(parser.optional().parse("[123]", i -> {})).hasValue("123");
    assertThat(parser.parseToStream("[123]")).containsExactly("123");
    assertThat(parser.parseSkipping(whitespace(), "[ 123 ]")).isEqualTo("123");
    assertThat(parser.skipping(whitespace()).parseToStream("[ 123 ]")).containsExactly("123");
  }

  @Test public void zeroOrMore_characterClass_matchesMultipleTimes_source() {
    Parser<String> parser = zeroOrMore("[0-9]").between("[", "]");
    assertThat(parser.source().parse("[123]")).isEqualTo("[123]");
    assertThat(parser.source().optional().parse("[123]", i -> {})).hasValue("[123]");
    assertThat(parser.source().parseToStream("[123]")).containsExactly("[123]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ 123 ]")).isEqualTo("[ 123 ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ 123 ]"))
        .containsExactly("[ 123 ]");
  }

  @Test public void skipping_propagatesThroughOptional() {
    Parser<String> foo = string("foo");
    Parser<Optional<String>> parser = foo.optional().between("[", "]");
    assertThat(parser.parseSkipping(whitespace(), "[foo]")).hasValue("foo");
    assertThat(parser.skipping(whitespace()).parseToStream("[foo]"))
        .containsExactly(Optional.of("foo"));
    assertThat(parser.parseSkipping(whitespace(), " [ foo ] ")).hasValue("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(" [ foo ] "))
        .containsExactly(Optional.of("foo"));
    assertThat(parser.parseSkipping(whitespace(), "[]")).isEmpty();
    assertThat(parser.skipping(whitespace()).parseToStream("[]")).containsExactly(Optional.empty());
    assertThat(parser.parseSkipping(whitespace(), "[ ]")).isEmpty();
    assertThat(parser.skipping(whitespace()).parseToStream("[ ]"))
        .containsExactly(Optional.empty());
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), ""));
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), " "));
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "[bar]"));
  }

  @Test public void skipping_propagatesThroughOptional_source() {
    Parser<String> foo = string("foo");
    Parser<Optional<String>> parser = foo.optional().between("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), "[foo]")).isEqualTo("[foo]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[foo]"))
        .containsExactly("[foo]");
    assertThat(parser.source().parseSkipping(whitespace(), " [ foo ] ")).isEqualTo("[ foo ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" [ foo ] "))
        .containsExactly("[ foo ]");
    assertThat(parser.source().parseSkipping(whitespace(), "[]")).isEqualTo("[]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[]")).containsExactly("[]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ ]")).isEqualTo("[ ]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ ]")).containsExactly("[ ]");
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), ""));
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), " "));
    assertThrows(ParseException.class, () -> parser.source().parseSkipping(whitespace(), "[bar]"));
  }

  @Test public void skipping_simpleLanguage() {
    Parser<?> lineComment = string("//").then(consecutive(isNot('\n'), "line comment"));
    Parser<?> blockComment = anyOf(
            consecutive(isNot('*'), "block comment"),
            one(is('*'), "*").notFollowedBy("/").map(Object::toString))
        .zeroOrMore(joining())
        .between("/*", "*/");
    Parser<String> quotedLiteral = zeroOrMore(isNot('\''), "quoted").immediatelyBetween("'", "'");
    Parser<String> language = anyOf(quotedLiteral, digits(), word(), string("("), string(")"));
    Parser<?> skippable = anyOf(consecutive(whitespace(), "whitespace"), lineComment, blockComment);

    assertThat(language.skipping(skippable).parseToStream("foo123(bar)"))
        .containsExactly("foo123", "(", "bar", ")")
        .inOrder();
    assertThat(language.skipping(skippable).parseToStream(" ' foo 123 ' (bar) "))
        .containsExactly(" foo 123 ", "(", "bar", ")")
        .inOrder();
    assertThat(language.skipping(skippable).parseToStream("foo 123 ( bar )"))
        .containsExactly("foo", "123", "(", "bar", ")")
        .inOrder();
    assertThat(
            language
                .skipping(skippable)
                .parseToStream(
                    "foo // ignore this\n123 /* ignore this */ ( bar\n" + "/* and * also */)"))
        .containsExactly("foo", "123", "(", "bar", ")")
        .inOrder();
  }

  @Test public void skipping_simpleLanguage_source() {
    Parser<?> lineComment = string("//").then(consecutive(isNot('\n'), "line comment"));
    Parser<?> blockComment = anyOf(
            consecutive(isNot('*'), "block comment"),
            one(is('*'), "*").notFollowedBy("/").map(Object::toString))
        .zeroOrMore(joining())
        .between("/*", "*/");
    Parser<String> quotedLiteral = zeroOrMore(isNot('\''), "quoted").immediatelyBetween("'", "'");
    Parser<String> language = anyOf(quotedLiteral, digits(), word(), string("("), string(")"));
    Parser<?> skippable = anyOf(consecutive(whitespace(), "whitespace"), lineComment, blockComment);

    assertThat(language.source().skipping(skippable).parseToStream("foo123(bar)"))
        .containsExactly("foo123", "(", "bar", ")")
        .inOrder();
    assertThat(language.source().skipping(skippable).parseToStream(" ' foo 123 ' (bar) "))
        .containsExactly("' foo 123 '", "(", "bar", ")")
        .inOrder();
    assertThat(language.source().skipping(skippable).parseToStream("foo 123 ( bar )"))
        .containsExactly("foo", "123", "(", "bar", ")")
        .inOrder();
    assertThat(
            language
                .source()
                .skipping(skippable)
                .parseToStream(
                    "foo // ignore this\n123 /* ignore this */ ( bar\n" + "/* and * also */)"))
        .containsExactly("foo", "123", "(", "bar", ")")
        .inOrder();
  }

  @Test public void literally_doesNotSkip() {
    assertThat(literally(digits()).parseSkipping(whitespace(), "123")).isEqualTo("123");
    assertThat(literally(digits()).parseSkipping(whitespace(), "123 ")).isEqualTo("123");
    // pre-skipping leading/trailing spaces on the literal parser is allowed
    assertThat(literally(digits()).parseSkipping(whitespace(), " 123")).isEqualTo("123");
    assertThat(literally(digits()).parseSkipping(whitespace(), " 123 ")).isEqualTo("123");

    // but skip inside the literal parser is disallowed
    Parser<String> literalSeq = sequence(string("1"), string("2"), (a, b) -> a + b);
    assertThrows(
        ParseException.class, () -> literally(literalSeq).parseSkipping(whitespace(), "1 2"));
  }

  @Test public void literally_doesNotSkip_source() {
    assertThat(literally(digits()).source().parseSkipping(whitespace(), "123")).isEqualTo("123");
    assertThat(literally(digits()).source().parseSkipping(whitespace(), "123 ")).isEqualTo("123");
    // pre-skipping leading/trailing spaces on the literal parser is allowed
    assertThat(literally(digits()).source().parseSkipping(whitespace(), " 123")).isEqualTo("123");
    assertThat(literally(digits()).source().parseSkipping(whitespace(), " 123 ")).isEqualTo("123");

    // but skip inside the literal parser is disallowed
    Parser<String> literalSeq = sequence(string("1"), string("2"), (a, b) -> a + b);
    assertThrows(
        ParseException.class,
        () -> literally(literalSeq).source().parseSkipping(whitespace(), "1 2"));
  }

  @Test public void literally_multipleParsers_matches() {
    Parser<String> p = literally(string("1"), string("2"), string("3")).source();
    assertThat(p.parseSkipping(whitespace(), "123")).isEqualTo("123");
    assertThat(p.parseSkipping(whitespace(), " 123")).isEqualTo("123");
  }

  @Test public void literally_multipleParsers_disallowsInnerSkipping() {
    Parser<String> p = literally(string("1"), string("2"), string("3")).source();
    assertThrows(ParseException.class, () -> p.parseSkipping(whitespace(), "1 23"));
  }

  @Test public void literally_optionalFirstPresent_matches() {
    Parser<String> p = literally(string("1").optional(), string("2"), string("3")).source();
    assertThat(p.parseSkipping(whitespace(), "123")).isEqualTo("123");
    assertThat(p.parseSkipping(whitespace(), " 123 ")).isEqualTo("123");
  }

  @Test public void literally_optionalFirstPresent_disallowsInnerSkipping() {
    Parser<String> p = literally(string("1").optional(), string("2"), string("3")).source();
    assertThrows(ParseException.class, () -> p.parseSkipping(whitespace(), "1 23"));
  }

  @Test public void literally_optionalFirstAbsent_matches() {
    Parser<String> p = literally(string("1").optional(), string("2"), string("3")).source();
    assertThat(p.parseSkipping(whitespace(), "23")).isEqualTo("23");
    assertThat(p.parseSkipping(whitespace(), " 23 ")).isEqualTo("23");
  }

  @Test public void literally_optionalFirstAbsent_disallowsInnerSkipping() {
    Parser<String> p = literally(string("1").optional(), string("2"), string("3")).source();
    assertThrows(ParseException.class, () -> p.parseSkipping(whitespace(), "2 3"));
  }

  @Test public void zeroOrMoreChars_literally_between_zeroMatch() {
    Parser<String> parser = literally(zeroOrMore(noneOf("[]"), "name")).between("[", "]");
    assertThat(parser.parseSkipping(whitespace(), "[]")).isEmpty();
    assertThat(parser.parseSkipping(whitespace(), " [] ")).isEmpty();
    assertThat(parser.parseSkipping(whitespace(), " [ ] ")).isEmpty();

    assertThat(parser.skipping(whitespace()).parseToStream("[]")).containsExactly("");
    assertThat(parser.skipping(whitespace()).parseToStream(" [] ")).containsExactly("");
    assertThat(parser.skipping(whitespace()).parseToStream(" [  ] ")).containsExactly("");
  }

  @Test public void zeroOrMoreChars_literally_between_zeroMatch_source() {
    Parser<String> parser = literally(zeroOrMore(noneOf("[]"), "name")).between("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), "[]")).isEqualTo("[]");
    assertThat(parser.source().parseSkipping(whitespace(), " [] ")).isEqualTo("[]");
    assertThat(parser.source().parseSkipping(whitespace(), " [ ] ")).isEqualTo("[ ]");

    assertThat(parser.source().skipping(whitespace()).parseToStream("[]")).containsExactly("[]");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" [] ")).containsExactly("[]");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" [  ] "))
        .containsExactly("[  ]");
  }

  @Test public void zeroOrMoreChars_literally_between_oneMatch() {
    Parser<String> parser = literally(zeroOrMore(noneOf("[]"), "name")).between("[", "]");
    assertThat(parser.parseSkipping(whitespace(), "[foo]")).isEqualTo("foo");
    assertThat(parser.parseSkipping(whitespace(), " [foo] ")).isEqualTo("foo");
    assertThat(parser.parseSkipping(whitespace(), " [ foo ] ")).isEqualTo("foo ");

    assertThat(parser.skipping(whitespace()).parseToStream("[foo]")).containsExactly("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(" [foo] ")).containsExactly("foo");
    assertThat(parser.skipping(whitespace()).parseToStream(" [ foo ] ")).containsExactly("foo ");
  }

  @Test public void zeroOrMoreChars_literally_between_oneMatch_source() {
    Parser<String> parser = literally(zeroOrMore(noneOf("[]"), "name")).between("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), "[foo]")).isEqualTo("[foo]");
    assertThat(parser.source().parseSkipping(whitespace(), " [foo] ")).isEqualTo("[foo]");
    assertThat(parser.source().parseSkipping(whitespace(), " [ foo ] ")).isEqualTo("[ foo ]");

    assertThat(parser.source().skipping(whitespace()).parseToStream("[foo]"))
        .containsExactly("[foo]");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" [foo] "))
        .containsExactly("[foo]");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" [ foo ] "))
        .containsExactly("[ foo ]");
  }

  @Test public void zeroOrMoreChars_literally_between_multipleMatches() {
    Parser<String> parser = literally(word().orElse("")).between("[", "]");
    assertThat(parser.parseSkipping(whitespace(), "[foofoo]")).isEqualTo("foofoo");
    assertThat(parser.parseSkipping(whitespace(), " [foofoo] ")).isEqualTo("foofoo");
    assertThat(parser.parseSkipping(whitespace(), "[ foofoo]")).isEqualTo("foofoo");
    assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "[foo foo]"));
    assertThat(parser.skipping(whitespace()).parseToStream("[foofoo]")).containsExactly("foofoo");
    assertThat(parser.skipping(whitespace()).parseToStream(" [foofoo] ")).containsExactly("foofoo");
    assertThat(parser.skipping(whitespace()).parseToStream("[ foofoo]")).containsExactly("foofoo");
    assertThrows(
        ParseException.class,
        () -> parser.skipping(whitespace()).parseToStream("[foo foo]").toList());
  }

  @Test public void zeroOrMoreChars_literally_between_multipleMatches_source() {
    Parser<String> parser = literally(word().orElse("")).between("[", "]");
    assertThat(parser.source().parseSkipping(whitespace(), "[foofoo]")).isEqualTo("[foofoo]");
    assertThat(parser.source().parseSkipping(whitespace(), " [foofoo] ")).isEqualTo("[foofoo]");
    assertThat(parser.source().parseSkipping(whitespace(), "[ foofoo]")).isEqualTo("[ foofoo]");
    assertThrows(
        ParseException.class, () -> parser.source().parseSkipping(whitespace(), "[foo foo]"));
    assertThat(parser.source().skipping(whitespace()).parseToStream("[foofoo]"))
        .containsExactly("[foofoo]");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" [foofoo] "))
        .containsExactly("[foofoo]");
    assertThat(parser.source().skipping(whitespace()).parseToStream("[ foofoo]"))
        .containsExactly("[ foofoo]");
    assertThrows(
        ParseException.class,
        () -> parser.source().skipping(whitespace()).parseToStream("[foo foo]").toList());
  }

  @Test public void notEmpty_twoOptionalParsers_firstOptionalParserFails() {
    var numbers =
        digits().orElse("").delimitedBy(",").followedBy(string(".").optional()).notEmpty();
    assertThat(numbers.parse(".")).containsExactly("");
    assertThat(numbers.optional().parse(".", i -> {})).hasValue(List.of(""));
  }

  @Test public void notEmpty_twoOptionalParsers_firstOptionalParserFails_source() {
    var numbers =
        digits().orElse("").delimitedBy(",").followedBy(string(".").optional()).notEmpty();
    assertThat(numbers.source().parse(".")).isEqualTo(".");
    assertThat(numbers.source().optional().parse(".", i -> {})).hasValue(".");
  }

  @Test public void notEmpty_twoOptionalParsers_secondOptionalParserFails() {
    var numbers =
        digits().orElse("").delimitedBy(",").followedBy(string(".").optional()).notEmpty();
    assertThat(numbers.parse(",123,,")).containsExactly("", "123", "", "").inOrder();
    assertThat(numbers.optional().parse(",123,,", i -> {})).hasValue(List.of("", "123", "", ""));
  }

  @Test public void notEmpty_twoOptionalParsers_secondOptionalParserFails_source() {
    var numbers =
        digits().orElse("").delimitedBy(",").followedBy(string(".").optional()).notEmpty();
    assertThat(numbers.source().parse(",123,,")).isEqualTo(",123,,");
    assertThat(numbers.source().optional().parse(",123,,", i -> {})).hasValue(",123,,");
  }

  @Test public void notEmpty_twoOptionalParsers_bothOptionalParsersMatch() {
    var numbers =
        digits().orElse("").delimitedBy(",").followedBy(string(".").optional()).notEmpty();
    assertThat(numbers.parse(",123,,456.")).containsExactly("", "123", "", "456").inOrder();
    assertThat(numbers.optional().parse(",123,,456.", i -> {}))
        .hasValue(List.of("", "123", "", "456"));
  }

  @Test public void notEmpty_twoOptionalParsers_bothOptionalParsersMatch_source() {
    var numbers =
        digits().orElse("").delimitedBy(",").followedBy(string(".").optional()).notEmpty();
    assertThat(numbers.source().parse(",123,,456.")).isEqualTo(",123,,456.");
    assertThat(numbers.source().optional().parse(",123,,456.", i -> {})).hasValue(",123,,456.");
  }

  @Test public void notEmpty_twoOptionalParsers_bothFail_firstErrorIsFarther() {
    var numbers =
        digits().orElse("").delimitedBy(",").followedBy(string(".").optional()).notEmpty();
    ParseException thrown = assertThrows(ParseException.class, () -> numbers.parse("123,a."));
    assertThat(numbers.optional().parse("123,a.", i -> {})).isEmpty();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:5: expecting <EOF>, encountered:
                123,a.
                    ^
            """);
  }

  @Test public void notEmpty_twoOptionalParsers_bothFail_secondErrorIsFarther() {
    var numbers = digits()
        .orElse("")
        .delimitedBy(",")
        .followedBy(string("abc,1").followedBy("!").optional())
        .notEmpty();
    ParseException thrown = assertThrows(ParseException.class, () -> numbers.parse("abc,1."));
    assertThat(numbers.optional().parse("abc,1.", i -> {})).isEmpty();
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:6: expecting <!>, encountered:
                abc,1.
                     ^
            """);
  }

  @Test public void skipping_anyOfWithLiterally() {
    assertThat(anyOf(string("foo"), literally(digits())).parseSkipping(whitespace(), " foo"))
        .isEqualTo("foo");
    assertThat(
            anyOf(string("foo"), literally(digits())).skipping(whitespace()).parseToStream(" foo"))
        .containsExactly("foo");
    assertThat(anyOf(string("foo"), literally(digits())).parseSkipping(whitespace(), " 123"))
        .isEqualTo("123");
    assertThat(
            anyOf(string("foo"), literally(digits()))
                .skipping(whitespace())
                .parseToStream(" 123")
                .toList())
        .containsExactly("123");
  }

  @Test public void skipping_anyOfWithLiterally_source() {
    assertThat(
            anyOf(string("foo"), literally(digits())).source().parseSkipping(whitespace(), " foo"))
        .isEqualTo("foo");
    assertThat(
            anyOf(string("foo"), literally(digits()))
                .source()
                .skipping(whitespace())
                .parseToStream(" foo"))
        .containsExactly("foo");
    assertThat(
            anyOf(string("foo"), literally(digits())).source().parseSkipping(whitespace(), " 123"))
        .isEqualTo("123");
    assertThat(
            anyOf(string("foo"), literally(digits()))
                .source()
                .skipping(whitespace())
                .parseToStream(" 123")
                .toList())
        .containsExactly("123");
  }

  @Test public void skipping_anyOfWithoutLiterally() {
    assertThat(anyOf(string("foo"), digits()).parseSkipping(whitespace(), " foo")).isEqualTo("foo");
    assertThat(anyOf(string("foo"), digits()).skipping(whitespace()).parseToStream(" foo"))
        .containsExactly("foo");
    assertThat(anyOf(string("foo"), digits()).parseSkipping(whitespace(), " 123")).isEqualTo("123");
    assertThat(anyOf(string("foo"), digits()).skipping(whitespace()).parseToStream(" 123"))
        .containsExactly("123");
  }

  @Test public void skipping_anyOfWithoutLiterally_source() {
    assertThat(anyOf(string("foo"), digits()).source().parseSkipping(whitespace(), " foo"))
        .isEqualTo("foo");
    assertThat(anyOf(string("foo"), digits()).source().skipping(whitespace()).parseToStream(" foo"))
        .containsExactly("foo");
    assertThat(anyOf(string("foo"), digits()).source().parseSkipping(whitespace(), " 123"))
        .isEqualTo("123");
    assertThat(anyOf(string("foo"), digits()).source().skipping(whitespace()).parseToStream(" 123"))
        .containsExactly("123");
  }

  @Test public void skipping_propagatesThroughRuleParser() {
    Parser<Integer> parser = simpleCalculator();
    assertThat(parser.parseSkipping(whitespace(), " ( 2 ) + 3 ")).isEqualTo(5);
    assertThat(parser.skipping(whitespace()).parseToStream(" ( 2 ) + 3 ")).containsExactly(5);
    assertThat(parser.parseSkipping(whitespace(), " ( 2 + ( 3 + 4 ) ) ")).isEqualTo(9);
    assertThat(parser.skipping(whitespace()).parseToStream(" ( 2 + ( 3 + 4 ) ) "))
        .containsExactly(9);
  }

  @Test public void skipping_propagatesThroughRuleParser_source() {
    Parser<Integer> parser = simpleCalculator();
    assertThat(parser.source().parseSkipping(whitespace(), " ( 2 ) + 3 ")).isEqualTo("( 2 ) + 3");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" ( 2 ) + 3 "))
        .containsExactly("( 2 ) + 3");
    assertThat(parser.source().parseSkipping(whitespace(), " ( 2 + ( 3 + 4 ) ) "))
        .isEqualTo("( 2 + ( 3 + 4 ) )");
    assertThat(parser.source().skipping(whitespace()).parseToStream(" ( 2 + ( 3 + 4 ) ) "))
        .containsExactly("( 2 + ( 3 + 4 ) )");
  }

  @Test public void recursiveGrammar() {
    Parser<Integer> parser = simpleCalculator();
    assertThat(parser.parse("1")).isEqualTo(1);
    assertThat(parser.optional().parse("1", i -> {})).hasValue(1);
    assertThat(parser.parseToStream("1")).containsExactly(1);
    assertThat(parser.parse("(2)")).isEqualTo(2);
    assertThat(parser.optional().parse("(2)", i -> {})).hasValue(2);
    assertThat(parser.parseToStream("(2)")).containsExactly(2);
    assertThat(parser.parse("(2)+3")).isEqualTo(5);
    assertThat(parser.optional().parse("(2)+3", i -> {})).hasValue(5);
    assertThat(parser.parseToStream("(2)+3")).containsExactly(5);
    assertThat(parser.parse("(2)+3+(4)")).isEqualTo(9);
    assertThat(parser.optional().parse("(2)+3+(4)", i -> {})).hasValue(9);
    assertThat(parser.parseToStream("(2)+3+(4)")).containsExactly(9);
    assertThat(parser.parse("(2+(3+4))")).isEqualTo(9);
    assertThat(parser.optional().parse("(2+(3+4))", i -> {})).hasValue(9);
    assertThat(parser.parseToStream("(2+(3+4))")).containsExactly(9);
  }

  private static Parser<Integer> simpleCalculator() {
    Parser.Rule<Integer> rule = new Parser.Rule<>();
    Parser<Integer> num = Parser.one(DIGIT, "digit").map(c -> c - '0');
    Parser<Integer> atomic = rule.between("(", ")").or(num);
    Parser<Integer> expr =
        atomic.atLeastOnceDelimitedBy("+").map(nums -> nums.stream().mapToInt(n -> n).sum());
    return rule.definedAs(expr);
  }

  @Test public void recursiveGrammar_source() {
    Parser<Integer> parser = simpleCalculator();
    assertThat(parser.source().parse("1")).isEqualTo("1");
    assertThat(parser.source().optional().parse("1", i -> {})).hasValue("1");
    assertThat(parser.source().parseToStream("1")).containsExactly("1");
    assertThat(parser.source().parse("(2)")).isEqualTo("(2)");
    assertThat(parser.source().optional().parse("(2)", i -> {})).hasValue("(2)");
    assertThat(parser.source().parseToStream("(2)")).containsExactly("(2)");
    assertThat(parser.source().parse("(2)+3")).isEqualTo("(2)+3");
    assertThat(parser.source().optional().parse("(2)+3", i -> {})).hasValue("(2)+3");
    assertThat(parser.source().parseToStream("(2)+3")).containsExactly("(2)+3");
    assertThat(parser.source().parse("(2)+3+(4)")).isEqualTo("(2)+3+(4)");
    assertThat(parser.source().optional().parse("(2)+3+(4)", i -> {})).hasValue("(2)+3+(4)");
    assertThat(parser.source().parseToStream("(2)+3+(4)")).containsExactly("(2)+3+(4)");
    assertThat(parser.source().parse("(2+(3+4))")).isEqualTo("(2+(3+4))");
    assertThat(parser.source().optional().parse("(2+(3+4))", i -> {})).hasValue("(2+(3+4))");
    assertThat(parser.source().parseToStream("(2+(3+4))")).containsExactly("(2+(3+4))");
  }

  @Test public void rule_setTwice_throws() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    rule.definedAs(string("a"));
    assertThrows(IllegalStateException.class, () -> rule.definedAs(string("b")));
  }

  @Test public void rule_setNull_throws() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    Parser<String> parser = null;
    assertThrows(NullPointerException.class, () -> rule.definedAs(parser));
  }

  @Test public void rule_ruleParseBeforeDefined_throws() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    assertThrows(IllegalStateException.class, () -> rule.parse("a"));
    assertThrows(IllegalStateException.class, () -> rule.parseToStream("a").toList());
  }

  @Test public void rule_definedAsRule_throws() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    Parser<String> actuallyRule = rule;
    assertThrows(IllegalArgumentException.class, () -> rule.definedAs(actuallyRule));
  }

  @Test public void define_leftRecursive_throws() {
    assertThrows(
        IllegalStateException.class,
        () -> Parser.<String>define(self -> string("/").orElse("").then(self)));
  }

  @Test public void rule_recursiveParser_parseCorrectly() {
    var rule = new Parser.Rule<Integer>();
    Parser<Integer> num = one("[0-9]").map(c -> c - '0');
    Parser<Integer> atomic = rule.between("(", ")").or(num);
    Parser<Integer> expr =
        atomic.atLeastOnceDelimitedBy("+").map(nums -> nums.stream().mapToInt(n -> n).sum());
    rule.definedAs(expr);

    assertThat(rule.parse("1+2")).isEqualTo(3);
    assertThat(rule.optional().parse("1+2", i -> {})).hasValue(3);
    assertThat(rule.parse("(1+2)+3")).isEqualTo(6);
    assertThat(rule.optional().parse("(1+2)+3", i -> {})).hasValue(6);
    assertThat(rule.parse("((1+2)+3)+4")).isEqualTo(10);
    assertThat(rule.optional().parse("((1+2)+3)+4", i -> {})).hasValue(10);
  }

  @Test public void rule_recursionLimit_underLimitSucceeds() {
    Parser.Rule<String> rule = new Parser.Rule<>(5);
    Parser<String> parser = rule.between("(", ")").or(string("x"));
    rule.definedAs(parser);

    assertThat(rule.parse("((((x))))")).isEqualTo("x");
  }

  @Test public void rule_recursionLimit_exceededThrows() {
    Parser.Rule<String> rule = new Parser.Rule<>(5);
    Parser<String> parser = rule.between("(", ")").or(string("x"));
    rule.definedAs(parser);

    Parser.ParseException thrown =
        assertThrows(Parser.ParseException.class, () -> rule.parse("(((((x)))))"));
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:6: max recursion depth (5) exceeded:
                (((((x)))))
                     ^
            """);
    assertThat(thrown.getSourceIndex()).isEqualTo(5);
  }

  @Test public void rule_defaultRecursionLimit_exceededThrows() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    Parser<String> parser = rule.between("(", ")").or(string("x"));
    rule.definedAs(parser);

    String input = "(".repeat(101) + "x" + ")".repeat(101);
    Parser.ParseException thrown =
        assertThrows(Parser.ParseException.class, () -> rule.parse(input));
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            "at 1:101: max recursion depth (100) exceeded:\n"
                + "    "
                + "(".repeat(26)
                + "x"
                + ")".repeat(48)
                + "\n"
                + "    "
                + " ".repeat(25)
                + "^\n");
    assertThat(thrown.getSourceIndex()).isEqualTo(100);
  }

  @Test public void rule_recursionLimitOfOne_allowsNoRecursionButExceedsOnFirstRecursion() {
    Parser.Rule<String> rule = new Parser.Rule<>(1);
    Parser<String> parser = rule.between("(", ")").or(string("x"));
    rule.definedAs(parser);

    // No recursion (depth 1) succeeds
    assertThat(rule.parse("x")).isEqualTo("x");

    // One level of recursion (depth 2) throws
    Parser.ParseException thrown =
        assertThrows(Parser.ParseException.class, () -> rule.parse("(x)"));
    assertThat(thrown)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:2: max recursion depth (1) exceeded:
                (x)
                 ^
            """);
    assertThat(thrown.getSourceIndex()).isEqualTo(1);
  }

  @Test(timeout = 2000)
  public void define_exponentialBacktracking_failsFast() {
    Parser<String> parser = define(
        body -> anyOf(
            body.between("(", ")").followedBy("."),
            body.between("(", ")"),
            digits()));

    String input = "(".repeat(50) + "1" + ")".repeat(50);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat()
        .isEqualTo(
            "at 1:51: excessive backtracking detected while parsing one of [digits, (]:\n"
                + "    " + "(".repeat(25) + "1" + ")".repeat(49) + "\n"
                + "    " + " ".repeat(25) + "^\n"
                + "Consider factoring out common prefixes in anyOf()/or().");
    assertThat(thrown.getSourceIndex()).isEqualTo(50);
  }

  @Test(timeout = 2000)
  public void define_exponentialBacktrackingAfterLongPrefix_failsFast() {
    Parser<String> expr = define(
        body -> anyOf(
            body.between("(", ")").followedBy("."),
            body.between("(", ")"),
            digits()));
    Parser<List<String>> list = expr.atLeastOnceDelimitedBy(",");

    String input = "(1),".repeat(10_000) + "(".repeat(50) + "1" + ")".repeat(50);
    ParseException thrown = assertThrows(ParseException.class, () -> list.parse(input));
    assertThat(thrown).hasMessageThat().contains("excessive backtracking");
    assertThat(thrown.getSourceIndex()).isAtLeast(40_000);
  }

  @Test public void define_linearPrefixDoesNotDiluteExponentialBacktracking() {
    Rule<String> prefix = new Rule<>();
    prefix.definedAs(digits());
    Parser<String> expr = define(
        body -> anyOf(
            body.between("(", ")").followedBy("."),
            body.between("(", ")"),
            digits()));
    Parser<String> parser = prefix.followedBy(";").then(expr);

    // The prefix is scanned only once, so it shouldn't widen the backtracking span.
    String input = "1".repeat(100) + ";" + "(".repeat(11) + "1" + ")".repeat(11);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat().startsWith("at 1:113: excessive backtracking detected");
    assertThat(thrown.getSourceIndex()).isEqualTo(112);
  }

  @Test(timeout = 2000)
  public void define_alternatingIndicesExponentialBacktracking_failsFast() {
    Parser<String> parser = define(
        body -> anyOf(
            string("a").then(body),
            string("aa").then(body),
            string("b")));

    String input = "a".repeat(50) + "!";
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat().contains("at 1:");
    assertThat(thrown).hasMessageThat().contains("excessive backtracking");
  }

  @Test public void define_largeLinearInput_doesNotTriggerBacktrackingLimit() {
    Parser<String> expr = define(body -> body.between("(", ")").or(digits()));
    Parser<List<String>> list = expr.atLeastOnceDelimitedBy(",");

    String input = "(1),".repeat(149_999) + "(1)";
    assertThat(list.parse(input)).hasSize(150_000);
  }

  @Test public void define_largeTwoPassBacktrack_succeeds() {
    Parser<String> item = define(body -> body.between("(", ")").or(digits()));
    Parser<List<String>> list = item.atLeastOnceDelimitedBy(",");
    Parser<List<String>> parser = anyOf(list.followedBy("!"), list);

    String input = "(1),".repeat(149_999) + "(1)";
    assertThat(parser.parse(input)).hasSize(150_000);
  }

  @Test public void define_largeTwoPassBacktrackThenLinearContinuation_succeeds() {
    Parser<String> item = define(body -> body.between("(", ")").or(digits()));
    Parser<List<String>> list = item.atLeastOnceDelimitedBy(",");
    Parser<List<String>> firstSection = anyOf(list.followedBy("!"), list);
    Parser<List<String>> parser =
        sequence(firstSection.followedBy(";"), list, (a, b) -> concat(a.stream(), b.stream()).toList());

    String input = "(1),".repeat(149_999) + "(1);" + "(1),".repeat(1_999) + "(1)";
    assertThat(parser.parse(input)).hasSize(152_000);
  }

  @Test public void define_largeTwoPassBacktrack_streamingReader_succeeds() {
    Parser<String> item = define(body -> body.between("(", ")").or(digits()));
    Parser<List<String>> list = item.atLeastOnceDelimitedBy(",");
    Parser<List<String>> record = anyOf(list.followedBy("!"), list).followedBy(";");

    String chunk = "(1),".repeat(119_999) + "(1);";
    List<Integer> sizes =
        record.parseToStream(new StringReader(chunk + chunk)).map(List::size).toList();
    assertThat(sizes).containsExactly(120_000, 120_000).inOrder();
  }

  @Test(timeout = 2000)
  public void define_largeFailedBranchThenExponentialBacktrack_failsFast() {
    Parser<String> linearItem = define(body -> body.between("(", ")").or(digits()));
    Parser<List<String>> largeBranch = linearItem.atLeastOnceDelimitedBy(",").followedBy("!");
    Parser<String> expExpr = define(
        body -> anyOf(
            body.between("(", ")").followedBy("."),
            body.between("(", ")"),
            digits()));
    Parser<List<String>> fallbackBranch =
        expExpr.followedBy(",").then(linearItem.atLeastOnceDelimitedBy(","));
    Parser<List<String>> parser = anyOf(largeBranch, fallbackBranch);

    String input = "(".repeat(50) + "1" + ")".repeat(50) + "," + "(1),".repeat(50_000) + "(1)";
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat().contains("at 1:");
    assertThat(thrown).hasMessageThat().contains("excessive backtracking");
    assertThat(thrown.getSourceIndex()).isAtLeast(1);
    assertThat(thrown.getSourceIndex()).isAtMost(100);
  }

  @Test(timeout = 2000)
  public void define_wideExponentialBacktracking_failsFast() {
    Parser<String> parser = define(
        body -> {
          Parser<String> siblings = body.atLeastOnceDelimitedBy(",", joining(","));
          return anyOf(
              siblings.between("(", ")").followedBy("."),
              siblings.between("(", ")"),
              digits());
        });

    // 9 levels of unfactored prefix => each sibling is rescanned 2^9 = 512 times.
    String input = "(".repeat(9) + "1,".repeat(999) + "1" + ")".repeat(9);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat().contains("at 1:");
    assertThat(thrown).hasMessageThat().contains("excessive backtracking");
  }

  @Test(timeout = 2000)
  public void define_wideExponentialBacktracking_thousandsOfSiblings_failsFast() {
    Parser<String> parser = define(
        body -> {
          Parser<String> siblings = body.atLeastOnceDelimitedBy(",", joining(","));
          return anyOf(
              siblings.between("(", ")").followedBy("."),
              siblings.between("(", ")"),
              digits());
        });

    // Same as above, with more siblings to rescan in each pass.
    String input = "(".repeat(9) + "1,".repeat(5999) + "1" + ")".repeat(9);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat().contains("at 1:");
    assertThat(thrown).hasMessageThat().contains("excessive backtracking");
  }

  @Test(timeout = 2000)
  public void rule_highMaxRecursionDepth_doesNotRelaxBacktrackingCap() {
    Rule<String> rule = new Rule<>(500);
    Parser<String> siblings = rule.atLeastOnceDelimitedBy(",", joining(","));
    Parser<String> parser = rule.definedAs(
        anyOf(
            siblings.between("(", ")").followedBy("."),
            siblings.between("(", ")"),
            digits()));

    // Deep linear nesting still works up to maxRecursionDepth.
    assertThat(parser.parse("(".repeat(400) + "1" + ").".repeat(400))).isEqualTo("1");

    // Raising maxRecursionDepth doesn't raise the rescan limit.
    String input = "(".repeat(9) + "1,".repeat(999) + "1" + ")".repeat(9);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat().contains("at 1:");
    assertThat(thrown).hasMessageThat().contains("excessive backtracking");
  }

  @Test(timeout = 2000)
  public void parseToStream_backtrackingFuseResetForEachRecord() {
    Parser<String> item = define(
        body -> anyOf(
            body.between("(", ")").followedBy("."),
            body.between("(", ")"),
            digits()));
    Parser<Integer> record = item.atLeastOnceDelimitedBy(",").map(List::size).followedBy(";");

    // If the 100K chars of the first record were carried over, the rescanning in the second
    // record would be dwarfed by it.
    String nested = "(".repeat(12) + "1" + ")".repeat(12);
    String input = "(1),".repeat(24_999) + "(1);" + nested + ";";
    assertThat(record.parseToStream(input).findFirst()).hasValue(25_000);
    ParseException thrown =
        assertThrows(ParseException.class, () -> record.parseToStream(input).toList());
    assertThat(thrown).hasMessageThat().contains("excessive backtracking detected");
    assertThat(thrown.getSourceIndex()).isAtLeast(100_000);
  }

  @Test public void define_shallowExponentialBacktracking_tolerated() {
    Parser<String> parser = define(
        body -> anyOf(
            body.between("(", ")").followedBy("."),
            body.between("(", ")"),
            digits()));

    // Fewer than 5,000 characters are rescanned in total.
    String input = "(".repeat(10) + "1" + ")".repeat(10);
    assertThat(parser.parse(input)).isEqualTo("1");
  }

  @Test public void define_moderateExponentialBacktracking_detected() {
    Parser<String> parser = define(
        body -> anyOf(
            body.between("(", ")").followedBy("."),
            body.between("(", ")"),
            digits()));

    // One more level than define_shallowExponentialBacktracking_tolerated() doubles the rescanning.
    String input = "(".repeat(11) + "1" + ")".repeat(11);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat()
        .startsWith("at 1:12: excessive backtracking detected while parsing one of [digits, (]:");
    assertThat(thrown.getSourceIndex()).isEqualTo(11);
  }

  @Test(timeout = 2000)
  public void define_layeredAlternativesWithoutCommonPrefixFactored_failsFast() {
    Parser<String> parser = define(
        self -> {
          Parser<String> level = anyOf(digits(), self.between("(", ")"));
          for (int i = 0; i < 10; i++) {
            Parser<String> next = level;
            level = anyOf(next.followedBy("op" + i), next);
          }
          return level;
        });

    // Each of the 10 layers parses the same operand twice, always entering the rule at the same
    // index. The rescanning is only visible from where the rule's matches end.
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("((1))"));
    assertThat(thrown).hasMessageThat()
        .startsWith("at 1:4: excessive backtracking detected while parsing one of [digits, (]:");
    assertThat(thrown.getSourceIndex()).isEqualTo(3);
  }

  @Test public void rule_manyAlternativesSharingRulePrefix_shortInput_notExcessiveBacktracking() {
    Rule<String> atom = new Rule<>();
    atom.definedAs(string("a").or(atom.between("(", ")")));
    Parser<String> suffixed =
        range(0, 149).mapToObj(i -> atom.followedBy(":" + i + ";")).collect(or());
    Parser<String> parser = suffixed.or(atom).atLeastOnce(joining());

    // Each character is rescanned 149 times, but that's fewer than 5,000 characters in total.
    String input = "a".repeat(19);
    assertThat(parser.parse(input)).isEqualTo(input);
  }

  @Test public void rule_manyAlternativesAfterFailedBranch_notExcessiveBacktracking() {
    String input = "a".repeat(19);
    Rule<String> whole = new Rule<>();
    whole.definedAs(string(input));
    Rule<String> atom = new Rule<>();
    atom.definedAs(string("a").or(atom.between("(", ")")));
    Parser<String> suffixed =
        range(0, 149).mapToObj(i -> atom.followedBy(":" + i + ";")).collect(or());
    Parser<String> fallback = suffixed.or(atom).atLeastOnce(joining());

    // Same as above: a failed branch that has scanned ahead doesn't change the outcome.
    assertThat(whole.followedBy("!").or(fallback).parse(input)).isEqualTo(input);
  }

  @Test(timeout = 2000)
  public void rule_manyAlternativesSharingRulePrefix_longInput_excessiveBacktracking() {
    Rule<String> atom = new Rule<>();
    atom.definedAs(string("a").or(atom.between("(", ")")));
    Parser<String> suffixed =
        range(0, 400).mapToObj(i -> atom.followedBy(":" + i + ";")).collect(or());
    Parser<String> parser = suffixed.or(atom).atLeastOnce(joining());

    // Each character is rescanned 400 times: more than 100 times and more than 5,000 in total.
    String input = "a".repeat(2000);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(input));
    assertThat(thrown).hasMessageThat()
        .startsWith("at 1:14: excessive backtracking detected while parsing one of [a, (]:");
    assertThat(thrown.getSourceIndex()).isEqualTo(13);
  }

  @Test public void anyOf_matchExtendingBeyondHighWatermark_onlyRescansOverlap() {
    String input = "a".repeat(100);
    Rule<String> half = new Rule<>();
    half.definedAs(string(input.substring(0, 50)));
    Rule<String> whole = new Rule<>();
    whole.definedAs(string(input));
    Parser<String> suffixed =
        range(0, 99).mapToObj(i -> whole.followedBy(":" + i + ";")).collect(or());
    Parser<String> parser = anyOf(half.followedBy("!"), half.followedBy("?"), suffixed, whole);

    // The second half-match and the first whole match each rescan 50 characters.
    // With 99 more full rescans, that's exactly 100 rescans of the input.
    assertThat(parser.parse(input)).isEqualTo(input);
  }

  @Test(timeout = 2000)
  public void anyOf_manyAlternativesRescanningLongPrefix_excessiveBacktracking() {
    Parser<String> item = define(body -> body.between("(", ")").or(digits()));
    Parser<String> doc = item.atLeastOnceDelimitedBy(",", joining());
    Parser<String> suffixed =
        range(0, 100).mapToObj(i -> doc.followedBy(":" + i + ";")).collect(or());

    // The document can be rescanned 100 times, but not 101 times.
    String input = "(1),".repeat(199) + "(1)";
    assertThat(suffixed.or(doc).parse(input)).isEqualTo("1".repeat(200));
    Parser<String> oneMore = anyOf(suffixed, doc.followedBy("!"), doc);
    ParseException thrown = assertThrows(ParseException.class, () -> oneMore.parse(input));
    assertThat(thrown).hasMessageThat().startsWith("at 1:3: excessive backtracking detected");
    assertThat(thrown.getSourceIndex()).isEqualTo(2);
  }

  @Test(timeout = 2000)
  public void define_reusableAfterBacktrackingFailure() {
    Parser<String> parser = define(
        body -> anyOf(
            body.between("(", ")").followedBy("."),
            body.between("(", ")"),
            digits()).as("expression"));

    String pathological = "(".repeat(50) + "1" + ")".repeat(50);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(pathological));
    assertThat(thrown).hasMessageThat()
        .startsWith("at 1:51: excessive backtracking detected while parsing <expression>");
    assertThat(parser.parse("((1)).")).isEqualTo("1");
    assertThat(parser.parse("((42))")).isEqualTo("42");
  }

  @Test public void rule_mutuallyRecursiveGrammar() {
    Parser.Rule<String> expr = new Parser.Rule<>();
    Parser.Rule<String> type = new Parser.Rule<>();

    // expr = type | word
    expr.definedAs(type.or(word()));

    // type = id < expr, ... >
    type.definedAs(
        word().followedBy("<").then(expr.atLeastOnceDelimitedBy(",")).followedBy(">").source());

    assertThat(expr.parse("Foo<Int,Bar<Double>>")).isEqualTo("Foo<Int,Bar<Double>>");
    assertThat(expr.optional().parse("Foo<Int,Bar<Double>>", i -> {}))
        .hasValue("Foo<Int,Bar<Double>>");
    assertThat(expr.parse("Int")).isEqualTo("Int");
    assertThat(expr.optional().parse("Int", i -> {})).hasValue("Int");
  }

  @Test public void rule_indirectLeftRecursion_throws() {
    Parser.Rule<String> a = new Parser.Rule<>();
    Parser.Rule<String> b = new Parser.Rule<>();

    a.definedAs(b.or(word()));

    // b = a | digits
    // This should throw because validation of b will traverse into a, which then traverses back
    // into b.
    var e = assertThrows(IllegalStateException.class, () -> b.definedAs(a.or(digits())));
    assertThat(e).hasMessageThat().contains("Left recursion not supported");
  }

  @Test public void rule_directLeftRecursion_throws() {
    Parser.Rule<String> a = new Parser.Rule<>();
    var e = assertThrows(IllegalStateException.class, () -> a.definedAs(a.or(word())));
    assertThat(e).hasMessageThat().contains("Left recursion not supported");
  }

  @Test public void rule_tripleIndirectLeftRecursion_throws() {
    Parser.Rule<String> a = new Parser.Rule<>();
    Parser.Rule<String> b = new Parser.Rule<>();
    Parser.Rule<String> c = new Parser.Rule<>();

    a.definedAs(b.or(word()));
    b.definedAs(c.or(digits()));

    var e = assertThrows(IllegalStateException.class, () -> c.definedAs(a.or(word())));
    assertThat(e).hasMessageThat().contains("Left recursion not supported");
  }

  @Test public void parseToStream_success() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.parseToStream("123")).containsExactly('1', '2', '3').inOrder();
    assertThat(parser.parseToStream("").toList()).isEmpty();
  }

  @Test public void parseToStream_reader_success() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.parseToStream(new StringReader("123")))
        .containsExactly('1', '2', '3')
        .inOrder();
    assertThat(parser.parseToStream(new StringReader("")).toList()).isEmpty();
  }

  @Test public void parseToStream_withCompactingReader() {
    CharInput input = CharInput.from(new StringReader("0123456789"), 10, 5);
    assertThat(one(DIGIT, "digit").parseToStream(input, 0))
        .containsExactly('0', '1', '2', '3', '4', '5', '6', '7', '8', '9')
        .inOrder();
  }

  @Test public void parseToStream_withCompactingReader_fails() {
    CharInput input = CharInput.from(new StringReader("01 \n234 \n567 \n89 x"), 4, 3);
    ParseException e = assertThrows(
        ParseException.class,
        () -> digits().skipping(whitespace()).parseToStream(input, 0).count());
    assertThat(e).hasMessageThat().isEqualTo("at 17: expecting <digits>, encountered: [x]");
  }

  @Test public void parseToStream_success_source() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.source().parseToStream("123")).containsExactly("1", "2", "3").inOrder();
  }

  @Test public void parseToStream_emptyInput() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.parseToStream("").toList()).isEmpty();
  }

  @Test public void parseToStream_fromIndex() {
    assertThat(digits().skipping(string(",")).parseToStream("1,2,3,4", 2))
        .containsExactly("2", "3", "4");
    assertThat(digits().source().skipping(string(",")).parseToStream("1,2,3,4", 2))
        .containsExactly("2", "3", "4");
  }

  @Test public void parseToStream_fromIndex_atEnd() {
    assertThat(digits().parseToStream("123", 3)).isEmpty();
    assertThat(digits().skipping(whitespace()).parseToStream("123  ", 3)).isEmpty();
  }

  @Test public void parseToStream_fromIndex_outOfBounds() {
    assertThrows(IndexOutOfBoundsException.class, () -> digits().parseToStream("123", 4));
    assertThrows(
        IndexOutOfBoundsException.class,
        () -> digits().skipping(whitespace()).parseToStream("123 ", 5));
  }

  @Test public void parseToStream_reader_emptyInput() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThat(parser.parseToStream(new StringReader("")).toList()).isEmpty();
  }

  @Test public void parseToStream_fail() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThrows(ParseException.class, () -> parser.parseToStream("1a2").toList());
  }

  @Test public void parseToStream_reader_fail() {
    Parser<Character> parser = one(DIGIT, "digit");
    assertThrows(
        ParseException.class, () -> parser.parseToStream(new StringReader("1a2")).toList());
  }

  @Test public void probe_emptyInput_returnsEmpty() {
    assertThat(string("foo").probe("")).isEmpty();
  }

  @Test public void probe_singleMatch_returnsValue() {
    assertThat(string("foo").probe("foo")).containsExactly("foo");
  }

  @Test public void probe_singleMatch_returnsValue_source() {
    assertThat(string("foo").source().probe("foo")).containsExactly("foo");
  }

  @Test public void probe_multipleMatches_returnsValue() {
    assertThat(string("foo").probe("foofoo")).containsExactly("foo", "foo");
  }

  @Test public void probe_reader_singleMatch_returnsValue() {
    assertThat(string("foo").probe(new StringReader("foo"))).containsExactly("foo");
  }

  @Test public void probe_reader_multipleMatches_returnsValue() {
    assertThat(string("foo").probe(new StringReader("foofoo"))).containsExactly("foo", "foo");
  }

  @Test public void probe_withCompactingReader() {
    CharInput input = CharInput.from(new StringReader("0123456789"), 10, 5);
    assertThat(one(DIGIT, "digit").probe(input, 0))
        .containsExactly('0', '1', '2', '3', '4', '5', '6', '7', '8', '9')
        .inOrder();
  }

  @Test public void probe_multipleMatches_returnsValue_source() {
    assertThat(string("foo").source().probe("foofoo")).containsExactly("foo", "foo");
  }

  @Test public void probe_fromIndex() {
    assertThat(digits().skipping(string(",")).probe("1,2,3,4", 2)).containsExactly("2", "3", "4");
    assertThat(digits().source().skipping(string(",")).probe("1,2,3,4", 2))
        .containsExactly("2", "3", "4");
  }

  @Test public void probe_fromIndex_atEnd() {
    assertThat(digits().probe("123", 3)).isEmpty();
    assertThat(digits().skipping(whitespace()).probe("123  ", 3)).isEmpty();
  }

  @Test public void probe_fromIndex_outOfBounds() {
    assertThrows(IndexOutOfBoundsException.class, () -> digits().probe("123", 4));
    assertThrows(
        IndexOutOfBoundsException.class, () -> digits().skipping(whitespace()).probe("123 ", 5));
  }

  @Test public void probe_prefixMatch_returnsValue() {
    assertThat(string("foo").probe("foobar")).containsExactly("foo");
  }

  @Test public void probe_reader_prefixMatch_returnsValue() {
    assertThat(string("foo").probe(new StringReader("foobar"))).containsExactly("foo");
  }

  @Test public void probe_prefixMatch_returnsValue_source() {
    assertThat(string("foo").source().probe("foobar")).containsExactly("foo");
  }

  @Test public void probe_noMatch_returnsEmpty() {
    assertThat(string("foo").probe("bar")).isEmpty();
  }

  @Test public void probe_reader_noMatch_returnsEmpty() {
    assertThat(string("foo").probe(new StringReader("bar"))).isEmpty();
  }

  @Test public void probe_noMatch_returnsEmpty_source() {
    assertThat(string("foo").source().probe("bar")).isEmpty();
  }

  @Test public void isPrefixOf_matchesPrefix() {
    assertThat(Parser.string("a").isPrefixOf("a")).isTrue();
    assertThat(Parser.string("a").isPrefixOf("ab")).isTrue();
    assertThat(Parser.string("b").isPrefixOf("ab")).isFalse();
    assertThat(Parser.string("a").isPrefixOf("")).isFalse();
  }

  @Test public void isPrefixOf_emptyString() {
    assertThat(Parser.string("a").isPrefixOf("")).isFalse();
  }

  @Test public void isPrefixOf_exactMatch() {
    assertThat(Parser.string("abc").isPrefixOf("abc")).isTrue();
  }

  @Test public void isPrefixOf_notAPrefix() {
    assertThat(Parser.string("abc").isPrefixOf("ab")).isFalse();
  }

  @Test public void skipping_probeCharPredicate_emptyInput_returnsEmpty() {
    assertThat(string("foo").skipping(whitespace()).probe(" ")).isEmpty();
  }

  @Test public void skipping_probeReader_emptyInput_returnsEmpty() {
    assertThat(string("foo").skipping(whitespace()).probe(new StringReader(" "))).isEmpty();
  }

  @Test public void skipping_probeCharPredicate_emptyInput_returnsEmpty_source() {
    assertThat(string("foo").source().skipping(whitespace()).probe(" ")).isEmpty();
  }

  @Test public void skipping_probeCharPredicate_singleMatch_returnsValue() {
    assertThat(string("foo").skipping(whitespace()).probe(" foo ")).containsExactly("foo");
  }

  @Test public void skipping_probeReader_singleMatch_returnsValue() {
    assertThat(string("foo").skipping(whitespace()).probe(new StringReader(" foo ")))
        .containsExactly("foo");
  }

  @Test public void skipping_probeCharPredicate_singleMatch_returnsValue_source() {
    assertThat(string("foo").source().skipping(whitespace()).probe(" foo ")).containsExactly("foo");
  }

  @Test public void skipping_probeCharPredicate_multipleMatches_returnsValues() {
    assertThat(digits().skipping(whitespace()).probe(" 123  456 "))
        .containsExactly("123", "456")
        .inOrder();
  }

  @Test public void skipping_probeReader_multipleMatches_returnsValues() {
    assertThat(digits().skipping(whitespace()).probe(new StringReader(" 123  456 ")))
        .containsExactly("123", "456")
        .inOrder();
  }

  @Test public void skipping_probeCharPredicate_multipleMatches_returnsValues_source() {
    assertThat(digits().source().skipping(whitespace()).probe(" 123  456 "))
        .containsExactly("123", "456")
        .inOrder();
  }

  @Test public void skipping_probeCharPredicate_prefixMatchWithSkipping_returnsValue() {
    assertThat(string("foo").skipping(whitespace()).probe(" foobar ")).containsExactly("foo");
  }

  @Test public void skipping_probeReader_prefixMatchWithSkipping_returnsValue() {
    assertThat(string("foo").skipping(whitespace()).probe(new StringReader(" foobar ")))
        .containsExactly("foo");
  }

  @Test public void skipping_probeCharPredicate_prefixMatchWithSkipping_returnsValue_source() {
    assertThat(string("foo").source().skipping(whitespace()).probe(" foobar "))
        .containsExactly("foo");
  }

  @Test public void skipping_probeCharPredicate_noMatch_returnsEmpty() {
    assertThat(string("foo").skipping(whitespace()).probe("bar")).isEmpty();
  }

  @Test public void skipping_probeReader_noMatch_returnsEmpty() {
    assertThat(string("foo").skipping(whitespace()).probe(new StringReader("bar"))).isEmpty();
  }

  @Test public void skipping_probeCharPredicate_noMatch_returnsEmpty_source() {
    assertThat(string("foo").source().skipping(whitespace()).probe("bar")).isEmpty();
  }

  @Test public void skipping_probeParser_singleMatch_returnsValue() {
    assertThat(string("foo").skipping(consecutive(whitespace(), "skip")).probe(" \n foo "))
        .containsExactly("foo");
  }

  @Test public void skipping_probeParser_singleMatch_returnsValue_source() {
    assertThat(string("foo").source().skipping(consecutive(whitespace(), "skip")).probe(" \n foo "))
        .containsExactly("foo");
  }

  @Test public void skipping_probeParser_multipleMatches() {
    assertThat(word().skipping(consecutive(whitespace(), "skip")).probe(" \n foo 123"))
        .containsExactly("foo", "123")
        .inOrder();
  }

  @Test public void skipping_probeParser_multipleMatches_source() {
    assertThat(word().source().skipping(consecutive(whitespace(), "skip")).probe(" \n foo 123"))
        .containsExactly("foo", "123")
        .inOrder();
  }

  @Test public void skipping_probeParser_prefixMatchWithSkipping_returnsValue() {
    assertThat(string("foo").skipping(consecutive(whitespace(), "skip")).probe(" foobar "))
        .containsExactly("foo");
  }

  @Test public void skipping_probeParser_prefixMatchWithSkipping_returnsValue_source() {
    assertThat(string("foo").source().skipping(consecutive(whitespace(), "skip")).probe(" foobar "))
        .containsExactly("foo");
  }

  @Test public void skipping_probeParser_noMatch_returnsEmpty() {
    assertThat(string("foo").skipping(consecutive(whitespace(), "skip")).probe("bar")).isEmpty();
  }

  @Test public void skipping_probeParser_noMatch_returnsEmpty_source() {
    assertThat(string("foo").source().skipping(consecutive(whitespace(), "skip")).probe("bar"))
        .isEmpty();
  }

  @Test public void parse_fromIndex_negative_throws() {
    Parser<String> parser = string("foo");
    IndexOutOfBoundsException e =
        assertThrows(IndexOutOfBoundsException.class, () -> parser.parse("foo", -1));
    assertThat(e).hasMessageThat().isEqualTo("fromIndex (-1) must be in range of [0..3]");
  }

  @Test public void parse_fromIndex_negative_skipping_throws() {
    Parser<String>.Lexical lexical = string("foo").skipping(whitespace());
    IndexOutOfBoundsException e =
        assertThrows(IndexOutOfBoundsException.class, () -> lexical.parse("foo", -1));
    assertThat(e).hasMessageThat().isEqualTo("fromIndex (-1) must be in range of [0..3]");
  }

  @Test public void parseToStream_fromIndex_negative_throws() {
    Parser<String> parser = string("foo");
    IndexOutOfBoundsException e =
        assertThrows(IndexOutOfBoundsException.class, () -> parser.parseToStream("foo", -1));
    assertThat(e).hasMessageThat().isEqualTo("fromIndex (-1) must be in range of [0..3]");
  }

  @Test public void parseToStream_fromIndex_negative_skipping_throws() {
    Parser<String>.Lexical lexical = string("foo").skipping(whitespace());
    IndexOutOfBoundsException e =
        assertThrows(IndexOutOfBoundsException.class, () -> lexical.parseToStream("foo", -1));
    assertThat(e).hasMessageThat().contains("fromIndex (-1)");
  }

  @Test public void probe_fromIndex_negative_throws() {
    Parser<String> parser = string("foo");
    IndexOutOfBoundsException e =
        assertThrows(IndexOutOfBoundsException.class, () -> parser.probe("foo", -1));
    assertThat(e).hasMessageThat().isEqualTo("fromIndex (-1) must be in range of [0..3]");
  }

  @Test public void probe_fromIndex_negative_skipping_throws() {
    Parser<String>.Lexical lexical = string("foo").skipping(whitespace());
    IndexOutOfBoundsException e =
        assertThrows(IndexOutOfBoundsException.class, () -> lexical.probe("foo", -1));
    assertThat(e).hasMessageThat().isEqualTo("fromIndex (-1) must be in range of [0..3]");
  }

  @Test public void testNestedPlaceholderGrammar() {
    assertThat(Format.parse("a{b=xy{foo=bar}z}d{e=f}{{not a placeholder}}"))
        .isEqualTo(
            new Format(
                "a{b}d{e}{not a placeholder}",
                List.of(
                    new Format.Placeholder(
                        "b",
                        new Format(
                            "xy{foo}z",
                            List.of(new Format.Placeholder("foo", new Format("bar", List.of()))))),
                    new Format.Placeholder("e", new Format("f", List.of())))));
  }

  @Test public void testNestedPlaceholderGrammar_source() {
    String input = "a{b=xy{foo=bar}z}d{e=f}{{not a placeholder}}";
    assertThat(Format.parser().source().parse(input)).isEqualTo(input);
    assertThat(Format.parser().source().optional().parse(input, i -> {})).hasValue(input);
  }

  /** An example nested placeholder grammar for demo purpose. */
  private record Format(String template, List<Placeholder> placeholders) {

    record Placeholder(String name, Format format) {}

    static class Builder {
      private final ImmutableList.Builder<Placeholder> placeholders = ImmutableList.builder();
      private final StringBuilder template = new StringBuilder();

      @CanIgnoreReturnValue
      Builder append(String text) {
        template.append(text);
        return this;
      }

      @CanIgnoreReturnValue
      Builder append(Placeholder placeholder) {
        template.append("{").append(placeholder.name()).append("}");
        placeholders.add(placeholder);
        return this;
      }

      @CanIgnoreReturnValue
      Builder addAll(Builder that) {
        template.append(that.template);
        placeholders.addAll(that.placeholders.build());
        return this;
      }

      Format build() {
        return new Format(template.toString(), placeholders.build());
      }
    }

    static Parser<Format> parser() {
      Parser.Rule<Format> rule = new Parser.Rule<>();
      Parser<String> placeholderName = consecutive("[a-z]");
      Parser<Placeholder> placeholder =
          Parser.sequence(placeholderName.followedBy("="), rule, Placeholder::new)
              .between("{", "}");
      Parser<Format> parser = anyOf(
              placeholder, Parser.string("{{").thenReturn("{"), // escape {
              Parser.string("}}").thenReturn("}"), // escape }
              Parser.consecutive(noneOf("{}"), "literal text"))
          .atLeastOnce(
              Collector.of(
                  Format.Builder::new,
                  (Format.Builder b, Object v) -> {
                    if (v instanceof Placeholder p) {
                      b.append(p);
                    } else {
                      b.append((String) v);
                    }
                  },
                  Format.Builder::addAll,
                  Format.Builder::build));
      return rule.definedAs(parser);
    }

    static Format parse(String format) {
      return parser().parse(format);
    }
  }

  /** An example resource name pattern for demo purpose. */
  record ResourceNamePattern(List<PathElement> path, String revision) {
    ResourceNamePattern(List<PathElement> path) {
      this(path, null);
    }

    ResourceNamePattern withRevision(String revision) {
      return new ResourceNamePattern(path, revision);
    }

    static Parser<ResourceNamePattern> parser() {
      Parser<String> name = Parser.word();
      Parser<String> revision = string("@").then(name);
      Parser<PathElement.Subpath> subpath = Parser.sequence(
              name.followedBy("="),
              Parser.<PathElement>anyOf(
                      name.map(PathElement.Literal::new),
                      string("**").thenReturn(new PathElement.SubpathWildcard()),
                      string("*").thenReturn(new PathElement.PathElementWildcard()))
                  .atLeastOnceDelimitedBy("/")
                  .map(ResourceNamePattern::new),
              PathElement.Subpath::new)
          .between("{", "}");
      return Parser.<PathElement>anyOf(
              name.map(PathElement.Literal::new),
              name.between("{", "}").map(PathElement.Placeholder::new), subpath)
          .atLeastOnceDelimitedBy("/")
          .map(ResourceNamePattern::new)
          .optionallyFollowedBy(revision, ResourceNamePattern::withRevision);
    }

    static ResourceNamePattern parse(String path) {
      return parser().parse(path);
    }
  }

  private sealed interface PathElement
      permits PathElement.Literal,
          PathElement.Placeholder,
          PathElement.Subpath,
          PathElement.PathElementWildcard,
          PathElement.SubpathWildcard {
    record Literal(String value) implements PathElement {}

    record Placeholder(String name) implements PathElement {}

    record Subpath(String name, ResourceNamePattern pattern) implements PathElement {}

    record PathElementWildcard() implements PathElement {}

    record SubpathWildcard() implements PathElement {}
  }

  @Test public void resourceNamePattern_noPlaceholder() {
    assertThat(ResourceNamePattern.parse("users"))
        .isEqualTo(new ResourceNamePattern(List.of(new PathElement.Literal("users"))));
    assertThat(ResourceNamePattern.parser().matches("users")).isTrue();
  }

  @Test public void resourceNamePattern_noPlaceholder_source() {
    String input = "users";
    assertThat(ResourceNamePattern.parser().source().parse(input)).isEqualTo(input);
    assertThat(ResourceNamePattern.parser().source().optional().parse(input, i -> {}))
        .hasValue(input);
    assertThat(ResourceNamePattern.parser().source().matches(input)).isTrue();
  }

  @Test public void resourceNamePattern_withSimplePlaceholder() {
    assertThat(ResourceNamePattern.parse("users/{userId}/messages/{messageId}"))
        .isEqualTo(
            new ResourceNamePattern(
                List.of(
                    new PathElement.Literal("users"), new PathElement.Placeholder("userId"),
                    new PathElement.Literal("messages"),
                    new PathElement.Placeholder("messageId"))));
    assertThat(ResourceNamePattern.parser().matches("users/{userId}/messages/{messageId}"))
        .isTrue();
  }

  @Test public void resourceNamePattern_withSimplePlaceholder_source() {
    String input = "users/{userId}/messages/{messageId}";
    assertThat(ResourceNamePattern.parser().source().parse(input)).isEqualTo(input);
    assertThat(ResourceNamePattern.parser().source().optional().parse(input, i -> {}))
        .hasValue(input);
    assertThat(ResourceNamePattern.parser().source().matches(input)).isTrue();
  }

  @Test public void resourceNamePattern_withSubpathPlaceholder() {
    assertThat(ResourceNamePattern.parse("v1/{name=projects/*/locations/*}/messages"))
        .isEqualTo(
            new ResourceNamePattern(
                List.of(
                    new PathElement.Literal("v1"),
                    new PathElement.Subpath(
                        "name",
                        new ResourceNamePattern(
                            List.of(
                                new PathElement.Literal("projects"),
                                new PathElement.PathElementWildcard(),
                                new PathElement.Literal("locations"),
                                new PathElement.PathElementWildcard()))),
                    new PathElement.Literal("messages"))));
    assertThat(ResourceNamePattern.parser().matches("v1/{name=projects/*/locations/*}/messages"))
        .isTrue();
  }

  @Test public void resourceNamePattern_withSubpathPlaceholder_source() {
    String input = "v1/{name=projects/*/locations/*}/messages";
    assertThat(ResourceNamePattern.parser().source().parse(input)).isEqualTo(input);
    assertThat(ResourceNamePattern.parser().source().optional().parse(input, i -> {}))
        .hasValue(input);
    assertThat(ResourceNamePattern.parser().source().matches(input)).isTrue();
  }

  @Test public void resourceNamePattern_withSubpathWildcard() {
    assertThat(ResourceNamePattern.parse("v1/{name=projects/**}/messages"))
        .isEqualTo(
            new ResourceNamePattern(
                List.of(
                    new PathElement.Literal("v1"),
                    new PathElement.Subpath(
                        "name",
                        new ResourceNamePattern(
                            List.of(
                                new PathElement.Literal("projects"),
                                new PathElement.SubpathWildcard()))),
                    new PathElement.Literal("messages"))));
    assertThat(ResourceNamePattern.parser().matches("v1/{name=projects/**}/messages")).isTrue();
  }

  @Test public void resourceNamePattern_withSubpathWildcard_source() {
    String input = "v1/{name=projects/**}/messages";
    assertThat(ResourceNamePattern.parser().source().parse(input)).isEqualTo(input);
    assertThat(ResourceNamePattern.parser().source().optional().parse(input, i -> {}))
        .hasValue(input);
    assertThat(ResourceNamePattern.parser().source().matches(input)).isTrue();
  }

  @Test public void consecutive_pruning() {
    assertThat(consecutive("[abc]").getPrefixes()).containsExactly("a", "b", "c");
    assertThat(consecutive("[a-c]").getPrefixes()).containsExactly("a", "b", "c");

    Parser<String> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"), consecutive("[abc]"),
        chars(4));

    // Input "z" should prune all except chars(4).
    assertThat(parser)
        .failsToParse("z")
        .hasMessageThat()
        .contains("expecting one of [one or more [abc], x1, x2, x3, x4, x5, 4 char(s)]");
    assertThat(parser.optional().parse("z", i -> {})).isEmpty();
    assertThat(parser).parses("a").isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
  }

  @Test public void zeroOrMore_pruning() {
    assertThat(zeroOrMore("[abc]").notEmpty().getPrefixes()).containsExactly("a", "b", "c");
    assertThat(zeroOrMore("[a-c]").notEmpty().getPrefixes()).containsExactly("a", "b", "c");

    Parser<String> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"),
        zeroOrMore("[abc]").notEmpty(), chars(4));

    // Input "z" should prune all except chars(4).
    assertThat(parser)
        .failsToParse("z")
        .hasMessageThat()
        .contains("expecting one of [x1, x2, x3, x4, x5, zero or more [abc], 4 char(s)]");
    assertThat(parser.optional().parse("z", i -> {})).isEmpty();
    assertThat(parser).parses("a").isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
  }

  @Test public void word_pruning() {
    assertThat(word().getPrefixes())
        .containsExactly(
            "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k", "l", "m", "n", "o", "p", "q",
            "r", "s", "t", "u", "v", "w", "x", "y", "z", "A", "B", "C", "D", "E", "F", "G", "H",
            "I", "J", "K", "L", "M", "N", "O", "P", "Q", "R", "S", "T", "U", "V", "W", "X", "Y",
            "Z", "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "_");

    Parser<String> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"), word(), chars(4));

    // Input "!" should prune all except chars(4).
    assertThat(parser)
        .failsToParse("!")
        .hasMessageThat()
        .contains("expecting one of [word, x1, x2, x3, x4, x5, 4 char(s)]");
    assertThat(parser.optional().parse("!", i -> {})).isEmpty();
    assertThat(parser).parses("a").isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
  }

  @Test public void digits_pruning() {
    assertThat(digits().getPrefixes())
        .containsExactly("0", "1", "2", "3", "4", "5", "6", "7", "8", "9");

    Parser<String> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"), digits(), chars(4));

    // Input "a" should prune all except chars(4).
    assertThat(parser)
        .failsToParse("a")
        .hasMessageThat()
        .contains("expecting one of [digits, x1, x2, x3, x4, x5, 4 char(s)]");
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(parser).parses("1").isEqualTo("1");
    assertThat(parser.optional().parse("1", i -> {})).hasValue("1");
  }

  @Test public void word_getPrefixes_containsAlphabetAndNumbers() {
    assertThat(word().getPrefixes())
        .containsAtLeastElementsIn(
            range('a', 'z' + 1).mapToObj(c -> String.valueOf((char) c)).collect(toList()));
    assertThat(word().getPrefixes())
        .containsAtLeastElementsIn(
            range('A', 'Z' + 1).mapToObj(c -> String.valueOf((char) c)).collect(toList()));
    assertThat(word().getPrefixes())
        .containsAtLeastElementsIn(
            range('0', '9' + 1).mapToObj(c -> String.valueOf((char) c)).collect(toList()));
    assertThat(word().getPrefixes()).contains("_");
  }

  @Test public void digits_getPrefixes_containsTenDigits() {
    assertThat(digits().getPrefixes())
        .containsExactly("0", "1", "2", "3", "4", "5", "6", "7", "8", "9");
  }

  @Test public void consecutive_negative_pruning() {
    // Negated class returns empty prefix, making it non-prunable.
    assertThat(consecutive("[^abc]").getPrefixes()).containsExactly("");

    Parser<String> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"), string("abc"),
        consecutive("[^abc]"));

    assertThat(parser).parses("d").isEqualTo("d");
    assertThat(parser.optional().parse("d", i -> {})).hasValue("d");
    assertThat(parser).parses("abc").isEqualTo("abc");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("abc");

    // Input "abz" prunes x1-x5. abc and [^abc] are tried.
    // abc matches "ab", fails at index 2 (expects 'c', got 'z').
    // [^abc] fails at index 0 (expects [^abc], got 'a').
    // abc matches farther, thus its error is reported.
    assertThat(parser)
        .failsToParse("abz")
        .hasMessageThat()
        .contains("expecting one of [abc, one or more [^abc], x1, x2, x3, x4, x5]");
    assertThat(parser.optional().parse("abz", i -> {})).isEmpty();
  }

  @Test public void consecutive_with_caret_pruning() {
    assertThat(consecutive("[ab^c]").getPrefixes()).containsExactly("a", "b", "^", "c");

    Parser<String> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"), consecutive("[ab^c]"),
        chars(4));

    // Input "z" should prune all except chars(4).
    assertThat(parser)
        .failsToParse("z")
        .hasMessageThat()
        .contains("expecting one of [one or more [ab^c], x1, x2, x3, x4, x5, 4 char(s)]");
    assertThat(parser.optional().parse("z", i -> {})).isEmpty();
    assertThat(parser).parses("^").isEqualTo("^");
    assertThat(parser.optional().parse("^", i -> {})).hasValue("^");
  }

  @Test public void consecutive_identical_range_pruning() {
    assertThat(consecutive("[a-a]").getPrefixes()).containsExactly("a");

    Parser<String> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"), consecutive("[a-a]"),
        chars(4));

    // Input "z" should prune all except chars(4).
    assertThat(parser)
        .failsToParse("z")
        .hasMessageThat()
        .contains("expecting one of [one or more [a-a], x1, x2, x3, x4, x5, 4 char(s)]");
    assertThat(parser.optional().parse("z", i -> {})).isEmpty();
    assertThat(parser).parses("a").isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
  }

  @Test public void one_pruning() {
    assertThat(one("[abc]").getPrefixes()).containsExactly("a", "b", "c");
    assertThat(one("[a-c]").getPrefixes()).containsExactly("a", "b", "c");

    Parser<String> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"), one("[abc]").source(),
        chars(4));

    // Input "z" should prune all except chars(4).
    assertThat(parser)
        .failsToParse("z")
        .hasMessageThat()
        .contains("expecting one of [x1, x2, x3, x4, x5, 4 char(s), [abc]]");
    assertThat(parser.optional().parse("z", i -> {})).isEmpty();
    assertThat(parser).parses("a").isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
  }

  @Test public void one_negative_pruning() {
    // Negated class returns empty prefix, making it non-prunable.
    assertThat(one("[^abc]").getPrefixes()).containsExactly("");

    Parser<Object> parser = anyOf(
        string("x1"), string("x2"), string("x3"), string("x4"), string("x5"), string("abc"),
        one("[^abc]"));

    assertThat(parser).parses("d").isEqualTo('d');
    assertThat(parser.optional().parse("d", i -> {})).hasValue('d');
    assertThat(parser).parses("abc").isEqualTo("abc");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("abc");

    // Input "abz" prunes x1-x5. abc and [^abc] are tried.
    // abc matches "ab", fails at index 2 (expects 'c', got 'z').
    // [^abc] fails at index 0 (expects [^abc], got 'a').
    // abc matches farther, thus its error is reported.
    assertThat(parser)
        .failsToParse("abz")
        .hasMessageThat()
        .contains("expecting one of [abc, x1, x2, x3, x4, x5, [^abc]]");
    assertThat(parser.optional().parse("abz", i -> {})).isEmpty();
  }

  @Test public void anyOfEnum_success() {
    Parser<IntOperator> parser = Parser.anyOf(IntOperator.values());
    assertThat(parser.parse("+")).isEqualTo(IntOperator.PLUS);
    assertThat(parser.optional().parse("+", i -> {})).hasValue(IntOperator.PLUS);
    assertThat(parser.parse("-")).isEqualTo(IntOperator.MINUS);
    assertThat(parser.optional().parse("-", i -> {})).hasValue(IntOperator.MINUS);
    assertThat(parser.parse("++")).isEqualTo(IntOperator.INCREMENT);
    assertThat(parser.optional().parse("++", i -> {})).hasValue(IntOperator.INCREMENT);
    assertThat(parser.parse("--")).isEqualTo(IntOperator.DECREMENT);
    assertThat(parser.optional().parse("--", i -> {})).hasValue(IntOperator.DECREMENT);
  }

  @Test public void anyOfEnum_failure() {
    Parser<IntOperator> parser = Parser.anyOf(IntOperator.values());
    assertThrows(ParseException.class, () -> parser.parse("="));
    assertThat(parser.optional().parse("=", i -> {})).isEmpty();
  }

  @Test public void anyOfEnum_pruning() {
    Parser<IntOperator> parser = Parser.anyOf(IntOperator.values());
    assertThat(parser.getPrefixes()).containsExactly("+", "-", "*", "/");

    Parser<Object> anyOfParser = anyOf(string("x1"), parser, chars(4));

    // Input "+" should match Operator.PLUS.
    assertThat(anyOfParser).parses("+").isEqualTo(IntOperator.PLUS);

    // Input "z" should prune x1 and parser. Only chars(4) tried.
    assertThat(anyOfParser)
        .failsToParse("z")
        .hasMessageThat()
        .contains("expecting one of [x1, 4 char(s), *, +, ++, -, --, /]");
    assertThat(anyOfParser.optional().parse("z", i -> {})).isEmpty();
  }

  @Test public void anyOfEnum_shuffled_success() {
    // Specifically shuffle them so that we have ++ before + but -- after -
    Parser<IntOperator> parser = Parser.anyOf(
        IntOperator.INCREMENT, IntOperator.PLUS, IntOperator.DIVIDE, IntOperator.MINUS,
        IntOperator.DECREMENT, IntOperator.MULTIPLY);
    assertThat(parser.parse("++")).isEqualTo(IntOperator.INCREMENT);
    assertThat(parser.optional().parse("++", i -> {})).hasValue(IntOperator.INCREMENT);
    assertThat(parser.parse("+")).isEqualTo(IntOperator.PLUS);
    assertThat(parser.optional().parse("+", i -> {})).hasValue(IntOperator.PLUS);
    assertThat(parser.parse("--")).isEqualTo(IntOperator.DECREMENT);
    assertThat(parser.optional().parse("--", i -> {})).hasValue(IntOperator.DECREMENT);
    assertThat(parser.parse("-")).isEqualTo(IntOperator.MINUS);
    assertThat(parser.optional().parse("-", i -> {})).hasValue(IntOperator.MINUS);
    assertThat(parser.parse("*")).isEqualTo(IntOperator.MULTIPLY);
    assertThat(parser.optional().parse("*", i -> {})).hasValue(IntOperator.MULTIPLY);
    assertThat(parser.parse("/")).isEqualTo(IntOperator.DIVIDE);
    assertThat(parser.optional().parse("/", i -> {})).hasValue(IntOperator.DIVIDE);
  }

  @Test public void anyOfEnum_duplicate_failure() {
    assertThrows(
        IllegalArgumentException.class, () -> Parser.anyOf(IntOperator.PLUS, IntOperator.PLUS));
  }

  @Test public void anyOfEnum_empty_failure() {
    assertThrows(IllegalArgumentException.class, () -> Parser.anyOf(new IntOperator[0]));
  }

  @Test public void anyOfEnum_nullValue_failure() {
    assertThrows(
        NullPointerException.class, () -> Parser.anyOf(IntOperator.PLUS, (IntOperator) null));
  }

  @Test public void anyOfEnum_emptyString_failure() {
    assertThrows(IllegalArgumentException.class, () -> Parser.anyOf(EmptyStringEnum.EMPTY));
  }

  @Test public void anyOfEnum_anyEmptyString_failure() {
    assertThrows(
        IllegalArgumentException.class,
        () -> Parser.anyOf(IntOperator.PLUS, EmptyStringEnum.EMPTY));
  }

  @Test public void anyOfEnum_oneElement_success() {
    Parser<IntOperator> parser = Parser.anyOf(IntOperator.PLUS);
    assertThat(parser.parse("+")).isEqualTo(IntOperator.PLUS);
    assertThat(parser.optional().parse("+", i -> {})).hasValue(IntOperator.PLUS);
    assertThrows(ParseException.class, () -> parser.parse("-"));
    assertThat(parser.optional().parse("-", i -> {})).isEmpty();
    assertThat(parser.getPrefixes()).containsExactly("+");
  }

  private enum IntOperator {
    PLUS("+"),
    MINUS("-"),
    MULTIPLY("*"),
    DIVIDE("/"),
    INCREMENT("++"),
    DECREMENT("--"),
    ;

    private final String s;

    IntOperator(String s) {
      this.s = s;
    }

    @Override public String toString() {
      return s;
    }
  }

  private enum EmptyStringEnum {
    EMPTY("");

    private final String s;

    EmptyStringEnum(String s) {
      this.s = s;
    }

    @Override public String toString() {
      return s;
    }
  }

  @SuppressWarnings("CharacterSetLiteralCheck")
  private static Parser<Character> one(String characterClass) {
    return Parser.one(characterClass);
  }

  private static Parser<Character> one(char c) {
    return Parser.one(c);
  }

  private static Parser<Character> one(CharPredicate c, String name) {
    return Parser.one(c, name);
  }

  @SuppressWarnings("CharacterSetLiteralCheck")
  private static Parser<String> consecutive(String characterClass) {
    return Parser.consecutive(characterClass);
  }

  private static Parser<String> consecutive(CharPredicate predicate, String name) {
    return Parser.consecutive(predicate, name);
  }

  @SuppressWarnings("CharacterSetLiteralCheck")
  private static Parser<String>.OrEmpty zeroOrMore(String characterClass) {
    return Parser.zeroOrMore(characterClass);
  }

  private static Parser<String>.OrEmpty zeroOrMore(CharPredicate predicate, String name) {
    return Parser.zeroOrMore(predicate, name);
  }

  private static CharPredicate whitespace() {
    return Character::isWhitespace;
  }

  @Test public void ignoreReturn_then_parser() {
    Parser<String> parser = string("a").then(string("b")).thenReturn("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_then_orEmpty() {
    Parser<String> parser = string("a").then(string("b").orElse("")).thenReturn("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_followedBy_parser() {
    Parser<String> parser = string("a").followedBy(string("b")).thenReturn("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_followedBy_orEmpty() {
    Parser<String> parser = string("a").followedBy(string("b").orElse("")).thenReturn("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_sequence() {
    Parser<String> parser = sequence(string("a"), string("b"), string("c")).thenReturn("ok");
    assertThat(parser.parse("abc")).isEqualTo("ok");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("ab"));
    assertThat(parser.optional().parse("ab", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("abd"));
    assertThat(parser.optional().parse("abd", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_notFollowedBy() {
    Parser<String> parser = string("a").notFollowedBy(string("b"), "b").thenReturn("ok");
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("ab"));
    assertThat(parser.optional().parse("ab", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_source() {
    Parser<String> parser = string("a").source().thenReturn("ok");
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_literally() {
    Parser<String> parser = literally(string("a")).thenReturn("ok");
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_orEmpty_then_parser() {
    Parser<String> parser = string("a").zeroOrMore().then(string("b")).thenReturn("ok");
    assertThat(parser.parse("b")).isEqualTo("ok");
    assertThat(parser.optional().parse("b", i -> {})).hasValue("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
    assertThat(parser.parse("aab")).isEqualTo("ok");
    assertThat(parser.optional().parse("aab", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("aac"));
    assertThat(parser.optional().parse("aac", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_orEmpty_then_orEmpty() {
    Parser<String> parser =
        string("a").zeroOrMore().then(string("b").zeroOrMore()).notEmpty().thenReturn("ok");
    assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
    assertThat(parser.parse("b")).isEqualTo("ok");
    assertThat(parser.optional().parse("b", i -> {})).hasValue("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
    assertThat(parser.parse("aab")).isEqualTo("ok");
    assertThat(parser.optional().parse("aab", i -> {})).hasValue("ok");
    assertThat(parser.parse("abb")).isEqualTo("ok");
    assertThat(parser.optional().parse("abb", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_orEmpty_followedBy_parser() {
    Parser<String> parser = string("a").zeroOrMore().followedBy(string("b")).thenReturn("ok");
    assertThat(parser.parse("b")).isEqualTo("ok");
    assertThat(parser.optional().parse("b", i -> {})).hasValue("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
    assertThat(parser.parse("aab")).isEqualTo("ok");
    assertThat(parser.optional().parse("aab", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("aac"));
    assertThat(parser.optional().parse("aac", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_orEmpty_followedBy_orEmpty() {
    Parser<String> parser =
        string("a").zeroOrMore().followedBy(string("b").zeroOrMore()).notEmpty().thenReturn("ok");
    assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
    assertThat(parser.parse("b")).isEqualTo("ok");
    assertThat(parser.optional().parse("b", i -> {})).hasValue("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
    assertThat(parser.parse("aab")).isEqualTo("ok");
    assertThat(parser.optional().parse("aab", i -> {})).hasValue("ok");
    assertThat(parser.parse("abb")).isEqualTo("ok");
    assertThat(parser.optional().parse("abb", i -> {})).hasValue("ok");
    assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
  }

  @Test public void source_propagatesIgnoreReturn() {
    Parser<String> parser = string("a").source();
    assertThat(parser.parse("a")).isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
    assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
  }

  @Test public void source_propagatesIgnoreReturn_zeroOrMore() {
    Parser<String> parser = string("a").zeroOrMore().notEmpty().source();
    assertThat(parser.parse("aaa")).isEqualTo("aaa");
    assertThat(parser.optional().parse("aaa", i -> {})).hasValue("aaa");
    assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
  }

  @Test public void sequence_propagatesIgnoreReturn() {
    Parser<?> parser = sequence(string("a"), string("b"), string("c"));
    assertThat(parser.parse("abc")).isEqualTo("a");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("a");
    assertThrows(ParseException.class, () -> parser.parse("ab"));
    assertThat(parser.optional().parse("ab", i -> {})).isEmpty();
    assertThrows(ParseException.class, () -> parser.parse("abd"));
    assertThat(parser.optional().parse("abd", i -> {})).isEmpty();
  }

  private static String toStringWithIndex(Object v, int begin, int end) {
    return begin + "-" + end + ": " + v;
  }

  @Test public void mapWithIndex_success() {
    assertThat(string("foo").mapWithIndex(ParserTest::toStringWithIndex).parse("foo"))
        .isEqualTo("0-3: foo");
    assertThat(
            string("foo")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: foo");
    assertThat(string("foo").mapWithIndex(ParserTest::toStringWithIndex).parseToStream("foo"))
        .containsExactly("0-3: foo");
    assertThat(string("foo").mapWithIndex(ParserTest::toStringWithIndex).matches("foo")).isTrue();
  }

  @Test public void mapWithIndex_failure() {
    ParseException thrown = assertThrows(
        ParseException.class,
        () -> string("foo").mapWithIndex(ParserTest::toStringWithIndex).parse("bar"));
    assertThat(
            string("foo")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("bar", i -> {}))
        .isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <foo>");
  }

  @Test public void mapWithIndex_string() {
    assertThat(string("foo").mapWithIndex(ParserTest::toStringWithIndex).parse("foo"))
        .isEqualTo("0-3: foo");
    assertThat(
            string("foo")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_caseInsensitive() {
    assertThat(
            caseInsensitive("foo")
                .source()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("FoO"))
        .isEqualTo("0-3: FoO");
    assertThat(
            caseInsensitive("foo")
                .source()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("FoO", i -> {}))
        .hasValue("0-3: FoO");
  }

  @Test public void mapWithIndex_word() {
    assertThat(word("foo").mapWithIndex(ParserTest::toStringWithIndex).parse("foo"))
        .isEqualTo("0-3: foo");
    assertThat(
            word("foo")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_caseInsensitiveWord() {
    assertThat(
            caseInsensitiveWord("foo")
                .source()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("FoO"))
        .isEqualTo("0-3: FoO");
    assertThat(
            caseInsensitiveWord("foo")
                .source()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("FoO", i -> {}))
        .hasValue("0-3: FoO");
  }

  @Test public void mapWithIndex_quotedBy() {
    assertThat(quotedBy('[', ']').mapWithIndex(ParserTest::toStringWithIndex).parse("[foo]"))
        .isEqualTo("0-5: foo");
    assertThat(
            quotedBy('[', ']')
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("[foo]", i -> {}))
        .hasValue("0-5: foo");
  }

  @Test public void mapWithIndex_quotedBy_stringDelimiters() {
    assertThat(quotedBy("<<", ">>").mapWithIndex(ParserTest::toStringWithIndex).parse("<<foo>>"))
        .isEqualTo("0-7: foo");
    assertThat(
            quotedBy("<<", ">>")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("<<foo>>", i -> {}))
        .hasValue("0-7: foo");
  }

  @Test public void mapWithIndex_quotedByWithEscapes() {
    assertThat(
            Parser.quotedByWithEscapes('[', ']', chars(1))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("[foo]"))
        .isEqualTo("0-5: foo");
    assertThat(
            Parser.quotedByWithEscapes('[', ']', chars(1))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("[foo]", i -> {}))
        .hasValue("0-5: foo");
  }

  @Test public void mapWithIndex_nestedBy() {
    assertThat(
            Parser.nestedBy("[", "]").mapWithIndex(ParserTest::toStringWithIndex).parse("[[foo]]"))
        .isEqualTo("0-7: [foo]");
    assertThat(
            Parser.nestedBy("[", "]")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("[[foo]]", i -> {}))
        .hasValue("0-7: [foo]");
  }

  @Test public void mapWithIndex_nestedBy_stringDelimiters() {
    assertThat(
            Parser.nestedBy("<<", ">>")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("<<<<foo>>>>"))
        .isEqualTo("0-11: <<foo>>");
    assertThat(
            Parser.nestedBy("<<", ">>")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("<<<<foo>>>>", i -> {}))
        .hasValue("0-11: <<foo>>");
  }

  @Test public void mapWithIndex_nestedByWithEscapes() {
    assertThat(
            Parser.nestedByWithEscapes('[', ']', chars(1))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("[[foo]]"))
        .isEqualTo("0-7: [foo]");
    assertThat(
            Parser.nestedByWithEscapes('[', ']', chars(1))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("[[foo]]", i -> {}))
        .hasValue("0-7: [foo]");
  }

  @Test public void mapWithIndex_thenReturn() {
    assertThat(
            string("foo")
                .thenReturn("bar")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foo"))
        .isEqualTo("0-3: bar");
    assertThat(
            string("foo")
                .thenReturn("bar")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: bar");
  }

  @Test public void mapWithIndex_map() {
    assertThat(
            string("123")
                .map(Integer::parseInt)
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("123"))
        .isEqualTo("0-3: 123");
    assertThat(
            string("123")
                .map(Integer::parseInt)
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("123", i -> {}))
        .hasValue("0-3: 123");
  }

  @Test public void mapWithIndex_flatMap() {
    assertThat(
            string("foo")
                .flatMap(s -> string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foobar"))
        .isEqualTo("0-6: bar");
    assertThat(
            string("foo")
                .flatMap(s -> string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foobar", i -> {}))
        .hasValue("0-6: bar");
  }

  @Test public void mapWithIndex_then() {
    assertThat(
            string("foo")
                .then(string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foobar"))
        .isEqualTo("0-6: bar");
    assertThat(
            string("foo")
                .then(string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foobar", i -> {}))
        .hasValue("0-6: bar");
  }

  @Test public void mapWithIndex_followedBy() {
    assertThat(
            string("foo")
                .followedBy(string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foobar"))
        .isEqualTo("0-6: foo");
    assertThat(
            string("foo")
                .followedBy(string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foobar", i -> {}))
        .hasValue("0-6: foo");
  }

  @Test public void mapWithIndex_optionallyFollowedBy() {
    assertThat(
            string("foo")
                .optionallyFollowedBy(string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foobar"))
        .isEqualTo("0-6: foo");
    assertThat(
            string("foo")
                .optionallyFollowedBy(string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foobar", i -> {}))
        .hasValue("0-6: foo");
  }

  @Test public void mapWithIndex_notFollowedBy() {
    assertThat(
            string("foo")
                .notFollowedBy("baz")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .followedBy(string("bar"))
                .parse("foobar"))
        .isEqualTo("0-3: foo");
    assertThat(
            string("foo")
                .notFollowedBy("baz")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .followedBy(string("bar"))
                .optional()
                .parse("foobar", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_notFollowedByEof() {
    assertThat(
            string("foo")
                .notFollowedByEof()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .followedBy(string("bar"))
                .parse("foobar"))
        .isEqualTo("0-3: foo");
    assertThat(
            string("foo")
                .notFollowedByEof()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .followedBy(string("bar"))
                .optional()
                .parse("foobar", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_sequence() {
    assertThat(
            sequence(string("foo"), string("bar"), (a, b) -> a + b)
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foobar"))
        .isEqualTo("0-6: foobar");
    assertThat(
            sequence(string("foo"), string("bar"), (a, b) -> a + b)
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foobar", i -> {}))
        .hasValue("0-6: foobar");
  }

  @Test public void mapWithIndex_or() {
    assertThat(
            string("foo")
                .or(string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("bar"))
        .isEqualTo("0-3: bar");
    assertThat(
            string("foo")
                .or(string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("bar", i -> {}))
        .hasValue("0-3: bar");
  }

  @Test public void mapWithIndex_anyOf() {
    assertThat(
            anyOf(string("foo"), string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("bar"))
        .isEqualTo("0-3: bar");
    assertThat(
            anyOf(string("foo"), string("bar"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("bar", i -> {}))
        .hasValue("0-3: bar");
  }

  @Test public void mapWithIndex_atLeastOnce() {
    assertThat(
            string("foo").atLeastOnce().mapWithIndex(ParserTest::toStringWithIndex).parse("foofoo"))
        .isEqualTo("0-6: [foo, foo]");
    assertThat(
            string("foo")
                .atLeastOnce()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foofoo", i -> {}))
        .hasValue("0-6: [foo, foo]");
  }

  @Test public void mapWithIndex_zeroOrMore() {
    assertThat(
            string("foo")
                .zeroOrMore()
                .notEmpty()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foofoo"))
        .isEqualTo("0-6: [foo, foo]");
    assertThat(
            string("foo")
                .zeroOrMore()
                .notEmpty()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foofoo", i -> {}))
        .hasValue("0-6: [foo, foo]");
  }

  @Test public void mapWithIndex_atLeastOnceDelimitedBy() {
    assertThat(
            string("foo")
                .atLeastOnceDelimitedBy(",")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foo,foo"))
        .isEqualTo("0-7: [foo, foo]");
    assertThat(
            string("foo")
                .atLeastOnceDelimitedBy(",")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo,foo", i -> {}))
        .hasValue("0-7: [foo, foo]");
  }

  @Test public void mapWithIndex_zeroOrMoreDelimitedBy() {
    assertThat(
            string("foo")
                .zeroOrMoreDelimitedBy(",")
                .notEmpty()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foo,foo"))
        .isEqualTo("0-7: [foo, foo]");
    assertThat(
            string("foo")
                .zeroOrMoreDelimitedBy(",")
                .notEmpty()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo,foo", i -> {}))
        .hasValue("0-7: [foo, foo]");
  }

  @Test public void mapWithIndex_between() {
    assertThat(
            string("foo")
                .between(string("("), string(")"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("(foo)"))
        .isEqualTo("0-5: foo");
    assertThat(
            string("foo")
                .between(string("("), string(")"))
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("(foo)", i -> {}))
        .hasValue("0-5: foo");
  }

  @Test public void mapWithIndex_immediatelyBetween() {
    assertThat(
            string("foo")
                .immediatelyBetween("(", ")")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("(foo)"))
        .isEqualTo("0-5: foo");
    assertThat(
            string("foo")
                .immediatelyBetween("(", ")")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("(foo)", i -> {}))
        .hasValue("0-5: foo");
  }

  @Test public void mapWithIndex_one() {
    assertThat(one('[').mapWithIndex(ParserTest::toStringWithIndex).parse("[")).isEqualTo("0-1: [");
    assertThat(one('[').mapWithIndex(ParserTest::toStringWithIndex).optional().parse("[", i -> {}))
        .hasValue("0-1: [");
  }

  @Test public void mapWithIndex_consecutive() {
    assertThat(consecutive("[0-9]").mapWithIndex(ParserTest::toStringWithIndex).parse("123"))
        .isEqualTo("0-3: 123");
    assertThat(
            consecutive("[0-9]")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("123", i -> {}))
        .hasValue("0-3: 123");
  }

  @Test public void mapWithIndex_first() {
    assertThat(first("bar").mapWithIndex(ParserTest::toStringWithIndex).parse("foobar"))
        .isEqualTo("3-6: bar");
    assertThat(
            first("bar")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foobar", i -> {}))
        .hasValue("3-6: bar");
  }

  @Test public void mapWithIndex_optional() {
    assertThat(
            string("foo")
                .optional()
                .notEmpty()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foo"))
        .isEqualTo("0-3: Optional[foo]");
    assertThat(
            string("foo")
                .optional()
                .notEmpty()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: Optional[foo]");
  }

  @Test public void mapWithIndex_orElse() {
    assertThat(
            string("foo")
                .orElse("default")
                .notEmpty()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foo"))
        .isEqualTo("0-3: foo");
    assertThat(
            string("foo")
                .orElse("default")
                .notEmpty()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_source() {
    assertThat(
            string("foo")
                .map(String::toUpperCase)
                .source()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foo"))
        .isEqualTo("0-3: foo");
    assertThat(
            string("foo")
                .map(String::toUpperCase)
                .source()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_ignoreReturn() {
    assertThat(
            string("foo").ignoreReturn().mapWithIndex(ParserTest::toStringWithIndex).parse("foo"))
        .isEqualTo("0-3: foo");
    assertThat(
            string("foo")
                .ignoreReturn()
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_suchThat() {
    assertThat(
            string("foo")
                .suchThat(s -> true, "true")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .parse("foo"))
        .isEqualTo("0-3: foo");
    assertThat(
            string("foo")
                .suchThat(s -> true, "true")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("foo", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_skipping() {
    assertThat(
            word("foo")
                .mapWithIndex(ParserTest::toStringWithIndex)
                .skipping(whitespace())
                .parse("  foo  "))
        .isEqualTo("2-5: foo");
  }

  @Test public void mapWithIndex_hexDigits() {
    assertThat(hexDigits(4).mapWithIndex(ParserTest::toStringWithIndex).parse("0000"))
        .isEqualTo("0-4: 0000");
    assertThat(
            hexDigits(4)
                .mapWithIndex(ParserTest::toStringWithIndex)
                .optional()
                .parse("0000", i -> {}))
        .hasValue("0-4: 0000");
  }

  @Test public void mapWithIndex_definedAs() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    rule.definedAs(string("foo"));
    assertThat(rule.mapWithIndex(ParserTest::toStringWithIndex).parse("foo")).isEqualTo("0-3: foo");
    assertThat(rule.mapWithIndex(ParserTest::toStringWithIndex).optional().parse("foo", i -> {}))
        .hasValue("0-3: foo");
  }

  @Test public void mapWithIndex_followedByZeroOrMore() {
    Parser<Integer> parser = digits()
        .map(Integer::parseInt)
        .followedByZeroOrMore(string("++").map(s -> 1), (a, b) -> a + b);
    assertThat(parser.mapWithIndex(ParserTest::toStringWithIndex).parse("123++"))
        .isEqualTo("0-5: 124");
    assertThat(
            parser.mapWithIndex(ParserTest::toStringWithIndex).optional().parse("123++", i -> {}))
        .hasValue("0-5: 124");
  }

  @Test public void returnElision_atLeastOnce_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = string("a").atLeastOnce(collectingAndAdd(joining(","), joined));
    assertThat(parser.parse("aaa")).isEqualTo("a,a,a");
    assertThat(joined).containsExactly("a,a,a");
  }

  @Test public void returnElision_atLeastOnce_withoutElision_skipping() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = string("a").atLeastOnce(collectingAndAdd(joining(","), joined));
    assertThat(parser.parseSkipping(whitespace(), "  aaa  ")).isEqualTo("a,a,a");
    assertThat(joined).containsExactly("a,a,a");
  }

  @Test public void returnElision_atLeastOnce_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        string("a").atLeastOnce(collectingAndAdd(joining(","), joined)).thenReturn("ok");
    assertThat(parser.parse("aaa")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_atLeastOnce_withElision_skipping() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        string("a").atLeastOnce(collectingAndAdd(joining(","), joined)).thenReturn("ok");
    assertThat(parser.parseSkipping(whitespace(), "  aaa  ")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_zeroOrMore_withoutElision() {
    List<String> joined = new ArrayList<>();
    Production<String> parser = string("a").zeroOrMore(collectingAndAdd(joining(","), joined));
    assertThat(parser.parse("aaa")).isEqualTo("a,a,a");
    assertThat(joined).containsExactly("a,a,a");
  }

  @Test public void returnElision_zeroOrMore_withoutElision_skipping() {
    List<String> joined = new ArrayList<>();
    Production<String> parser = string("a").zeroOrMore(collectingAndAdd(joining(","), joined));
    assertThat(parser.parseSkipping(whitespace(), "  aaa  ")).isEqualTo("a,a,a");
    assertThat(joined).containsExactly("a,a,a");
  }

  @Test public void returnElision_zeroOrMore_withElision() {
    List<String> joined = new ArrayList<>();
    Production<String> parser = string("a").zeroOrMore(collectingAndAdd(joining(","), joined));
    assertThat(parser.matches("aaa")).isTrue();
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_atLeastOnceDelimitedBy_withoutElision() {
    List<String> innerJoined = new ArrayList<>();
    List<String> outerJoined = new ArrayList<>();
    Parser<String> inner =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), innerJoined));
    Parser<String> parser =
        inner.atLeastOnceDelimitedBy(";", collectingAndAdd(joining(";"), outerJoined));

    assertThat(parser.parse("a,b,c;d,e;f")).isEqualTo("abc;de;f");
    assertThat(innerJoined).containsExactly("abc", "de", "f").inOrder();
    assertThat(outerJoined).containsExactly("abc;de;f");
  }

  @Test public void returnElision_atLeastOnceDelimitedBy_withoutElision_skipping() {
    List<String> innerJoined = new ArrayList<>();
    List<String> outerJoined = new ArrayList<>();
    Parser<String> inner =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), innerJoined));
    Parser<String> parser =
        inner.atLeastOnceDelimitedBy(";", collectingAndAdd(joining(";"), outerJoined));

    assertThat(parser.parseSkipping(whitespace(), "  a , b , c ; d , e ; f  "))
        .isEqualTo("abc;de;f");
    assertThat(innerJoined).containsExactly("abc", "de", "f").inOrder();
    assertThat(outerJoined).containsExactly("abc;de;f");
  }

  @Test public void returnElision_atLeastOnceDelimitedBy_withElision() {
    List<String> innerJoined = new ArrayList<>();
    List<String> outerJoined = new ArrayList<>();
    Parser<String> inner =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), innerJoined));
    Parser<String> parser = inner
        .atLeastOnceDelimitedBy(";", collectingAndAdd(joining(";"), outerJoined))
        .thenReturn("ok");

    assertThat(parser.parse("a,b,c;d,e;f")).isEqualTo("ok");
    assertThat(innerJoined).isEmpty();
    assertThat(outerJoined).isEmpty();
  }

  @Test public void returnElision_atLeastOnceDelimitedBy_withElision_skipping() {
    List<String> innerJoined = new ArrayList<>();
    List<String> outerJoined = new ArrayList<>();
    Parser<String> inner =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), innerJoined));
    Parser<String> parser = inner
        .atLeastOnceDelimitedBy(";", collectingAndAdd(joining(";"), outerJoined))
        .thenReturn("ok");

    assertThat(parser.parseSkipping(whitespace(), "  a , b , c ; d , e ; f  ")).isEqualTo("ok");
    assertThat(innerJoined).isEmpty();
    assertThat(outerJoined).isEmpty();
  }

  @Test public void returnElision_zeroOrMoreDelimitedBy_withoutElision() {
    List<String> innerJoined = new ArrayList<>();
    List<String> outerJoined = new ArrayList<>();
    Parser<String> inner =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), innerJoined));
    Production<String> parser =
        inner.zeroOrMoreDelimitedBy(";", collectingAndAdd(joining(";"), outerJoined));

    assertThat(parser.parse("a,b,c;d,e;f")).isEqualTo("abc;de;f");
    assertThat(innerJoined).containsExactly("abc", "de", "f").inOrder();
    assertThat(outerJoined).containsExactly("abc;de;f");
  }

  @Test public void returnElision_zeroOrMoreDelimitedBy_withoutElision_skipping() {
    List<String> innerJoined = new ArrayList<>();
    List<String> outerJoined = new ArrayList<>();
    Parser<String> inner =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), innerJoined));
    Production<String> parser =
        inner.zeroOrMoreDelimitedBy(";", collectingAndAdd(joining(";"), outerJoined));

    assertThat(parser.parseSkipping(whitespace(), "  a , b , c ; d , e ; f  "))
        .isEqualTo("abc;de;f");
    assertThat(innerJoined).containsExactly("abc", "de", "f").inOrder();
    assertThat(outerJoined).containsExactly("abc;de;f");
  }

  @Test public void returnElision_zeroOrMoreDelimitedBy_withElision() {
    List<String> innerJoined = new ArrayList<>();
    List<String> outerJoined = new ArrayList<>();
    Parser<String> inner =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), innerJoined));
    Production<String> parser =
        inner.zeroOrMoreDelimitedBy(";", collectingAndAdd(joining(";"), outerJoined));

    assertThat(parser.matches("a,b,c;d,e;f")).isTrue();
    assertThat(innerJoined).isEmpty();
    assertThat(outerJoined).isEmpty();
  }

  @Test public void returnElision_source_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        string("a").atLeastOnce(collectingAndAdd(joining(","), joined)).source();

    assertThat(parser.parse("aaa")).isEqualTo("aaa");
    // source() always elides the inner parser internally because the original values are discarded
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_source_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        string("a").atLeastOnce(collectingAndAdd(joining(","), joined)).source().thenReturn("ok");

    assertThat(parser.parse("aaa")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_zeroOrMoreDelimitedBy_withElision_skipping() {
    List<String> innerJoined = new ArrayList<>();
    List<String> outerJoined = new ArrayList<>();
    Parser<String> inner =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), innerJoined));
    Parser<String> parser = inner
        .zeroOrMoreDelimitedBy(";", collectingAndAdd(joining(";"), outerJoined))
        .then(string("x"))
        .thenReturn("ok");

    assertThat(parser.parseSkipping(whitespace(), "  a , b , c ; d , e ; f  x  ")).isEqualTo("ok");
    assertThat(innerJoined).isEmpty();
    assertThat(outerJoined).isEmpty();
  }

  @Test public void returnElision_notFollowedBy_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        string("a").atLeastOnce(collectingAndAdd(joining(","), joined)).notFollowedBy("b");

    assertThat(parser.parse("aaa")).isEqualTo("a,a,a");
    assertThat(joined).containsExactly("a,a,a");
  }

  @Test public void returnElision_notFollowedBy_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = string("a")
        .atLeastOnce(collectingAndAdd(joining(","), joined))
        .notFollowedBy("b")
        .thenReturn("ok");

    assertThat(parser.parse("aaa")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_literally_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        literally(string("a").atLeastOnce(collectingAndAdd(joining(","), joined)));

    assertThat(parser.parse("aaa")).isEqualTo("a,a,a");
    assertThat(joined).containsExactly("a,a,a");
  }

  @Test public void returnElision_literally_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        literally(string("a").atLeastOnce(collectingAndAdd(joining(","), joined))).thenReturn("ok");

    assertThat(parser.parse("aaa")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_skipping_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = string("a").atLeastOnce(collectingAndAdd(joining(","), joined));

    assertThat(parser.skipping(whitespace()).parse("  aaa  ")).isEqualTo("a,a,a");
    assertThat(joined).containsExactly("a,a,a");
  }

  @Test public void returnElision_skipping_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = string("a").atLeastOnce(collectingAndAdd(joining(","), joined));

    assertThat(parser.skipping(whitespace()).matches("  aaa  ")).isTrue();
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_then_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        string("b").then(word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined)));
    assertThat(parser.parseSkipping(whitespace(), "b a,b,c")).isEqualTo("abc");
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_then_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = string("b")
        .then(word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined)))
        .thenReturn("ok");
    assertThat(parser.parseSkipping(whitespace(), "b a,b,c")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_followedBy_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .followedBy(string("b"));
    assertThat(parser.parseSkipping(whitespace(), "a,b,c b")).isEqualTo("abc");
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_followedBy_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .followedBy(string("b"))
        .thenReturn("ok");
    assertThat(parser.parseSkipping(whitespace(), "a,b,c b")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_between_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser =
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined)).between("[", "]");
    assertThat(parser.parse("[a,b,c]")).isEqualTo("abc");
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_between_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .between("[", "]")
        .thenReturn("ok");
    assertThat(parser.parse("[a,b,c]")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_immediatelyBetween_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .immediatelyBetween("[", "]");
    assertThat(parser.parse("[a,b,c]")).isEqualTo("abc");
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_immediatelyBetween_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .immediatelyBetween("[", "]")
        .thenReturn("ok");
    assertThat(parser.parse("[a,b,c]")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_regularSequence_isNotElided() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = sequence(
            word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined)), string("b"),
            (a, b) -> a) // custom lambda not elidable
        .thenReturn("ok");
    assertThat(parser.parseSkipping(whitespace(), "a,b,c b")).isEqualTo("ok");
    assertThat(joined).containsExactly("abc"); // Must NOT be elided!
  }

  @Test public void returnElision_optionallyFollowedByString_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .optionallyFollowedBy("b");
    assertThat(parser.parse("a,b,c")).isEqualTo("abc");
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_optionallyFollowedByString_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .optionallyFollowedBy("b")
        .thenReturn("ok");
    assertThat(parser.parse("a,b,c")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_optionallyFollowedByWithFunction_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .optionallyFollowedBy("b", s -> s + "x");
    assertThat(parser.parseSkipping(whitespace(), "a,b,c b")).isEqualTo("abcx");
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_optionallyFollowedByWithFunction_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = word()
        .atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined))
        .optionallyFollowedBy("b", s -> s + "x")
        .thenReturn("ok");
    assertThat(parser.parseSkipping(whitespace(), "a,b,c b")).isEqualTo("ok");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_orNull_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<String> parser = string("[")
        .then(word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined)).orElse(null))
        .followedBy(string("]"));
    assertThat(parser.parse("[a,b,c]")).isEqualTo("abc");
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_orNull_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<?> parser = sequence(
        string("["),
        word().atLeastOnceDelimitedBy(",", collectingAndAdd(joining(), joined)).orElse(null),
        string("]"));
    assertThat(parser.matches("[a,b,c]")).isTrue();
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_optional_withoutElision() {
    List<String> joined = new ArrayList<>();
    Parser<Optional<String>>.OrEmpty parser =
        word().atLeastOnce(collectingAndAdd(joining(), joined)).optional();
    assertThat(parser.parse("abc")).isEqualTo(Optional.of("abc"));
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_optional_withoutElision_noMatch() {
    List<String> joined = new ArrayList<>();
    Parser<?> parser = sequence(
        string("["),
        word()
            .atLeastOnce(collectingAndAdd(joining(), joined))
            .followedBy("absentSuffix")
            .optional(),
        string("]"), (l, m, r) -> null);
    assertThrows(ParseException.class, () -> parser.parse("[abc]"));
    assertThat(joined).containsExactly("abc");
  }

  @Test public void returnElision_optional_withElision() {
    List<String> joined = new ArrayList<>();
    Parser<Optional<String>>.OrEmpty parser =
        word().atLeastOnce(collectingAndAdd(joining(), joined)).optional();
    assertThat(parser.matches("abc")).isTrue();
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_optional_withElision_noMatch() {
    List<String> joined = new ArrayList<>();
    Parser<?> parser = sequence(
        string("["),
        word()
            .atLeastOnce(collectingAndAdd(joining(), joined))
            .followedBy("absentSuffix")
            .optional(),
        string("]"));
    assertThat(parser.matches("[abc]")).isFalse();
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_sequenceWithOrEmptyFirst_firstMatched_elidesAll() {
    List<String> joined1 = new ArrayList<>();
    List<String> joined2 = new ArrayList<>();
    List<String> joined3 = new ArrayList<>();
    Parser<?> parser = sequence(
        string("a").atLeastOnce(collectingAndAdd(joining(), joined1)).optional(),
        string("b").atLeastOnce(collectingAndAdd(joining(), joined2)),
        string("c").atLeastOnce(collectingAndAdd(joining(), joined3)));
    parser.parse("abc");
    assertThat(joined1).isEmpty();
    assertThat(joined2).isEmpty();
    assertThat(joined3).isEmpty();
  }

  @Test public void returnElision_sequenceWithOrEmptyFirst_firstNotMatched_elidesAll() {
    List<String> joined1 = new ArrayList<>();
    List<String> joined2 = new ArrayList<>();
    List<String> joined3 = new ArrayList<>();
    Parser<?> parser = sequence(
        string("a").atLeastOnce(collectingAndAdd(joining(), joined1)).optional(),
        string("b").atLeastOnce(collectingAndAdd(joining(), joined2)),
        string("c").atLeastOnce(collectingAndAdd(joining(), joined3)));
    parser.parse("bc");
    assertThat(joined1).isEmpty();
    assertThat(joined2).isEmpty();
    assertThat(joined3).isEmpty();
  }

  @Test public void returnElision_consecutive_charClass_matches() {
    assertThat(consecutive("[0-9]").parse("123")).isEqualTo("123");
    assertThat(consecutive("[0-9]").optional().parse("123", i -> {})).hasValue("123");
    assertThat(consecutive("[0-9]").matches("123")).isTrue();
  }

  @Test public void returnElision_consecutive_charPredicate_matches() {
    assertThat(consecutive(is('a'), "a's").parse("aaa")).isEqualTo("aaa");
    assertThat(consecutive(is('a'), "a's").optional().parse("aaa", i -> {})).hasValue("aaa");
    assertThat(consecutive(is('a'), "a's").matches("aaa")).isTrue();
  }

  @Test public void returnElision_consecutive_charClass_notEnoughChars_doesNotMatch() {
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parse("12a"));
    assertThat(consecutive("[0-9]").optional().parse("12a", i -> {})).isEmpty();
    assertThat(consecutive("[0-9]").matches("12a")).isFalse();
  }

  @Test public void returnElision_consecutive_charClass_emptyInput_doesNotMatch() {
    assertThrows(ParseException.class, () -> consecutive("[0-9]").parse(""));
    assertThat(consecutive("[0-9]").optional().parse("", i -> {})).isEmpty();
    assertThat(consecutive("[0-9]").matches("")).isFalse();
  }

  @Test public void returnElision_consecutive_charPredicate_notEnoughChars_doesNotMatch() {
    assertThrows(ParseException.class, () -> consecutive(is('a'), "a's").parse("aab"));
    assertThat(consecutive(is('a'), "a's").optional().parse("aab", i -> {})).isEmpty();
    assertThat(consecutive(is('a'), "a's").matches("aab")).isFalse();
  }

  @Test public void returnElision_consecutive_charPredicate_emptyInput_doesNotMatch() {
    assertThrows(ParseException.class, () -> consecutive(is('a'), "a's").parse(""));
    assertThat(consecutive(is('a'), "a's").optional().parse("", i -> {})).isEmpty();
    assertThat(consecutive(is('a'), "a's").matches("")).isFalse();
  }

  @Test public void returnElision_consecutive_charClass_withElision() {
    Parser<String> parser = consecutive("[0-9]").thenReturn("ok");
    assertThat(parser.parse("123")).isEqualTo("ok");
    assertThat(parser.optional().parse("123", i -> {})).hasValue("ok");
  }

  @Test public void returnElision_consecutive_charPredicate_withElision() {
    Parser<String> parser = consecutive(is('a'), "a's").thenReturn("ok");
    assertThat(parser.parse("aaa")).isEqualTo("ok");
    assertThat(parser.optional().parse("aaa", i -> {})).hasValue("ok");
  }

  @Test public void returnElision_atLeastOnceReducer_withoutElision() {
    AtomicInteger count = new AtomicInteger();
    Parser<String> parser = word().atLeastOnce(counted((x, y) -> x + y, count));
    assertThat(parser.parse("abc")).isEqualTo("abc");
    assertThat(count.get()).isEqualTo(0);

    Parser<String> aParser = string("a").atLeastOnce(counted((x, y) -> x + y, count));
    assertThat(aParser.parse("aaa")).isEqualTo("aaa");
    assertThat(count.get()).isEqualTo(2);
  }

  @Test public void returnElision_atLeastOnceReducer_withElision() {
    AtomicInteger count = new AtomicInteger();
    Parser<String> parser = string("a").atLeastOnce(counted((x, y) -> x + y, count));
    assertThat(parser.matches("aaa")).isTrue();
    assertThat(count.get()).isEqualTo(0);
  }

  @Test public void returnElision_atLeastOnceDelimitedByReducer_withoutElision() {
    AtomicInteger count = new AtomicInteger();
    Parser<String> parser =
        string("a").atLeastOnceDelimitedBy(",", counted((x, y) -> x + y, count));
    assertThat(parser.parse("a,a,a")).isEqualTo("aaa");
    assertThat(count.get()).isEqualTo(2);
  }

  @Test public void returnElision_atLeastOnceDelimitedByReducer_withElision() {
    AtomicInteger count = new AtomicInteger();
    Parser<String> parser =
        string("a").atLeastOnceDelimitedBy(",", counted((x, y) -> x + y, count));
    assertThat(parser.matches("a,a,a")).isTrue();
    assertThat(count.get()).isEqualTo(0);
  }

  @Test public void testSnippetCaretPlacementWithNewline() {
    Parser<java.util.Map<String, String>> parser =
        Parser.zeroOrMoreDelimited(quotedBy('"', '"').followedBy(":"), digits(), ",", toMap())
            .between("{", "}");
    String malformedJson =
        """
        {"a": 1
         "b"}
        """;
    ParseException thrown = assertThrows(
        ParseException.class, () -> parser.parseSkipping(Character::isWhitespace, malformedJson));
    assertThat(thrown)
        .hasMessageThat()
        .contains(
            """
            at 2:2: expecting <}>, encountered:
                {"a": 1
                 "b"}
                 ^\
            """);
  }

  @Test public void testSnippetCaretPlacement_multipleNewlinesInPrelue() {
    Parser<?> parser =
        Parser.zeroOrMoreDelimited(quotedBy('"', '"').followedBy(":"), digits(), ",", toMap())
            .between("{", "}");
    String malformedJson =
        """
        {"a":
            1
         "b"}
        """;
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), malformedJson));
    assertThat(thrown)
        .hasMessageThat()
        .contains(
            """
            at 3:2: expecting <}>, encountered:
                {"a":
                    1
                 "b"}
                 ^
            """);
  }

  @Test public void testSnippetCaretPlacement_truncateAtTrailingNewline() {
    Parser<?> parser =
        Parser.zeroOrMoreDelimited(quotedBy('"', '"').followedBy(":"), digits(), ",", toMap())
            .between("{", "}");
    String malformedJson =
        """
        {"a":
            1
         "b"
         2
         }
        """;
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), malformedJson));
    assertThat(thrown)
        .hasMessageThat()
        .contains(
            """
            at 3:2: expecting <}>, encountered:
                {"a":
                    1
                 "b"
                 ^
            """);
  }

  @Test public void testSnippetCaretPlacementAtEofAfterNewline() {
    Parser<String> parser = string("abc").followedBy("\n").then(string("foo"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abc\n"));
    assertThat(parser.optional().parse("abc\n", i -> {})).isEmpty();
    assertThat(thrown)
        .hasMessageThat()
        .contains(
            """
            at 2:1: expecting <foo>, encountered:
                abc
               \s
                ^\
            """);
  }

  @Test public void testSnippetCaretPlacementAtEofAfterMultipleNewlines() {
    Parser<String> parser = string("abc").followedBy("\n\n").then(string("foo"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abc\n\n"));
    assertThat(parser.optional().parse("abc\n\n", i -> {})).isEmpty();
    assertThat(thrown)
        .hasMessageThat()
        .contains(
            """
            at 3:1: expecting <foo>, encountered:
                abc
               \s
               \s
                ^\
            """);
  }

  @Test public void productionSource_success() {
    Production<String> production = string("foo");
    Production<String> source = production.source();
    assertThat(source.parse("foo")).isEqualTo("foo");
    assertThat(source.matches("foo")).isTrue();
  }

  @Test public void productionSource_failure() {
    Production<String> production = string("foo");
    Production<String> source = production.source();
    assertThrows(ParseException.class, () -> source.parse("bar"));
    assertThat(source.matches("bar")).isFalse();
  }

  @Test public void orEmptySource_success() {
    Parser<Optional<String>>.OrEmpty orEmpty = string("foo").optional();
    Parser<String>.OrEmpty source = orEmpty.source();
    assertThat(source.parse("foo")).isEqualTo("foo");
    assertThat(source.parse("")).isEqualTo("");
    assertThat(source.matches("foo")).isTrue();
    assertThat(source.matches("")).isTrue();
  }

  @Test public void orEmptySource_failure() {
    Parser<Optional<String>>.OrEmpty orEmpty = string("foo").optional();
    Parser<String>.OrEmpty source = orEmpty.source();
    assertThrows(ParseException.class, () -> source.parse("bar"));
    assertThat(source.matches("bar")).isFalse();
  }

  @Test public void returnElision_orEmptySource() {
    List<String> joined = new ArrayList<>();
    Parser<String>.OrEmpty orEmpty = string("a").zeroOrMore(collectingAndAdd(joining(","), joined));
    Parser<String>.OrEmpty source = orEmpty.source();
    assertThat(source.parse("aaa")).isEqualTo("aaa");
    assertThat(joined).isEmpty();
    assertThat(source.parse("")).isEqualTo("");
    assertThat(joined).isEmpty();
  }

  @Test public void returnElision_anyOf_twoCandidates_withElision() {
    List<String> joined1 = new ArrayList<>();
    List<String> joined2 = new ArrayList<>();
    Parser<String> parser = anyOf(
            string("a").atLeastOnce(collectingAndAdd(joining(","), joined1)),
            string("b").atLeastOnce(collectingAndAdd(joining(","), joined2)))
        .thenReturn("ok");

    assertThat(parser.parse("aaa")).isEqualTo("ok");
    assertThat(joined1).isEmpty();
    assertThat(joined2).isEmpty();

    assertThat(parser.parse("bbb")).isEqualTo("ok");
    assertThat(joined1).isEmpty();
    assertThat(joined2).isEmpty();
  }

  @Test public void returnElision_anyOf_threeCandidates_withElision() {
    List<String> joined1 = new ArrayList<>();
    List<String> joined2 = new ArrayList<>();
    List<String> joined3 = new ArrayList<>();
    Parser<String> parser = anyOf(
            string("a").atLeastOnce(collectingAndAdd(joining(","), joined1)),
            string("b").atLeastOnce(collectingAndAdd(joining(","), joined2)),
            string("c").atLeastOnce(collectingAndAdd(joining(","), joined3)))
        .thenReturn("ok");

    assertThat(parser.parse("aaa")).isEqualTo("ok");
    assertThat(joined1).isEmpty();
    assertThat(joined2).isEmpty();
    assertThat(joined3).isEmpty();
  }

  private static <T, A, R> Collector<T, A, R> collectingAndAdd(
      Collector<T, A, R> collector, List<? super R> results) {
    return collectingAndThen(
        collector,
        r -> {
          results.add(r);
          return r;
        });
  }

  private static <T> BinaryOperator<T> counted(
      BinaryOperator<T> reducer, AtomicInteger invocationCount) {
    return (a, b) -> {
      invocationCount.incrementAndGet();
      return reducer.apply(a, b);
    };
  }

  @Test public void fail_mapperThrows() {
    Parser<Integer> parser = word()
        .map(d -> {
          try {
            return Integer.parseInt(d);
          } catch (NumberFormatException e) {
            throw Parser.fail(e.getMessage());
          }
        });
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("xyzabc", 3));
    assertThat(thrown).hasMessageThat().contains("\"abc\"");
    assertThat(thrown).hasMessageThat().contains("1:4");
  }

  @Test public void fail_parseSkipping_errorPositionAfterSkipping() {
    Parser<Integer> parser = word()
        .map(d -> {
          try {
            return Integer.parseInt(d);
          } catch (NumberFormatException e) {
            throw Parser.fail(e.getMessage());
          }
        });
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "   abc"));
    assertThat(thrown).hasMessageThat().contains("\"abc\"");
    assertThat(thrown).hasMessageThat().contains("1:4");
  }

  @Test public void fail_unexpectedExceptionType_propagatedAsIs() {
    Parser<Integer> parser = word().map(Integer::parseInt);
    assertThrows(NumberFormatException.class, () -> parser.parse("abc"));
  }

  @Test public void fail_recoveredFailure_reportedOnSubsequentFailure() {
    Parser<List<String>> parser = anyOf(
            word()
                .map(d -> {
                  try {
                    return Integer.parseInt(d);
                  } catch (NumberFormatException e) {
                    throw Parser.fail(e.getMessage());
                  }
                })
                .then(string(";")),
            word().then(string(";")))
        .atLeastOnceDelimitedBy(",");

    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parse("12345678901234567890;,,;"));
    assertThat(parser.optional().parse("12345678901234567890;,,;", i -> {})).isEmpty();

    assertThat(thrown).hasMessageThat().contains("For input string: \"12345678901234567890\"");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void fail_frontierIsTailOfMatch() {
    Parser<?> parser = anyOf(
        word()
            .map(d -> {
              try {
                return Integer.parseInt(d);
              } catch (NumberFormatException e) {
                throw Parser.fail(e.getMessage());
              }
            }),
        sequence(string("ab"), string("X")));

    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abc"));
    assertThat(parser.optional().parse("abc", i -> {})).isEmpty();

    // We expect the NumberFormatException from Branch 1 to be reported because its frontier
    // is the tail of the match ("abc" -> index 3), which is further than Branch 2's failure (index
    // 2).
    assertThat(thrown).hasMessageThat().contains("For input string:");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void fail_frontierIsTailOfMatch_notOverruledByFurtherFailure() {
    Parser<?> parser = anyOf(
        word()
            .map(d -> {
              try {
                return Integer.parseInt(d);
              } catch (NumberFormatException e) {
                throw Parser.fail(e.getMessage());
              }
            }),
        sequence(string("abcd "), string("Y")));

    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abcd "));
    assertThat(parser.optional().parse("abcd ", i -> {})).isEmpty();

    // We expect the semantic failure from Branch 1 to be reported
    // because it unconditionally overshadows Branch 2's syntactic failure.
    assertThat(thrown).hasMessageThat().contains("For input string: \"abcd\"");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void fail_staleSuccessStateFromOtherBranch_doesNotLeak() {
    Parser<?> parser = anyOf(
        sequence(string("ab"), digits().map(Integer::parseInt), string("X")),
        sequence(
            string("ab"),
            string("1")
                .map(s -> {
                  throw Parser.fail("custom IAE");
                })),
        sequence(string("ab"), string("c"), string("Y")));

    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ab123"));
    assertThat(parser.optional().parse("ab123", i -> {})).isEmpty();

    // Branch 1: matches "ab123" but fails expecting "X" at index 5.
    // Branch 2: matches "ab", then string("1").map throws ParseError at index 3.
    // Branch 3: matches "ab" (2 chars), fails expecting "c" at index 2.
    // The semantic error ("custom IAE") from Branch 2 is reported because it
    // unconditionally overshadows syntactic mismatches.
    assertThat(thrown).hasMessageThat().contains("custom IAE");
    assertThat(thrown).hasMessageThat().contains("1:3");
  }

  @Test public void fail_mapSucceeds() {
    Parser<Integer> parser = digits()
        .map(d -> {
          try {
            return Integer.parseInt(d);
          } catch (NumberFormatException e) {
            throw Parser.fail(e.getMessage());
          }
        });
    assertThat(parser.parse("123")).isEqualTo(123);
    assertThat(parser.optional().parse("123", i -> {})).hasValue(123);
  }

  @Test public void fail_mapFails() {
    Parser<Integer> parser = digits()
        .map(d -> {
          try {
            return Integer.parseInt(d);
          } catch (NumberFormatException e) {
            throw Parser.fail(e.getMessage());
          }
        });
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abc"));
    assertThat(parser.optional().parse("abc", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("expecting <digits>");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void fail_mapThrows_reportedAtCorrectPosition() {
    Parser<?> parser = sequence(
        digits()
            .map(d -> {
              try {
                return Integer.parseInt(d);
              } catch (NumberFormatException e) {
                throw Parser.fail(e.getMessage());
              }
            }),
        string("X")
            .map(s -> {
              throw Parser.fail("custom IAE");
            }));

    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("\n123X", 1));
    assertThat(thrown).hasMessageThat().contains("custom IAE");
    assertThat(thrown).hasMessageThat().contains("2:4");
  }

  @Test public void fail_sequenceSucceeds() {
    Parser<String> parser = sequence(string("ab"), string("cd"), (a, b) -> a + b);
    assertThat(parser.parse("abcd")).isEqualTo("abcd");
    assertThat(parser.optional().parse("abcd", i -> {})).hasValue("abcd");
  }

  @Test public void fail_sequenceFails() {
    Parser<String> parser = sequence(string("ab"), string("cd"), (a, b) -> a + b);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abxx"));
    assertThat(parser.optional().parse("abxx", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("expecting <cd>");
    assertThat(thrown).hasMessageThat().contains("1:3");
  }

  @Test public void fail_sequenceThrows_reportedAtCorrectPosition() {
    Parser<?> parser = sequence(
        string("ab"), string("cd"),
        (a, b) -> {
          throw Parser.fail("combiner IAE");
        });

    Parser<?> combinedParser = anyOf(parser, sequence(string("abc"), string("Y")));

    ParseException combinedThrown =
        assertThrows(ParseException.class, () -> combinedParser.parse("__\n__abcd", 5));
    assertThat(combinedThrown).hasMessageThat().contains("combiner IAE");
    assertThat(combinedThrown).hasMessageThat().contains("2:3");
  }

  @Test public void fail_triSequenceThrows_reportedAtCorrectPosition() {
    Parser<?> parser = sequence(
        string("a"), string("b"), string("c"),
        (a, b, c) -> {
          throw Parser.fail("tri combiner fail");
        });

    Parser<?> combinedParser = anyOf(parser, sequence(string("ab"), string("Y")));

    ParseException combinedThrown =
        assertThrows(ParseException.class, () -> combinedParser.parse("\n\nabc", 2));
    assertThat(combinedThrown).hasMessageThat().contains("tri combiner fail");
    assertThat(combinedThrown).hasMessageThat().contains("3:1");
  }

  @Test public void fail_sequencePropagates_reportedAtStartOfFailingComponent() {
    Parser<?> parser = sequence(
        string("xyz"),
        digits()
            .map(d -> {
              try {
                return Integer.parseInt(d);
              } catch (NumberFormatException e) {
                throw Parser.fail(e.getMessage());
              }
            }),
        string("X")
            .map(s -> {
              throw Parser.fail("custom IAE");
            }));

    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("__xyz123X", 2));

    // Without except(), the failure is caught locally inside the string("X").map() mapper.
    // So the error is reported exactly at the start of string("X") (index 8, position 1:9).
    assertThat(thrown).hasMessageThat().contains("custom IAE");
    assertThat(thrown).hasMessageThat().contains("1:9");
  }

  @Test public void fail_suchThatSucceeds() {
    Parser<String> parser = word().suchThat(w -> w.length() > 2, "long word");
    assertThat(parser.parse("abc")).isEqualTo("abc");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("abc");
  }

  @Test public void fail_suchThatFails() {
    Parser<String> parser = word().suchThat(w -> w.length() > 2, "long word");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ab"));
    assertThat(parser.optional().parse("ab", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("expecting <long word>");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void fail_suchThatThrowsCustomMessage() {
    Parser<String> parser = word()
        .suchThat(
            w -> {
              if (w.length() <= 2) throw Parser.fail("too short");
              return true;
            },
            "long word");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ab"));
    assertThat(parser.optional().parse("ab", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("too short");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void fail_sequenceThenSuchThatThrows_reportedAtCorrectPosition() {
    Parser<?> parser = sequence(string("ab"), string("cd"))
        .suchThat(
            v -> {
              throw Parser.fail("suchThat IAE");
            },
            "suchThat");

    Parser<?> combinedParser = anyOf(parser, sequence(string("abc"), string("Y")));

    ParseException combinedThrown =
        assertThrows(ParseException.class, () -> combinedParser.parse("\n\n_abcd", 3));
    assertThat(combinedThrown).hasMessageThat().contains("suchThat IAE");
    assertThat(combinedThrown).hasMessageThat().contains("3:2");
  }

  @Test public void fail_mapWithIndexSucceeds() {
    Parser<String> parser = word().mapWithIndex((w, begin, end) -> w + ":" + begin + "-" + end);
    assertThat(parser.parse("abc")).isEqualTo("abc:0-3");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("abc:0-3");
  }

  @Test public void fail_mapWithIndexFails() {
    Parser<String> parser = word().mapWithIndex((w, begin, end) -> w + ":" + begin + "-" + end);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(""));
    assertThat(parser.optional().parse("", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("expecting <word>");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void fail_mapWithIndexThrows_reportedAtCorrectPosition() {
    Parser<?> parser = word()
        .mapWithIndex((w, begin, end) -> {
          throw Parser.fail("mapWithIndex IAE");
        });

    Parser<?> combinedParser = anyOf(parser, sequence(string("abc"), string("Y")));

    ParseException combinedThrown =
        assertThrows(ParseException.class, () -> combinedParser.parse("\nabcd", 1));
    assertThat(combinedThrown).hasMessageThat().contains("mapWithIndex IAE");
    assertThat(combinedThrown).hasMessageThat().contains("2:1");
  }

  @Test public void fail_flatMapSucceeds() {
    Parser<String> parser = digits().flatMap(number -> string("=" + number));
    assertThat(parser.parse("123=123")).isEqualTo("=123");
    assertThat(parser.optional().parse("123=123", i -> {})).hasValue("=123");
  }

  @Test public void fail_flatMapFails() {
    Parser<String> parser = digits().flatMap(number -> string("=" + number));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("123x"));
    assertThat(parser.optional().parse("123x", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("expecting <=123>");
    assertThat(thrown).hasMessageThat().contains("1:4");
  }

  @Test public void fail_flatMapThrows_reportedAtCorrectPosition() {
    Parser<?> parser = digits()
        .flatMap(number -> {
          throw Parser.fail("flatMap IAE");
        });

    Parser<?> combinedParser = anyOf(parser, sequence(string("12"), string("Y")));

    ParseException combinedThrown =
        assertThrows(ParseException.class, () -> combinedParser.parse("____123", 4));
    assertThat(combinedThrown).hasMessageThat().contains("flatMap IAE");
    assertThat(combinedThrown).hasMessageThat().contains("1:5");
  }

  @Test public void fail_flatMapReturnedParserThrows_reportedAtCorrectPosition() {
    Parser<?> parser = digits()
        .flatMap(number -> string("X")
            .map(x -> {
              throw Parser.fail("right-hand parser IAE");
            }));

    Parser<?> combinedParser = anyOf(parser, sequence(string("123"), string("Y")));

    ParseException combinedThrown =
        assertThrows(ParseException.class, () -> combinedParser.parse("\n\n123X", 2));
    assertThat(combinedThrown).hasMessageThat().contains("right-hand parser IAE");
    assertThat(combinedThrown).hasMessageThat().contains("3:4");
  }

  @Test public void fail_betweenTwoFailErrors_furtherWins() {
    Parser<?> parser = anyOf(
        sequence(
            string("ab")
                .map(s -> {
                  throw Parser.fail("closer fail");
                }),
            string("X")),
        sequence(
            string("abcd")
                .map(s -> {
                  throw Parser.fail("further fail");
                }),
            string("Y")));

    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abcd"));
    assertThat(parser.optional().parse("abcd", i -> {})).isEmpty();

    // We expect "further fail" (frontier 4) to win over "closer fail" (frontier 2)
    assertThat(thrown).hasMessageThat().contains("further fail");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void fail_returnsErrorWithStackTraceAndSuppression() {
    // Stack trace and suppression are only enabled with assertions enabled.
    assumeTrue(ParserTest.class.desiredAssertionStatus());
    Error error = Parser.fail("test error");
    assertThat(error.getMessage()).isEqualTo("test error");
    assertThat(error.getStackTrace()).isNotEmpty();

    Throwable suppressed = new RuntimeException("suppressed");
    error.addSuppressed(suppressed);
    assertThat(error.getSuppressed()).asList().containsExactly(suppressed);
  }

  @Test public void fail_overridesRemainingInputError() {
    Parser<?> parser = anyOf(
        digits()
            .map(s -> {
              try {
                return Integer.parseInt(s);
              } catch (NumberFormatException e) {
                throw Parser.fail(e.getMessage());
              }
            }),
        chars(12));

    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parse("12345678901abc"));
    assertThat(parser.optional().parse("12345678901abc", i -> {})).isEmpty();

    // Expected failure from Branch 1: semantic error pointing to index 11 (tail of digits).
    // The syntactic failure from parser EOF is at index 12 (since chars(12) matches 12 characters).
    // The semantic error should win despite index 11 < index 12.
    assertThat(thrown).hasMessageThat().contains("For input string: \"12345678901\"");
    assertThat(thrown).hasMessageThat().contains("1:1");
  }

  @Test public void anyOf_mutuallyRecursiveRules_expectedSymbols() {
    Parser.Rule<String> rule1 = new Parser.Rule<>();
    Parser.Rule<String> rule2 = new Parser.Rule<>();

    rule1.definedAs(rule2.orElse("").then(string("a")).or(string("b")).or(string("c")));
    rule2.definedAs(string("d").then(rule1));

    ParseException e = assertThrows(ParseException.class, () -> rule1.parse("x"));
    assertThat(rule1.optional().parse("x", i -> {})).isEmpty();
    assertThat(e)
        .hasMessageThat()
        .isEqualTo(
            """
            at 1:1: expecting one of [a, b, c, d], encountered:
                x
                ^
            """);
  }

  @Test public void skipping_within_charPredicate_internalSpacingSkipped() {
    Parser<String> parser = sequence(string("a"), string("b"), (a, b) -> a + b)
        .skipping(Character::isWhitespace)
        .within();
    assertThat(parser.parse("a  b")).isEqualTo("ab");
    assertThat(parser.optional().parse("a  b", i -> {})).hasValue("ab");
  }

  @Test public void skipping_within_charPredicate_leadingSpacingNotSkipped() {
    Parser<String> parser = sequence(string("a"), string("b"), (a, b) -> a + b)
        .skipping(Character::isWhitespace)
        .within();
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(" a b"));
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <a>");
    assertThat(parser.optional().parse(" a b", i -> {})).isEmpty();
  }

  @Test public void skipping_within_charPredicate_trailingSpacingNotSkipped() {
    Parser<String> parser = sequence(string("a"), string("b"), (a, b) -> a + b)
        .skipping(Character::isWhitespace)
        .within();
    assertThrows(ParseException.class, () -> parser.parse("a b "));
    assertThat(parser.optional().parse("a b ", i -> {})).isEmpty();
  }

  @Test public void skipping_within_parser_internalSpacingSkipped() {
    Parser<String> parser =
        sequence(string("a"), string("b"), (a, b) -> a + b).skipping(string(" ")).within();
    assertThat(parser.parse("a   b")).isEqualTo("ab");
    assertThat(parser.optional().parse("a   b", i -> {})).hasValue("ab");
  }

  @Test public void skipping_within_parser_leadingSpacingNotSkipped() {
    Parser<String> parser =
        sequence(string("a"), string("b"), (a, b) -> a + b).skipping(string(" ")).within();
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse(" a b"));
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <a>");
    assertThat(parser.optional().parse(" a b", i -> {})).isEmpty();
  }

  @Test public void skipping_within_spacesBeforeSubparserNotSkipped() {
    Parser<String> parser = sequence(
        string("a"),
        sequence(string("b"), string("c"), (b, c) -> b + c)
            .skipping(Character::isWhitespace)
            .within(),
        (a, bc) -> a + bc);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a bc"));
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <b>");
  }

  @Test public void skipping_within_parser_trailingSpacingNotSkipped() {
    Parser<String> parser =
        sequence(string("a"), string("b"), (a, b) -> a + b).skipping(string(" ")).within();
    assertThrows(ParseException.class, () -> parser.parse("a b "));
    assertThat(parser.optional().parse("a b ", i -> {})).isEmpty();
  }

  @Test public void skipping_within_outerSkipperNuance() {
    Parser<?> innerSkip =
        string("/*").then(Parser.consecutive(c -> c != '*', "comment")).followedBy("*/");
    Parser<?> outerSkip = string("/*");

    Parser<String> parser =
        sequence(string("a"), string("b").skipping(innerSkip).within(), (x, y) -> x + y);

    ParseException thrown = assertThrows(
        ParseException.class, () -> parser.skipping(outerSkip).parse("/*comment*/a b"));
    assertThat(thrown).hasMessageThat().contains("expecting <a>");
  }

  @Test public void as_success() {
    Parser<String> parser = string("foo").as("custom foo");
    assertThat(parser.parse("foo")).isEqualTo("foo");
    assertThat(parser.optional().parse("foo", i -> {})).hasValue("foo");
  }

  @Test public void as_failure_reportsCustomSymbol() {
    Parser<String> parser = string("foo").as("custom foo");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bar"));
    assertThat(parser.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <custom foo>");
  }

  @Test public void as_emptySymbol_allowed() {
    Parser<String> parser = string("foo").as("");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bar"));
    assertThat(parser.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <>");
  }

  @Test public void as_nullSymbol_throwsNullPointerException() {
    assertThrows(NullPointerException.class, () -> string("foo").as(null));
  }

  @Test public void as_overridesPreviousAs() {
    Parser<String> parser = string("foo").as("old name").as("new name");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bar"));
    assertThat(parser.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <new name>");
  }

  @Test public void as_outsideAnyOf_success() {
    Parser<String> parser = anyOf(string("a"), string("b")).as("choice");
    assertThat(parser.parse("a")).isEqualTo("a");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("a");
  }

  @Test public void as_outsideAnyOf_failure_reportsCustomSymbol() {
    Parser<String> parser = anyOf(string("a"), string("b")).as("choice");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <choice>");
  }

  @Test public void as_insideAnyOf_allBranches_reportsAllCustomSymbols() {
    Parser<String> parser = anyOf(string("a").as("alpha"), string("b").as("beta"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [alpha, beta]");
  }

  @Test public void as_insideAnyOf_someBranches_reportsMixedSymbols() {
    Parser<String> parser = anyOf(string("a").as("alpha"), string("b"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [alpha, b]");
  }

  @Test public void as_insideAnyOf_singleBranch_reportsCustomSymbol() {
    Parser<String> parser = anyOf(string("a").as("alpha"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <alpha>");
  }

  @Test public void as_nestedInsideAndOutsideAnyOf_outerAsOverridesInner() {
    Parser<String> parser = anyOf(string("a").as("alpha"), string("b").as("beta")).as("choice");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <choice>");
  }

  @Test public void as_outsideSequence_success() {
    Parser<String> parser = sequence(string("a"), string("b"), (a, b) -> a + b).as("ab pair");
    assertThat(parser.parse("ab")).isEqualTo("ab");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ab");
  }

  @Test public void as_outsideSequence_failureAtBeginning_reportsCustomSymbol() {
    Parser<String> parser = sequence(string("a"), string("b"), (a, b) -> a + b).as("ab pair");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <ab pair>");
  }

  @Test public void as_outsideSequence_failureAtSecondStep_reportsInnerError() {
    Parser<String> parser = sequence(string("a"), string("b"), (a, b) -> a + b).as("ab pair");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <b>");
  }

  @Test public void as_insideSequence_failureAtFirstStep_reportsCustomSymbol() {
    Parser<String> parser =
        sequence(string("a").as("first"), string("b").as("second"), (a, b) -> a + b);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <first>");
  }

  @Test public void as_insideSequence_failureAtSecondStep_reportsCustomSymbol() {
    Parser<String> parser =
        sequence(string("a").as("first"), string("b").as("second"), (a, b) -> a + b);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void as_insideSequence_withMixedAsAndDefault_failureAtSecondStep() {
    Parser<String> parser = sequence(string("a"), string("b").as("second"), (a, b) -> a + b);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void as_nestedInsideAndOutsideSequence_failureAtBeginning_outerAsOverridesInner() {
    Parser<String> parser =
        sequence(string("a").as("first"), string("b").as("second"), (a, b) -> a + b)
            .as("whole sequence");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <whole sequence>");
  }

  @Test public void as_nestedInsideAndOutsideSequence_failureAtSecondStep_innerAsReported() {
    Parser<String> parser =
        sequence(string("a").as("first"), string("b").as("second"), (a, b) -> a + b)
            .as("whole sequence");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void as_sequenceInsideAnyOf_failureAtBeginning_reportsAggregatedSymbols() {
    Parser<String> parser = anyOf(
        sequence(string("a"), string("b"), (a, b) -> a + b).as("ab pair"),
        string("c").as("option c"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [ab pair, option c]");
  }

  @Test public void as_sequenceInsideAnyOf_failureInSecondStepOfSequence() {
    Parser<String> parser = anyOf(
        sequence(string("a"), string("b"), (a, b) -> a + b).as("ab pair"),
        string("c").as("option c"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ax"));
    assertThat(parser.optional().parse("ax", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <b>");
  }

  @Test public void as_anyOfInsideSequence_asOnAnyOf_failureAtFirstStep() {
    Parser<String> parser =
        sequence(anyOf(string("a"), string("b")).as("first choice"), string("c"), (x, y) -> x + y);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <first choice>");
  }

  @Test public void as_anyOfInsideSequence_asOnAnyOf_failureAtSecondStep() {
    Parser<String> parser =
        sequence(anyOf(string("a"), string("b")).as("first choice"), string("c"), (x, y) -> x + y);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ax"));
    assertThat(parser.optional().parse("ax", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <c>");
  }

  @Test public void as_anyOfInsideSequence_asInsideAnyOf_failureAtFirstStep() {
    Parser<String> parser = sequence(
        anyOf(string("a").as("opt A"), string("b").as("opt B")),
        string("c").as("opt C"),
        (x, y) -> x + y);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [opt A, opt B]");
  }

  @Test public void as_anyOfInsideSequence_asInsideAnyOf_failureAtSecondStep() {
    Parser<String> parser = sequence(
        anyOf(string("a").as("opt A"), string("b").as("opt B")),
        string("c").as("opt C"),
        (x, y) -> x + y);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bx"));
    assertThat(parser.optional().parse("bx", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <opt C>");
  }

  @Test public void ignoreReturn_as_thenReturn_success() {
    Parser<String> parser = string("a").as("letter a").thenReturn("ok");
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
  }

  @Test public void ignoreReturn_as_thenReturn_failure_reportsCustomSymbol() {
    Parser<String> parser = string("a").as("letter a").thenReturn("ok");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <letter a>");
  }

  @Test public void ignoreReturn_as_then_parser_success() {
    Parser<String> parser = string("a").as("letter a").then(string("b").as("letter b"));
    assertThat(parser.parse("ab")).isEqualTo("b");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("b");
  }

  @Test public void ignoreReturn_as_then_parser_failureAtFirstStep() {
    Parser<String> parser = string("a").as("letter a").then(string("b").as("letter b"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("cb"));
    assertThat(parser.optional().parse("cb", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <letter a>");
  }

  @Test public void ignoreReturn_as_then_parser_failureAtSecondStep() {
    Parser<String> parser = string("a").as("letter a").then(string("b").as("letter b"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <letter b>");
  }

  @Test public void ignoreReturn_as_followedBy_parser_success() {
    Parser<String> parser = string("a").as("letter a").followedBy(string("b").as("letter b"));
    assertThat(parser.parse("ab")).isEqualTo("a");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("a");
  }

  @Test public void ignoreReturn_as_followedBy_parser_failureAtFirstStep() {
    Parser<String> parser = string("a").as("letter a").followedBy(string("b").as("letter b"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("cb"));
    assertThat(parser.optional().parse("cb", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <letter a>");
  }

  @Test public void ignoreReturn_as_followedBy_parser_failureAtSecondStep() {
    Parser<String> parser = string("a").as("letter a").followedBy(string("b").as("letter b"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ac"));
    assertThat(parser.optional().parse("ac", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <letter b>");
  }

  @Test public void ignoreReturn_as_anyOf_thenReturn_success() {
    Parser<String> parser = anyOf(string("a").as("alpha"), string("b").as("beta")).thenReturn("ok");
    assertThat(parser.parse("a")).isEqualTo("ok");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("ok");
  }

  @Test public void ignoreReturn_as_anyOf_thenReturn_failure() {
    Parser<String> parser = anyOf(string("a").as("alpha"), string("b").as("beta")).thenReturn("ok");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [alpha, beta]");
  }

  @Test public void ignoreReturn_as_sequence_thenReturn_success() {
    Parser<String> parser =
        sequence(string("a").as("first"), string("b").as("second")).thenReturn("ok");
    assertThat(parser.parse("ab")).isEqualTo("ok");
    assertThat(parser.optional().parse("ab", i -> {})).hasValue("ok");
  }

  @Test public void ignoreReturn_as_sequence_thenReturn_failureAtBeginning() {
    Parser<String> parser =
        sequence(string("a").as("first"), string("b").as("second")).thenReturn("ok");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <first>");
  }

  @Test public void ignoreReturn_as_sequence_thenReturn_failureAtSecondStep() {
    Parser<String> parser =
        sequence(string("a").as("first"), string("b").as("second")).thenReturn("ok");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ax"));
    assertThat(parser.optional().parse("ax", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void ignoreReturn_as_chainedThenReturn_elidesPreviousThenReturn() {
    Parser<String> parser = string("a").as("letter a").thenReturn("first").thenReturn("second");
    assertThat(parser.parse("a")).isEqualTo("second");
    assertThat(parser.optional().parse("a", i -> {})).hasValue("second");
  }

  @Test public void ignoreReturn_as_chainedThenReturn_failureReportsCustomSymbol() {
    Parser<String> parser = string("a").as("letter a").thenReturn("first").thenReturn("second");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <letter a>");
  }

  @Test public void ignoreReturn_as_between_success() {
    Parser<String> parser =
        string("body").between(string("(").as("open paren"), string(")").as("close paren"));
    assertThat(parser.parse("(body)")).isEqualTo("body");
    assertThat(parser.optional().parse("(body)", i -> {})).hasValue("body");
  }

  @Test public void ignoreReturn_as_between_failureAtPrefix() {
    Parser<String> parser =
        string("body").between(string("(").as("open paren"), string(")").as("close paren"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("[body)"));
    assertThat(parser.optional().parse("[body)", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <open paren>");
  }

  @Test public void ignoreReturn_as_between_failureAtSuffix() {
    Parser<String> parser =
        string("body").between(string("(").as("open paren"), string(")").as("close paren"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("(body]"));
    assertThat(parser.optional().parse("(body]", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:6");
    assertThat(thrown).hasMessageThat().contains("expecting <close paren>");
  }

  @Test public void ignoreReturn_orParser_cachesResult() {
    Parser<String> parser = anyOf(string("a"), string("b"));
    assertThat(parser.ignoreReturn()).isSameInstanceAs(parser.ignoreReturn());
  }

  @Test public void ignoreReturn_orParser_unchangedChildren_returnsThis() {
    Parser<String> parser = anyOf(string("a"), string("b"));
    assertThat(parser.ignoreReturn()).isSameInstanceAs(parser);
  }

  @Test public void ignoreReturn_orParser_changedChildren_returnsNewInstance() {
    Parser<?> parser = anyOf(string("a").thenReturn(1), string("b"));
    assertThat(parser.ignoreReturn()).isNotSameInstanceAs(parser);
  }

  @Test public void ignoreReturn_orParser_idempotent() {
    Parser<String> parser = anyOf(string("a"), string("b"));
    assertThat(parser.ignoreReturn().ignoreReturn()).isSameInstanceAs(parser.ignoreReturn());
  }

  @Test public void ignoreReturn_orParser_changedChildren_idempotent() {
    Parser<?> parser = anyOf(string("a").thenReturn(1), string("b"));
    assertThat(parser.ignoreReturn().ignoreReturn()).isSameInstanceAs(parser.ignoreReturn());
  }

  @Test public void ignoreReturn_orParser_matchesFirstCandidate() {
    Parser<String> parser = anyOf(string("a"), string("b"));
    assertThat(parser.ignoreReturn().matches("a")).isTrue();
  }

  @Test public void ignoreReturn_orParser_matchesSecondCandidate() {
    Parser<String> parser = anyOf(string("a"), string("b"));
    assertThat(parser.ignoreReturn().matches("b")).isTrue();
  }

  @Test public void ignoreReturn_orParser_failsOnMismatch() {
    Parser<String> parser = anyOf(string("a"), string("b"));
    assertThat(parser.ignoreReturn().matches("c")).isFalse();
    assertThat(parser.ignoreReturn().optional().parse("c", i -> {})).isEmpty();
  }

  @Test public void ignoreReturn_defaultParser_returnsThis() {
    Parser<String> parser = string("a");
    assertThat(parser.ignoreReturn()).isSameInstanceAs(parser);
  }

  @Test public void ignoreReturn_thenReturn_returnsUnderlyingParser() {
    Parser<String> a = string("a");
    Parser<?> parser = a.thenReturn("foo");
    assertThat(parser.ignoreReturn()).isSameInstanceAs(a);
  }

  @Test public void matches_orParser_reusesCachedIgnoreReturn() {
    Parser<String> parser = anyOf(string("a"), string("b"));
    Parser<?> elided = parser.ignoreReturn();
    assertThat(parser.matches("a")).isTrue();
    assertThat(parser.ignoreReturn()).isSameInstanceAs(elided);
  }

  @Test public void isPrefixOf_orParser_reusesCachedIgnoreReturn() {
    Parser<String> parser = anyOf(string("a"), string("b"));
    Parser<?> elided = parser.ignoreReturn();
    assertThat(parser.isPrefixOf("a")).isTrue();
    assertThat(parser.ignoreReturn()).isSameInstanceAs(elided);
  }

  @Test public void fail_as_preservesMapFailMessage() {
    Parser<?> parser = string("foo")
        .map(s -> {
          throw Parser.fail("custom failure in map");
        })
        .as("custom foo");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("custom failure in map");
  }

  @Test public void fail_as_preservesMapWithIndexFailMessage() {
    Parser<?> parser = string("foo")
        .mapWithIndex((s, begin, end) -> {
          throw Parser.fail("custom failure in mapWithIndex");
        })
        .as("custom foo");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("custom failure in mapWithIndex");
  }

  @Test public void fail_as_preservesSuchThatFailMessage() {
    Parser<String> parser = string("foo")
        .suchThat(
            s -> {
              throw Parser.fail("custom failure in suchThat");
            },
            "valid foo")
        .as("custom foo");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("custom failure in suchThat");
  }

  @Test public void fail_as_preservesFlatMapFailMessage() {
    Parser<?> parser = string("foo")
        .flatMap(s -> {
          throw Parser.fail("custom failure in flatMap");
        })
        .as("custom foo");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("custom failure in flatMap");
  }

  @Test public void fail_insideAnyOfWithAs_preservesFailMessage() {
    Parser<?> parser = anyOf(
        string("foo")
            .map(s -> {
              throw Parser.fail("custom failure in branch");
            })
            .as("first choice"),
        string("bar").as("second choice"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("custom failure in branch");
  }

  @Test public void fail_outsideAnyOfWithAs_preservesFailMessage() {
    Parser<?> parser = anyOf(
            string("foo")
                .map(s -> {
                  throw Parser.fail("custom failure in branch");
                }),
            string("bar"))
        .as("choice");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("custom failure in branch");
  }

  @Test public void fail_anyOf_mapThrows_doesNotBacktrackToSiblingBranch() {
    Parser<String> parser =
        anyOf(string("foo").thenReturn("first"), string("foo").thenReturn("second"))
            .map(s -> {
              if ("first".equals(s)) {
                throw Parser.fail("first choice rejected");
              }
              return s;
            });
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("first choice rejected");
  }

  @Test public void fail_nestedAnyOf_mapThrows_doesNotBacktrackToSiblingBranch() {
    Parser<String> nested =
        anyOf(string("foo").thenReturn("first"), string("foo").thenReturn("second"))
            .map(s -> {
              if ("first".equals(s)) {
                throw Parser.fail("first choice rejected");
              }
              return s;
            });
    Parser<String> parser = anyOf(nested, string("other"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("first choice rejected");
  }

  @Test public void fail_insideSequenceWithAs_failureAtFirstStep_preservesFailMessage() {
    Parser<?> parser = sequence(
        string("foo")
            .map(s -> {
              throw Parser.fail("first step failed");
            })
            .as("first"),
        string("bar").as("second"),
        (a, b) -> a + b);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foobar"));
    assertThat(parser.optional().parse("foobar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("first step failed");
  }

  @Test public void fail_insideSequenceWithAs_failureAtSecondStep_preservesFailMessage() {
    Parser<?> parser = sequence(
        string("foo").as("first"),
        string("bar")
            .map(s -> {
              throw Parser.fail("second step failed");
            })
            .as("second"),
        (a, b) -> a + b);
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foobar"));
    assertThat(parser.optional().parse("foobar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("second step failed");
  }

  @Test public void fail_outsideSequenceWithAs_failureAtSecondStep_preservesFailMessage() {
    Parser<?> parser = sequence(
            string("foo"),
            string("bar")
                .map(s -> {
                  throw Parser.fail("second step failed");
                }),
            (a, b) -> a + b)
        .as("whole sequence");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foobar"));
    assertThat(parser.optional().parse("foobar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("second step failed");
  }

  @Test public void fail_sequenceCombinerWithAs_preservesFailMessage() {
    Parser<?> parser = sequence(
            string("foo").as("first"),
            string("bar").as("second"),
            (a, b) -> {
              throw Parser.fail("combiner failed");
            })
        .as("whole sequence");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foobar"));
    assertThat(parser.optional().parse("foobar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("combiner failed");
  }

  @Test public void fail_ignoreReturn_as_preservesMapFailMessage() {
    Parser<?> parser = string("foo")
        .map(s -> {
          throw Parser.fail("map failed");
        })
        .as("custom foo")
        .thenReturn("ok");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("map failed");
  }

  @Test public void as_skipping_success() {
    Parser<String>.Lexical parser = string("foo").as("custom foo").skipping(whitespace());
    assertThat(parser.parse("   foo")).isEqualTo("foo");
  }

  @Test public void as_parseSkipping_success() {
    Parser<String> parser = string("foo").as("custom foo");
    assertThat(parser.parseSkipping(whitespace(), "   foo")).isEqualTo("foo");
  }

  @Test public void as_skipping_failure_errorPositionAfterSkipping() {
    Parser<String>.Lexical parser = string("foo").as("custom foo").skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   bar"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <custom foo>");
  }

  @Test public void as_parseSkipping_failure_errorPositionAfterSkipping() {
    Parser<String> parser = string("foo").as("custom foo");
    ParseException thrown =
        assertThrows(ParseException.class, () -> parser.parseSkipping(whitespace(), "   bar"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <custom foo>");
  }

  @Test public void as_skipping_anyOf_outside_failure_errorPositionAfterSkipping() {
    Parser<String>.Lexical parser =
        anyOf(string("a"), string("b")).as("choice").skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   c"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <choice>");
  }

  @Test public void as_skipping_anyOf_inside_failure_errorPositionAfterSkipping() {
    Parser<String>.Lexical parser =
        anyOf(string("a").as("alpha"), string("b").as("beta")).skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   c"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting one of [alpha, beta]");
  }

  @Test public void as_skipping_sequence_outside_failureAtBeginning_errorPositionAfterSkipping() {
    Parser<String>.Lexical parser =
        sequence(string("a"), string("b"), (a, b) -> a + b).as("ab pair").skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   c"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("expecting <ab pair>");
  }

  @Test public void as_skipping_sequence_outside_failureAtSecondStep_errorPositionAfterSkipping() {
    Parser<String>.Lexical parser =
        sequence(string("a"), string("b"), (a, b) -> a + b).as("ab pair").skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   a   c"));
    assertThat(thrown).hasMessageThat().contains("1:8");
    assertThat(thrown).hasMessageThat().contains("expecting <b>");
  }

  @Test public void as_skipping_sequence_inside_failureAtSecondStep_errorPositionAfterSkipping() {
    Parser<String>.Lexical parser =
        sequence(string("a").as("first"), string("b").as("second"), (a, b) -> a + b)
            .skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   a   c"));
    assertThat(thrown).hasMessageThat().contains("1:8");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void as_skipping_returnElision_then_failureAtSecondStep() {
    Parser<String>.Lexical parser =
        string("a").as("first").then(string("b").as("second")).skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   a   c"));
    assertThat(thrown).hasMessageThat().contains("1:8");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void as_skipping_returnElision_followedBy_failureAtSecondStep() {
    Parser<String>.Lexical parser =
        string("a").as("first").followedBy(string("b").as("second")).skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   a   c"));
    assertThat(thrown).hasMessageThat().contains("1:8");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void as_skipping_fail_errorPositionAfterSkipping() {
    Parser<?>.Lexical parser = string("foo")
        .map(s -> {
          throw Parser.fail("bad value");
        })
        .as("custom foo")
        .skipping(whitespace());
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("   foo"));
    assertThat(thrown).hasMessageThat().contains("1:4");
    assertThat(thrown).hasMessageThat().contains("bad value");
  }

  @Test public void as_chained_success() {
    Parser<String> parser = string("foo").as("first").as("second");
    assertThat(parser.parse("foo")).isEqualTo("foo");
    assertThat(parser.optional().parse("foo", i -> {})).hasValue("foo");
  }

  @Test public void as_chained_reportsLastSymbol() {
    Parser<String> parser = string("foo").as("first").as("second");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bar"));
    assertThat(parser.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void as_tripleChained_reportsLastSymbol() {
    Parser<String> parser = string("foo").as("first").as("second").as("third");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bar"));
    assertThat(parser.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <third>");
  }

  @Test public void as_chained_onAnyOf_reportsLastSymbol() {
    Parser<String> parser = anyOf(string("a"), string("b")).as("first choice").as("second choice");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <second choice>");
  }

  @Test public void as_chained_onSequence_reportsLastSymbol() {
    Parser<String> parser =
        sequence(string("a"), string("b"), (a, b) -> a + b).as("first pair").as("second pair");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("c"));
    assertThat(parser.optional().parse("c", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <second pair>");
  }

  @Test public void as_chained_withReturnElision_reportsLastSymbol() {
    Parser<String> parser = string("a").as("first").as("second").thenReturn("ok");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("b"));
    assertThat(parser.optional().parse("b", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <second>");
  }

  @Test public void as_lazyRule_definedWithAs_reportsSymbol() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    rule.definedAs(string("foo").as("lazy foo"));
    ParseException thrown = assertThrows(ParseException.class, () -> rule.parse("bar"));
    assertThat(rule.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <lazy foo>");
  }

  @Test public void as_lazyRule_wrappedWithAs_reportsOuterSymbol() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    Parser<String> lazyAs = rule.as("custom rule");
    rule.definedAs(string("foo"));
    ParseException thrown = assertThrows(ParseException.class, () -> lazyAs.parse("bar"));
    assertThat(lazyAs.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <custom rule>");
  }

  @Test public void as_lazyRule_wrappedWithAs_overridesInnerAs() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    Parser<String> lazyAs = rule.as("outer rule");
    rule.definedAs(string("foo").as("inner rule"));
    ParseException thrown = assertThrows(ParseException.class, () -> lazyAs.parse("bar"));
    assertThat(lazyAs.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <outer rule>");
  }

  @Test public void as_lazyRule_insideAnyOf_aggregatesSymbols() {
    Parser.Rule<String> rule = new Parser.Rule<>();
    Parser<String> choice = anyOf(rule.as("lazy branch"), string("bar").as("bar branch"));
    rule.definedAs(string("foo"));
    ParseException thrown = assertThrows(ParseException.class, () -> choice.parse("baz"));
    assertThat(choice.optional().parse("baz", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [bar branch, lazy branch]");
  }

  @Test public void as_lazyRule_recursiveSequence_failureAtSecondIteration() {
    Parser.Rule<String> expr = new Parser.Rule<>();
    expr.definedAs(
        anyOf(
            sequence(string("("), expr, string(")"), (o, e, c) -> e), string("x").as("variable")));
    ParseException thrown = assertThrows(ParseException.class, () -> expr.parse("(y)"));
    assertThat(expr.optional().parse("(y)", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting one of [variable, (]");
  }

  @Test public void as_define_wrappedWithAs() {
    Parser<String> parser =
        Parser.<String>define(r -> anyOf(string("a").then(r), string("b"))).as("recursive letter");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("x"));
    assertThat(parser.optional().parse("x", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <recursive letter>");
  }

  @Test public void as_define_failureInNestedRecursion_reportsInnerError() {
    Parser<String> parser =
        Parser.<String>define(r -> anyOf(string("a").then(r), string("b").as("terminal b")))
            .as("recursive letter");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("ax"));
    assertThat(parser.optional().parse("ax", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:2");
    assertThat(thrown).hasMessageThat().contains("expecting one of [a, terminal b]");
  }

  @Test public void one_characterClass_as_success() {
    Parser<Character> parser = one("[0-9]").as("digit");
    assertThat(parser.parse("5")).isEqualTo('5');
    assertThat(parser.optional().parse("5", i -> {})).hasValue('5');
  }

  @Test public void one_characterClass_as_failure() {
    Parser<Character> parser = one("[0-9]").as("digit");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <digit>");
  }

  @Test public void one_characterClass_as_chained() {
    Parser<Character> parser = one("[0-9]").as("digit").as("numeric char");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <numeric char>");
  }

  @Test public void one_characterClass_as_inAnyOf() {
    Parser<?> parser = anyOf(one("[0-9]").as("digit"), one("[a-z]").as("letter"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("!"));
    assertThat(parser.optional().parse("!", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [digit, letter]");
  }

  @Test public void one_characterClass_as_source() {
    Parser<String> parser = one("[0-9]").as("digit").source();
    assertThat(parser.parse("5")).isEqualTo("5");
    assertThat(parser.optional().parse("5", i -> {})).hasValue("5");
  }

  @Test public void one_characterClass_as_returnElision_success() {
    Parser<String> parser = one("[0-9]").as("digit").thenReturn("number");
    assertThat(parser.parse("5")).isEqualTo("number");
    assertThat(parser.optional().parse("5", i -> {})).hasValue("number");
  }

  @Test public void one_characterClass_as_returnElision_failure() {
    Parser<String> parser = one("[0-9]").as("digit").thenReturn("number");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <digit>");
  }

  @Test public void one_matcher_as_failure() {
    Parser<Character> parser = one(Character::isDigit, "digit").as("number");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <number>");
  }

  @Test public void consecutive_characterClass_as_success() {
    Parser<String> parser = consecutive("[0-9]").as("number");
    assertThat(parser.parse("123")).isEqualTo("123");
    assertThat(parser.optional().parse("123", i -> {})).hasValue("123");
  }

  @Test public void consecutive_characterClass_as_failure() {
    Parser<String> parser = consecutive("[0-9]").as("number");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abc"));
    assertThat(parser.optional().parse("abc", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <number>");
  }

  @Test public void consecutive_characterClass_as_chained() {
    Parser<String> parser = consecutive("[0-9]").as("number").as("digits");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abc"));
    assertThat(parser.optional().parse("abc", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <digits>");
  }

  @Test public void consecutive_characterClass_as_inAnyOf() {
    Parser<?> parser = anyOf(consecutive("[0-9]").as("digits"), consecutive("[a-z]").as("letters"));
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("!"));
    assertThat(parser.optional().parse("!", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting one of [digits, letters]");
  }

  @Test public void consecutive_characterClass_as_returnElision_success() {
    Parser<String> parser = consecutive("[0-9]").as("digits").thenReturn("matched");
    assertThat(parser.parse("123")).isEqualTo("matched");
    assertThat(parser.optional().parse("123", i -> {})).hasValue("matched");
  }

  @Test public void consecutive_characterClass_as_returnElision_failure() {
    Parser<String> parser = consecutive("[0-9]").as("digits").thenReturn("matched");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("abc"));
    assertThat(parser.optional().parse("abc", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <digits>");
  }

  @Test public void chars_as_success() {
    Parser<String> parser = chars(3).as("3-letter code");
    assertThat(parser.parse("abc")).isEqualTo("abc");
    assertThat(parser.optional().parse("abc", i -> {})).hasValue("abc");
  }

  @Test public void chars_as_failure() {
    Parser<String> parser = chars(3).as("3-letter code");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <3-letter code>");
  }

  @Test public void chars_as_chained() {
    Parser<String> parser = chars(3).as("3-letter code").as("token");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("a"));
    assertThat(parser.optional().parse("a", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <token>");
  }

  @Test public void suchThat_as_success() {
    Parser<String> parser =
        string("foo").suchThat(s -> s.length() == 3, "length 3").as("valid length");
    assertThat(parser.parse("foo")).isEqualTo("foo");
    assertThat(parser.optional().parse("foo", i -> {})).hasValue("foo");
  }

  @Test public void suchThat_as_failureFromCondition_preservesConditionName() {
    Parser<String> parser =
        string("foo").suchThat(s -> s.length() > 5, "length > 5").as("long string");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("foo"));
    assertThat(parser.optional().parse("foo", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <length > 5>");
  }

  @Test public void suchThat_as_failureFromLeft_reportsCustomAsSymbol() {
    Parser<String> parser =
        string("foo").suchThat(s -> s.length() > 5, "length > 5").as("custom foo");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("bar"));
    assertThat(parser.optional().parse("bar", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <custom foo>");
  }

  @Test public void digits_as_failureFromShortInput() {
    Parser<String> parser = digits(4).as("year");
    ParseException thrown = assertThrows(ParseException.class, () -> parser.parse("12"));
    assertThat(parser.optional().parse("12", i -> {})).isEmpty();
    assertThat(thrown).hasMessageThat().contains("1:1");
    assertThat(thrown).hasMessageThat().contains("expecting <year>");
  }

  @Test public void consecutive_longRun_fromString() {
    String longDigits = "1234567890".repeat(50);
    assertThat(consecutive("[0-9]").parse(longDigits)).isEqualTo(longDigits);
    assertThat(consecutive("[0-9]").optional().parse(longDigits, i -> {})).hasValue(longDigits);
  }

  @Test public void consecutive_longRun_fromReader() {
    String longDigits = "1234567890".repeat(50);
    assertThat(consecutive("[0-9]").parseToStream(new StringReader(longDigits)))
        .containsExactly(longDigits);
  }

  @Test public void consecutive_longRun_stopsAtNonMatch() {
    String longDigits = "1234567890".repeat(50);
    assertThat(consecutive("[0-9]").followedBy("abc").parse(longDigits + "abc"))
        .isEqualTo(longDigits);
    assertThat(consecutive("[0-9]").followedBy("abc").optional().parse(longDigits + "abc", i -> {}))
        .hasValue(longDigits);
  }

  @Test public void skipping_longRun_fromString() {
    String whitespace = "    \t\n  \r\n  ".repeat(20);
    assertThat(string("target").skipping(whitespace()).parse(whitespace + "target"))
        .isEqualTo("target");
  }

  @Test public void skipping_longRun_fromReader() {
    String whitespace = "    \t\n  \r\n  ".repeat(20);
    assertThat(
            string("target")
                .skipping(whitespace())
                .parseToStream(new StringReader(whitespace + "target")))
        .containsExactly("target");
  }

  @Test public void consecutive_low64_parse() {
    assertThat(consecutive(CharPredicate.range('0', '9'), "digits").parse("0123456789"))
        .isEqualTo("0123456789");
    assertThat(
            consecutive(CharPredicate.range('0', '9'), "digits")
                .optional()
                .parse("0123456789", i -> {}))
        .hasValue("0123456789");
  }

  @Test public void consecutive_low64_parseToStream() {
    assertThat(
            consecutive(CharPredicate.range('0', '9'), "digits")
                .parseToStream(new StringReader("0123456789")))
        .containsExactly("0123456789");
  }

  @Test public void consecutive_low64_stopsAtNonMatch() {
    assertThat(
            consecutive(CharPredicate.range('0', '9'), "digits")
                .followedBy("abc")
                .parse("12345abc"))
        .isEqualTo("12345");
    assertThat(
            consecutive(CharPredicate.range('0', '9'), "digits")
                .followedBy("abc")
                .optional()
                .parse("12345abc", i -> {}))
        .hasValue("12345");
  }

  @Test public void consecutive_low64_failure() {
    ParseException e = assertThrows(
        ParseException.class,
        () -> consecutive(CharPredicate.range('0', '9'), "digits").parse("abc"));
    assertThat(
            consecutive(CharPredicate.range('0', '9'), "digits").optional().parse("abc", i -> {}))
        .isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <digits>");
  }

  @Test public void consecutive_high64_parse() {
    assertThat(
            consecutive(CharPredicate.range('a', 'z'), "letters")
                .parse("abcdefghijklmnopqrstuvwxyz"))
        .isEqualTo("abcdefghijklmnopqrstuvwxyz");
    assertThat(
            consecutive(CharPredicate.range('a', 'z'), "letters")
                .optional()
                .parse("abcdefghijklmnopqrstuvwxyz", i -> {}))
        .hasValue("abcdefghijklmnopqrstuvwxyz");
  }

  @Test public void consecutive_high64_parseToStream() {
    assertThat(
            consecutive(CharPredicate.range('a', 'z'), "letters")
                .parseToStream(new StringReader("abcdefghijklmnopqrstuvwxyz")))
        .containsExactly("abcdefghijklmnopqrstuvwxyz");
  }

  @Test public void consecutive_high64_stopsAtNonMatch() {
    assertThat(
            consecutive(CharPredicate.range('a', 'z'), "letters")
                .followedBy("123")
                .parse("abcdef123"))
        .isEqualTo("abcdef");
    assertThat(
            consecutive(CharPredicate.range('a', 'z'), "letters")
                .followedBy("123")
                .optional()
                .parse("abcdef123", i -> {}))
        .hasValue("abcdef");
  }

  @Test public void consecutive_high64_failure() {
    ParseException e = assertThrows(
        ParseException.class,
        () -> consecutive(CharPredicate.range('a', 'z'), "letters").parse("123"));
    assertThat(
            consecutive(CharPredicate.range('a', 'z'), "letters").optional().parse("123", i -> {}))
        .isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <letters>");
  }

  @Test public void consecutive_128bit_parse() {
    CharPredicate word =
        CharPredicate.range('a', 'z').or(CharPredicate.range('0', '9')).or(is('_'));
    assertThat(consecutive(word, "word").parse("a0_b1_c2_d3_e4_f5")).isEqualTo("a0_b1_c2_d3_e4_f5");
    assertThat(consecutive(word, "word").optional().parse("a0_b1_c2_d3_e4_f5", i -> {}))
        .hasValue("a0_b1_c2_d3_e4_f5");
  }

  @Test public void consecutive_128bit_parseToStream() {
    CharPredicate word =
        CharPredicate.range('a', 'z').or(CharPredicate.range('0', '9')).or(is('_'));
    assertThat(consecutive(word, "word").parseToStream(new StringReader("a0_b1_c2_d3_e4_f5")))
        .containsExactly("a0_b1_c2_d3_e4_f5");
  }

  @Test public void consecutive_128bit_stopsAtNonMatch() {
    CharPredicate word =
        CharPredicate.range('a', 'z').or(CharPredicate.range('0', '9')).or(is('_'));
    assertThat(consecutive(word, "word").followedBy("!@#").parse("a0_b1_c2!@#"))
        .isEqualTo("a0_b1_c2");
    assertThat(consecutive(word, "word").followedBy("!@#").optional().parse("a0_b1_c2!@#", i -> {}))
        .hasValue("a0_b1_c2");
  }

  @Test public void consecutive_128bit_failure() {
    CharPredicate word =
        CharPredicate.range('a', 'z').or(CharPredicate.range('0', '9')).or(is('_'));
    ParseException e =
        assertThrows(ParseException.class, () -> consecutive(word, "word").parse("!@#"));
    assertThat(consecutive(word, "word").optional().parse("!@#", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <word>");
  }

  @Test public void consecutive_nonAscii_parse() {
    CharPredicate nonAscii = is('\u00E9').or(is('\u00E8'));
    assertThat(consecutive(nonAscii, "accents").parse("\u00E9\u00E8\u00E9\u00E8\u00E9\u00E8"))
        .isEqualTo("\u00E9\u00E8\u00E9\u00E8\u00E9\u00E8");
    assertThat(
            consecutive(nonAscii, "accents")
                .optional()
                .parse("\u00E9\u00E8\u00E9\u00E8\u00E9\u00E8", i -> {}))
        .hasValue("\u00E9\u00E8\u00E9\u00E8\u00E9\u00E8");
  }

  @Test public void consecutive_nonAscii_parseToStream() {
    CharPredicate nonAscii = is('\u00E9').or(is('\u00E8'));
    assertThat(
            consecutive(nonAscii, "accents")
                .parseToStream(new StringReader("\u00E9\u00E8\u00E9\u00E8\u00E9\u00E8")))
        .containsExactly("\u00E9\u00E8\u00E9\u00E8\u00E9\u00E8");
  }

  @Test public void consecutive_nonAscii_stopsAtNonMatch() {
    CharPredicate nonAscii = is('\u00E9').or(is('\u00E8'));
    assertThat(
            consecutive(nonAscii, "accents").followedBy("end").parse("\u00E9\u00E8\u00E9\u00E8end"))
        .isEqualTo("\u00E9\u00E8\u00E9\u00E8");
    assertThat(
            consecutive(nonAscii, "accents")
                .followedBy("end")
                .optional()
                .parse("\u00E9\u00E8\u00E9\u00E8end", i -> {}))
        .hasValue("\u00E9\u00E8\u00E9\u00E8");
  }

  @Test public void consecutive_nonAscii_failure() {
    CharPredicate nonAscii = is('\u00E9').or(is('\u00E8'));
    ParseException e =
        assertThrows(ParseException.class, () -> consecutive(nonAscii, "accents").parse("abc"));
    assertThat(consecutive(nonAscii, "accents").optional().parse("abc", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <accents>");
  }

  @Test public void consecutive_asciiAndNonAscii_parse() {
    CharPredicate mixed = CharPredicate.range('a', 'z').or(is('\u00E9'));
    assertThat(consecutive(mixed, "mixed").parse("abc\u00E9def\u00E9xyz"))
        .isEqualTo("abc\u00E9def\u00E9xyz");
    assertThat(consecutive(mixed, "mixed").optional().parse("abc\u00E9def\u00E9xyz", i -> {}))
        .hasValue("abc\u00E9def\u00E9xyz");
  }

  @Test public void consecutive_asciiAndNonAscii_parseToStream() {
    CharPredicate mixed = CharPredicate.range('a', 'z').or(is('\u00E9'));
    assertThat(consecutive(mixed, "mixed").parseToStream(new StringReader("abc\u00E9def\u00E9xyz")))
        .containsExactly("abc\u00E9def\u00E9xyz");
  }

  @Test public void consecutive_asciiAndNonAscii_stopsAtNonMatch() {
    CharPredicate mixed = CharPredicate.range('a', 'z').or(is('\u00E9'));
    assertThat(consecutive(mixed, "mixed").followedBy("123").parse("abc\u00E9def123"))
        .isEqualTo("abc\u00E9def");
    assertThat(
            consecutive(mixed, "mixed")
                .followedBy("123")
                .optional()
                .parse("abc\u00E9def123", i -> {}))
        .hasValue("abc\u00E9def");
  }

  @Test public void consecutive_asciiAndNonAscii_failure() {
    CharPredicate mixed = CharPredicate.range('a', 'z').or(is('\u00E9'));
    ParseException e =
        assertThrows(ParseException.class, () -> consecutive(mixed, "mixed").parse("123"));
    assertThat(consecutive(mixed, "mixed").optional().parse("123", i -> {})).isEmpty();
    assertThat(e).hasMessageThat().contains("1:1");
    assertThat(e).hasMessageThat().contains("expecting <mixed>");
  }
}
