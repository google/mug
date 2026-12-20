package com.google.common.labs.parse;

import static com.google.common.labs.parse.Parser.digits;
import static com.google.common.labs.parse.Parser.string;
import static com.google.common.labs.parse.Parser.word;
import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.google.common.testing.NullPointerTester;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class OperatorTableTest {
  private final OperatorTable<Integer> operatorTable = new OperatorTable<Integer>()
      .leftAssociative("+", (l, r) -> l + r, 1)
      .leftAssociative("-", (l, r) -> l - r, 1)
      .leftAssociative("*", (l, r) -> l * r, 2)
      .rightAssociative("^", (l, r) -> (int) Math.pow(l, r), 3)
      .nonAssociative(">", (l, r) -> l > r ? 1 : 0, 0)
      .prefix("-", n -> -n, 10)
      .postfix("++", n -> n + 1, 8);

  @Test
  public void simpleCalculator_noOperator() {
    assertThat(parse(" 10")).isEqualTo(10);
  }

  @Test
  public void simpleCalculator_leftAssociativeInfix() {
    assertThat(parse("1+2 ")).isEqualTo(3);
    assertThat(parse("1 + 2 + 3")).isEqualTo(6);
    assertThat(parse("1 - 2 + 3")).isEqualTo(2);
    assertThat(parse("1 + 2 * 3 ^ 2")).isEqualTo(19);
  }

  @Test
  public void simpleCalculator_rightAssociativeInfix() {
    assertThat(parse("2 ^ 3 ")).isEqualTo(8);
    assertThat(parse("1 + 2 ^ 3")).isEqualTo(9);
    assertThat(parse("1 - -2 ^ 2")).isEqualTo(-3);
    assertThat(parse("2 ^ 3 ^ 2")).isEqualTo(512);
    assertThat(parse("1 + 2 * 3 ^ 2")).isEqualTo(19);
  }

  @Test
  public void simpleCalculator_nonAssociativeInfix() {
    assertThat(parse("2 > 1 + 2 ^ 2")).isEqualTo(0);
    assertThat(parse("1 + 2 > 2")).isEqualTo(1);
    assertThrows(Parser.ParseException.class, () -> parse("3 > 2 > 1"));
  }

  @Test
  public void simpleCalculator_prefix() {
    assertThat(parse("-1")).isEqualTo(-1);
    assertThat(parse("-1 + -2 - 3")).isEqualTo(-6);
    assertThat(parse("-1 - -2 + 3")).isEqualTo(4);
    assertThat(parse("-1 + --2 - 3")).isEqualTo(-2);
  }

  @Test
  public void simpleCalculator_postfix() {
    assertThat(parse("-1++")).isEqualTo(0);
    assertThat(parse("1 - 3++")).isEqualTo(-3);
    assertThat(parse("1 - 3++++")).isEqualTo(-4);
  }

  @Test
  public void simpleCalculator_withRecursion() {
    assertThat(parse("(-1)")).isEqualTo(-1);
    assertThat(parse("-1 - (-2 + 3)")).isEqualTo(-2);
  }

  @Test
  public void simpleCalculator_multilines() {
    String code =
        """
        ((1 + 2)
           * (3 + 4))
            - ((9 + 10) * (11 + 12))
        """;
    assertThat(parse(code)).isEqualTo(-416);
  }

  @Test
  public void simpleCalculator_missingOperator() {
    Parser.ParseException e = assertThrows(Parser.ParseException.class, () -> parse("(12 34)"));
    assertThat(e).hasMessageThat()
        .isEqualTo(
            """
            at 1:5: expecting <)>, encountered:
                (12 34)
                    ^
            """);
  }

  @Test
  public void simpleCalculator_missingOperand() {
    String code = "123 +";
    Parser.ParseException e = assertThrows(Parser.ParseException.class, () -> parse(code));
    assertThat(e).hasMessageThat()
        .isEqualTo(
            """
            at 1:6: expecting one of [digits, (, -], encountered:
                123 +
                     ^
            """);
  }

  @Test
  public void simpleCalculator_missingClosingParenthesis() {
    String code = "(1 + 2";
    Parser.ParseException e = assertThrows(Parser.ParseException.class, () -> parse(code));
    assertThat(e).hasMessageThat()
        .isEqualTo(
            """
            at 1:7: expecting <)>, encountered:
                (1 + 2
                      ^
            """);
  }

  @Test
  public void testPostfix_parserWithBiFunction() {
    Parser<Expr> memberAccess = Parser.define(
        expr -> new OperatorTable<Expr>()
            .postfix(string(".").then(word()), Call::new, 1)
            .build(word().map(Var::new)));
    assertThat(memberAccess.parse("a.b")).isEqualTo(new Call(new Var("a"), "b"));
    assertThat(memberAccess.parse("a.b.c")).isEqualTo(new Call(new Call(new Var("a"), "b"), "c"));
  }

  private sealed interface Expr permits Var, Call {}

  private record Var(String name) implements Expr {}

  private record Call(Expr callee, String name) implements Expr {}

  @Test
  public void build_nullOperandOnEmptyTable_throwsNullPointerException() {
    assertThrows(NullPointerException.class, () -> new OperatorTable<Integer>().build(null));
  }

  @Test
  public void prefix_nullParser_doesNotCorruptTable() {
    OperatorTable<Integer> table = new OperatorTable<>();
    assertThrows(NullPointerException.class, () -> table.prefix(null, 1));
    assertThat(table.build(digits().map(Integer::parseInt)).parse("42")).isEqualTo(42);
  }

  @Test
  public void postfix_nullParser_doesNotCorruptTable() {
    OperatorTable<Integer> table = new OperatorTable<>();
    assertThrows(NullPointerException.class, () -> table.postfix(null, 1));
    assertThat(table.build(digits().map(Integer::parseInt)).parse("42")).isEqualTo(42);
  }

  @Test
  public void leftAssociative_nullParser_doesNotCorruptTable() {
    OperatorTable<Integer> table = new OperatorTable<>();
    assertThrows(NullPointerException.class, () -> table.leftAssociative(null, 1));
    assertThat(table.build(digits().map(Integer::parseInt)).parse("42")).isEqualTo(42);
  }

  @Test
  public void nonAssociative_nullParser_doesNotCorruptTable() {
    OperatorTable<Integer> table = new OperatorTable<>();
    assertThrows(NullPointerException.class, () -> table.nonAssociative(null, 1));
    assertThat(table.build(digits().map(Integer::parseInt)).parse("42")).isEqualTo(42);
  }

  @Test
  public void rightAssociative_nullParser_doesNotCorruptTable() {
    OperatorTable<Integer> table = new OperatorTable<>();
    assertThrows(NullPointerException.class, () -> table.rightAssociative(null, 1));
    assertThat(table.build(digits().map(Integer::parseInt)).parse("42")).isEqualTo(42);
  }

  @Test
  public void duplicatePrefix_samePrecedence_throws() {
    OperatorTable<Integer> table = new OperatorTable<Integer>().prefix("-", n -> -n, 10);
    IllegalArgumentException thrown =
        assertThrows(IllegalArgumentException.class, () -> table.prefix("-", n -> n * 2, 10));
    assertThat(thrown).hasMessageThat().contains("-");
    assertThat(table.build(digits().map(Integer::parseInt)).parse("-5")).isEqualTo(-5);
  }

  @Test
  public void duplicatePrefix_differentPrecedence_throws() {
    OperatorTable<Integer> table = new OperatorTable<Integer>().prefix("-", n -> -n, 10);
    IllegalArgumentException thrown =
        assertThrows(IllegalArgumentException.class, () -> table.prefix("-", n -> n * 2, 20));
    assertThat(thrown).hasMessageThat().contains("-");
    assertThat(table.build(digits().map(Integer::parseInt)).parse("-5")).isEqualTo(-5);
  }

  @Test
  public void duplicatePostfix_samePrecedence_throws() {
    OperatorTable<Integer> table = new OperatorTable<Integer>().postfix("++", n -> n + 1, 10);
    IllegalArgumentException thrown =
        assertThrows(IllegalArgumentException.class, () -> table.postfix("++", n -> n + 2, 10));
    assertThat(thrown).hasMessageThat().contains("++");
    assertThat(table.build(digits().map(Integer::parseInt)).parse("5++")).isEqualTo(6);
  }

  @Test
  public void duplicatePostfix_differentPrecedence_throws() {
    OperatorTable<Integer> table = new OperatorTable<Integer>().postfix("++", n -> n + 1, 10);
    IllegalArgumentException thrown =
        assertThrows(IllegalArgumentException.class, () -> table.postfix("++", n -> n + 2, 20));
    assertThat(thrown).hasMessageThat().contains("++");
    assertThat(table.build(digits().map(Integer::parseInt)).parse("5++")).isEqualTo(6);
  }

  @Test
  public void duplicateInfix_sameAssociativity_throws() {
    OperatorTable<Integer> left = new OperatorTable<Integer>().leftAssociative("+", Integer::sum, 1);
    assertThat(
            assertThrows(
                IllegalArgumentException.class, () -> left.leftAssociative("+", (a, b) -> a, 1)))
        .hasMessageThat()
        .contains("+");
    assertThat(
            assertThrows(
                IllegalArgumentException.class, () -> left.leftAssociative("+", (a, b) -> a, 2)))
        .hasMessageThat()
        .contains("+");
    assertThat(left.build(digits().map(Integer::parseInt)).parse("2+3")).isEqualTo(5);

    OperatorTable<Integer> non =
        new OperatorTable<Integer>().nonAssociative(">", (a, b) -> a > b ? 1 : 0, 1);
    assertThat(
            assertThrows(
                IllegalArgumentException.class, () -> non.nonAssociative(">", (a, b) -> 0, 1)))
        .hasMessageThat()
        .contains(">");
    assertThat(
            assertThrows(
                IllegalArgumentException.class, () -> non.nonAssociative(">", (a, b) -> 0, 2)))
        .hasMessageThat()
        .contains(">");
    assertThat(non.build(digits().map(Integer::parseInt)).parse("3>2")).isEqualTo(1);

    OperatorTable<Integer> right =
        new OperatorTable<Integer>().rightAssociative("^", (a, b) -> (int) Math.pow(a, b), 1);
    assertThat(
            assertThrows(
                IllegalArgumentException.class, () -> right.rightAssociative("^", (a, b) -> a, 1)))
        .hasMessageThat()
        .contains("^");
    assertThat(
            assertThrows(
                IllegalArgumentException.class, () -> right.rightAssociative("^", (a, b) -> a, 2)))
        .hasMessageThat()
        .contains("^");
    assertThat(right.build(digits().map(Integer::parseInt)).parse("2^3")).isEqualTo(8);
  }

  @Test
  public void duplicateInfix_acrossAssociativities_throws() {
    OperatorTable<Integer> fromLeft =
        new OperatorTable<Integer>().leftAssociative("+", Integer::sum, 1);
    assertThat(
            assertThrows(
                IllegalArgumentException.class, () -> fromLeft.nonAssociative("+", (a, b) -> a, 1)))
        .hasMessageThat()
        .contains("+");
    assertThat(
            assertThrows(
                IllegalArgumentException.class,
                () -> fromLeft.rightAssociative("+", (a, b) -> a, 2)))
        .hasMessageThat()
        .contains("+");

    OperatorTable<Integer> fromNon =
        new OperatorTable<Integer>().nonAssociative("=", (a, b) -> a.equals(b) ? 1 : 0, 1);
    assertThat(
            assertThrows(
                IllegalArgumentException.class, () -> fromNon.leftAssociative("=", (a, b) -> a, 2)))
        .hasMessageThat()
        .contains("=");
    assertThat(
            assertThrows(
                IllegalArgumentException.class,
                () -> fromNon.rightAssociative("=", (a, b) -> a, 1)))
        .hasMessageThat()
        .contains("=");

    OperatorTable<Integer> fromRight =
        new OperatorTable<Integer>().rightAssociative("^", (a, b) -> (int) Math.pow(a, b), 1);
    assertThat(
            assertThrows(
                IllegalArgumentException.class,
                () -> fromRight.leftAssociative("^", (a, b) -> a, 1)))
        .hasMessageThat()
        .contains("^");
    assertThat(
            assertThrows(
                IllegalArgumentException.class,
                () -> fromRight.nonAssociative("^", (a, b) -> a, 2)))
        .hasMessageThat()
        .contains("^");
  }

  @Test
  public void sameLiteralAcrossDifferentRoles_allowed() {
    Parser<Integer> parser = new OperatorTable<Integer>()
        .prefix("-", n -> -n, 30)
        .leftAssociative("-", (a, b) -> a - b, 20)
        .postfix("-", n -> n - 1, 10)
        .build(digits().map(Integer::parseInt));
    assertThat(parser.parseSkipping(Character::isWhitespace, "-5 - 2-")).isEqualTo(-8);

    Parser<Integer> preAndPost = new OperatorTable<Integer>()
        .prefix("++", n -> n + 10, 20)
        .postfix("++", n -> n + 1, 10)
        .build(digits().map(Integer::parseInt));
    assertThat(preAndPost.parse("++5++")).isEqualTo(16);

    Parser<Integer> prefixAndNonAssoc = new OperatorTable<Integer>()
        .prefix("~", n -> -n, 20)
        .nonAssociative("~", (a, b) -> a + b, 10)
        .build(digits().map(Integer::parseInt));
    assertThat(prefixAndNonAssoc.parse("~1~2")).isEqualTo(1);

    Parser<Integer> postfixAndRightAssoc = new OperatorTable<Integer>()
        .rightAssociative("!", (a, b) -> a + b, 20)
        .postfix("!", n -> n * 2, 10)
        .build(digits().map(Integer::parseInt));
    assertThat(postfixAndRightAssoc.parse("3!4!")).isEqualTo(14);
  }

  @Test
  public void literalRegistration_failedNullOperator_doesNotReserveLiteral() {
    OperatorTable<Integer> table = new OperatorTable<>();
    assertThrows(NullPointerException.class, () -> table.prefix("-", null, 10));
    assertThrows(NullPointerException.class, () -> table.postfix("++", null, 10));
    assertThrows(NullPointerException.class, () -> table.leftAssociative("+", null, 10));
    assertThrows(NullPointerException.class, () -> table.nonAssociative(">", null, 10));
    assertThrows(NullPointerException.class, () -> table.rightAssociative("^", null, 10));

    Parser<Integer> parser = table
        .prefix("-", n -> -n, 30)
        .postfix("++", n -> n + 1, 25)
        .leftAssociative("+", Integer::sum, 10)
        .nonAssociative(">", (a, b) -> a > b ? 1 : 0, 5)
        .rightAssociative("^", (a, b) -> (int) Math.pow(a, b), 20)
        .build(digits().map(Integer::parseInt));
    assertThat(parser.parseSkipping(Character::isWhitespace, "-1 + 2++ ^ 2 > 0")).isEqualTo(1);
  }

  @Test
  public void literalRegistration_duplicateWithNullOperator_throwsNullPointerException() {
    OperatorTable<Integer> table = new OperatorTable<Integer>()
        .prefix("-", n -> -n, 10)
        .postfix("++", n -> n + 1, 10)
        .leftAssociative("+", Integer::sum, 10);
    assertThrows(NullPointerException.class, () -> table.prefix("-", null, 10));
    assertThrows(NullPointerException.class, () -> table.postfix("++", null, 10));
    assertThrows(NullPointerException.class, () -> table.leftAssociative("+", null, 10));
    assertThrows(NullPointerException.class, () -> table.nonAssociative("+", null, 10));
    assertThrows(NullPointerException.class, () -> table.rightAssociative("+", null, 10));
  }

  @Test
  public void testNulls() {
    OperatorTable<Integer> emptyTable = new OperatorTable<>();
    new NullPointerTester()
        .setDefault(String.class, "op")
        .setDefault(Parser.class, Parser.string("a"))
        .testAllPublicInstanceMethods(emptyTable);
    assertThat(emptyTable.build(digits().map(Integer::parseInt)).parse("42")).isEqualTo(42);

    new NullPointerTester()
        .setDefault(String.class, "op")
        .setDefault(Parser.class, Parser.string("a"))
        .testAllPublicInstanceMethods(operatorTable);
  }

  private int parse(String input) {
    Parser<Integer> calculator = Parser.define(
        expr -> operatorTable.build(expr.between("(", ")").or(digits().map(Integer::parseInt))));
    return calculator.parseSkipping(Character::isWhitespace, input);
  }
}
