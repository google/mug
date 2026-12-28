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
 *       StringBuilder())} qualifies. So does any record, whatever its components are. A method
 *       reference qualifies when it captures no state (such as {@code String::length}) or is bound
 *       to an immutable receiver (such as {@code immutableList::size}); a lambda does not unless
 *       its functional interface is {@code @Immutable}.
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
 * <p>Arrays are mutable, so this annotation cannot be applied to an array, including a varargs
 * parameter such as {@code String... names}. Nor can it be applied to a primitive or to a {@code
 * void} method, where it would mean nothing.
 *
 * <p>{@code Collectors.toList()}, {@code toSet()} and {@code toMap()} don't specify whether their
 * results can be modified. The results are accepted, because callers may not assume that they can.
 * A collector that is told which collection to create, such as {@code
 * toCollection(ArrayList::new)} or {@code toMap()} with a map supplier, is not accepted on its own.
 * Wrapping a fresh collection with {@code collectingAndThen(toCollection(ArrayList::new),
 * Collections::unmodifiableList)} is accepted.
 *
 * <p>A view of an immutable collection or map, such as {@code keySet()}, {@code values()},
 * {@code entrySet()}, {@code subList()}, {@code reversed()}, and the sorted, navigable, and
 * sequenced sub-views, is an immutable instance too.
 *
 * <p>A {@code final} field or effectively final local variable needs no annotation if its
 * initializer is an immutable instance. For fields, this only applies within the same top-level
 * class, so annotate the constants that other classes use.
 *
 * <h2>Calls that would modify the instance</h2>
 *
 * <p>At compile-time, calls to mutator methods on an immutable instance will be flagged:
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
 * <p>Only direct calls on an annotated variable, the result of an annotated method, or a lambda
 * parameter or pattern binding that inherits the contract are reported. Indirect modifications
 * such as {@code headers.iterator().remove()} and {@code Collections.sort(headers)} aren't.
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
