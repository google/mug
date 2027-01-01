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
 * Marks a value as shallow immutable, so it can be shared across threads without a defensive copy.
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
 *
 * new Request(new ArrayList<>(headers));                      // error: mutable
 * new Request(stream.collect(toList()));                      // error: may be mutable
 * new Request(stream.collect(toCollection(ArrayList::new)));  // error: mutable
 * new Request(Arrays.asList("Accept"));                       // error: set() still works
 * new Request(Collections.unmodifiableList(headers));         // error: headers can still change
 * new Request(headers);                                       // error, unless headers is declared
 *                                                             // as an @ImmutableInstance itself
 * }</pre>
 *
 * <p>You can also annotate a method with {@code @ImmutableInstance} to promise callers that
 * they can assume the return value is immutable. Code that uses an {@code @ImmutableInstance}
 * have the static guarantee that it won't change and can be safely shared across threads
 * (but as with any immutable object, make sure to publish the reference safely,
 * for example through a final or volatile field).
 *
 * <p>The {@code mug-errorprone} plugin reports a compilation error if it cannot establish
 * that the instance is immutable.
 *
 * <h2>What {@code @ImmutableInstance} means</h2>
 *
 * <ul>
 *   <li><b>Immutable, not just readonly.</b> A readonly view such as {@code
 *       Collections.unmodifiableList(list)} only prevents modification through that reference; its
 *       content can still change if {@code list} is modified elsewhere. An {@code @ImmutableInstance}
 *       cannot change through any reference, so it can be shared across threads, preserve
 *       invariants checked at construction (such as non-emptiness or valid indices), and maintain
 *       consistent snapshots without defensive copies.
 *   <li><b>The instance, not the type.</b> {@code List.of(1, 2, 3)} has type {@code List<Integer>},
 *       which doesn't guarantee immutability, yet the instance itself is immutable. The immutability
 *       is shallow: the List's own state won't change, but the state of the contained elements can.
 * </ul>
 *
 * <p>Lambda parameters inherit the contract of the functional interface, even when their types are
 * inferred. Reassignments must also satisfy the contract.
 *
 * <p>Arrays are mutable, so this annotation cannot be applied to an array, including a varargs
 * parameter such as {@code String... names}. Nor can it be applied to a primitive or to a {@code
 * void} method, where it would mean nothing.
 *
 * <p>{@code Collectors.toList()}, {@code toSet()}, {@code toMap()}, {@code groupingBy()} and
 * {@code partitioningBy()} don't specify mutability, so cannot be trusted as immutable.
 * Use {@code Stream.toList()}, {@code toUnmodifiableList()}, {@code
 * toUnmodifiableSet()} or {@code toUnmodifiableMap()} instead.
 *
 * <p>Where those don't fit, for example
 * because the {@code toUnmodifiable*()} collectors reject nulls, wrap the new collection: {@code
 * Collections.unmodifiableList(stream.collect(toList()))} and {@code
 * collectingAndThen(toList(), Collections::unmodifiableList)} are recognized as immutable
 * instances.
 *
 * <p>The result of any other collector, such as one you wrote yourself, may not be known as
 * immutable: annotate the type with ErrorProne {@link
 * com.google.errorprone.annotations.Immutable @Immutable} if you own the class,
 * make a defensive copy, or {@code @SuppressWarnings("ImmutableInstanceCheck")}.
 *
 * <p>Sub-views of immutable JDK collections and maps, such as {@code list.subList(0, 1)} and
 * {@code map.headMap(key)}, also qualify.
 *
 * <h2>Calls that would modify the instance</h2>
 *
 * <p>Calls to mutator methods on values declared {@code @ImmutableInstance} are flagged:
 *
 * <pre>{@code
 * void send(@ImmutableInstance List<String> headers) {
 *   headers.add("Accept");     // error
 *   headers.clear();           // error
 *   Collections.sort(headers); // error
 *   headers.subList(0, 1);     // OK
 *   headers.get(0).isEmpty();  // OK
 * }
 * }</pre>
 *
 * <p>This includes method references such as {@code headers::clear}, mutations through views such
 * as {@code headers.subList(0, 1).clear()}, and {@code Collections} methods that modify their first
 * argument. For example, {@code Collections.copy(dest, headers)} is allowed if {@code dest} is
 * mutable, but {@code Collections.copy(headers, src)} is not.
 *
 * <p>The checker does not track mutations through unannotated aliases or indirect modifications
 * such as {@code headers.iterator().remove()}.
 *
 * <h2>Compared to Error Prone's {@code @Immutable}</h2>
 *
 * <p>{@code @Immutable} is about a <em>class</em>: all of its instances must be immutable. {@code
 * @ImmutableInstance} is about one <em>instance</em>. Use {@code @Immutable} on classes you define,
 * and {@code @ImmutableInstance} where the declared type can't guarantee blanket immutability,
 * but the expression can.
 *
 * <p>If the declared type is already immutable, such as {@code String} or {@code ImmutableList},
 * {@code @ImmutableInstance} adds nothing.
 *
 * @since 11.5
 */
@Documented
@Retention(CLASS)
@Target({PARAMETER, FIELD, LOCAL_VARIABLE, METHOD})
public @interface ImmutableInstance {}
