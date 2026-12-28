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
import com.google.errorprone.matchers.Description;
import com.google.errorprone.suppliers.Supplier;
import com.google.errorprone.util.ASTHelpers;
import com.google.mu.annotations.ImmutableInstance;
import com.google.mu.util.CaseBreaker;
import com.sun.source.tree.ArrayAccessTree;
import com.sun.source.tree.AssignmentTree;
import com.sun.source.tree.BindingPatternTree;
import com.sun.source.tree.CaseTree;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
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
public final class ImmutableInstanceCheck extends BugChecker
    implements BugChecker.MethodInvocationTreeMatcher,
        BugChecker.NewClassTreeMatcher,
        BugChecker.VariableTreeMatcher,
        BugChecker.AssignmentTreeMatcher,
        BugChecker.ReturnTreeMatcher,
        BugChecker.MethodTreeMatcher,
        BugChecker.MemberReferenceTreeMatcher,
        BugChecker.LambdaExpressionTreeMatcher {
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

  @Override public Description matchMethodInvocation(
      MethodInvocationTree tree, VisitorState state) {
    MethodSymbol method = getSymbol(tree);
    boolean expanded = ((JCMethodInvocation) tree).varargsElement != null;
    checkArguments(method, tree.getArguments(), expanded, state);
    return modifiesImmutableInstance(ASTHelpers.getReceiver(tree), method, state)
        ? mutation(tree, method)
        : Description.NO_MATCH;
  }

  /** Whether calling {@code method} on {@code receiver} would modify an immutable instance. */
  private static boolean modifiesImmutableInstance(
      ExpressionTree receiver, MethodSymbol method, VisitorState state) {
    if (receiver == null || method.isStatic() || method.isConstructor()) {
      return false;
    }
    Type type = getType(receiver);
    Proof proof = new Proof(state);
    // An immutable type such as String can name a method replace() without modifying anything.
    return type != null
        && proof.isDeclaredImmutable(receiver)
        && !proof.isImmutableType(type)
        && isMutatorName(method.name);
  }

  @Override public Description matchNewClass(NewClassTree tree, VisitorState state) {
    boolean expanded = ((JCNewClass) tree).varargsElement != null;
    // An anonymous class's synthetic constructor doesn't copy the parameter annotations.
    // Its super call identifies the selected overload without redoing overload resolution.
    if (tree.getClassBody() != null && !tree.getArguments().isEmpty()) {
      for (MethodTree constructor : ASTHelpers.getConstructors(tree.getClassBody())) {
        for (Tree statement : constructor.getBody().getStatements()) {
          if (statement instanceof ExpressionStatementTree expr
              && expr.getExpression() instanceof MethodInvocationTree call
              && getSymbol(call).isConstructor()) {
            return checkArguments(getSymbol(call), tree.getArguments(), expanded, state);
          }
        }
      }
    }
    return checkArguments(getSymbol(tree), tree.getArguments(), expanded, state);
  }

  /**
   * Whether the name starts with a mutator word, as in {@code setFoo()}, or has one right after
   * "And", as in {@code getAndSet()}. Elsewhere it's often a noun, as in {@code entrySet()}.
   */
  private static boolean isMutatorName(CharSequence name) {
    // The first word counts as if it followed "And".
    return Stream.concat(Stream.of("and"), CASE_BREAKER.breakCase(name).map(Ascii::toLowerCase))
        .collect(toAdjacentPairs())
        .anyMatch((previous, word) -> previous.equals("and") && MUTATOR_WORDS.contains(word));
  }

  /** @param expanded whether javac packs the trailing arguments into a varargs array */
  private Description checkArguments(
      MethodSymbol method,
      List<? extends ExpressionTree> args,
      boolean expanded,
      VisitorState state) {
    if (method == null) {
      return Description.NO_MATCH;
    }
    List<VarSymbol> params = method.getParameters();
    for (int i = 0; i < args.size() && !params.isEmpty(); i++) {
      VarSymbol param = params.get(Math.min(i, params.size() - 1));
      if (isAnnotated(param, state)) {
        state.reportMatch(
            isVarargs(param) && !expanded
                ? checkElements(args.get(i), state)
                : check(args.get(i), state));
      }
    }
    return Description.NO_MATCH;
  }

  @Override public Description matchVariable(VariableTree tree, VisitorState state) {
    VarSymbol variable = getSymbol(tree);
    // Generated accessors have no return statement to check. They return the field as-is.
    if (variable.getKind() == ElementKind.FIELD
        && variable.owner instanceof ClassSymbol owner
        && owner.getRecordComponent(variable) instanceof RecordComponent component
        && (component.accessor.flags() & Flags.GENERATED_MEMBER) != 0
        && (!isAnnotated(variable, state) || component.isVarargs())
        && inheritsImmutableReturn(component.accessor, state)
        && !new Proof(state).isImmutableType(variable.type)) {
      return failure(tree);
    }
    if (!isAnnotated(variable, state)) {
      return Description.NO_MATCH;
    }
    if (variable.type.getKind() == TypeKind.ARRAY && !isVarargsDeclaration(variable)) {
      return arrayDeclaration(tree);
    }
    if (tree.getInitializer() != null) {
      return check(tree.getInitializer(), state);
    }
    Tree parent = state.getPath().getParentPath().getLeaf();
    if (parent instanceof BindingPatternTree) {
      Proof proof = new Proof(state);
      return proof.isImmutableType(variable.type) || proof.isImmutableBinding(state.getPath())
          ? Description.NO_MATCH : failure(tree);
    }
    if (parent instanceof EnhancedForLoopTree loop) {
      Proof proof = new Proof(state);
      return proof.isImmutableType(variable.type)
              || proof.hasOnlyImmutableElements(loop.getExpression())
          ? Description.NO_MATCH
          : failure(tree);
    }
    if (variable.getKind() == ElementKind.EXCEPTION_PARAMETER) {
      return new Proof(state).isImmutableType(variable.type) ? Description.NO_MATCH : failure(tree);
    }
    return Description.NO_MATCH;
  }

  @Override public Description matchAssignment(AssignmentTree tree, VisitorState state) {
    ExpressionTree variable = ASTHelpers.stripParentheses(tree.getVariable());
    if (variable instanceof ArrayAccessTree access) {
      return new Proof(state).isDeclaredImmutable(access.getExpression())
          ? check(tree.getExpression(), state)
          : Description.NO_MATCH;
    }
    if (!(getSymbol(variable) instanceof VarSymbol var)) {
      return Description.NO_MATCH;
    }
    VarSymbol declaration = new Proof(state).contractDeclaration(var);
    if (!isAnnotated(declaration, state)) {
      return Description.NO_MATCH;
    }
    return isVarargsDeclaration(declaration)
        ? checkElements(tree.getExpression(), state)
        : check(tree.getExpression(), state);
  }

  @Override public Description matchReturn(ReturnTree tree, VisitorState state) {
    if (tree.getExpression() == null) {
      return Description.NO_MATCH;
    }
    Tree owner = state.findEnclosing(MethodTree.class, LambdaExpressionTree.class);
    MethodSymbol method =
        owner instanceof LambdaExpressionTree lambda
            ? descriptor(lambda, state)
            : (MethodSymbol) getSymbol(owner);
    return isImmutableReturn(method, state)
        ? check(tree.getExpression(), state)
        : Description.NO_MATCH;
  }

  @Override public Description matchMethod(MethodTree tree, VisitorState state) {
    MethodSymbol method = getSymbol(tree);
    if (isAnnotated(method, state) && method.getReturnType().getKind() == TypeKind.ARRAY) {
      return arrayDeclaration(tree);
    }
    int i = 0;
    for (VariableTree param : tree.getParameters()) {
      int index = i++;
      if (!isAnnotated(getSymbol(param), state)) {
        continue;
      }
      for (MethodSymbol parent : ASTHelpers.findSuperMethods(method, state.getTypes())) {
        if (!isAnnotated(parent.params().get(index), state)) {
          return strongerContract(param);
        }
      }
    }
    return Description.NO_MATCH;
  }

  @Override public Description matchLambdaExpression(
      LambdaExpressionTree tree, VisitorState state) {
    MethodSymbol target = descriptor(tree, state);
    int index = 0;
    for (VariableTree param : tree.getParameters()) {
      if (isAnnotated(getSymbol(param), state) && !isAnnotated(target.params().get(index), state)) {
        return strongerContract(param);
      }
      index++;
    }
    return tree.getBody() instanceof ExpressionTree body && isImmutableReturn(target, state)
        ? check(body, state)
        : Description.NO_MATCH;
  }

  @Override public Description matchMemberReference(MemberReferenceTree tree, VisitorState state) {
    MethodSymbol method = getSymbol(tree);
    if (modifiesImmutableInstance(tree.getQualifierExpression(), method, state)) {
      return mutation(tree, method);
    }
    MethodSymbol target = descriptor(tree, state);
    JCMemberReference ref = (JCMemberReference) tree;
    List<Type> supplied = state.getTypes().findDescriptorType(getType(tree)).getParameterTypes();
    List<VarSymbol> params = method.params();
    // An unbound reference uses the first supplied value as the receiver.
    int receivers = ref.kind.isUnbound() ? 1 : 0;
    Proof proof = new Proof(state);
    if (receivers == 1 && isAnnotated(target.params().head, state)
        && !proof.isImmutableType(supplied.get(0)) && isMutatorName(method.name)) {
      return mutation(tree, method);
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
      boolean immutable = elements
          ? proof.hasOnlyImmutableElements(supplied.get(i))
          : proof.isImmutableType(supplied.get(i));
      if (!immutable) {
        return failure(tree);
      }
    }
    if (isImmutableReturn(target, state)) {
      Type result =
          method.isConstructor()
              ? getType(tree.getQualifierExpression())
              : ref.referentType.getReturnType();
      if (result.getKind() == TypeKind.ARRAY
          || (!isImmutableReturn(method, state)
              && !proof.isImmutableType(result)
              && !Proof.isUnconditionalFactory(
                  method.owner.getQualifiedName() + "." + method.name))) {
        return failure(tree);
      }
    }
    return Description.NO_MATCH;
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

  /** Whether {@code variable} is a varargs parameter or the field of a varargs record component. */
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

  private Description strongerContract(Tree param) {
    return buildDescription(param)
        .setMessage("Cannot add @ImmutableInstance to a parameter that accepts mutable values")
        .build();
  }

  private Description check(ExpressionTree value, VisitorState state) {
    return new Proof(state).isImmutable(value) ? Description.NO_MATCH : failure(value);
  }

  private Description checkElements(ExpressionTree array, VisitorState state) {
    return new Proof(state).hasOnlyImmutableElements(array) ? Description.NO_MATCH : failure(array);
  }

  private Description mutation(Tree tree, MethodSymbol method) {
    return buildDescription(tree)
        .setMessage(
            method.name + "() looks like a mutator; an @ImmutableInstance must not be modified")
        .build();
  }

  private Description arrayDeclaration(Tree tree) {
    return buildDescription(tree)
        .setMessage("@ImmutableInstance cannot be applied to an array, which is always mutable")
        .build();
  }

  private Description failure(Tree tree) {
    return buildDescription(tree)
        .setMessage("Value must be immutable; cannot establish immutability of this source")
        .build();
  }

  /** Recognizes shallowly immutable types, and expressions whose declared type loses that fact. */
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
     * Whether instances of the class are immutable themselves, regardless of what they refer to.
     * That's why Error Prone's own analysis isn't used: it also requires immutable type arguments.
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

    /** Whether an array passed as varargs holds only immutable values. */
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
          ? allBranchesMatch(array, this::hasOnlyImmutableElements)
          : isDeclaredImmutable(array);
    }

    /** Whether {@code expression} is declared with the annotation, rather than inferred. */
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
        // The value may be any of the branches.
        return !allBranchesMatch(value, branch -> !isDeclaredImmutable(branch));
      }
      if (value instanceof MethodInvocationTree call) {
        return hasImmutableContract(getSymbol(call));
      }
      if (!(getSymbol(value) instanceof VarSymbol var)) {
        return false;
      }
      if (var.getKind() == ElementKind.BINDING_VARIABLE && ASTHelpers.isConsideredFinal(var)) {
        TreePath binding = bindingPath(JavacTrees.instance(state.context).getPath(var));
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
      return isAnnotated(contractDeclaration(var), state);
    }

    // Includes element contracts: class files retain the accessor annotation, not the component's
    // varargs flag. Only immutableReturn() proves the returned object itself immutable.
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
      if (getSymbol(value) instanceof VarSymbol var) {
        if (isAnnotated(contractDeclaration(var), state)) {
          return true;
        }
        if (!ASTHelpers.isConsideredFinal(var)) {
          return false;
        }
        if (var.getKind() == ElementKind.BINDING_VARIABLE) {
          return isImmutableBinding(JavacTrees.instance(state.context).getPath(var));
        }
        if (var.getKind() == ElementKind.LOCAL_VARIABLE || isFieldOfSameTopLevelClass(var)) {
          TreePath path = JavacTrees.instance(state.context).getPath(var);
          if (path != null && path.getLeaf() instanceof VariableTree declaration) {
            return hasImmutableSource(var, declaration, path.getParentPath().getLeaf());
          }
        }
      }
      return allBranchesMatch(value, this::isImmutable);
    }

    /** Whether the only value ever assigned to the final or effectively final {@code var} is. */
    private boolean hasImmutableSource(VarSymbol var, VariableTree declaration, Tree parent) {
      if (declaration.getInitializer() != null) {
        // Constants can refer to each other in a cycle.
        if (!following.add(var)) {
          return false;
        }
        try {
          return isImmutable(declaration.getInitializer());
        } finally {
          following.remove(var);
        }
      }
      return parent instanceof EnhancedForLoopTree loop
          && loop.getVariable() == declaration
          && hasOnlyImmutableElements(loop.getExpression());
    }

    /**
     * A final field always holds its initializer's value. Other top-level classes may not have been
     * attributed yet, so their fields need the annotation.
     */
    private boolean isFieldOfSameTopLevelClass(VarSymbol var) {
      return var.getKind() == ElementKind.FIELD
          && getSymbol(state.findEnclosing(ClassTree.class)) instanceof ClassSymbol user
          && var.outermostClass() == user.outermostClass();
    }

    /** An implicitly typed lambda parameter gets its contract from the functional interface. */
    private VarSymbol contractDeclaration(VarSymbol var) {
      if (var.getKind() != ElementKind.PARAMETER) {
        return var;
      }
      for (Tree enclosing : state.getPath()) {
        if (enclosing instanceof LambdaExpressionTree lambda) {
          int index = 0;
          for (VariableTree parameter : lambda.getParameters()) {
            if (var.equals(getSymbol(parameter))) {
              return descriptor(lambda, state).params().get(index);
            }
            index++;
          }
        }
      }
      return var;
    }

    private static boolean hasBranches(ExpressionTree value) {
      return value instanceof ConditionalExpressionTree || value instanceof SwitchExpressionTree;
    }

    private static boolean allBranchesMatch(
        ExpressionTree value, Predicate<ExpressionTree> matches) {
      if (value instanceof ConditionalExpressionTree conditional) {
        return matches.test(conditional.getTrueExpression())
            && matches.test(conditional.getFalseExpression());
      }
      if (!(value instanceof SwitchExpressionTree selection)) {
        return false;
      }
      class YieldChecker extends TreeScanner<Void, Void> {
        boolean allImmutable = true;

        @Override public Void visitYield(YieldTree tree, Void unused) {
          allImmutable &= matches.test(tree.getValue());
          return null;
        }

        @Override public Void visitSwitchExpression(SwitchExpressionTree nested, Void unused) {
          // Nested switches own their yields. Check them only if they supply a result.
          return null;
        }
      }
      YieldChecker yields = new YieldChecker();
      for (CaseTree branch : selection.getCases()) {
        if (branch.getBody() instanceof ExpressionTree result) {
          if (!matches.test(result)) {
            return false;
          }
        } else {
          yields.scan(branch, null);
        }
      }
      return yields.allImmutable;
    }

    private static TreePath bindingPath(TreePath declaration) {
      return declaration == null ? null : ASTHelpers.findPathFromEnclosingNodeToTopLevel(
          declaration, BindingPatternTree.class);
    }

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

    /** The expression that the type pattern at {@code binding} tests, if it isn't nested. */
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

    /** A collection that the expression creates, so that nothing else refers to it. */
    private static boolean isNewJdkCollection(ExpressionTree expression) {
      return ASTHelpers.stripParentheses(expression) instanceof NewClassTree created
          && created.getClassBody() == null
          // Its entries disappear when their keys are garbage collected.
          && !getType(created).tsym.getQualifiedName().contentEquals("java.util.WeakHashMap")
          && getType(created).tsym.packge().getQualifiedName().contentEquals("java.util");
    }

    /** A fresh collection is safe to wrap, but not to return as-is. */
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
     * Whether {@code collector} directly calls or references a factory whose results callers may
     * not assume to be mutable. That includes {@code toList()}, whose mutability is unspecified.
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
