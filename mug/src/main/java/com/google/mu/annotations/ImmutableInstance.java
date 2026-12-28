package com.google.mu.annotations;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.LOCAL_VARIABLE;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.RetentionPolicy.CLASS;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;

/**
 * Marks a value as an immutable instance: this particular object is immutable, even if its declared
 * type, such as {@code List}, also has mutable implementations.
 *
 * <p>For example, a constructor can retain the list without copying it:
 *
 * <pre>{@code
 * Request(@ImmutableInstance List<String> headers) {
 *   this.headers = headers;
 * }
 * }</pre>
 *
 * <p>Callers must then pass a list that is known to be immutable:
 *
 * <pre>{@code
 * new Request(List.of("Accept"));                             // OK
 * new Request(ImmutableList.of("Accept"));                    // OK
 * new Request(List.copyOf(headers));                          // OK: a copy that nobody else has
 * new Request(stream.toList());                               // OK
 * new Request(stream.collect(toUnmodifiableList()));          // OK
 * new Request(stream.collect(toList()));                      // OK: not specified to be mutable
 *
 * new Request(new ArrayList<>(headers));                      // error: mutable
 * new Request(stream.collect(toCollection(ArrayList::new)));  // error: mutable
 * new Request(Arrays.asList("Accept"));                       // error: set() still works
 * new Request(Collections.unmodifiableList(headers));         // error: headers can still change
 * new Request(headers);                                       // error, unless headers is declared
 *                                                             // as an @ImmutableInstance itself
 * }</pre>
 *
 * <p>Whoever receives the value can rely on it. A caller must pass an immutable instance to an
 * annotated parameter, and an annotated method must return one. The {@code mug-errorprone} plugin
 * reports a compilation error if it cannot establish that the instance is immutable.
 *
 * <h2>What "instance" means</h2>
 *
 * <ul>
 *   <li><b>The instance, not its class.</b> {@code List.of("a")} qualifies and {@code new
 *       ArrayList<>()} doesn't, though both are {@code List}s.
 *   <li><b>The instance, not the objects it refers to.</b> The size, order and element references
 *       of an immutable list cannot change, but the elements may be mutable: {@code List.of(new
 *       StringBuilder())} qualifies. So does any record, whatever its components are, and any
 *       lambda, whatever it captures.
 *   <li><b>The instance, not just this reference to it.</b> {@code
 *       Collections.unmodifiableList(list)} doesn't qualify: it can't be modified directly, but its
 *       content changes if {@code list} is modified elsewhere. {@code List.copyOf(list)} and
 *       {@code Collections.unmodifiableList(new ArrayList<>(list))} qualify.
 *   <li><b>The instance, not the variable.</b> An annotated field or variable doesn't have to be
 *       {@code final}. It can be reassigned, as long as the new value is also an immutable
 *       instance.
 * </ul>
 *
 * <p>Lambda parameters inherit the contract of the functional interface, even when their types are
 * inferred. Reassignments must also satisfy the contract.
 *
 * <p>An array is never an immutable instance, so the annotation cannot be applied to an array. On a
 * varargs parameter, it applies to each argument instead. An array passed in place of individual
 * arguments must have provably immutable elements. The method can then rely on its arguments being
 * immutable instances, as long as it doesn't modify the array through another reference. A varargs
 * record accessor likewise guarantees immutable elements, not an immutable array.
 *
 * <p>{@code Collectors.toList()}, {@code toSet()} and {@code toMap()} don't specify whether their
 * results can be modified. The results are accepted, because callers may not assume that they can.
 * A collector that is told which collection to create, such as {@code
 * toCollection(ArrayList::new)} or {@code toMap()} with a map supplier, is not accepted on its own.
 * Wrapping a fresh collection with {@code collectingAndThen(toCollection(ArrayList::new),
 * Collections::unmodifiableList)} is accepted.
 *
 * <p>A {@code final} field or effectively final local variable needs no annotation if its
 * initializer is an immutable instance. For fields, this only applies within the same top-level
 * class, so annotate the constants that other classes use.
 *
 * <h2>Calls that would modify the instance</h2>
 *
 * <p>The plugin also reports a call to a mutator on a value declared with this annotation:
 *
 * <pre>{@code
 * void send(@ImmutableInstance List<String> headers) {
 *   headers.add("Accept");     // error: add() looks like a mutator
 *   headers.clear();           // error: clear() looks like a mutator
 *   headers.subList(0, 1);     // OK
 *   headers.get(0).isEmpty();  // OK
 * }
 * }</pre>
 *
 * <p>A method is taken for a mutator by its name: when the first word is one such as {@code set},
 * {@code add}, {@code put}, {@code remove} or {@code clear}, or when such a word follows "And", as
 * in {@code getAndSet()}. So {@code setFoo()} is reported, but {@code entrySet()} isn't.
 *
 * <p>Only direct calls on a value that carries the contract are reported: an annotated variable,
 * the result of an annotated method, a lambda parameter or pattern binding that inherits the
 * contract, or an argument of an annotated varargs parameter. Modifications through another
 * variable or object, such as {@code headers.iterator().remove()} and {@code
 * Collections.sort(headers)}, aren't.
 *
 * <h2>Compared to Error Prone's {@code @Immutable}</h2>
 *
 * <p>{@code @Immutable} is about a <em>class</em>: all of its instances must be immutable. {@code
 * @ImmutableInstance} is about one <em>instance</em>. Use {@code @Immutable} on classes you define,
 * and {@code @ImmutableInstance} where the declared type can't express that a value is immutable.
 * If the declared type is already immutable, such as {@code String} or {@code ImmutableList},
 * {@code @ImmutableInstance} adds nothing.
 *
 * <p>They also differ in depth. {@code @Immutable} is deep: a field of type {@code
 * ImmutableList<StringBuilder>} is an error in an {@code @Immutable} class. {@code
 * @ImmutableInstance} is shallow, so it accepts an {@code ImmutableList<StringBuilder>}.
 *
 * <p>Every instance of an {@code @Immutable} class is an immutable instance. But Error Prone
 * doesn't know about {@code @ImmutableInstance}, so an {@code @ImmutableInstance List} field in an
 * {@code @Immutable} class still needs {@code @SuppressWarnings("Immutable")}. Before suppressing,
 * make sure that the elements are immutable too, because {@code @ImmutableInstance} doesn't check
 * them.
 *
 * <h2>Limitations</h2>
 *
 * <p>{@code @ImmutableInstance} does not guarantee deep immutability, thread safety or
 * non-nullness. There is no runtime check.
 *
 * @since 11.5
 */
@Documented
@Retention(CLASS)
@Target({PARAMETER, FIELD, LOCAL_VARIABLE, METHOD})
public @interface ImmutableInstance {}
