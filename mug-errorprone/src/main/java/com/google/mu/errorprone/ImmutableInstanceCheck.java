package com.google.mu.errorprone;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;
import static com.google.errorprone.util.ASTHelpers.getSymbol;
import static com.google.errorprone.util.ASTHelpers.getType;
import static com.google.mu.util.stream.BiStream.toAdjacentPairs;

import com.google.auto.service.AutoService;
import com.google.common.base.Ascii;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.BugPattern;
import com.google.errorprone.BugPattern.LinkType;
import com.google.errorprone.VisitorState;
import com.google.errorprone.annotations.Immutable;
import com.google.errorprone.annotations.ImmutableTypeParameter;
import com.google.errorprone.bugpatterns.BugChecker;
import com.google.errorprone.bugpatterns.threadsafety.WellKnownMutability;
import com.google.errorprone.suppliers.Supplier;
import com.google.errorprone.util.ASTHelpers;
import com.google.mu.annotations.ImmutableInstance;
import com.google.mu.util.CaseBreaker;
import com.google.mu.util.graph.Walker;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DeconstructionPatternTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.ReturnTree;
import com.sun.source.tree.SwitchExpressionTree;
import com.sun.source.tree.SwitchTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.TypeCastTree;
import com.sun.source.tree.VariableTree;
import com.sun.source.tree.YieldTree;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreeScanner;
import com.sun.tools.javac.api.JavacTrees;
import com.sun.tools.javac.code.Flags;
import com.sun.tools.javac.code.Symbol;
import com.sun.tools.javac.code.Symbol.ClassSymbol;
import com.sun.tools.javac.code.Symbol.MethodSymbol;
import com.sun.tools.javac.code.Symbol.RecordComponent;
import com.sun.tools.javac.code.Symbol.TypeSymbol;
import com.sun.tools.javac.code.Symbol.VarSymbol;
import com.sun.tools.javac.code.Type;
import com.sun.tools.javac.code.Type.IntersectionClassType;
import com.sun.tools.javac.tree.JCTree.JCMemberReference;
import com.sun.tools.javac.tree.JCTree.JCMethodInvocation;
import com.sun.tools.javac.tree.JCTree.JCNewClass;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import javax.lang.model.element.ElementKind;
import javax.lang.model.type.TypeKind;

/**
 * Checks that values supplied under the {@code @ImmutableInstance} contract are immutable, that
 * mutator methods aren't called on them, and that the annotation isn't applied to arrays.
 */
@AutoService(BugChecker.class)
@BugPattern(
    summary =
        "@ImmutableInstance values must come from immutable sources and must not be modified;"
            + " arrays cannot be annotated",
    link = "https://google.github.io/mug/apidocs/com/google/mu/annotations/ImmutableInstance.html",
    linkType = LinkType.CUSTOM,
    severity = ERROR)
public final class ImmutableInstanceCheck extends AbstractBugChecker
    implements AbstractBugChecker.MethodInvocationCheck,
        AbstractBugChecker.ConstructorCallCheck,
        AbstractBugChecker.VariableCheck,
        AbstractBugChecker.AssignmentCheck,
        AbstractBugChecker.ReturnCheck,
        AbstractBugChecker.MethodCheck,
        AbstractBugChecker.MemberReferenceCheck,
        AbstractBugChecker.LambdaExpressionCheck {
  private static final String MUST_BE_IMMUTABLE =
      "Value must be immutable; cannot establish immutability of this source";
  private static final String MUST_NOT_BE_MODIFIED =
      "%s() looks like a mutator; an @ImmutableInstance must not be modified";
  private static final String NOT_FOR_ARRAYS =
      "@ImmutableInstance cannot be applied to an array, which is always mutable";
  private static final String STRONGER_CONTRACT =
      "Cannot add @ImmutableInstance to a parameter that accepts mutable values";

  private static final Supplier<WellKnownMutability> KNOWN_TYPES = VisitorState.memoize(
      state -> WellKnownMutability.fromFlags(state.errorProneOptions().getFlags()));

  /** Mug's own immutable classes. None of them can be subclassed outside of Mug. */
  private static final ImmutableSet<String> MUG_IMMUTABLE_CLASSES = ImmutableSet.of(
      "com.google.mu.collect.Chain",
      "com.google.mu.collect.ImmutableBitSet",
      "com.google.mu.collect.PrefixSearchTable",
      "com.google.mu.util.BiOptional",
      "com.google.mu.util.CaseBreaker",
      "com.google.mu.util.Ordinal",
      "com.google.mu.util.StringFormat",
      "com.google.mu.util.Substring$Match",
      "com.google.mu.util.Substring$Pattern",
      "com.google.mu.util.Substring$RepeatingPattern",
      "com.google.mu.util.graph.ShortestPath",
      "com.google.mu.util.stream.Joiner");

  private static final CaseBreaker CASE_BREAKER = new CaseBreaker();
  private static final ImmutableSet<String> MUTATOR_WORDS = ImmutableSet.of(
      "set", "add", "put", "remove", "clear", "update", "retain", "replace", "compute", "merge",
      "offer", "poll", "sort", "push", "pop", "increment", "decrement", "accumulate", "exchange",
      "take", "drain", "transfer", "insert", "append", "delete", "invalidate");

  @Override public void checkMethodInvocation(MethodInvocationTree tree, VisitorState state)
      throws ErrorReport {
    MethodSymbol method = getSymbol(tree);
    boolean expanded = ((JCMethodInvocation) tree).varargsElement != null;
    checkArguments(method, tree.getArguments(), expanded, state);
    checkingOn(tree).require(
        !modifiesImmutableInstance(ASTHelpers.getReceiver(tree), method, state),
        MUST_NOT_BE_MODIFIED,
        method.name);
  }

  @Override public void checkConstructorCall(NewClassTree tree, VisitorState state)
      throws ErrorReport {
    boolean expanded = ((JCNewClass) tree).varargsElement != null;
    checkArguments(constructorOf(tree), tree.getArguments(), expanded, state);
  }

  @Override public void checkVariable(VariableTree tree, VisitorState state) throws ErrorReport {
    VarSymbol variable = getSymbol(tree);
    Proof proof = new Proof(state);
    // Generated accessors have no return statement to check. They return the field as-is.
    if (variable.getKind() == ElementKind.FIELD
        && variable.owner instanceof ClassSymbol owner
        && owner.getRecordComponent(variable) instanceof RecordComponent component
        && (component.accessor.flags() & Flags.GENERATED_MEMBER) != 0
        && (!isAnnotated(variable, state) || component.isVarargs())
        && inheritsImmutableReturn(component.accessor, state)) {
      checkingOn(tree).require(proof.isImmutableType(variable.type), MUST_BE_IMMUTABLE);
    }
    if (!isAnnotated(variable, state)) {
      return;
    }
    if (variable.type.getKind() == TypeKind.ARRAY) {
      // On varargs, the annotation applies to each argument, which mustn't be an array either.
      checkingOn(tree).require(
          isVarargsDeclaration(variable)
              && state.getTypes().elemtype(variable.type).getKind() != TypeKind.ARRAY,
          NOT_FOR_ARRAYS);
    }
    if (tree.getInitializer() != null) {
      requireImmutable(tree.getInitializer(), state);
      return;
    }
    Tree parent = state.getPath().getParentPath().getLeaf();
    checkingOn(tree).require(
        proof.isImmutableType(variable.type)
            || switch (parent) {
              case BindingPatternTree binding -> proof.isImmutableBinding(state.getPath());
              case EnhancedForLoopTree loop -> proof.hasOnlyImmutableElements(loop.getExpression());
              case CatchTree handler -> false;
              default -> true; // assigned later, and checked there
            },
        MUST_BE_IMMUTABLE);
  }

  @Override public void checkAssignment(AssignmentTree tree, VisitorState state)
      throws ErrorReport {
    ExpressionTree variable = ASTHelpers.stripParentheses(tree.getVariable());
    Proof proof = new Proof(state);
    if (variable instanceof ArrayAccessTree access) {
      if (proof.isDeclaredImmutable(access.getExpression())) {
        requireImmutable(tree.getExpression(), state);
      }
      return;
    }
    if (!(getSymbol(variable) instanceof VarSymbol symbol)) {
      return;
    }
    VarSymbol declaration = proof.contractDeclaration(symbol);
    if (isAnnotated(declaration, state)) {
      requireImmutable(tree.getExpression(), isVarargsDeclaration(declaration), state);
    }
  }

  @Override public void checkReturn(ReturnTree tree, VisitorState state) throws ErrorReport {
    if (tree.getExpression() == null) {
      return;
    }
    Tree owner = state.findEnclosing(MethodTree.class, LambdaExpressionTree.class);
    MethodSymbol method =
        owner instanceof LambdaExpressionTree lambda
            ? descriptor(lambda, state)
            : (MethodSymbol) getSymbol(owner);
    if (isImmutableReturn(method, state)) {
      requireImmutable(tree.getExpression(), state);
    }
  }

  @Override public void checkMethod(MethodTree tree, VisitorState state) throws ErrorReport {
    MethodSymbol method = getSymbol(tree);
    if (isAnnotated(method, state)) {
      checkingOn(tree).require(method.getReturnType().getKind() != TypeKind.ARRAY, NOT_FOR_ARRAYS);
    }
    int index = 0;
    for (VariableTree param : tree.getParameters()) {
      if (isAnnotated(getSymbol(param), state)) {
        for (MethodSymbol parent : ASTHelpers.findSuperMethods(method, state.getTypes())) {
          checkingOn(param).require(
              isAnnotated(parent.params().get(index), state), STRONGER_CONTRACT);
        }
      }
      index++;
    }
  }

  @Override public void checkLambdaExpression(LambdaExpressionTree tree, VisitorState state)
      throws ErrorReport {
    MethodSymbol target = descriptor(tree, state);
    int index = 0;
    for (VariableTree param : tree.getParameters()) {
      if (isAnnotated(getSymbol(param), state)) {
        checkingOn(param).require(
            isAnnotated(target.params().get(index), state), STRONGER_CONTRACT);
      }
      index++;
    }
    if (tree.getBody() instanceof ExpressionTree body && isImmutableReturn(target, state)) {
      requireImmutable(body, state);
    }
  }

  @Override public void checkMemberReference(MemberReferenceTree tree, VisitorState state)
      throws ErrorReport {
    MethodSymbol method = getSymbol(tree);
    MethodSymbol target = descriptor(tree, state);
    JCMemberReference ref = (JCMemberReference) tree;
    List<Type> supplied = state.getTypes().findDescriptorType(getType(tree)).getParameterTypes();
    List<VarSymbol> params = method.params();
    // An unbound reference uses the first supplied value as the receiver.
    int receivers = ref.kind.isUnbound() ? 1 : 0;
    Proof proof = new Proof(state);
    checkingOn(tree).require(
        !modifiesImmutableInstance(tree.getQualifierExpression(), method, state),
        MUST_NOT_BE_MODIFIED,
        method.name);
    if (receivers == 1
        && isAnnotated(target.params().head, state)
        && !proof.isImmutableType(supplied.get(0))) {
      checkingOn(tree).require(!isMutatorName(method.name), MUST_NOT_BE_MODIFIED, method.name);
    }
    for (int i = receivers; i < supplied.size() && !params.isEmpty(); i++) {
      VarSymbol param = params.get(Math.min(i - receivers, params.size() - 1));
      if (!isAnnotated(param, state)) {
        continue;
      }
      VarSymbol input = target.params().get(i);
      // A varargs contract covers the elements, never the array passed as a single Object.
      boolean elements = isVarargs(param) && ref.varargsElement == null;
      if (isAnnotated(input, state) && isVarargs(input) == elements) {
        continue;
      }
      checkingOn(tree).require(
          elements
              ? proof.hasOnlyImmutableElements(supplied.get(i))
              : proof.isImmutableType(supplied.get(i)),
          MUST_BE_IMMUTABLE);
    }
    if (isImmutableReturn(target, state)) {
      Type result =
          method.isConstructor()
              ? getType(tree.getQualifierExpression())
              : ref.referentType.getReturnType();
      checkingOn(tree)
          .require(result.getKind() != TypeKind.ARRAY, MUST_BE_IMMUTABLE)
          .require(
              isImmutableReturn(method, state)
                  || proof.isImmutableType(result)
                  || Proof.isUnconditionalFactory(
                      method.owner.getQualifiedName() + "." + method.name),
              MUST_BE_IMMUTABLE);
    }
  }

  /** @param expanded true for {@code log("a", "b")}; false for {@code log(array)} */
  private void checkArguments(
      MethodSymbol method,
      List<? extends ExpressionTree> args,
      boolean expanded,
      VisitorState state)
      throws ErrorReport {
    if (method == null) {
      return;
    }
    List<VarSymbol> params = method.getParameters();
    for (int i = 0; i < args.size() && !params.isEmpty(); i++) {
      VarSymbol param = params.get(Math.min(i, params.size() - 1));
      if (isAnnotated(param, state)) {
        requireImmutable(args.get(i), isVarargs(param) && !expanded, state);
      }
    }
  }

  private void requireImmutable(ExpressionTree value, VisitorState state) throws ErrorReport {
    requireImmutable(value, false, state);
  }

  /** @param elementsOnly true for {@code array} in {@code log(array)}, if log() takes varargs */
  private void requireImmutable(ExpressionTree value, boolean elementsOnly, VisitorState state)
      throws ErrorReport {
    Proof proof = new Proof(state);
    checkingOn(value).require(
        elementsOnly ? proof.hasOnlyImmutableElements(value) : proof.isImmutable(value),
        MUST_BE_IMMUTABLE);
  }

  /**
   * For {@code new Base(list) {}}, returns {@code Base(List)}, which the anonymous class's
   * constructor calls. Its own constructor doesn't copy the parameter annotations.
   */
  private static MethodSymbol constructorOf(NewClassTree tree) {
    if (tree.getClassBody() != null) {
      for (MethodTree constructor : ASTHelpers.getConstructors(tree.getClassBody())) {
        for (Tree statement : constructor.getBody().getStatements()) {
          if (statement instanceof ExpressionStatementTree expr
              && expr.getExpression() instanceof MethodInvocationTree call
              && getSymbol(call).isConstructor()) {
            return getSymbol(call);
          }
        }
      }
    }
    return getSymbol(tree);
  }

  /** True for {@code list.add(x)} and {@code list::add}, if {@code list} is annotated. */
  private static boolean modifiesImmutableInstance(
      ExpressionTree receiver, MethodSymbol method, VisitorState state) {
    if (receiver == null || method.isStatic() || method.isConstructor()) {
      return false;
    }
    Type type = getType(receiver);
    Proof proof = new Proof(state);
    // The name is checked first: finding out how a pattern binding was declared is costly.
    // An immutable type such as String can name a method replace() without modifying anything.
    return type != null
        && isMutatorName(method.name)
        && proof.isDeclaredImmutable(receiver)
        && !proof.isImmutableType(type);
  }

  /** True for {@code setFoo} and {@code getAndSet}; false for {@code entrySet}. */
  private static boolean isMutatorName(CharSequence name) {
    // The first word counts as if it followed "And".
    return Stream.concat(Stream.of("and"), CASE_BREAKER.breakCase(name).map(Ascii::toLowerCase))
        .collect(toAdjacentPairs())
        .anyMatch((previous, word) -> previous.equals("and") && MUTATOR_WORDS.contains(word));
  }

  private static MethodSymbol descriptor(ExpressionTree tree, VisitorState state) {
    return (MethodSymbol) state.getTypes().findDescriptorSymbol(getType(tree).tsym);
  }

  private static boolean isAnnotated(Symbol symbol, VisitorState state) {
    return symbol != null && ASTHelpers.hasAnnotation(symbol, ImmutableInstance.class, state);
  }

  private static boolean isVarargs(Symbol symbol) {
    return symbol.owner instanceof MethodSymbol method
        && method.isVarArgs()
        && method.params().last() == symbol;
  }

  /** True for {@code v} in {@code void log(Object... v)} and {@code record Row(Object... v)}. */
  private static boolean isVarargsDeclaration(VarSymbol variable) {
    return isVarargs(variable)
        // A lambda's parameters aren't those of a method symbol.
        || (variable.flags() & Flags.VARARGS) != 0
        || (variable.owner instanceof ClassSymbol owner
            && owner.getRecordComponent(variable) instanceof RecordComponent component
            && component.isVarargs());
  }

  private static boolean isImmutableReturn(MethodSymbol method, VisitorState state) {
    // On a generated varargs accessor the annotation describes the elements, not the array.
    return method != null
        && ((method.getReturnType().getKind() != TypeKind.ARRAY && isAnnotated(method, state))
            || inheritsImmutableReturn(method, state));
  }

  private static boolean inheritsImmutableReturn(MethodSymbol method, VisitorState state) {
    return !method.isStatic()
        && !method.isConstructor()
        && ASTHelpers.findSuperMethods(method, state.getTypes()).stream()
            .anyMatch(parent -> isAnnotated(parent, state));
  }

  /**
   * Tells that {@code ImmutableList<StringBuilder>} is an immutable type, and that {@code
   * List.of(x)} is an immutable value although {@code List} isn't an immutable type.
   */
  private static final class Proof {
    private final VisitorState state;
    private final Set<VarSymbol> following = new HashSet<>();

    Proof(VisitorState state) {
      this.state = state;
    }

    boolean isImmutableType(Type type) {
      if (type.isPrimitive()) {
        return true;
      }
      return switch (type.getKind()) {
        case TYPEVAR ->
            type.tsym.getAnnotationMirrors().stream()
                    .anyMatch(
                        annotation ->
                            annotation.type.tsym.flatName()
                                .contentEquals(ImmutableTypeParameter.class.getName()))
                || isImmutableType(type.getUpperBound());
        // An instance of all of the bounds is an instance of the immutable one.
        case INTERSECTION ->
            ((IntersectionClassType) type).getComponents().stream().anyMatch(this::isImmutableType);
        case DECLARED -> isImmutableClass(type);
        default -> false;
      };
    }

    /**
     * True for {@code ImmutableList<StringBuilder>}. Error Prone's own analysis isn't used because
     * it's false for it: it also requires immutable type arguments.
     */
    private boolean isImmutableClass(Type type) {
      TypeSymbol symbol = type.tsym;
      ElementKind kind = symbol.getKind();
      if (kind == ElementKind.ENUM
          || kind == ElementKind.RECORD
          || kind == ElementKind.ANNOTATION_TYPE) {
        return true;
      }
      if (KNOWN_TYPES.get(state)
          .getKnownImmutableClasses()
          .containsKey(symbol.flatName().toString())) {
        return true;
      }
      if (WellKnownMutability.isProto2MessageClass(state, type)) {
        return !WellKnownMutability.isProto2MutableMessageClass(state, type);
      }
      // Error Prone requires the subtypes of an @Immutable type to be @Immutable too.
      for (Type supertype : state.getTypes().closure(type)) {
        if (MUG_IMMUTABLE_CLASSES.contains(supertype.tsym.flatName().toString())
            || ASTHelpers.hasAnnotation(supertype.tsym, Immutable.class.getName(), state)) {
          return true;
        }
      }
      return false;
    }

    boolean hasOnlyImmutableElements(Type type) {
      return type.getKind() == TypeKind.ARRAY
          && isImmutableType(state.getTypes().elemtype(type));
    }

    /**
     * True for {@code new Object[] {"a", 1}}, any {@code String[]}, and {@code args} declared as
     * {@code @ImmutableInstance Object... args}.
     */
    boolean hasOnlyImmutableElements(ExpressionTree expression) {
      ExpressionTree array = ASTHelpers.stripParentheses(expression);
      if (array.getKind() == Tree.Kind.NULL_LITERAL) {
        return true;
      }
      Type type = getType(array);
      if (type == null || type.getKind() != TypeKind.ARRAY) {
        return false;
      }
      if (hasOnlyImmutableElements(type)) {
        return true;
      }
      if (array instanceof TypeCastTree cast) {
        return hasOnlyImmutableElements(cast.getExpression());
      }
      if (array instanceof NewArrayTree created) {
        return created.getInitializers() == null
            || created.getInitializers().stream().allMatch(this::isImmutable);
      }
      // Every branch must qualify, even if another one is declared immutable.
      return hasBranches(array)
          ? branches(array).allMatch(this::hasOnlyImmutableElements)
          : isDeclaredImmutable(array);
    }

    /**
     * True for {@code list}, {@code (List<?>) list} and {@code names()}, if {@code list} and {@code
     * names()} are annotated. False for {@code List.of()}: immutable, but not declared to be.
     */
    boolean isDeclaredImmutable(ExpressionTree expression) {
      ExpressionTree value = ASTHelpers.stripParentheses(expression);
      if (value instanceof TypeCastTree cast) {
        return isDeclaredImmutable(cast.getExpression());
      }
      if (value instanceof ArrayAccessTree access) {
        return isDeclaredImmutable(access.getExpression());
      }
      if (value instanceof AssignmentTree assignment) {
        return isDeclaredImmutable(assignment.getVariable());
      }
      if (hasBranches(value)) {
        return branches(value).anyMatch(this::isDeclaredImmutable);
      }
      if (value instanceof MethodInvocationTree call) {
        return hasImmutableContract(getSymbol(call));
      }
      if (!(getSymbol(value) instanceof VarSymbol symbol)) {
        return false;
      }
      if (symbol.getKind() == ElementKind.BINDING_VARIABLE
          && ASTHelpers.isConsideredFinal(symbol)) {
        TreePath binding = bindingPath(JavacTrees.instance(state.context).getPath(symbol));
        RecordComponent component = boundComponent(binding);
        if (component != null) {
          return hasImmutableContract(component.accessor);
        }
        // A type pattern is a cast of the matched expression.
        ExpressionTree matched = matchedExpression(binding);
        if (matched != null && isDeclaredImmutable(matched)) {
          return true;
        }
      }
      return isAnnotated(contractDeclaration(symbol), state);
    }

    /**
     * True for {@code row.values()} of {@code record Row(@ImmutableInstance Object... values)},
     * where the contract is on the elements. {@code isImmutableReturn()} is false for it.
     */
    private boolean hasImmutableContract(MethodSymbol method) {
      return isAnnotated(method, state) || inheritsImmutableReturn(method, state);
    }

    boolean isImmutable(ExpressionTree expression) {
      ExpressionTree value = ASTHelpers.stripParentheses(expression);
      if (value.getKind() == Tree.Kind.NULL_LITERAL) {
        return true;
      }
      Type type = getType(value);
      if (type == null) {
        return false;
      }
      if (isImmutableType(type)) {
        return true;
      }
      if (type.getKind() == TypeKind.ARRAY) {
        // Even if annotated: varargs annotations describe the elements, not the array.
        return false;
      }
      if (value instanceof LambdaExpressionTree || value instanceof MemberReferenceTree) {
        // What a lambda captures and the receiver of a method reference never change.
        return true;
      }
      if (value instanceof ArrayAccessTree access) {
        // The elements of an @ImmutableInstance varargs array were checked where they were stored.
        return hasOnlyImmutableElements(access.getExpression());
      }
      if (value instanceof TypeCastTree cast) {
        return isImmutable(cast.getExpression());
      }
      if (value instanceof AssignmentTree assignment) {
        return isImmutable(assignment.getExpression());
      }
      if (value instanceof MethodInvocationTree call) {
        return isImmutableReturn(getSymbol(call), state) || isImmutableFactoryCall(call);
      }
      if (getSymbol(value) instanceof VarSymbol symbol) {
        if (isAnnotated(contractDeclaration(symbol), state)) {
          return true;
        }
        if (!ASTHelpers.isConsideredFinal(symbol)) {
          return false;
        }
        if (symbol.getKind() == ElementKind.BINDING_VARIABLE) {
          return isImmutableBinding(JavacTrees.instance(state.context).getPath(symbol));
        }
        if (symbol.getKind() == ElementKind.LOCAL_VARIABLE || isFieldOfSameTopLevelClass(symbol)) {
          TreePath path = JavacTrees.instance(state.context).getPath(symbol);
          if (path != null && path.getLeaf() instanceof VariableTree declaration) {
            return hasImmutableSource(symbol, declaration, path.getParentPath().getLeaf());
          }
        }
      }
      return hasBranches(value) && branches(value).allMatch(this::isImmutable);
    }

    /**
     * True for {@code x} in {@code final List<String> x = List.of();}, and in {@code for (Object x
     * : args)} if {@code args} is an annotated varargs parameter.
     */
    private boolean hasImmutableSource(VarSymbol symbol, VariableTree declaration, Tree parent) {
      if (declaration.getInitializer() != null) {
        // Constants can refer to each other in a cycle.
        if (!following.add(symbol)) {
          return false;
        }
        try {
          return isImmutable(declaration.getInitializer());
        } finally {
          following.remove(symbol);
        }
      }
      return parent instanceof EnhancedForLoopTree loop
          && loop.getVariable() == declaration
          && hasOnlyImmutableElements(loop.getExpression());
    }

    /**
     * {@code static final List<String> NAMES = List.of();} is only followed to {@code List.of()}
     * from the same top-level class. Other classes may not have been attributed yet.
     */
    private boolean isFieldOfSameTopLevelClass(VarSymbol symbol) {
      return symbol.getKind() == ElementKind.FIELD
          && getSymbol(state.findEnclosing(ClassTree.class)) instanceof ClassSymbol user
          && symbol.outermostClass() == user.outermostClass();
    }

    /**
     * For {@code v} in {@code Sink sink = v -> {...}}, returns the parameter of {@code Sink}'s
     * method, which may be annotated. Returns {@code symbol} itself if it isn't a lambda parameter.
     */
    private VarSymbol contractDeclaration(VarSymbol symbol) {
      if (symbol.getKind() != ElementKind.PARAMETER) {
        return symbol;
      }
      for (Tree enclosing : state.getPath()) {
        if (enclosing instanceof LambdaExpressionTree lambda) {
          int index = 0;
          for (VariableTree parameter : lambda.getParameters()) {
            if (symbol.equals(getSymbol(parameter))) {
              return descriptor(lambda, state).params().get(index);
            }
            index++;
          }
        }
      }
      return symbol;
    }

    private static boolean hasBranches(ExpressionTree value) {
      return value instanceof ConditionalExpressionTree || value instanceof SwitchExpressionTree;
    }

    /** For {@code a ? b : c}, returns b and c. For a switch expression, what it can yield. */
    private static Stream<ExpressionTree> branches(ExpressionTree value) {
      if (value instanceof ConditionalExpressionTree conditional) {
        return Stream.of(conditional.getTrueExpression(), conditional.getFalseExpression());
      }
      if (!(value instanceof SwitchExpressionTree selection)) {
        return Stream.empty();
      }
      // A nested switch expression owns its yields.
      Walker<Tree> walker =
          Walker.inTree(
              node -> node instanceof SwitchExpressionTree ? Stream.empty() : childrenOf(node));
      return selection.getCases().stream()
          .flatMap(
              branch ->
                  branch.getBody() instanceof ExpressionTree result
                      ? Stream.of(result)
                      : walker.preOrderFrom(branch)
                          .filter(YieldTree.class::isInstance)
                          .map(node -> ((YieldTree) node).getValue()));
    }

    /** For {@code a ? b : c}, returns a, b and c. */
    private static Stream<Tree> childrenOf(Tree node) {
      List<Tree> children = new ArrayList<>();
      node.accept(
          new TreeScanner<Void, Void>() {
            @Override public Void scan(Tree child, Void unused) {
              if (child != null) {
                children.add(child);
              }
              return null;
            }
          },
          null);
      return children.stream();
    }

    private static TreePath bindingPath(TreePath declaration) {
      return declaration == null ? null : ASTHelpers.findPathFromEnclosingNodeToTopLevel(
          declaration, BindingPatternTree.class);
    }

    /** For {@code b} in {@code o instanceof Row(var a, var b)}, returns Row's second component. */
    private static RecordComponent boundComponent(TreePath binding) {
      if (binding == null
          || !(binding.getParentPath().getLeaf() instanceof DeconstructionPatternTree pattern)
          || !(getType(pattern.getDeconstructor()).tsym instanceof ClassSymbol record)) {
        return null;
      }
      int index = pattern.getNestedPatterns().indexOf(binding.getLeaf());
      return index >= 0 && index < record.getRecordComponents().size()
          ? record.getRecordComponents().get(index) : null;
    }

    private boolean isImmutableBinding(TreePath declaration) {
      TreePath binding = bindingPath(declaration);
      if (binding == null) {
        return false;
      }
      // A deconstruction binds an accessor result, not the (shallowly immutable) record.
      if (binding.getParentPath().getLeaf() instanceof DeconstructionPatternTree) {
        RecordComponent component = boundComponent(binding);
        return component != null && isImmutableReturn(component.accessor, state);
      }
      ExpressionTree matched = matchedExpression(binding);
      return matched != null && isImmutable(matched);
    }

    /**
     * For {@code list} in {@code o instanceof List<?> list} or {@code case List<?> list} of {@code
     * switch (o)}, returns {@code o}. Returns null for a binding nested in a record pattern.
     */
    private static ExpressionTree matchedExpression(TreePath binding) {
      if (binding == null
          || binding.getParentPath().getLeaf() instanceof DeconstructionPatternTree) {
        return null;
      }
      for (Tree enclosing : binding) {
        if (enclosing instanceof InstanceOfTree test) {
          return test.getExpression();
        }
        if (enclosing instanceof SwitchTree statement) {
          return statement.getExpression();
        }
        if (enclosing instanceof SwitchExpressionTree expression) {
          return expression.getExpression();
        }
      }
      return null;
    }

    private boolean isImmutableFactoryCall(MethodInvocationTree call) {
      MethodSymbol method = getSymbol(call);
      String name = method.owner.getQualifiedName() + "." + method.name;
      if (name.startsWith("java.util.Collections.unmodifiable")) {
        // The wrapper is immutable if nothing else can modify what it wraps.
        ExpressionTree wrapped = call.getArguments().get(0);
        return isNewJdkCollection(wrapped) || isImmutable(wrapped);
      }
      if (name.equals("java.util.stream.Stream.collect")
          || name.equals("com.google.mu.util.stream.BiStream.collect")) {
        return call.getArguments().size() == 1 && isImmutableCollector(call.getArguments().get(0));
      }
      return isUnconditionalFactory(name);
    }

    private static boolean isUnconditionalFactory(String name) {
      return switch (name) {
        case "java.util.List.of",
            "java.util.List.copyOf",
            "java.util.Set.of",
            "java.util.Set.copyOf",
            "java.util.Map.of",
            "java.util.Map.copyOf",
            "java.util.Map.entry",
            "java.util.Map.ofEntries",
            "java.util.Collections.singleton",
            "java.util.Collections.singletonList",
            "java.util.Collections.singletonMap",
            "java.util.Collections.emptyList",
            "java.util.Collections.emptySet",
            "java.util.Collections.emptyMap",
            "java.util.Collections.emptySortedSet",
            "java.util.Collections.emptySortedMap",
            "java.util.Collections.emptyNavigableSet",
            "java.util.Collections.emptyNavigableMap",
            "java.util.Collections.nCopies",
            "java.util.stream.Stream.toList" -> true;
        default -> false;
      };
    }

    /** True for {@code new ArrayList<>(names)}: nothing else refers to it. */
    private static boolean isNewJdkCollection(ExpressionTree expression) {
      return ASTHelpers.stripParentheses(expression) instanceof NewClassTree created
          && created.getClassBody() == null
          // Its entries disappear when their keys are garbage collected.
          && !getType(created).tsym.getQualifiedName().contentEquals("java.util.WeakHashMap")
          && getType(created).tsym.packge().getQualifiedName().contentEquals("java.util");
    }

    /** True for {@code toCollection(ArrayList::new)}: safe to wrap, but not to return as is. */
    private static boolean collectsIntoFreshCollection(ExpressionTree collector) {
      return ASTHelpers.stripParentheses(collector) instanceof MethodInvocationTree call
          && getSymbol(call).owner.getQualifiedName().contentEquals("java.util.stream.Collectors")
          && getSymbol(call).name.contentEquals("toCollection")
          && ASTHelpers.stripParentheses(call.getArguments().get(0))
              instanceof MemberReferenceTree ref
          && getSymbol(ref).isConstructor()
          && getSymbol(ref).owner.packge().getQualifiedName().contentEquals("java.util");
    }

    /**
     * True for {@code toUnmodifiableList()}, {@code collectingAndThen(toList(), List::copyOf)}, and
     * {@code toList()}, whose mutability is unspecified. False for a collector held in a variable.
     */
    private static boolean isImmutableCollector(ExpressionTree collector) {
      ExpressionTree expression = ASTHelpers.stripParentheses(collector);
      if (!(getSymbol(expression) instanceof MethodSymbol factory)) {
        return false;
      }
      return switch (factory.owner.getQualifiedName() + "." + factory.name) {
        case "java.util.stream.Collectors.collectingAndThen" -> {
          if (!(expression instanceof MethodInvocationTree wrapping)
              || !(getSymbol(wrapping.getArguments().get(1)) instanceof MethodSymbol finisher)) {
            yield false;
          }
          // A view also requires a fresh or immutable backing collection.
          ExpressionTree downstream = wrapping.getArguments().get(0);
          String name = finisher.owner.getQualifiedName() + "." + finisher.name;
          yield name.equals("java.util.List.copyOf")
              || name.equals("java.util.Set.copyOf")
              || name.equals("java.util.Map.copyOf")
              || (name.startsWith("java.util.Collections.unmodifiable")
                  && (isImmutableCollector(downstream) || collectsIntoFreshCollection(downstream)));
        }
        case "java.util.stream.Collectors.toUnmodifiableList",
            "java.util.stream.Collectors.toUnmodifiableSet",
            "java.util.stream.Collectors.toUnmodifiableMap",
            "java.util.stream.Collectors.toList",
            "java.util.stream.Collectors.toSet" -> true;
        // With a map supplier, the caller chooses a map that may well be mutable.
        case "java.util.stream.Collectors.toMap",
            "java.util.stream.Collectors.groupingBy",
            "java.util.stream.Collectors.partitioningBy",
            "com.google.mu.util.stream.BiCollectors.toMap" ->
            factory.params().stream()
                .noneMatch(
                    param ->
                        param.type.tsym.getQualifiedName()
                            .contentEquals("java.util.function.Supplier"));
        default -> false;
      };
    }
  }
}
