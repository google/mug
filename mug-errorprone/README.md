# Compile Time Plugin for `StringFormat`

The `com.google.mu.util.StringFormat` class in Mug and `com.google.mu.safesql.SafeSql` class provide parsing and formatting functionality based on a string template. This artifact provides compile-time checks to help using these classes safely.

If you use bazel, the `mug:format` and `mug-guava:safe_sql` build targets export the plugin out of the box.

For Maven, add the following to your `maven-compiler-plugin` configuration with Error Prone enabled.
The example uses a locally installed 11.5 snapshot for `@ImmutableInstance`. Release 11.4 does not
include this check.

```
<configuration>
  <annotationProcessorPaths>
    <path>
      <groupId>com.google.errorprone</groupId>
      <artifactId>error_prone_core</artifactId>
      <version>2.40.0</version>
    </path>
    <path>
      <groupId>com.google.mug</groupId>
      <artifactId>mug-errorprone</artifactId>
      <version>11.5-SNAPSHOT</version>
    </path>
  </annotationProcessorPaths>
</configuration>
```

The plugin requires the compiler to run on JDK 21 or later.

## `@ImmutableInstance` (since 11.5)

`com.google.mu.annotations.ImmutableInstance` (in the core `mug` artifact) declares that a
parameter, field, local variable, or method return value is an immutable instance, regardless of
its static type. The immutability is shallow: an immutable list of mutable elements qualifies.

`ImmutableInstanceCheck` enforces the contract at compile time:

```java
void send(@ImmutableInstance List<String> recipients) {...}

send(List.of("a", "b"));                               // OK
send(ImmutableList.of("a", "b"));                      // OK
send(names.stream().toList());                         // OK
send(names.stream().collect(toUnmodifiableList()));    // OK
send(Collections.unmodifiableList(new ArrayList<>(names)));  // OK: no one else has the ArrayList
send(new ArrayList<>(names));                          // ERROR: must be immutable
send(Collections.unmodifiableList(names));             // ERROR: `names` can still be modified
send(names);                                           // ERROR, unless `names` is @ImmutableInstance
```

* A value is accepted if its static type is immutable (`@Immutable` types, records, enums,
  protobuf messages, well-known JDK and Guava immutable types), if it comes from a known
  immutable factory or collector, or if it comes from another `@ImmutableInstance` declaration.
* Calling a mutator-named method (`add()`, `put()`, `remove()`, `clear()`, `set()`, `sort()`
  etc.) on an `@ImmutableInstance` value is an error.
* Arrays cannot be annotated. On a varargs parameter the annotation applies to each argument.
* To suppress, use `@SuppressWarnings("ImmutableInstanceCheck")`.

See the
[javadoc](https://google.github.io/mug/apidocs/com/google/mu/annotations/ImmutableInstance.html)
for the complete rules and limitations.
