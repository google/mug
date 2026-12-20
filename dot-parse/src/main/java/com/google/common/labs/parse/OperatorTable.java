/*****************************************************************************
 * Copyright (C) google.com                                                  *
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
package com.google.common.labs.parse;

import static com.google.common.labs.parse.Parser.string;
import static com.google.common.labs.parse.Utils.checkArgument;
import static java.util.Comparator.reverseOrder;
import static java.util.Objects.requireNonNull;

import com.google.common.labs.parse.Parsers.Suffix;
import com.google.errorprone.annotations.CanIgnoreReturnValue;
import com.google.mu.util.stream.BiStream;
import com.google.mu.util.stream.MoreStreams;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.BinaryOperator;
import java.util.function.UnaryOperator;

/**
 * Provides a fluent API for building an operator precedence grammar.
 *
 * <p>For example, to build a simple calculator parser, you can implement it as:
 *
 * <pre>{@code
 * Parser<Integer> calculator = new OperatorTable<Integer>()
 *     .leftAssociative("+", (l, r) -> l + r, 10)
 *     .leftAssociative("-", (l, r) -> l - r, 10)
 *     .leftAssociative("*", (l, r) -> l * r, 20)
 *     .rightAssociative("^", (l, r) -> pow(l, r), 30)
 *     .prefix("-", n -> -n, 40)
 *     .postfix("++", n -> n + 1, 40)
 *     .postfix("--", n -> n - 1, 40)
 *     .build(consecutive(DIGIT, "number").map(Integer::parseInt));
 *
 * calculator.parse("1+2*3^2") // 19
 * calculator.parseSkipping(whitespace(), "1 + 2") // 3
 * }</pre>
 */
public final class OperatorTable<T> {
  private final Map<Integer, Prefix<T>> prefixTable = new HashMap<>();
  private final Map<Integer, Postfix<T>> postfixTable = new HashMap<>();
  private final Map<Integer, Infixl<T>> infixlTable = new HashMap<>();
  private final Map<Integer, Infixn<T>> infixnTable = new HashMap<>();
  private final Map<Integer, Infixr<T>> infixrTable = new HashMap<>();
  private final Set<String> prefixOperators = new HashSet<>();
  private final Set<String> postfixOperators = new HashSet<>();
  private final Set<String> infixOperators = new HashSet<>();

  public OperatorTable() {}

  /**
   * Adds a prefix operator with the given precedence to the table. The higher {@code precedence}
   * value the higher precedence it is.
   *
   * @throws IllegalArgumentException if {@code op} is empty or has already been registered as a
   *     prefix operator.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> prefix(String op, UnaryOperator<T> operator, int precedence) {
    Parser<UnaryOperator<T>> parser = string(op).thenReturn(requireNonNull(operator));
    checkArgument(prefixOperators.add(op), "duplicate prefix operator: %s", op);
    return prefix(parser, precedence);
  }

  /**
   * Adds a prefix operator with the given precedence to the table. The higher {@code precedence}
   * value the higher precedence it is.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> prefix(Parser<? extends UnaryOperator<T>> operator, int precedence) {
    requireNonNull(operator);
    prefixTable.computeIfAbsent(precedence, k -> new Prefix<T>()).add(operator);
    return this;
  }

  /**
   * Adds a postfix operator with the given precedence to the table. The higher {@code precedence}
   * value the higher precedence it is.
   *
   * @throws IllegalArgumentException if {@code op} is empty or has already been registered as a
   *     postfix operator.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> postfix(String op, UnaryOperator<T> operator, int precedence) {
    Parser<UnaryOperator<T>> parser = string(op).thenReturn(requireNonNull(operator));
    checkArgument(postfixOperators.add(op), "duplicate postfix operator: %s", op);
    return postfix(parser, precedence);
  }

  /**
   * Adds a postfix operator with the given precedence to the table. This operator will call {@code
   * postfixFunction.apply(operand, postfixValue)}, where {@code postfixValue} is the result of the
   * postfix {@code operator} parser. The higher {@code precedence} value the higher precedence it
   * is.
   *
   * <p>This method is particularly useful to express otherwise-left-recursive grammars. For
   * example, if you need to parse Java method invocations such as {@code
   * expression.doSomething(foo, bar)}, the receiver part is an expression and the method invocation
   * is also an expression, resulting in a left recursive grammar. Using {@code
   * OperatorTable.postfix()}, you basically think of the {@code .doSomething(foo, bar)} part as an
   * abstract postfix operator that turns an expression into another expression:
   *
   * <pre>{@code
   * Parser<Expression> expression = Parser.define(
   *     rule -> {  // recursive because the parameters are also expressions
   *       Parser<FunctionInvocation> invocation = Parser.sequence(
   *           word(), rule.zeroOrMoreDelimitedBy(",").between("(", ")"),
   *           FunctionInvocation::new);
   *       return new OperatorTable<Expression>()
   *           // Assuming you have the following constructor:
   *           //   MethodCall(Expression receiver, FunctionInvocation invocation);
   *           .postfix(string(".").then(invocation), MethodCall::new, 10)
   *           ... // other operators
   *           .build();
   *     });
   * }</pre>
   *
   * @since 9.5
   */
  @CanIgnoreReturnValue
  public <S> OperatorTable<T> postfix(
      Parser<S> operator, BiFunction<? super T, ? super S, ? extends T> postfixFunction,
      int precedence) {
    return postfix(Suffix.postfix(operator, postfixFunction), precedence);
  }

  /**
   * Adds a postfix operator with the given precedence to the table. The higher {@code precedence}
   * value the higher precedence it is.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> postfix(Parser<? extends UnaryOperator<T>> operator, int precedence) {
    requireNonNull(operator);
    postfixTable.computeIfAbsent(precedence, k -> new Postfix<T>()).add(operator);
    return this;
  }

  /**
   * Adds a left-associative infix operator with the given precedence to the table. The higher
   * {@code precedence} value the higher precedence it is.
   *
   * @throws IllegalArgumentException if {@code op} is empty or has already been registered as an
   *     infix operator.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> leftAssociative(String op, BinaryOperator<T> operator, int precedence) {
    Parser<BinaryOperator<T>> parser = string(op).thenReturn(requireNonNull(operator));
    checkArgument(infixOperators.add(op), "duplicate infix operator: %s", op);
    return leftAssociative(parser, precedence);
  }

  /**
   * Adds a left-associative infix operator with the given precedence to the table. The higher
   * {@code precedence} value the higher precedence it is.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> leftAssociative(
      Parser<? extends BinaryOperator<T>> operator, int precedence) {
    requireNonNull(operator);
    infixlTable.computeIfAbsent(precedence, k -> new Infixl<T>()).add(operator);
    return this;
  }

  /**
   * Adds a non-associative infix operator (e.g. a comparison operator like '>'), with the given
   * precedence to the table. The higher {@code precedence} value the higher precedence it is.
   *
   * @throws IllegalArgumentException if {@code op} is empty or has already been registered as an
   *     infix operator.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> nonAssociative(String op, BinaryOperator<T> operator, int precedence) {
    Parser<BinaryOperator<T>> parser = string(op).thenReturn(requireNonNull(operator));
    checkArgument(infixOperators.add(op), "duplicate infix operator: %s", op);
    return nonAssociative(parser, precedence);
  }

  /**
   * Adds a non-associative infix operator (e.g. a comparison operator like '>'), with the given
   * precedence to the table. The higher {@code precedence} value the higher precedence it is.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> nonAssociative(
      Parser<? extends BinaryOperator<T>> operator, int precedence) {
    requireNonNull(operator);
    infixnTable.computeIfAbsent(precedence, k -> new Infixn<T>()).add(operator);
    return this;
  }

  /**
   * Adds a right-associative infix operator with the given precedence to the table. The higher
   * {@code precedence} value the higher precedence it is.
   *
   * @throws IllegalArgumentException if {@code op} is empty or has already been registered as an
   *     infix operator.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> rightAssociative(String op, BinaryOperator<T> operator, int precedence) {
    Parser<BinaryOperator<T>> parser = string(op).thenReturn(requireNonNull(operator));
    checkArgument(infixOperators.add(op), "duplicate infix operator: %s", op);
    return rightAssociative(parser, precedence);
  }

  /**
   * Adds a right-associative infix operator with the given precedence to the table. The higher
   * {@code precedence} value the higher precedence it is.
   */
  @CanIgnoreReturnValue
  public OperatorTable<T> rightAssociative(
      Parser<? extends BinaryOperator<T>> operator, int precedence) {
    requireNonNull(operator);
    infixrTable.computeIfAbsent(precedence, k -> new Infixr<T>()).add(operator);
    return this;
  }

  /** Builds a parser with the configured operators applied to the given operand. */
  public Parser<T> build(Parser<? extends T> operand) {
    Parser<T> result = Parser.covariant(requireNonNull(operand));
    // higher precedence first and then stable order by
    // prefix -> postfix -> infixl - > infixn - > infixr
    for (OperatorGroup<T> group : MoreStreams.iterateOnce(
        BiStream.concat(prefixTable, postfixTable, infixlTable, infixnTable, infixrTable)
            .sortedByKeys(reverseOrder())
            .values())) {
      result = group.makeExpressionParser(result);
    }
    return result;
  }

  private interface OperatorGroup<T> {
    Parser<T> makeExpressionParser(Parser<T> operand);
  }

  private static final class Prefix<T> extends Unary<T> {
    @Override public Parser<T> makeExpressionParser(Parser<T> operand) {
      return Suffix.withPrefixes(opParser(), operand);
    }
  }

  private static final class Postfix<T> extends Unary<T> {
    @Override public Parser<T> makeExpressionParser(Parser<T> operand) {
      return operand.followedByZeroOrMore(opParser());
    }
  }

  private static final class Infixl<T> extends Binary<T> {
    @Override public Parser<T> makeExpressionParser(Parser<T> operand) {
      return operand.followedByZeroOrMore(opWithRightHandSide(operand));
    }
  }

  private static final class Infixn<T> extends Binary<T> {
    @Override public Parser<T> makeExpressionParser(Parser<T> operand) {
      return operand.withOptionalSuffix(opWithRightHandSide(operand));
    }
  }

  private static final class Infixr<T> extends Binary<T> {
    @Override public Parser<T> makeExpressionParser(Parser<T> operand) {
      return Parser.sequence(
          operand,
          Parser.sequence(opParser(), operand, Rhs::new).zeroOrMore(),
          (left, rights) -> {
            if (rights.isEmpty()) {
              return left;
            }
            T result = rights.getLast().value();
            for (int i = rights.size() - 1; i > 0; i--) {
              result = rights.get(i).op().apply(rights.get(i - 1).value(), result);
            }
            return rights.get(0).op().apply(left, result);
          });
    }

    private record Rhs<T>(BinaryOperator<T> op, T value) {}
  }

  private abstract static class Unary<T> implements OperatorGroup<T> {
    private final List<Parser<? extends UnaryOperator<T>>> peers = new ArrayList<>();

    final void add(Parser<? extends UnaryOperator<T>> op) {
      peers.add(op);
    }

    final Parser<UnaryOperator<T>> opParser() {
      return peers.stream().collect(Parser.or());
    }
  }

  private abstract static class Binary<T> implements OperatorGroup<T> {
    private final List<Parser<? extends BinaryOperator<T>>> peers = new ArrayList<>();

    final void add(Parser<? extends BinaryOperator<T>> op) {
      peers.add(op);
    }

    final Parser<UnaryOperator<T>> opWithRightHandSide(Parser<T> operand) {
      return Parser.sequence(opParser(), operand, (op, right) -> left -> op.apply(left, right));
    }

    final Parser<BinaryOperator<T>> opParser() {
      return peers.stream().collect(Parser.or());
    }
  }
}
