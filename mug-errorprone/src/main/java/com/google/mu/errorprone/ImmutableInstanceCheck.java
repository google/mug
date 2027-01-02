package com.google.mu.errorprone;

import static com.google.errorprone.BugPattern.SeverityLevel.ERROR;
import static com.google.errorprone.util.ASTHelpers.getSymbol;
import static com.google.errorprone.util.ASTHelpers.getType;
import static com.google.mu.util.stream.BiStream.biStream;
import static com.google.mu.util.stream.BiStream.toAdjacentPairs;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import javax.lang.model.element.ElementKind;
import javax.lang.model.element.NestingKind;
import javax.lang.model.type.TypeKind;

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
import com.google.errorprone.suppliers.Suppliers;
import com.google.errorprone.util.ASTHelpers;
import com.google.mu.annotations.ImmutableInstance;
import com.google.mu.util.CaseBreaker;
import com.google.mu.util.graph.Walker;
import com.google.mu.util.stream.BiStream;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.CatchTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ConditionalExpressionTree;
import com.sun.source.tree.DeconstructionPatternTree;
import com.sun.source.tree.EnhancedForLoopTree;
import com.sun.source.tree.ExpressionStatementTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.IdentifierTree;
import com.sun.source.tree.InstanceOfTree;
import com.sun.source.tree.LambdaExpressionTree;
import com.sun.source.tree.MemberReferenceTree;
import com.sun.source.tree.MemberSelectTree;
import com.sun.source.tree.MethodInvocationTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewArrayTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.PatternTree;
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

/**
 * Checks that values supplied under the {@code @ImmutableInstance} contract are immutable, that
 * mutator methods aren't called on them, and that the annotation isn't applied to arrays,
 * primitives, or {@code void} methods.
 */
@AutoService(BugChecker.class)
@BugPattern(
    summary =
        "@ImmutableInstance values must come from immutable sources and must not be modified;"
            + " arrays, primitives, and void methods cannot be annotated",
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
  private static final String NOT_FOR_NON_OBJECTS =
      "@ImmutableInstance cannot be applied to %s, which isn't an object";
  private static final String STRONGER_CONTRACT =
      "Cannot add @ImmutableInstance to a parameter that accepts mutable values";

  private static final Supplier<WellKnownMutability> KNOWN_TYPES = VisitorState.memoize(
      state -> WellKnownMutability.fromFlags(state.errorProneOptions().getFlags()));
  private static final Supplier<Type> PROTO_ENUM_TYPE =
      Suppliers.typeFromString("com.google.protobuf.Internal.EnumLite");

  /// Mug's own immutable classes. None of them can be subclassed outside of Mug.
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

  /// Not Queue, Deque or ConcurrentMap, which are for collections that are modified.
  private static final ImmutableSet<String> COLLECTION_INTERFACES = ImmutableSet.of(
      "java.util.Collection", "java.util.SequencedCollection", "java.util.List",
      "java.util.Set", "java.util.SequencedSet", "java.util.SortedSet", "java.util.NavigableSet",
      "java.util.Map", "java.util.SequencedMap", "java.util.SortedMap", "java.util.NavigableMap",
      // What a repeated string field of a protobuf message returns.
      "com.google.protobuf.ProtocolStringList");

  /// The JDK views that take parameters.
  private static final ImmutableSet<String> SUB_VIEW_METHODS = ImmutableSet.of(
      "subList", "subSet", "headSet", "tailSet", "subMap", "headMap", "tailMap");

  private static final CaseBreaker CASE_BREAKER = new CaseBreaker();
  private static final ImmutableSet<String> MUTATOR_VERBS = ImmutableSet.of(
      "set", "add", "put", "remove", "clear", "update", "retain", "replace", "compute", "merge",
      "offer", "poll", "sort", "push", "pop", "increment", "decrement", "accumulate", "exchange",
      "take", "drain", "transfer", "insert", "append", "delete", "invalidate");

  @Override public void checkMethodInvocation(MethodInvocationTree tree, VisitorState state)
      throws ErrorReport {
    MethodSymbol method = getSymbol(tree);
    requireImmutableArgs(method, tree.getArguments(), state);
    if (isCollectionsMutator(method)) {
      checkingOn(tree).require(
          new Proof(state).canBeMutated(tree.getArguments().get(0)),
          MUST_NOT_BE_MODIFIED, method.name);
    } else {
      requireNotMutating(tree, ASTHelpers.getReceiver(tree), method, state);
    }
  }

  @Override public void checkConstructorCall(NewClassTree tree, VisitorState state)
      throws ErrorReport {
    requireImmutableArgs(constructorOf(tree), tree.getArguments(), state);
  }

  @Override public void checkVariable(VariableTree tree, VisitorState state) throws ErrorReport {
    VarSymbol variable = getSymbol(tree);
    Proof proof = new Proof(state);
    // Generated accessors have no return statement to check. They return the field as-is.
    if (variable.getKind() == ElementKind.FIELD
        && variable.owner instanceof ClassSymbol owner) {
      RecordComponent component = owner.getRecordComponent(variable);
      if (component != null
          && component.accessor != null
          && (component.accessor.flags() & Flags.GENERATED_MEMBER) != 0
          && !isAnnotated(variable, state)
          && inheritsImmutableReturn(component.accessor, state)) {
        checkingOn(tree).require(proof.isImmutableType(variable.type), MUST_BE_IMMUTABLE);
      }
    }
    if (!isAnnotated(variable, state)) {
      return;
    }
    requireAnnotatableType(tree, variable.type);
    if (tree.getInitializer() != null) {
      requireImmutable(tree.getInitializer(), state);
      return;
    }
    Tree parent = state.getPath().getParentPath().getLeaf();
    checkingOn(tree).require(
        proof.isImmutableType(variable.type)
            || switch (parent) {
              case BindingPatternTree binding ->
                  proof.canAssignBindingToImmutable(bindingPath(state.getPath()));
              case EnhancedForLoopTree loop -> proof.hasImmutableElementType(loop.getExpression());
              case CatchTree handler -> false;
              default -> true; // assigned later, and checked there
            },
        MUST_BE_IMMUTABLE);
  }

  @Override public void checkAssignment(AssignmentTree tree, VisitorState state)
      throws ErrorReport {
    ExpressionTree variable = ASTHelpers.stripParentheses(tree.getVariable());
    if (!(getSymbol(variable) instanceof VarSymbol symbol)) {
      return;
    }
    if (isAnnotated(new Proof(state).contractDeclaration(symbol), state)) {
      requireImmutable(tree.getExpression(), state);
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
      requireAnnotatableType(tree, method.getReturnType());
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
    // An unbound reference uses the first supplied value as the receiver.
    int receivers = ref.kind.isUnbound() ? 1 : 0;
    Proof proof = new Proof(state);
    requireNotMutating(tree, tree.getQualifierExpression(), method, state);
    // List::clear and Collections::sort both modify the first supplied value.
    boolean mutatesReceiver =
        receivers == 1 && isMutatorName(method.name) && !proof.isImmutableType(supplied.get(0));
    if (mutatesReceiver || isCollectionsMutator(method)) {
      checkingOn(tree).require(
          !isAnnotated(target.params().head, state), MUST_NOT_BE_MODIFIED, method.name);
    }
    for (int i = 0; i < supplied.size(); i++) {
      if (!proof.isImmutableParam(target, supplied, i)) {
        checkingOn(tree).require(
            !requiresImmutableArg(method, i - receivers, state), MUST_BE_IMMUTABLE);
      }
    }
    if (isImmutableReturn(target, state)) {
      Type result = resultType(tree);
      List<Integer> returned = returnedArguments(method);
      checkingOn(tree)
          .require(result.getKind() != TypeKind.ARRAY, MUST_BE_IMMUTABLE)
          .require(
              proof.isImmutableType(result) // String::valueOf, ImmutableList::copyOf
                  || isImmutableReturn(method, state) // @ImmutableInstance method
                  || isImmutableFactory(method) // List::of, List::copyOf, Stream::toList
                  || (isViewMethod(method)
                      && (receivers == 1
                          ? proof.isImmutableParam(target, supplied, 0) // List::subList
                          : proof.canAssignToImmutable( // names::subList
                              tree.getQualifierExpression())))
                  || (isUnmodifiableWrapper(method) // Collections::unmodifiableList
                      && proof.isImmutableParam(target, supplied, 0))
                  || (!returned.isEmpty() // Objects::requireNonNull, MoreObjects::firstNonNull
                      && returned.stream()
                          .allMatch(i -> proof.isImmutableParam(target, supplied, i))),
              MUST_BE_IMMUTABLE);
    }
  }

  private void requireImmutableArgs(
      MethodSymbol method, List<? extends ExpressionTree> args, VisitorState state)
      throws ErrorReport {
    if (method == null) {
      return;
    }
    List<VarSymbol> params = method.getParameters();
    for (int i = 0; i < args.size() && i < params.size(); i++) {
      if (isAnnotated(params.get(i), state)) {
        requireImmutable(args.get(i), state);
      }
    }
  }

  /// Rejects `@ImmutableInstance` on `String[]`, `int`, or `void`.
  private void requireAnnotatableType(Tree declaration, Type type) throws ErrorReport {
    checkingOn(declaration)
        .require(type.getKind() != TypeKind.ARRAY, NOT_FOR_ARRAYS)
        .require(!type.isPrimitiveOrVoid(), NOT_FOR_NON_OBJECTS, type);
  }

  private void requireImmutable(ExpressionTree value, VisitorState state) throws ErrorReport {
    checkingOn(value).require(new Proof(state).canAssignToImmutable(value), MUST_BE_IMMUTABLE);
  }

  /// `new Base(list) {} => Base(List)` (anonymous constructor drops param annotations).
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

  /// ```
  /// Collections.sort(list), copy(dest, src), addAll(c, a, b) => true  (modifies the 1st arg)
  /// Collections.max(list), unmodifiableList(list)            => false
  /// ```
  private static boolean isCollectionsMutator(MethodSymbol method) {
    return method.isStatic()
        && method.owner.getQualifiedName().contentEquals("java.util.Collections")
        && (method.getReturnType().getKind() == TypeKind.VOID
            || isMutatorName(method.name)); // addAll(), replaceAll()
  }

  /// Rejects `list.add(x)` and `list::add` on an `@ImmutableInstance`.
  private void requireNotMutating(
      Tree tree, ExpressionTree receiver, MethodSymbol method, VisitorState state)
      throws ErrorReport {
    if (receiver == null || method.isStatic()) {
      return;
    }
    Type type = getType(receiver);
    Proof proof = new Proof(state);
    // The name is checked first: finding out how a pattern binding was declared is costly.
    // An immutable type such as String can name a method replace() without modifying anything.
    if (type != null && isMutatorName(method.name) && !proof.isImmutableType(type)) {
      checkingOn(tree)
          .require(proof.canBeMutated(receiver), MUST_NOT_BE_MODIFIED, method.name);
    }
  }

  /// True for `setFoo` and `getAndSet`; false for `entrySet`.
  private static boolean isMutatorName(CharSequence name) {
    // The first word counts as if it followed "And".
    return Stream.concat(Stream.of("and"), CASE_BREAKER.breakCase(name).map(Ascii::toLowerCase))
        .collect(toAdjacentPairs())
        .anyMatch((previous, word) -> previous.equals("and") && MUTATOR_VERBS.contains(word));
  }

  private static boolean requiresImmutableArg(
      MethodSymbol method, int argIndex, VisitorState state) {
    List<VarSymbol> params = method.params();
    return argIndex >= 0
        && argIndex < params.size()
        && isAnnotated(params.get(argIndex), state);
  }

  private static String qualifiedName(MethodSymbol method) {
    return method.owner.getQualifiedName() + "." + method.name;
  }

  private static boolean isViewMethod(MethodSymbol method) {
    return isCollectionAccessor(method) || isSubView(method);
  }

  /// True for `List<String> names()`, not `T get()` or `ArrayList names()`.
  private static boolean isCollectionAccessor(MethodSymbol method) {
    return !method.isStatic()
        && method.params().isEmpty()
        && COLLECTION_INTERFACES.contains(
            method.getReturnType().tsym.getQualifiedName().toString());
  }

  /// True for JDK views like `List.subList(from, to)` and `Map.headMap(key)`.
  private static boolean isSubView(MethodSymbol method) {
    return SUB_VIEW_METHODS.contains(method.name.toString()) && isInJavaUtil(method.owner);
  }

  private static boolean isInJavaUtil(Symbol symbol) {
    return "java.util".equals(String.valueOf(ASTHelpers.enclosingPackage(symbol)));
  }

  /// True for `Collections.unmodifiableList(x)`: a view, as immutable as `x` is.
  private static boolean isUnmodifiableWrapper(MethodSymbol method) {
    return qualifiedName(method).startsWith("java.util.Collections.unmodifiable");
  }

  /// True for `Collectors.toUnmodifiableList()`: it collects into a new immutable list.
  private static boolean isUnmodifiableCollector(MethodSymbol method) {
    return qualifiedName(method).startsWith("java.util.stream.Collectors.toUnmodifiable");
  }

  /// `requireNonNull(a, "msg") => [0]`; `firstNonNull(a, b) => [0, 1]`.
  private static List<Integer> returnedArguments(MethodSymbol method) {
    return switch (qualifiedName(method)) {
      case "java.util.Objects.requireNonNull",
          "com.google.common.base.Preconditions.checkNotNull",
          "com.google.common.base.Verify.verifyNotNull" ->
          List.of(0);
      case "java.util.Objects.requireNonNullElse",
          "com.google.common.base.MoreObjects.firstNonNull" ->
          List.of(0, 1);
      default -> List.of();
    };
  }

  private static boolean isImmutableFactory(MethodSymbol method) {
    return switch (qualifiedName(method)) {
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

  private static MethodSymbol descriptor(ExpressionTree tree, VisitorState state) {
    return (MethodSymbol) state.getTypes().findDescriptorSymbol(getType(tree).tsym);
  }

  private static Type resultType(MemberReferenceTree tree) {
    return getSymbol(tree).isConstructor()
        ? getType(tree.getQualifierExpression())
        : ((JCMemberReference) tree).referentType.getReturnType();
  }

  private static boolean isAnnotated(Symbol symbol, VisitorState state) {
    return symbol != null
        && ASTHelpers.hasAnnotation(symbol, ImmutableInstance.class.getName(), state);
  }

  private static boolean isImmutableReturn(MethodSymbol method, VisitorState state) {
    return method != null && (isAnnotated(method, state) || inheritsImmutableReturn(method, state));
  }

  private static boolean inheritsImmutableReturn(MethodSymbol method, VisitorState state) {
    return ASTHelpers.findSuperMethods(method, state.getTypes()).stream()
        .anyMatch(parent -> isAnnotated(parent, state));
  }

  /// True for `super` and `Outer.super`.
  private static boolean isSuper(ExpressionTree tree) {
    return tree instanceof MemberSelectTree select
        ? select.getIdentifier().contentEquals("super")
        : tree instanceof IdentifierTree name && name.getName().contentEquals("super");
  }

  /// True for a local `class Local {}` inside a method; false for a local `record`.
  private static boolean canCaptureLocals(Symbol symbol) {
    return symbol instanceof ClassSymbol clazz
        && clazz.getNestingKind() == NestingKind.LOCAL
        && !clazz.isStatic();
  }

  private static boolean hasAlternatives(ExpressionTree value) {
    return value instanceof ConditionalExpressionTree
        || value instanceof SwitchExpressionTree
        || !nullCheckedValues(value).isEmpty();
  }

  /// ```
  /// a ? b : c                                           => [b, c]
  /// switch (x) { case 1 -> a; default -> { yield b; } } => [a, b]
  /// firstNonNull(a, b)                                  => [a, b]
  /// ```
  private static Stream<? extends ExpressionTree> alternatives(ExpressionTree value) {
    if (value instanceof ConditionalExpressionTree conditional) {
      return Stream.of(conditional.getTrueExpression(), conditional.getFalseExpression());
    }
    if (!(value instanceof SwitchExpressionTree selection)) {
      return nullCheckedValues(value).stream();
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

  /// `requireNonNull(a, "msg") => [a]`; `firstNonNull(a, b) => [a, b]`.
  private static List<? extends ExpressionTree> nullCheckedValues(ExpressionTree value) {
    return value instanceof MethodInvocationTree call
        ? returnedArguments(getSymbol(call)).stream().map(call.getArguments()::get).toList()
        : List.of();
  }

  /// `a ? b : c => [a, b, c]`.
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
    return declaration == null
        ? null
        : ASTHelpers.findPathFromEnclosingNodeToTopLevel(declaration, BindingPatternTree.class);
  }

  /// For `b` in `Row(var a, var b)`, returns `Row`'s 2nd component.
  private static RecordComponent boundComponent(TreePath binding) {
    if (!(binding.getParentPath().getLeaf() instanceof DeconstructionPatternTree pattern)
        || !(getType(pattern.getDeconstructor()).tsym instanceof ClassSymbol record)) {
      return null;
    }
    int index = pattern.getNestedPatterns().indexOf(binding.getLeaf());
    return index >= 0 && index < record.getRecordComponents().size()
        ? record.getRecordComponents().get(index) : null;
  }

  /// ```
  /// o instanceof List<?> list               => o
  /// switch (o) { case List<?> list -> ... } => o
  /// ```
  private static ExpressionTree matchedExpression(TreePath binding) {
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

  /// ```
  /// new ArrayList<>(names)                => true
  /// EnumSet.of(A, B)                      => true
  /// stream.collect(toList())              => true
  /// Arrays.asList("a", "b")               => true
  /// Arrays.asList(new String[] {"a"})     => true
  /// Arrays.asList(existingArray)          => false
  /// new WeakHashMap<>()                   => false
  /// stream.collect(toCollection(() -> x)) => false
  /// ```
  private static boolean isNewJdkCollection(ExpressionTree expression) {
    ExpressionTree value = ASTHelpers.stripParentheses(expression);
    if (value instanceof NewClassTree created) {
      // WeakHashMap entries disappear when their keys are garbage collected.
      return !getType(created).tsym.getQualifiedName().contentEquals("java.util.WeakHashMap")
          && isInJavaUtil(getType(created).tsym);
    }
    if (value instanceof MethodInvocationTree call) {
      MethodSymbol method = getSymbol(call);
      if (method.isStatic() && method.owner.getQualifiedName().contentEquals("java.util.EnumSet")) {
        return true;
      }
      if (qualifiedName(method).equals("java.util.Arrays.asList")) {
        return ((JCMethodInvocation) call).varargsElement != null
            || (call.getArguments().size() == 1
                && ASTHelpers.stripParentheses(call.getArguments().get(0)) instanceof NewArrayTree);
      }
    }
    return collectorOf(value)
        .filter(ImmutableInstanceCheck::collectsIntoFreshCollection)
        .isPresent();
  }

  /// `stream.collect(toList()) => toList()`; empty for anything else.
  private static Optional<ExpressionTree> collectorOf(ExpressionTree expression) {
    if (!(expression instanceof MethodInvocationTree call) || call.getArguments().size() != 1) {
      return Optional.empty();
    }
    String name = qualifiedName(getSymbol(call));
    return name.equals("java.util.stream.Stream.collect")
            || name.equals("com.google.mu.util.stream.BiStream.collect")
        ? Optional.of(call.getArguments().get(0))
        : Optional.empty();
  }

  /// ```
  /// toList()                        => true
  /// mapping(String::trim, toList()) => true
  /// toCollection(ArrayList::new)    => true
  /// toCollection(() -> shared)      => false
  /// ```
  private static boolean collectsIntoFreshCollection(ExpressionTree collector) {
    ExpressionTree expression = unwrapCollector(collector);
    if (!(getSymbol(expression) instanceof MethodSymbol factory)) return false;
    return switch (qualifiedName(factory)) {
      case "java.util.stream.Collectors.toList", "java.util.stream.Collectors.toSet" -> true;
      // With a map supplier, the caller chooses a map that others may also hold.
      case "java.util.stream.Collectors.toMap",
          "java.util.stream.Collectors.groupingBy",
          "java.util.stream.Collectors.partitioningBy" ->
          !takesSupplier(factory);
      case "java.util.stream.Collectors.toCollection" ->
          expression instanceof MethodInvocationTree call
              && ASTHelpers.stripParentheses(call.getArguments().get(0))
                  instanceof MemberReferenceTree ref
              && getSymbol(ref).isConstructor()
              && isInJavaUtil(getSymbol(ref).owner);
      default -> false;
    };
  }

  /// `mapping(f, filtering(p, toList())) => toList()`; stops at a finisher.
  private static ExpressionTree unwrapCollector(ExpressionTree collector) {
    ExpressionTree expression = ASTHelpers.stripParentheses(collector);
    if (!(expression instanceof MethodInvocationTree call)) return expression;
    List<? extends ExpressionTree> args = call.getArguments();
    if (args.isEmpty()) return expression;
    return switch (qualifiedName(getSymbol(call))) {
      case "com.google.mu.util.stream.MoreCollectors.mapping" ->
          args.size() == 2 ? unwrapCollector(args.get(1)) : expression; // 3rd arg is a finisher
      case "java.util.stream.Collectors.mapping",
          "java.util.stream.Collectors.filtering",
          "java.util.stream.Collectors.flatMapping",
          "com.google.mu.util.stream.MoreCollectors.flatMapping",
          "com.google.mu.util.stream.MoreCollectors.flatteningMaps",
          "com.google.mu.util.stream.MoreCollectors.allMin",
          "com.google.mu.util.stream.MoreCollectors.allMax",
          "com.google.mu.util.stream.BiCollectors.mapping",
          "com.google.mu.util.stream.BiCollectors.flatMapping",
          "com.google.mu.util.stream.BiCollectors.inverse" ->
          unwrapCollector(args.get(args.size() - 1));
      default -> expression;
    };
  }

  private static boolean takesSupplier(MethodSymbol method) {
    return method.params().stream()
        .anyMatch(
            param ->
                param.type.tsym.getQualifiedName().contentEquals("java.util.function.Supplier"));
  }

  /// Checks immutability of types (`ImmutableList`) and expressions (`List.of()`).
  private static final class Proof {
    /// Bounds the recursion through `o instanceof A a && a instanceof B b && ...`.
    private static final int MAX_BINDINGS_TO_FOLLOW = 20;

    private final VisitorState state;
    private int bindingsFollowed;

    Proof(VisitorState state) {
      this.state = state;
    }

    boolean isImmutableParam(MethodSymbol target, List<Type> supplied, int index) {
      return index < supplied.size()
          && (isAnnotated(target.params().get(index), state)
              || isImmutableType(supplied.get(index)));
    }

    boolean isImmutableType(Type type) {
      if (type.isPrimitive()) return true;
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

    /// True for `String`, enums, protos, `@Immutable` classes, and
    /// `ImmutableList<StringBuilder>` (shallow: ignores type arguments).
    private boolean isImmutableClass(Type type) {
      TypeSymbol symbol = type.tsym;
      if (symbol.getKind() == ElementKind.ENUM
          || WellKnownMutability.isAnnotation(state, type)
          // The same as WellKnownMutability.isProtoEnum(), which older Error Prone doesn't have.
          || ASTHelpers.isSubtype(type, PROTO_ENUM_TYPE.get(state), state)) {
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
      return state.getTypes().closure(type).stream()
          .anyMatch(supertype ->
              MUG_IMMUTABLE_CLASSES.contains(supertype.tsym.flatName().toString())
                  || ASTHelpers.hasAnnotation(supertype.tsym, Immutable.class.getName(), state));
    }

    /// True for `String[]`; false for `List<String>` or `List<?>[]`.
    private boolean hasImmutableElementType(ExpressionTree expression) {
      Type type = getType(expression);
      return type.getKind() == TypeKind.ARRAY && isImmutableType(state.getTypes().elemtype(type));
    }

    /// ```
    /// List.of()                       => true
    /// final @ImmutableInstance List x => true
    /// cond ? List.of() : null         => true
    /// new ArrayList<>()               => false
    /// cond ? List.of() : mutable      => false
    /// ```
    boolean canAssignToImmutable(ExpressionTree expression) {
      return branches(expression).stream()
          .allMatch(value -> {
            Type type = getType(value);
            if (type == null) return false;
            if (isImmutableType(type)) return true;
            if (type.getKind() == TypeKind.ARRAY) return false;
            if (isSuper(value)) return isImmutableType(thisType(value));
            if (value instanceof AssignmentTree assignment) {
              return canAssignToImmutable(assignment.getExpression());
            }
            if (value instanceof MemberReferenceTree ref) {
              return isImmutableMemberReference(ref);
            }
            if (value instanceof MethodInvocationTree call) {
              MethodSymbol method = getSymbol(call);
              if (isImmutableReturn(method, state) || isImmutableFactory(method)) {
                return true;
              }
              // A List, Set or Map that an immutable object returns is assumed immutable.
              if (isViewMethod(method) && !method.isStatic()) {
                ExpressionTree receiver = ASTHelpers.getReceiver(call);
                return receiver == null
                    ? isImmutableType(implicitReceiverType(call)) // names()
                    : canAssignToImmutable(receiver); // config.names(), names.subList(0, 1)
              }
              // An unmodifiable view is immutable if nothing else can modify what it wraps.
              if (isUnmodifiableWrapper(method)) {
                ExpressionTree wrapped = call.getArguments().get(0);
                return isNewJdkCollection(wrapped) || canAssignToImmutable(wrapped);
              }
              // collect(toUnmodifiableList())
              return collectorOf(call).filter(this::isImmutableCollector).isPresent();
            }
            if (!(getSymbol(value) instanceof VarSymbol symbol)) return false;
            if (isAnnotated(contractDeclaration(symbol), state)) return true;
            if (!ASTHelpers.isConsideredFinal(symbol)) return false;
            TreePath declaration = JavacTrees.instance(state.context).getPath(symbol);
            if (symbol.getKind() == ElementKind.BINDING_VARIABLE) {
              return canAssignBindingToImmutable(bindingPath(declaration));
            }
            // for (Object s : strings), where strings is a String[]
            return symbol.getKind() == ElementKind.LOCAL_VARIABLE
                && declaration != null
                && declaration.getParentPath().getLeaf() instanceof EnhancedForLoopTree loop
                && hasImmutableElementType(loop.getExpression());
          });
    }

    /// ```
    /// cond ? a : b        => [a, b]
    /// (List<?>) x         => [x]
    /// requireNonNull(x)   => [x]
    /// (String) x          => [(String) x]  (already an immutable type)
    /// null                => []
    /// ```
    private List<ExpressionTree> branches(ExpressionTree expression) {
      ExpressionTree value = ASTHelpers.stripParentheses(expression);
      if (value.getKind() == Tree.Kind.NULL_LITERAL) {
        return List.of();
      }
      Type type = getType(value);
      // (String) x is a String, whatever x is.
      if (type != null && isImmutableType(type)) {
        return List.of(value);
      }
      if (value instanceof TypeCastTree cast) {
        return branches(cast.getExpression());
      }
      if (hasAlternatives(value)) {
        return alternatives(value).flatMap(alt -> branches(alt).stream()).toList();
      }
      return List.of(value);
    }

    /// ```
    /// class Foo { List names(); void f() { names(); } }                    // names() => Foo
    /// class Outer { List names(); class Inner { void f() { names(); } } }  // names() => Outer
    /// ```
    private Type implicitReceiverType(MethodInvocationTree call) {
      MethodSymbol method = getSymbol(call);
      for (Tree enclosing : TreePath.getPath(state.getPath().getCompilationUnit(), call)) {
        if (enclosing instanceof ClassTree owner
            && method.isMemberOf(getSymbol(owner), state.getTypes())) {
          return getSymbol(owner).type;
        }
      }
      throw new IllegalArgumentException("Not an instance method of an enclosing class: " + method);
    }

    /// ```
    /// final @ImmutableInstance List x => false
    /// x.subList(0, 1)                 => false
    /// cond ? x : mutable              => false
    /// List.of()                       => true  (no @ImmutableInstance contract)
    /// new ArrayList<>()               => true
    /// ```
    boolean canBeMutated(ExpressionTree expression) {
      return branches(expression).stream()
          .allMatch(value -> {
            if (value instanceof AssignmentTree assignment) {
              // (names = value).clear() also modifies what names then refers to.
              return canBeMutated(assignment.getVariable())
                  && canBeMutated(assignment.getExpression());
            }
            if (value instanceof MethodInvocationTree call) {
              MethodSymbol method = getSymbol(call);
              if (isImmutableReturn(method, state)) return false;
              // Modifying map.keySet() or names.subList(0, 1) modifies map or names.
              ExpressionTree receiver = ASTHelpers.getReceiver(call);
              return !isViewMethod(method) || receiver == null || canBeMutated(receiver);
            }
            if (!(getSymbol(value) instanceof VarSymbol symbol)) return true;
            if (isAnnotated(contractDeclaration(symbol), state)) return false;
            return symbol.getKind() != ElementKind.BINDING_VARIABLE
                || !ASTHelpers.isConsideredFinal(symbol)
                || canBindingBeMutated(
                    bindingPath(JavacTrees.instance(state.context).getPath(symbol)));
          });
    }

    /// True for `String::length`, `ArrayList::new`, `immutableList::size`;
    /// false for `mutableList::size` and local-class `Local::new`.
    private boolean isImmutableMemberReference(MemberReferenceTree ref) {
      return switch (((JCMemberReference) ref).kind) {
        case UNBOUND, STATIC, ARRAY_CTOR -> true; // String::length, List::of, String[]::new
        case TOPLEVEL -> !canCaptureLocals(getSymbol(ref).owner); // ArrayList::new
        case BOUND, SUPER -> canAssignToImmutable(ref.getQualifierExpression()); // names::size
        case IMPLICIT_INNER -> // Inner::new captures enclosing this
            !canCaptureLocals(getSymbol(ref).owner)
                && isImmutableType(getType(ref.getQualifierExpression()).getEnclosingType());
      };
    }

    /// Inside `Outer.Child implements Iface`: `Outer.super => Outer`;
    /// `super` and `Iface.super => Child`.
    private Type thisType(ExpressionTree qualifier) {
      if (qualifier instanceof MemberSelectTree select) {
        Type outer = getType(select.getExpression());
        if (outer != null && !outer.isInterface()) {
          return outer;
        }
      }
      TreePath path = TreePath.getPath(state.getPath().getCompilationUnit(), qualifier);
      return getSymbol(ASTHelpers.findEnclosingNode(path, ClassTree.class)).type;
    }

    /// For lambda param `v` in `Sink s = v -> ...`, returns `Sink`'s SAM param
    /// (which may carry `@ImmutableInstance`); for anything else, returns `symbol`.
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

    /// Given `record Row(List<?> names, @ImmutableInstance List<?> fixed, Object x)`:
    ///
    /// ```
    /// o instanceof List<?> list  // list => canAssignToImmutable(o)
    /// row instanceof Row(var names, var fixed, var x)
    ///   names => canAssignToImmutable(row)
    ///   fixed => true
    ///   x     => false
    /// ```
    boolean canAssignBindingToImmutable(TreePath pattern) {
      if (pattern == null || ++bindingsFollowed > MAX_BINDINGS_TO_FOLLOW) return false;
      return patternsForMutability(pattern)
          .mapToObj((source, component) -> {
            if (isImmutableType(getType(source.getLeaf()))) return true; // Row is @Immutable
            if (component == null) {
              ExpressionTree matched = matchedExpression(source); // o, or row in Row(var names)
              return matched != null && canAssignToImmutable(matched);
            }
            return isImmutableReturn(component.accessor, state);
          })
          .findFirst()
          .orElse(false);
    }

    /// Given `record Row(List<?> names, @ImmutableInstance List<?> fixed, Object x)`:
    ///
    /// ```
    /// o instanceof List<?> list  // list => canBeMutated(o)
    /// row instanceof Row(var names, var fixed, var x)
    ///   names => canBeMutated(row)
    ///   fixed => false
    ///   x     => true
    /// ```
    private boolean canBindingBeMutated(TreePath pattern) {
      if (pattern == null || ++bindingsFollowed > MAX_BINDINGS_TO_FOLLOW) return true;
      return patternsForMutability(pattern)
          .mapToObj((source, component) -> {
            if (component == null) {
              ExpressionTree matched = matchedExpression(source); // o, or row in Row(var names)
              return matched == null || canBeMutated(matched);
            }
            return !isImmutableReturn(component.accessor, state);
          })
          .findFirst()
          .orElse(true);
    }

    private BiStream<TreePath, RecordComponent> patternsForMutability(TreePath pattern) {
      return biStream(
              Stream.iterate(
                  pattern,
                  p -> p != null && p.getLeaf() instanceof PatternTree,
                  TreePath::getParentPath),
              ImmutableInstanceCheck::boundComponent)
          .skipValuesIf(component ->
              component != null
                  && component.accessor != null
                  && isCollectionAccessor(component.accessor)
                  && !isImmutableReturn(component.accessor, state));
    }

    /// ```
    /// (List::copyOf, any)                                           => true
    /// (Collections::unmodifiableList, toCollection(ArrayList::new)) => true
    /// (Map::keySet, toUnmodifiableMap(...))                         => true
    /// (Collections::unmodifiableList, customCollector)              => false
    /// ```
    private boolean isImmutableFinisher(ExpressionTree finisher, ExpressionTree upstream) {
      // A finisher with two parameters gets a pair of results, not what upstream collects.
      if (!(ASTHelpers.stripParentheses(finisher) instanceof MemberReferenceTree ref)
          || descriptor(ref, state).params().size() != 1) {
        return false;
      }
      MethodSymbol method = getSymbol(ref);
      if (isImmutableType(resultType(ref)) // ImmutableList::copyOf, ImmutableRow::new
          || isImmutableReturn(method, state)
          || isImmutableFactory(method)) { // List::copyOf
        return true;
      }
      if (isUnmodifiableWrapper(method)) { // Collections::unmodifiableList
        return isImmutableCollector(upstream) || collectsIntoFreshCollection(upstream);
      }
      if (isViewMethod(method)) {
        return ((JCMemberReference) ref).kind.isUnbound()
            ? isImmutableCollector(upstream) // Map::keySet, List::reversed
            : canAssignToImmutable(ref.getQualifierExpression()); // immutableMap::headMap
      }
      // Objects::requireNonNull
      return returnedArguments(method).equals(List.of(0)) && isImmutableCollector(upstream);
    }

    /// ```
    /// toUnmodifiableList(), BiCollectors.toMap()   => true
    /// collectingAndThen(toList(), List::copyOf)    => true
    /// toList(), toMap(k, v), groupingBy(f)         => false  (mutability unspecified)
    /// BiCollectors.toMap(HashMap::new)             => false  (explicit map supplier)
    /// collectorVar                                 => false
    /// ```
    private boolean isImmutableCollector(ExpressionTree collector) {
      ExpressionTree expression = unwrapCollector(collector);
      if (!(getSymbol(expression) instanceof MethodSymbol factory)) return false;
      if (isUnmodifiableCollector(factory)) return true; // toUnmodifiableList()
      List<? extends ExpressionTree> args =
          expression instanceof MethodInvocationTree call ? call.getArguments() : List.of();
      return switch (qualifiedName(factory)) {
        case "java.util.stream.Collectors.collectingAndThen",
            "com.google.mu.util.stream.BiCollectors.collectingAndThen" ->
            args.size() == 2 // collectingAndThen(toList(), List::copyOf)
                && isImmutableFinisher(args.get(1), args.get(0));
        case "com.google.mu.util.stream.MoreCollectors.mapping" ->
            args.size() == 3 // mapping(String::trim, toList(), List::copyOf)
                && isImmutableFinisher(args.get(2), args.get(1));
        // With a map supplier, the caller chooses a map that may well be mutable.
        case "com.google.mu.util.stream.BiCollectors.toMap" -> !takesSupplier(factory);
        default -> false;
      };
    }
  }
}
