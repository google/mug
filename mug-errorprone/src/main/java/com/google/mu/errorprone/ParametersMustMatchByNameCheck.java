package com.google.mu.errorprone;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;
import static com.google.mu.errorprone.SourceUtils.argsAsTexts;
import static com.google.mu.errorprone.SourceUtils.hasArgComment;
import static com.google.mu.errorprone.SourceUtils.normalizeForComparison;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import javax.tools.JavaFileObject;

import com.google.auto.service.AutoService;
import com.google.errorprone.BugPattern;
import com.google.errorprone.BugPattern.LinkType;
import com.google.errorprone.VisitorState;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.suppliers.Supplier;
import com.google.errorprone.util.ASTHelpers;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Symbol.PackageSymbol;
import com.sun.tools.javac.code.Symbol.VarSymbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Types;
import com.sun.tools.javac.tree.JCTree.JCMethodInvocation;
import com.sun.tools.javac.tree.JCTree.JCNewClass;

/**
 * Checks that call sites of {@code @ParametersMustMatchByName} methods must match the declared
 * parameter names.
 */
@BugPattern(
    summary =
        "Checks that call sites of methods and constructors annotated by @ParametersMustMatchByName"
            + " do pass expected expressions for each corresponding parameter matching the"
            + " declared parameter name.",
    link = "https://google.github.io/mug/apidocs/com/google/mu/annotations/ParametersMustMatchByName.html",
    linkType = LinkType.CUSTOM,
    severity = ERROR)
@AutoService(BugChecker.class)
@SuppressWarnings("restriction")
public final class ParametersMustMatchByNameCheck extends AbstractBugChecker
    implements AbstractBugChecker.MethodInvocationCheck, AbstractBugChecker.ConstructorCallCheck {
  private static final String ANNOTATION_NAME =
      "com.google.mu.annotations.ParametersMustMatchByName";

  /** Per-compilation cache of {@link #resolveAnnotatedDeclarations} results. */
  private static final Supplier<Map<MethodInClass, List<MethodSymbol>>> ANNOTATED_DECLARATIONS =
      VisitorState.memoize(state -> new HashMap<>());

  private record MethodInClass(MethodSymbol method, ClassSymbol origin) {}

  @Override public void checkConstructorCall(
      NewClassTree tree, VisitorState state) throws ErrorReport {
    checkParameters(ASTHelpers.getSymbol(tree), tree.getIdentifier(), tree.getArguments(),
        ((JCNewClass) tree).varargsElement, state);
  }

  @Override public void checkMethodInvocation(
      MethodInvocationTree tree, VisitorState state) throws ErrorReport {
    checkParameters(ASTHelpers.getSymbol(tree), tree.getMethodSelect(), tree.getArguments(),
        ((JCMethodInvocation) tree).varargsElement, state);
  }

  private void checkParameters(
      MethodSymbol method,
      ExpressionTree callSite,
      List<? extends ExpressionTree> args,
      Type varargsElement,
      VisitorState state)
      throws ErrorReport {
    if (args.isEmpty() || isImplicitEnumValueOf(method, state)) {
      return;
    }
    // The declarations whose annotation applies. Their parameter names are the ones to match.
    List<MethodSymbol> declarations = findAnnotatedDeclarations(method, callSite, state);
    if (declarations.isEmpty()) {
      return;
    }
    // An array override of a varargs method (or vice versa) also ignores the last name.
    boolean varArgs = method.isVarArgs() || declarations.stream().anyMatch(MethodSymbol::isVarArgs);
    int argsToCheck = method.getParameters().size() - (varArgs ? 1 : 0);
    if (argsToCheck == 0 || !haveSameParameterNames(declarations, argsToCheck)) {
      return;
    }
    boolean methodAnnotated =
        declarations.stream().anyMatch(d -> ASTHelpers.hasAnnotation(d, ANNOTATION_NAME, state));
    // Enum constants have a synthetic identifier with no end position. Their new-class
    // tree starts at the opening parenthesis, before any argument comments.
    boolean enumConstant = method.isConstructor() && method.enclClass().isEnum()
        && state.getPath().getLeaf() instanceof NewClassTree;
    int start = state.getEndPosition(callSite);
    if (start < 0 && enumConstant) {
      start = ASTHelpers.getStartPosition(state.getPath().getLeaf());
    }
    List<String> argSources = argsAsTexts(start, args, state);
    if (argSources.isEmpty()) {
      return;
    }
    ClassTree classTree = state.findEnclosing(ClassTree.class);
    if (classTree == null) {
      return;
    }
    ClassSymbol currentClass = ASTHelpers.getSymbol(classTree);
    List<VarSymbol> params = method.getParameters();
    List<VarSymbol> declaredParams = declarations.get(0).getParameters();
    if (method.isVarArgs() && args.size() < params.size()) {
      params = params.subList(0, params.size() - 1);
      varargsElement = null; // No supplied varargs to consider for type uniqueness.
    }
    List<String> normalizedArgTexts = normalizeForComparison(argSources);
    for (int i = 0; i < argsToCheck; i++) {
      VarSymbol param = declaredParams.get(i);
      ExpressionTree arg = args.get(i);
      if (normalizedArgTexts.get(i)
          .contains(normalizeForComparison(param.getSimpleName().toString()))) {
        continue;
      }
      // Literal arg or for class-level annotation where the caller is also in the same class,
      // relax the rule except if there is explicit /* paramName */ or ambiguity.
      boolean trustable =
          isTrustableLiteral(arg) || arg instanceof LambdaExpressionTree
              || arg instanceof MemberReferenceTree || arg instanceof NewClassTree
              || isClassLiteral(arg) || isEnumConstant(arg) || isThis(arg)
              // Enum constants like ON(true) are common and read fine at the declaration.
              || (enumConstant && arg.getKind() == Tree.Kind.BOOLEAN_LITERAL)
              || (!methodAnnotated
                  && declarations.stream().anyMatch(d -> d.enclClass().equals(currentClass)));
      // Enum constants commonly list same-typed literals, so they don't need unique types.
      checkingOn(arg).require(
              trustable // trust if no other parameter has the same type
                  && !hasArgComment(argSources.get(i))
                  && (enumConstant || isUniqueType(params, i, varargsElement, state)),
              "argument expression must match parameter name `%s`",
              param);
    }
  }

  /**
   * Finds the declarations whose annotation applies to the call of {@code method}, excluding
   * declarations whose parameter names aren't available.
   *
   * <p>An annotation directly on {@code method} takes precedence. Otherwise, an annotation directly
   * on a super method applies to all its overrides, while an annotation on an enclosing class or
   * package only applies to root declarations (methods that don't override anything) and their
   * overrides.
   */
  private static List<MethodSymbol> findAnnotatedDeclarations(
      MethodSymbol method, ExpressionTree callSite, VisitorState state) {
    if (ASTHelpers.hasAnnotation(method, ANNOTATION_NAME, state)
        || ((method.isConstructor() || method.isStatic())
            && hasEnclosingAnnotation(method, state))) {
      return hasParameterNames(method) ? List.of(method) : List.of();
    }
    if (method.isConstructor() || method.isStatic()) {
      return List.of();
    }
    ClassSymbol origin = receiverClass(method, callSite, state);
    return ANNOTATED_DECLARATIONS
        .get(state)
        .computeIfAbsent(
            new MethodInClass(method, origin),
            key -> resolveAnnotatedDeclarations(method, origin, state));
  }

  private static List<MethodSymbol> resolveAnnotatedDeclarations(
      MethodSymbol method, ClassSymbol origin, VisitorState state) {
    Types types = state.getTypes();
    List<MethodSymbol> superMethods = superMethods(method, origin, types);
    Set<MethodSymbol> declarations = new LinkedHashSet<>();
    for (MethodSymbol superMethod : superMethods) {
      if (ASTHelpers.hasAnnotation(superMethod, ANNOTATION_NAME, state)) {
        declarations.add(superMethod);
      }
    }
    List<MethodSymbol> candidates = new ArrayList<>();
    candidates.add(method);
    candidates.addAll(superMethods);
    for (MethodSymbol candidate : candidates) {
      if (hasEnclosingAnnotation(candidate, state)
          && ASTHelpers.findSuperMethods(candidate, types).isEmpty()) {
        declarations.add(candidate);
      }
    }
    return declarations.stream().filter(d -> hasParameterNames(d)).toList();
  }

  private static boolean haveSameParameterNames(List<MethodSymbol> declarations, int argsToCheck) {
    List<String> names = parameterNames(declarations.get(0), argsToCheck);
    return declarations.stream().allMatch(d -> parameterNames(d, argsToCheck).equals(names));
  }

  private static List<String> parameterNames(MethodSymbol method, int argsToCheck) {
    return method.getParameters().stream()
        .limit(argsToCheck)
        .map(p -> normalizeForComparison(p.getSimpleName().toString()))
        .toList();
  }

  /**
   * Returns false if {@code method} is loaded from a class file that doesn't retain parameter
   * names, such as an abstract method compiled without {@code -parameters}. Javac then names the
   * parameters {@code arg0}, {@code arg1} etc.
   */
  private static boolean hasParameterNames(MethodSymbol method) {
    JavaFileObject file = method.enclClass().classfile;
    if (file == null || file.getKind() != JavaFileObject.Kind.CLASS) {
      return true;
    }
    List<VarSymbol> params = method.getParameters();
    return params.isEmpty()
        || !IntStream.range(0, params.size())
            .allMatch(i -> params.get(i).getSimpleName().contentEquals("arg" + i));
  }

  /**
   * Returns the methods overridden or implemented by {@code method} when it's a member of {@code
   * origin}. This includes interface methods of {@code origin} that are implemented by {@code
   * method} inherited from a superclass.
   */
  private static List<MethodSymbol> superMethods(
      MethodSymbol method, ClassSymbol origin, Types types) {
    List<MethodSymbol> result = new ArrayList<>();
    for (Type type : types.closure(origin.type)) {
      if (type.tsym == method.owner) {
        continue;
      }
      for (Symbol member : type.tsym.members().getSymbolsByName(method.name)) {
        if (member instanceof MethodSymbol
            && !member.isStatic()
            && (member.flags() & Flags.SYNTHETIC) == 0
            && method.overrides(
                member, origin, types, /* checkResult= */ true, /* requireConcreteIfInherited= */ false)) {
          result.add((MethodSymbol) member);
        }
      }
    }
    return result;
  }

  /**
   * Returns the class through which {@code method} is called at {@code callSite}.
   *
   * <p>For example, given:
   *
   * <pre>{@code
   * class Base {
   *   public void resize(int width, int height) {}
   * }
   *
   * @ParametersMustMatchByName
   * interface Shape {
   *   void resize(int width, int height);
   * }
   *
   * class Sub extends Base implements Shape {}
   * }</pre>
   *
   * <p>The call {@code sub.resize(...)} resolves to {@code Base.resize()}, and {@code Base} isn't
   * a subtype of {@code Shape}. This method returns {@code Sub}, from which {@code Shape.resize()}
   * and its annotation can be found. The same applies to an unqualified {@code resize(...)} call
   * inside {@code Sub}.
   *
   * <p>Only the static type is used: {@code base.resize(...)} returns {@code Base} even if the
   * object is a {@code Sub} at run time.
   */
  private static ClassSymbol receiverClass(
      MethodSymbol method, ExpressionTree callSite, VisitorState state) {
    Types types = state.getTypes();
    if (callSite instanceof MemberSelectTree) {
      Type receiverType = ASTHelpers.getType(((MemberSelectTree) callSite).getExpression());
      if (receiverType != null) {
        Symbol receiver = types.skipTypeVars(receiverType, false).tsym;
        if (receiver instanceof ClassSymbol && receiver.isSubClass(method.owner, types)) {
          return (ClassSymbol) receiver;
        }
      }
    } else if (callSite instanceof IdentifierTree) {
      for (Tree enclosing : state.getPath()) {
        if (enclosing instanceof ClassTree) {
          ClassSymbol enclosingClass = ASTHelpers.getSymbol((ClassTree) enclosing);
          if (enclosingClass != null && enclosingClass.isSubClass(method.owner, types)) {
            return enclosingClass;
          }
        }
      }
    }
    return method.enclClass();
  }

  /** The compiler-generated {@code valueOf(String)} of an enum has no declaration to annotate. */
  private static boolean isImplicitEnumValueOf(MethodSymbol method, VisitorState state) {
    return method.isStatic()
        && method.getSimpleName().contentEquals("valueOf")
        && method.enclClass().isEnum()
        && method.getParameters().size() == 1
        && ASTHelpers.isSameType(
            method.getParameters().get(0).type, state.getSymtab().stringType, state);
  }

  /**
   * Only enclosing classes and packages count. An annotation on an enclosing method doesn't apply
   * to methods of local or anonymous classes declared in it.
   */
  private static boolean hasEnclosingAnnotation(Symbol symbol, VisitorState state) {
    for (Symbol s = symbol.owner; s != null; s = s.owner) {
      if ((s instanceof ClassSymbol || s instanceof PackageSymbol)
          && ASTHelpers.hasAnnotation(s, ANNOTATION_NAME, state)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isTrustableLiteral(ExpressionTree tree) {
    return tree instanceof LiteralTree && tree.getKind() != Tree.Kind.BOOLEAN_LITERAL
        && tree.getKind() != Tree.Kind.NULL_LITERAL;
  }

  private static boolean isThis(ExpressionTree tree) {
    return tree instanceof IdentifierTree
        && ((IdentifierTree) tree).getName().contentEquals("this");
  }

  private static boolean isClassLiteral(ExpressionTree tree) {
    return tree instanceof MemberSelectTree
        && ((MemberSelectTree) tree).getIdentifier().contentEquals("class");
  }

  private static boolean isEnumConstant(ExpressionTree tree) {
    Symbol symbol = ASTHelpers.getSymbol(tree);
    return symbol instanceof VarSymbol && symbol.isEnum();
  }

  private static boolean isUniqueType(
      List<VarSymbol> params, int paramIndex, Type varargsElement, VisitorState state) {
    Type type = params.get(paramIndex).type;
    return IntStream.range(0, params.size())
        .filter(i -> i != paramIndex)
        // Javac sets varargsElement only when it packs arguments into an array.
        .mapToObj(i -> varargsElement != null && i == params.size() - 1
            ? varargsElement : params.get(i).type)
        .noneMatch(t -> ASTHelpers.isSameType(t, type, state));
  }
}
