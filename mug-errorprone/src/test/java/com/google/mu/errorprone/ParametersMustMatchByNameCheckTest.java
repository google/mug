package com.google.mu.errorprone;

import com.google.errorprone.CompilationTestHelper;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

@RunWith(JUnit4.class)
public final class ParametersMustMatchByNameCheckTest {
  private final CompilationTestHelper helper =
      CompilationTestHelper.newInstance(ParametersMustMatchByNameCheck.class, getClass());

  @Test public void multilineArg_endsOnSameLineAsOtherArgs() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ParametersMustMatchByName;

            class Test {
              @ParametersMustMatchByName
              void resize(int width, int height, int depth) {}

              void test(int width, int height, int depth) {
                resize(
                    width +
                        1, height, depth); // depth
              }
            }
            """)
        .doTest();
  }

  @Test public void trailingComment_carriageReturnLineSeparators() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ParametersMustMatchByName;

            class Test {
              @ParametersMustMatchByName
              void resize(int width, int height, int depth) {}

              void test(int width, int height, int depth) {
                resize(
                    width, // width
                    height, depth);
              }
            }
            """.replace('\n', '\r'))
        .doTest();
  }

  @Test public void multilineArg_endsOnSameLineAsMismatchedArgs() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ParametersMustMatchByName;

            class Test {
              @ParametersMustMatchByName
              void resize(int width, int height, int depth) {}

              void test(int width, int height, int depth) {
                resize(
                    width +
                        // BUG: Diagnostic contains: must match parameter name `height`
                        1, depth, height); // height
              }
            }
            """)
        .doTest();
  }

  @Test public void onMethod_argsInWrongOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "",
            "  void callSite(int height, int width) {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        height,",
            "        width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_parametersMatchExactly() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "",
            "  void callSite(int height, int width) {",
            "    test(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_parametersMatchByComment() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "",
            "  void callSite(int height, int width) {",
            "    test(/* width */ 1, /* height= */ 2);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_parametersMatch_ignoreCommonPrefixes() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  interface Bean {",
            "    int getWidth();",
            "    int getHeight();",
            "    boolean isActive();",
            "  }",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height, boolean isActive) {}",
            "",
            "  void callSite(Bean bean) {",
            "    test(bean.getWidth(), bean.getHeight(), bean.isActive());",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_varargs_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int... nums) {}",
            "  void callSite(int a, int b) {",
            "    test(a, b);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_regularArgsFollowedByVarargs_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String message, int... nums) {}",
            "  void callSite(String message, int a, int b) {",
            "    test(message, a, b);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_regularArgsFollowedByVarargs_regularArgWrong_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String message, int... nums) {}",
            "  void callSite(String s, int a, int b) {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        s,",
            "        a, b);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_varargsCollidesWithType_unnamedLiteral_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String message, String... tags) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        \"hello\",",
            "        \"tag1\");",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_varargsCollidesWithType_namedByComment_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String message, String... tags) {}",
            "  void callSite() {",
            "    test(/* message= */ \"hello\", \"tag1\");",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_varargsCollidesWithType_singleArgUnnamedLiteral_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String message, String... tags) {}",
            "  void callSite() {",
            "    test(\"hello\");",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_regularLiteralArgsFollowedByVarargs_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String message, int n, double... nums) {}",
            "  void callSite(String message, double a, double b) {",
            "    test(\"foo\", 0, a, b);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_withVarargs_twoLiteralsOfSameType_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String s1, String s2, int... nums) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        \"foo\",",
            "        \"bar\", 1);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_zeroArgsAllowed() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test() {}",
            "  void callSite() {",
            "    test();",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_literalOnOneArgAllowed() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width) {}",
            "",
            "  void callSite() {",
            "    test(100);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_literalOnOneArg_incorrectComment_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        /* height */ 100);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_literalOnOneArg_incorrectTrailingComment_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        100); // height",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_literalOnTwoArgsOfSameType_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        100,",
            "        200);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_literalOnTwoArgsOfDifferentTypes_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, String height) {}",
            "  void callSite() {",
            "    test(100, \"200\");",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_enumConstantOnOneArgAllowed() {
    helper.addSourceLines(
            "Mode.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "enum Mode {",
            "  ACTIVE, INACTIVE;",
            "  @ParametersMustMatchByName",
            "  void test(Mode mode) {}",
            "  void callSite() {",
            "    test(ACTIVE);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_enumConstantOnTwoArgsOfSameType_fails() {
    helper.addSourceLines(
            "Mode.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "enum Mode {",
            "  ACTIVE, INACTIVE;",
            "  @ParametersMustMatchByName",
            "  void test(Mode mode1, Mode mode2) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        ACTIVE,",
            "        INACTIVE);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_classLiteralOnOneArgAllowed() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(Class<?> type) {}",
            "  void callSite() {",
            "    test(String.class);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_classLiteralOnTwoArgsOfSameType_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(Class<?> type1, Class<?> type2) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        String.class,",
            "        Integer.class);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_booleanLiteral_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(boolean debug) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        true);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_booleanLiteralWithTwoArgs_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(boolean debug, boolean verbose) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        true,",
            "        false);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_booleanLiteralWithComment_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(boolean debug) {}",
            "  void callSite() {",
            "    test(/* debug */ true);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_nullLiteral_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String name) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        null);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_nullLiteralWithTwoArgs_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String name, String value) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        null,",
            "        null);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_nullLiteralWithComment_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String name) {}",
            "  void callSite() {",
            "    test(/* name */ null);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_oneNullAndOneLiteralWithUniqueTypes_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(String name, int value) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        null,",
            "        123);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_lambdaOnOneArgAllowed() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(Runnable task) {}",
            "  void callSite() {",
            "    test(() -> {});",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_lambdaOnTwoArgsOfSameType_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(Runnable task1, Runnable task2) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        () -> {},",
            "        () -> {});",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_methodReferenceOnOneArgAllowed() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(Runnable task) {}",
            "  void callSite() {",
            "    test(System::gc);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_methodReferenceOnTwoArgsOfSameType_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  static void noop() {}",
            "  @ParametersMustMatchByName",
            "  void test(Runnable task1, Runnable task2) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        System::gc,",
            "        Test::noop);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_constructorCallOnOneArgAllowed() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(Runnable task) {}",
            "  void callSite() {",
            "    test(new Runnable() {",
            "      @Override public void run() {}",
            "    });",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_constructorCallOnTwoArgsOfSameType_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(Runnable task1, Runnable task2) {}",
            "  void callSite() {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        new Runnable() {",
            "          @Override",
            "          public void run() {}",
            "        },",
            "        new Runnable() {",
            "          @Override",
            "          public void run() {}",
            "        });",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_genericParametersMatch_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  <T1, T2> void test(T1 first, T2 second) {}",
            "  void callSite(String second, int first) {",
            "    test(first, second);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_genericParametersDoNotMatch_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  <T1, T2> void test(T1 first, T2 second) {}",
            "  void callSite(String second, int first) {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        second,",
            "        first);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_parameterizedTypesMatch_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "import java.util.List;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(List<String> names, List<Integer> ids) {}",
            "  void callSite(List<Integer> ids, List<String> names) {",
            "    test(names, ids);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_parameterizedTypesDoNotMatch_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "import java.util.List;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(List<String> names, List<String> ids) {}",
            "  void callSite(List<String> ids, List<String> names) {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        ids,",
            "        names);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onConstructor_argsInWrongOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  Test(int width, int height) {}",
            "",
            "  static Test factory(int height, int width) {",
            "    return new Test(",
            "        // BUG: Diagnostic contains: must match",
            "        height,",
            "        width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onConstructor_parametersMatchExactly() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  Test(int width, int height) {}",
            "",
            "  static Test factory(int height, int width) {",
            "    return new Test(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onConstructor_crossCompilationUnit_argsInWrongOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  Test(int width, int height) {}",
            "}")
        .addSourceLines(
            "Caller.java",
            "class Caller {",
            "  void callSite(int height, int width) {",
            "    new Test(",
            "        // BUG: Diagnostic contains: must match",
            "        height,",
            "        width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onConstructor_crossCompilationUnit_parametersMatchExactly() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  Test(int width, int height) {}",
            "}")
        .addSourceLines(
            "Caller.java",
            "class Caller {",
            "  void callSite(int height, int width) {",
            "    new Test(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRecordConstructor_argsInWrongOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  record Dimension(int width) {}",
            "",
            "  static Dimension factory(int height) {",
            "    return new Dimension(",
            "        // BUG: Diagnostic contains: must match",
            "        height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRecordConstructor_parametersMatchExactly() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  record Dimension(int width, int height) {}",
            "",
            "  static Dimension factory(int height, int width) {",
            "    return new Dimension(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRecordCanonicalConstructor_argsInWrongOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  record Dimension(int width) {",
            "    @ParametersMustMatchByName Dimension {}",
            "  }",
            "  static Dimension factory(int height) {",
            "    return new Dimension(",
            "        // BUG: Diagnostic contains: must match",
            "        height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRecordCanonicalConstructor_parametersMatchExactly() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  record Dimension(int width, int height) {",
            "    @ParametersMustMatchByName Dimension {}",
            "  }",
            "  static Dimension factory(int height, int width) {",
            "    return new Dimension(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRecordCanonicalConstructor_sameClass_parametersWithDistinctTypes_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  record Dimension(int width) {",
            "    @ParametersMustMatchByName Dimension {}",
            "    static Dimension factory(int size) {",
            "      return new Dimension(",
            "          // BUG: Diagnostic contains: must match",
            "          size);",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onSameClass_parametersWithDistinctTypes_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  record Dimension(int width) {",
            "    static Dimension factory(int size) {",
            "      return new Dimension(size);",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onSameClass_parametersWithSameTypes_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  record Dimension(int width, int height) {",
            "    static Dimension factory(int size, int value) {",
            "      return new Dimension(",
            "        // BUG: Diagnostic contains: must match",
            "        size,",
            "        value);",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onSameClassWithinLambda_parametersWithDistinctTypes_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import java.util.function.Supplier;",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  record Dimension(int width) {",
            "    static Dimension factory(int size) {",
            "      Supplier<Dimension> supplier = () -> new Dimension(size);",
            "      return supplier.get();",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_matchByTrailingComment() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "  void callSite() {",
            "    test(1, // width",
            "        2); // height",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_matchByTrailingComment_afterMultilineArgument() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "  void callSite() {",
            "    test(1",
            "           + 2, // width",
            "         3); // height",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_matchByTrailingComment_mixedWithSingleLineComment() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "  void callSite() {",
            "    test(1, // width",
            "        // height",
            "        2);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_matchByTrailingComment_mixedWithBlockComment() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "  void callSite() {",
            "    test(1, // width",
            "         /* height */ 2);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_commentAfterArgLineDoesntCount() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width, int height) {}",
            "  void callSite() {",
            "    test(1, // width",
            "         // BUG: Diagnostic contains: must match",
            "         2);",
            "    // height",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_trailingCommentOnSingleLine_ignored() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(int width) {}",
            "  void callSite(int n) {",
            "    // BUG: Diagnostic contains: must match",
            "    test(n); // width",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onEnclosingClass_argsInWrongOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "@ParametersMustMatchByName",
            "class Outer {",
            "  class Test {",
            "    void test(int width, int height) {}",
            "    void callSite(int height, int width) {",
            "      test(",
            "          // BUG: Diagnostic contains: must match",
            "          height,",
            "          width);",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onEnclosingClass_argsInCorrectOrder_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "@ParametersMustMatchByName",
            "class Outer {",
            "  class Test {",
            "    void test(int width, int height) {}",
            "    void callSite(int height, int width) {",
            "      test(width, height);",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onPackage_argsInWrongOrder_fails() {
    helper.addSourceLines(
            "package-info.java",
            "@com.google.mu.annotations.ParametersMustMatchByName",
            "package com.mypackage;")
        .addSourceLines(
            "Test.java",
            "package com.mypackage;",
            "class Test {",
            "  void test(int width, int height) {}",
            "  void callSite(int height, int width) {",
            "    test(",
            "        // BUG: Diagnostic contains: must match",
            "        height,",
            "        width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onPackage_argsInCorrectOrder_succeeds() {
    helper.addSourceLines(
            "package-info.java",
            "@com.google.mu.annotations.ParametersMustMatchByName",
            "package com.mypackage;")
        .addSourceLines(
            "Test.java",
            "package com.mypackage;",
            "class Test {",
            "  void test(int width, int height) {}",
            "  void callSite(int height, int width) {",
            "    test(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onUnannotatedMethod_argsInWrongOrder_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  void test(int width, int height) {}",
            "  void callSite(int height, int width) {",
            "    test(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void innerClassConstructor_wrongArgOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  class Inner {",
            "    Inner(int width, int height) {}",
            "  }",
            "  void callSite(int height, int width) {",
            "    new Inner(",
            "        // BUG: Diagnostic contains: must match",
            "        height,",
            "        width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void innerClassConstructor_correctArgOrder_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  class Inner {",
            "    Inner(int width, int height) {}",
            "  }",
            "  void callSite(int height, int width) {",
            "    new Inner(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void innerClassConstructor_annotatedConstructor_correctArgOrder_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  class Inner {",
            "    @ParametersMustMatchByName Inner(int width, int height) {}",
            "  }",
            "  void callSite(int height, int width) {",
            "    new Inner(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void thisArgumentWithUniqueType_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test implements Runnable {",
            "  @ParametersMustMatchByName",
            "  void test(Runnable cb) {}",
            "  public void run() {",
            "    test(this);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_multilineArgWithCommentOnFirstLineOfArg() {
    helper.addSourceLines(
            "Test.java",
            "import static java.util.Arrays.asList;",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "import java.util.List;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void test(List<Integer> list1, List<Integer> list2) {}",
            "  void callSite() {",
            "    test(",
            "        asList(0, // list1",
            "               1),",
            "        asList(2, // list2",
            "               3));",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onCompiledDeclarationWithoutParameterNames_skipped() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.errorprone.testdata.CompiledShape;",
            "class Test {",
            "  static class Box implements CompiledShape {",
            "    @Override public void resize(int width, int height) {}",
            "  }",
            "  void callSite(Box box, CompiledShape shape, int width, int height) {",
            "    box.resize(width, height);",
            "    shape.resize(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMultipleAnnotatedRoots_conflictingParameterNames_skipped() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface Z {",
            "    void resize(int width, int height);",
            "  }",
            "  @ParametersMustMatchByName",
            "  interface B {",
            "    void resize(int height, int width);",
            "  }",
            "  static class Box implements Z, B {",
            "    @Override public void resize(int x, int y) {}",
            "  }",
            "  void callSite(Box box, int height, int width) {",
            "    box.resize(width, height);",
            "    box.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMultipleAnnotatedRoots_sameParameterNames_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface Z {",
            "    void resize(int width, int height);",
            "  }",
            "  @ParametersMustMatchByName",
            "  interface B {",
            "    void resize(int width, int height);",
            "  }",
            "  static class Box implements Z, B {",
            "    @Override public void resize(int x, int y) {}",
            "  }",
            "  void callSite(Box box, int height, int width) {",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    box.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMultipleRoots_equivalentParameterNames_swappedArgsFail() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "@ParametersMustMatchByName interface A { void send(int userId, int groupId); }",
            "@ParametersMustMatchByName interface B { void send(int user_id, int groupId); }",
            "class Test implements A, B {",
            "  public void send(int x, int y) {}",
            "  void callSite(int userId, int groupId) {",
            "    send(userId, groupId);",
            "    // BUG: Diagnostic contains: must match parameter name `groupId`",
            "    send(userId, userId);",
            "    // BUG: Diagnostic contains: must match parameter name `user",
            "    send(groupId, userId);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void explicitVarargsArray_doesNotConflictWithElementType() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName Test(String title, String... tags) {}",
            "  @ParametersMustMatchByName void tag(String title, String... tags) {}",
            "  void callSite(String[] values) {",
            "    new Test(\"hello\", values);",
            "    tag(\"hello\", values);",
            "    // BUG: Diagnostic contains: must match parameter name `title`",
            "    tag(\"hello\", \"world\");",
            "  }",
            "}")
        .doTest();
  }

  @Test public void enumConstants_sameTypeLiteralsAllowed() {
    helper.addSourceLines(
            "Color.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "enum Color {",
            "  RED(255, 0),",
            "  // BUG: Diagnostic contains: must match parameter name `red`",
            "  GREEN(/* green */ 255, 0);",
            "  @ParametersMustMatchByName Color(int red, int green) {}",
            "}")
        .addSourceLines(
            "Shade.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "@ParametersMustMatchByName",
            "enum Shade {",
            "  DARK(10, 20);",
            "  Shade(int light, int dark) {}",
            "}")
        .doTest();
  }

  @Test public void enumConstants_booleanLiteralsAllowed() {
    helper.addSourceLines(
            "Flag.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "enum Flag {",
            "  ON(true),",
            "  OFF(false),",
            "  // BUG: Diagnostic contains: must match parameter name `active`",
            "  WRONG(/* visible */ true);",
            "  @ParametersMustMatchByName Flag(boolean active) {}",
            "}")
        .addSourceLines(
            "Mode.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "enum Mode {",
            "  BOTH(true, true),",
            "  NEITHER(false, false);",
            "  @ParametersMustMatchByName Mode(boolean readable, boolean writable) {}",
            "}")
        .doTest();
  }

  @Test public void enumConstants_checkConstructorArguments() {
    helper.addSourceLines(
            "Dimension.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Sizes { static final int WIDTH = 1, HEIGHT = 2; }",
            "enum Dimension {",
            "  SMALL(Sizes.WIDTH, Sizes.HEIGHT),",
            "  MEDIUM(/* width */ 3, /* height */ 4),",
            "  // BUG: Diagnostic contains: must match parameter name `width`",
            "  LARGE(Sizes.HEIGHT, Sizes.WIDTH);",
            "  @ParametersMustMatchByName Dimension(int width, int height) {}",
            "}")
        .doTest();
  }

  @Test public void onMultipleRoots_differentVarargsNames_fixedParametersStillChecked() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "@ParametersMustMatchByName interface A {",
            "  void resize(int width, int height, String... labels);",
            "}",
            "@ParametersMustMatchByName interface B {",
            "  void resize(int width, int height, String... tags);",
            "}",
            "class Test implements A, B {",
            "  public void resize(int x, int y, String... args) {}",
            "  void callSite(int width, int height, String text) {",
            "    resize(width, height, text);",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    resize(height, width);",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    resize(height, width, text);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onMethod_omittedVarargs_precedingArrayRetainsItsType() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName void report(String title, String[] tags, int... ids) {}",
            "  void callSite(String[] tags) {",
            "    report(\"hello\", tags);",
            "    report(\"hello\", tags, 1);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onVarargsRoot_overriddenWithArray_varargsParameterNotChecked() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface Shape {",
            "    void tag(String... tags);",
            "  }",
            "  static class Box implements Shape {",
            "    @Override public void tag(String[] data) {}",
            "  }",
            "  void callSite(Box box, String[] data) {",
            "    box.tag(data);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onEnclosingMethod_localClassMethodNotChecked() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  void run() {",
            "    class Local {",
            "      void resize(int width, int height) {}",
            "    }",
            "    new Local().resize(1, 2);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onEnclosingClass_localClassMethodChecked() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "@ParametersMustMatchByName",
            "class Test {",
            "  void run() {",
            "    class Local {",
            "      void resize(int width, int height) {}",
            "    }",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    new Local().resize(1, 2);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRecord_equals_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  record Dimension(int width, int height) {}",
            "  boolean callSite(Dimension a, Dimension b) {",
            "    return a.equals(b);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onClass_overriddenEquals_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  static class Foo {",
            "    @Override public boolean equals(Object other) { return false; }",
            "  }",
            "  boolean callSite(Foo first, Foo second) {",
            "    return first.equals(second);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onClass_overriddenEqualsWithoutOverrideAnnotation_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  static class Foo {",
            "    public boolean equals(Object other) { return false; }",
            "  }",
            "  boolean callSite(Foo first, Foo second) {",
            "    return first.equals(second);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onClass_overriddenInterfaceMethod_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "import java.util.Comparator;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  static class MyComparator implements Comparator<String> {",
            "    @Override public int compare(String first, String second) { return 0; }",
            "  }",
            "  int callSite(MyComparator cmp, String second, String first) {",
            "    return cmp.compare(second, first);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onClass_overloadedEquals_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  static class Foo {",
            "    @Override public boolean equals(Object other) { return false; }",
            "    public boolean equals(Foo other, boolean ignoreCase) { return false; }",
            "  }",
            "  boolean callSite(Foo first, Foo second) {",
            "    if (first.equals(second)) {",
            "      return true;",
            "    }",
            "    // BUG: Diagnostic contains: must match parameter name `other`",
            "    return first.equals(second, true);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onInterface_redeclaringObjectEquals_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface Foo {",
            "    boolean equals(Object other);",
            "  }",
            "  boolean callSite(Foo first, Foo second) {",
            "    return first.equals(second);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootInterface_overriddenInUnannotatedSubclass_wrongArgOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface Shape {",
            "    void resize(int width, int height);",
            "  }",
            "  static class Box implements Shape {",
            "    @Override public void resize(int width, int height) {}",
            "  }",
            "  void callSite(Box box, int height, int width) {",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    box.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootInterface_overriddenInUnannotatedSubclass_correctArgOrder_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface Shape {",
            "    void resize(int width, int height);",
            "  }",
            "  static class Box implements Shape {",
            "    @Override public void resize(int width, int height) {}",
            "  }",
            "  void callSite(Box box, int height, int width) {",
            "    box.resize(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootMethod_overriddenInUnannotatedSubclass_wrongArgOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  interface Shape {",
            "    @ParametersMustMatchByName",
            "    void resize(int width, int height);",
            "  }",
            "  static class Box implements Shape {",
            "    @Override public void resize(int width, int height) {}",
            "  }",
            "  void callSite(Box box, int height, int width) {",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    box.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootMethod_overriddenInUnannotatedSubclass_sameClassSingleArg_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  interface Shape {",
            "    @ParametersMustMatchByName",
            "    void setWidth(int width);",
            "  }",
            "  static class Box implements Shape {",
            "    @Override public void setWidth(int width) {}",
            "    void callSite(int size) {",
            "      // BUG: Diagnostic contains: must match parameter name `width`",
            "      setWidth(size);",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onIntermediateClass_overriddenFromUnannotatedRoot_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  interface Root {",
            "    void resize(int width, int height);",
            "  }",
            "  @ParametersMustMatchByName",
            "  abstract static class Mid implements Root {",
            "    @Override public void resize(int width, int height) {}",
            "  }",
            "  static class Leaf extends Mid {",
            "    @Override public void resize(int width, int height) {}",
            "  }",
            "  void callSite(Mid mid, Leaf leaf, int height, int width) {",
            "    mid.resize(height, width);",
            "    leaf.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onOneOfMultipleRootInterfaces_overriddenInSubclass_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface RootA {",
            "    void resize(int width, int height);",
            "  }",
            "  interface RootB {",
            "    void resize(int width, int height);",
            "  }",
            "  static class Box implements RootA, RootB {",
            "    @Override public void resize(int width, int height) {}",
            "  }",
            "  void callSite(Box box, int height, int width) {",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    box.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onDirectOverrideMethod_wrongArgOrder_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  interface Root {",
            "    void resize(int width, int height);",
            "  }",
            "  static class Mid implements Root {",
            "    @Override @ParametersMustMatchByName",
            "    public void resize(int width, int height) {}",
            "  }",
            "  static class Leaf extends Mid {",
            "    @Override public void resize(int width, int height) {}",
            "  }",
            "  void callSite(Root root, Mid mid, Leaf leaf, int height, int width) {",
            "    root.resize(height, width);",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    mid.resize(height, width);",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    leaf.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onPackage_overriddenFromUnannotatedPackage_succeeds() {
    helper.addSourceLines(
            "Base.java",
            "package com.unannotated;",
            "public class Base {",
            "  public void resize(int width, int height) {}",
            "}")
        .addSourceLines(
            "package-info.java",
            "@com.google.mu.annotations.ParametersMustMatchByName",
            "package com.annotated;")
        .addSourceLines(
            "Sub.java",
            "package com.annotated;",
            "import com.unannotated.Base;",
            "public class Sub extends Base {",
            "  @Override public void resize(int width, int height) {}",
            "  void callSite(Sub sub, int height, int width) {",
            "    sub.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onPackage_rootInAnnotatedPackage_overriddenInUnannotatedPackage_fails() {
    helper.addSourceLines(
            "package-info.java",
            "@com.google.mu.annotations.ParametersMustMatchByName",
            "package com.annotated;")
        .addSourceLines(
            "Base.java",
            "package com.annotated;",
            "public class Base {",
            "  public void resize(int width, int height) {}",
            "}")
        .addSourceLines(
            "Sub.java",
            "package com.unannotated;",
            "import com.annotated.Base;",
            "public class Sub extends Base {",
            "  @Override public void resize(int width, int height) {}",
            "  void callSite(Sub sub, int height, int width) {",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    sub.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootMethod_overrideRenamesParameters_wrongOrderForRootNames_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  interface Shape {",
            "    @ParametersMustMatchByName",
            "    void resize(int width, int height);",
            "  }",
            "  static class Box implements Shape {",
            "    @Override public void resize(int height, int width) {}",
            "  }",
            "  void callSite(Box box, int height, int width) {",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    box.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootMethod_overrideRenamesParameters_correctOrderForRootNames_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  interface Shape {",
            "    @ParametersMustMatchByName",
            "    void resize(int width, int height);",
            "  }",
            "  static class Box implements Shape {",
            "    @Override public void resize(int height, int width) {}",
            "  }",
            "  void callSite(Box box, int height, int width) {",
            "    box.resize(width, height);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootInterface_callerInOverridingClass_distinctTypes_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface Shape {",
            "    void setWidth(int width);",
            "  }",
            "  static class Box implements Shape {",
            "    @Override public void setWidth(int width) {}",
            "    void callSite(int size) {",
            "      // BUG: Diagnostic contains: must match parameter name `width`",
            "      setWidth(size);",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootInterface_callerInAnnotatedInterface_distinctTypes_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  interface Shape {",
            "    void setWidth(int width);",
            "    default void callSite(int size) {",
            "      setWidth(size);",
            "    }",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootInterface_implementedByInheritedSuperclassMethod_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  static class Base {",
            "    public void resize(int width, int height) {}",
            "  }",
            "  @ParametersMustMatchByName",
            "  interface Shape {",
            "    void resize(int width, int height);",
            "  }",
            "  static class Sub extends Base implements Shape {",
            "    void internalCallSite(int height, int width) {",
            "      // BUG: Diagnostic contains: must match parameter name `width`",
            "      resize(height, width);",
            "    }",
            "  }",
            "  void callSite(Base base, Sub sub, int height, int width) {",
            "    base.resize(height, width);",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    sub.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootInterface_mergedWithUnannotatedInterfaceInSubinterface_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  interface Plain {",
            "    void resize(int width, int height);",
            "  }",
            "  @ParametersMustMatchByName",
            "  interface Shape {",
            "    void resize(int width, int height);",
            "  }",
            "  interface PlainShape extends Plain, Shape {}",
            "  interface ShapePlain extends Shape, Plain {}",
            "  void callSite(PlainShape plainShape, ShapePlain shapePlain, int height, int width) {",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    plainShape.resize(height, width);",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    shapePlain.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onRootInterface_receiverIsBoundedTypeVariable_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  static class Base {",
            "    public void resize(int width, int height) {}",
            "  }",
            "  @ParametersMustMatchByName",
            "  interface Shape {",
            "    void resize(int width, int height);",
            "  }",
            "  static class Sub extends Base implements Shape {}",
            "  <T extends Sub> void callSite(T sub, int height, int width) {",
            "    // BUG: Diagnostic contains: must match parameter name `width`",
            "    sub.resize(height, width);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onEnum_implicitValueOf_succeeds() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  enum Mode { ACTIVE, INACTIVE }",
            "  Mode callSite(String str) {",
            "    return Mode.valueOf(str);",
            "  }",
            "}")
        .doTest();
  }

  @Test public void onEnum_userDefinedValueOfOverload_fails() {
    helper.addSourceLines(
            "Test.java",
            "import com.google.mu.annotations.ParametersMustMatchByName;",
            "class Test {",
            "  @ParametersMustMatchByName",
            "  enum Mode {",
            "    ACTIVE, INACTIVE;",
            "    static Mode valueOf(String name, String fallback) { return ACTIVE; }",
            "  }",
            "  Mode callSite(String name, String fallback) {",
            "    // BUG: Diagnostic contains: must match parameter name `name`",
            "    return Mode.valueOf(fallback, name);",
            "  }",
            "}")
        .doTest();
  }
}
