package com.google.mu.errorprone;

import com.google.errorprone.CompilationTestHelper;
import com.google.mu.annotations.ImmutableInstance;
import java.io.File;
import java.nio.file.Files;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

@RunWith(JUnit4.class)
public final class ImmutableInstanceCheckTest {
  private final CompilationTestHelper helper =
      CompilationTestHelper.newInstance(ImmutableInstanceCheck.class, getClass());

  @Rule public final TemporaryFolder folder = new TemporaryFolder();

  @Test
  public void recordPattern_missingAccessorInClassFile() throws Exception {
    // Simulate a dependency stripped of its accessor but retaining the Record attribute.
    ClassWriter writer = new ClassWriter(0);
    writer.visit(
        Opcodes.V21,
        Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL | Opcodes.ACC_RECORD,
        "Row", null, "java/lang/Record", null);
    writer.visitRecordComponent("names", "Ljava/util/List;", null).visitEnd();
    writer.visitEnd();
    Files.write(folder.newFile("Row.class").toPath(), writer.toByteArray());
    helper.setArgs(
            "-classpath", folder.getRoot() + File.pathSeparator + System.getProperty("java.class.path"))
        .addSourceLines("Test.java", """
            import com.google.mu.annotations.ImmutableInstance;
            class Test {
              void test(Object o) {
                if (o instanceof Row(var names)) {
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Object x = names;
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectorOverloadWithoutDownstream() {
    // A different version of Mug on the compilation classpath may add overloads.
    helper.addSourceLines("MoreCollectors.java", """
            package com.google.mu.util.stream;
            import java.util.List;
            import java.util.stream.Collector;
            public class MoreCollectors {
              public static native Collector<String, ?, List<String>> allMin();
            }
            """)
        .addSourceLines("Test.java", """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.stream.MoreCollectors;
            import java.util.stream.Stream;
            class Test {
              // BUG: Diagnostic contains: must be immutable
              @ImmutableInstance Object x = Stream.of("a").collect(MoreCollectors.allMin());
            }
            """)
        .doTest();
  }

  @Test
  public void longPatternChain_notFollowedBeyondLimit() {
    StringBuilder source = new StringBuilder();
    source.append("""
        import com.google.mu.annotations.ImmutableInstance;
        class Test {
          interface A { void clear(); }
          interface B { void clear(); }
          void test(@ImmutableInstance Object x0) {
        """);
    for (int i = 1; i <= 1000; i++) {
      source.append(
          "if (!(x%d instanceof %s x%d)) return;\n".formatted(i - 1, i % 2 == 0 ? "A" : "B", i));
    }
    source.append("""
            @ImmutableInstance Object near = x10;
            // BUG: Diagnostic contains: must not be modified
            x10.clear();
            // BUG: Diagnostic contains: must be immutable
            @ImmutableInstance Object far = x1000;
            x1000.clear();
          }
        }
        """);
    helper.addSourceLines("Test.java", source.toString()).doTest();
  }

  @Test
  public void immutableTypes() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              @Immutable static final class Value {}
              enum Color { RED {}, BLUE }
              void test(Value value, Color color) {
                @ImmutableInstance Object instance = value;
                @ImmutableInstance Object enumValue = color;
                @ImmutableInstance Object constant = Color.RED;
                @ImmutableInstance Object number = 123;
                @ImmutableInstance Object boxed = Integer.valueOf(1);
                @ImmutableInstance Object text = new StringBuilder().toString();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object builder = new StringBuilder();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void protoMessagesNotBuilders() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
            import com.google.protobuf.Timestamp;

            class Test {
              void test() {
                @ImmutableInstance Object descriptor = FileDescriptorProto.getDefaultInstance();
                @ImmutableInstance Object timestamp = Timestamp.newBuilder().build();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object builder = Timestamp.newBuilder();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void immutableContainersDoNotRequireImmutableContents() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.collect.ImmutableList;
            import com.google.common.collect.ImmutableMap;
            import com.google.errorprone.annotations.Immutable;
            import com.google.errorprone.annotations.ImmutableTypeParameter;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              @Immutable(containerOf = "T") static final class Box<T> {
                final T value;
                Box(T value) { this.value = value; }
              }
              <T, @ImmutableTypeParameter U> void test(Box<StringBuilder> box, ImmutableList<T> list,
                  ImmutableList<?> wildcard, ImmutableList raw, U known, List<String> mutable) {
                @ImmutableInstance Object container = box;
                @ImmutableInstance Object generic = list;
                @ImmutableInstance Object unbounded = wildcard;
                @ImmutableInstance Object erased = raw;
                @ImmutableInstance Object constrained = known;
                @ImmutableInstance Object mapping = ImmutableMap.of("k", new StringBuilder());
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object containedValue = box.value;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mutableList = mutable;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void recordsAndClassObjects() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              record Row<T>(T value, int[] data) {}
              void test(Row<List<String>> row, Class<?> type) {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object recordValue = row;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object newRecord = new Row<>(new StringBuilder(), new int[1]);
                @ImmutableInstance Object classObject = type;
                @ImmutableInstance Object classLiteral = StringBuilder.class;
                @ImmutableInstance Object arrayClass = int[].class;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object data = row.data();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object contents = row.value();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void factoriesSnapshotStructureNotElements() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Arrays;
            import java.util.Collections;
            import java.util.List;
            import java.util.Map;
            import java.util.Set;

            class Test {
              void test(List<String> strings, List<StringBuilder> builders, Map<String, Object> map) {
                @ImmutableInstance List<Object> mixed = List.of("s", 1);
                @ImmutableInstance List<StringBuilder> empty = List.of();
                @ImmutableInstance Object nestedSet = Set.of(List.of("s"));
                @ImmutableInstance Object mutableElement = List.of(new ArrayList<>());
                @ImmutableInstance Object singletonBuilder = Collections.singletonList(new StringBuilder());
                @ImmutableInstance Object builderSet = Set.copyOf(builders);
                @ImmutableInstance Object entries = Map.ofEntries(Map.entry("s", List.of(1)));
                @ImmutableInstance Object singleton = Collections.singletonList("s");
                @ImmutableInstance Object emptyList = Collections.emptyList();
                @ImmutableInstance Object stringList = List.copyOf(strings);
                @ImmutableInstance Object stringSet = Set.copyOf(strings);
                @ImmutableInstance Object mixedCopy = List.copyOf(mixed);
                @ImmutableInstance Object builderList = List.copyOf(builders);
                @ImmutableInstance Object mapCopy = Map.copyOf(map);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object view = Collections.unmodifiableList(strings);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object fixedSize = Arrays.asList("s");
                @ImmutableInstance Object mutableKey = Map.of(new StringBuilder(), "s");
                @ImmutableInstance Object nestedList = List.of(Set.of(new StringBuilder()));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void assignmentsAndForwarding() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              @ImmutableInstance CharSequence field;
              // BUG: Diagnostic contains: must be immutable
              @ImmutableInstance Object bad = new ArrayList<>();
              Test(@ImmutableInstance CharSequence arg) {
                field = arg;
                @ImmutableInstance Object fromField = field;
                // BUG: Diagnostic contains: must be immutable
                arg = new StringBuilder();
              }
              void setName(@ImmutableInstance CharSequence name) { field = name; }
              void test(boolean flag, CharSequence unknown) {
                setName(field);
                // BUG: Diagnostic contains: must be immutable
                setName(unknown);
                new Test("s");
                // BUG: Diagnostic contains: must be immutable
                new Test(unknown);
                // BUG: Diagnostic contains: must be immutable
                this.field = unknown;
                List<String> local = List.of("a");
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object fromLocal = local;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object x = flag ? local : field;
                x = "string";
                @ImmutableInstance Object reassigned = x;
                // BUG: Diagnostic contains: must be immutable
                x = flag ? local : unknown;
                List<String> changed = List.of();
                changed = new ArrayList<>();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object fromChanged = changed;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void returnContractsAndOverrides() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.function.Supplier;

            class Test {
              @ImmutableInstance List<String> names() {
                Supplier<Object> other = () -> { return new Object(); };
                return List.of("a");
              }
              void test() { @ImmutableInstance List<String> result = names(); }
              static class Sub extends Test {
                @Override List<String> names() {
                  // BUG: Diagnostic contains: must be immutable
                  return new ArrayList<>();
                }
              }
              interface Api { void set(Object o); }
              static class Impl implements Api {
                // BUG: Diagnostic contains: @ImmutableInstance
                public void set(@ImmutableInstance Object o) {}
              }
            }
            """)
        .doTest();
  }

  @Test
  public void methodReferences() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.function.Consumer;

            class Test {
              static void store(@ImmutableInstance Object value) {}
              Consumer<String> safe = Test::store;
              // BUG: Diagnostic contains: must be immutable
              Consumer<Object> unsafe = Test::store;
            }
            """)
        .doTest();
  }

  @Test
  public void functionalContracts() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.function.Consumer;

            class Test {
              static void store(@ImmutableInstance Object value) {}
              interface Source { @ImmutableInstance Object get(); }
              interface Sink { void put(@ImmutableInstance Object value); }
              Source good = () -> List.of("x");
              // BUG: Diagnostic contains: must be immutable
              Source bad = () -> new ArrayList<>();
              // BUG: Diagnostic contains: must be immutable
              Source ref = ArrayList::new;
              Sink sink = Test::store;
              // BUG: Diagnostic contains: @ImmutableInstance
              Consumer<Object> consumer = (@ImmutableInstance Object o) -> {};
            }
            """)
        .doTest();
  }

  @Test
  public void enhancedForLoopVariable() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              void test(List<Object> values) {
                // BUG: Diagnostic contains: must be immutable
                for (@ImmutableInstance Object value : values) {}
              }
            }
            """)
        .doTest();
  }

  @Test
  public void casts_toAnImmutableTypeAreImmutableWhateverTheOperand() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              void test(boolean flag, Object object, @ImmutableInstance List<String> names) {
                @ImmutableInstance Object text = (String) object;
                @ImmutableInstance Object either = flag ? (String) object : names;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object list = (List<?>) object;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mixed = flag ? (List<?>) object : names;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void widenedFactoryResults() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.collect.ImmutableList;
            import com.google.common.collect.ImmutableMap;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.Map;

            class Test {
              void test(List<String> strings, List<StringBuilder> builders) {
                @ImmutableInstance List<Object> values = ImmutableList.of("name", 42);
                @ImmutableInstance List<Object> copy = ImmutableList.copyOf(strings);
                @ImmutableInstance List<Object> other = List.copyOf(strings);
                @ImmutableInstance Map<String, Object> map = ImmutableMap.of("key", List.of(1));
                @ImmutableInstance Object widened = (Object) List.of(1);
                @ImmutableInstance List<Object> shallow = ImmutableList.copyOf(builders);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mutable = (Object) new ArrayList<>();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void lambdaParameterKeepsContractOnReassignment() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              interface Sink { void put(@ImmutableInstance Object value); }
              Sink forwarding = value -> { @ImmutableInstance Object forwarded = value; };
              Sink replacing = value -> {
                value = "replacement";
                @ImmutableInstance Object replaced = value;
                // BUG: Diagnostic contains: must be immutable
                value = new StringBuilder();
              };
            }
            """)
        .doTest();
  }

  @Test
  public void assignmentExpressionIsNotProofOfImmutability() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              void run() {
                Object x = "a";
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object assigned = x = new StringBuilder();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void fieldInitializersAndInitializerBlocks() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              @ImmutableInstance static final Object CONSTANT = List.of();
              // BUG: Diagnostic contains: must be immutable
              @ImmutableInstance static final Object BAD = new StringBuilder();
              @ImmutableInstance static final Object LATER;
              static {
                // BUG: Diagnostic contains: must be immutable
                LATER = new StringBuilder();
              }
              @ImmutableInstance final Object field = CONSTANT;
              @ImmutableInstance final Object other;
              {
                // BUG: Diagnostic contains: must be immutable
                other = new StringBuilder();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void recordConstructorsAndAccessors() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              record Implicit(@ImmutableInstance Object value) {}
              record Compact(@ImmutableInstance Object value) { Compact {} }
              record Explicit(@ImmutableInstance Object value) {
                Explicit(@ImmutableInstance Object value) { this.value = value; }
              }
              void test() {
                @ImmutableInstance Object a = new Implicit("a").value();
                @ImmutableInstance Object b = new Compact("b").value();
                @ImmutableInstance Object c = new Explicit("c").value();
                // BUG: Diagnostic contains: must be immutable
                new Implicit(new StringBuilder());
                // BUG: Diagnostic contains: must be immutable
                new Compact(new StringBuilder());
                // BUG: Diagnostic contains: must be immutable
                new Explicit(new StringBuilder());
              }
            }
            """)
        .doTest();
  }

  @Test
  public void delegatingConstructors() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              Test(@ImmutableInstance Object value) {}
              Test() {
                // BUG: Diagnostic contains: must be immutable
                this(new StringBuilder());
              }
              static class Child extends Test {
                Child() {
                  // BUG: Diagnostic contains: must be immutable
                  super(new StringBuilder());
                }
                Child(@ImmutableInstance Object value) { super(value); }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void anonymousClassUsesSelectedSuperConstructor() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              Test(int id, @ImmutableInstance Object value) {}
              Test(String id, Object value) {}
              void test() {
                new Test(1, "ok") {};
                new Test("id", new StringBuilder()) {};
                // BUG: Diagnostic contains: must be immutable
                new Test(1, new StringBuilder()) {};
              }
            }
            """)
        .doTest();
  }

  @Test
  public void lambdaParameterAndReturnContracts() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              interface Transform { @ImmutableInstance Object apply(@ImmutableInstance Object input); }
              Transform identity = x -> x;
              Transform block = x -> { return x; };
              // BUG: Diagnostic contains: must be immutable
              Transform invalid = x -> new StringBuilder();
              Transform invalidBlock = x -> {
                // BUG: Diagnostic contains: must be immutable
                return new StringBuilder();
              };
              Transform anonymous = new Transform() {
                public Object apply(Object input) {
                  // BUG: Diagnostic contains: must be immutable
                  return new StringBuilder();
                }
              };
              // BUG: Diagnostic contains: must be immutable
              Object result = identity.apply(new StringBuilder());
            }
            """)
        .doTest();
  }

  @Test
  public void annotatedPatternCannotAssertImmutability() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              void test(Object value) {
                if (value instanceof @ImmutableInstance String text) {}
                // BUG: Diagnostic contains: must be immutable
                if (value instanceof @ImmutableInstance CharSequence text) {}
                switch (value) {
                  // BUG: Diagnostic contains: must be immutable
                  case @ImmutableInstance StringBuilder builder -> {}
                  default -> {}
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void patternBindingsInheritSourceUntilReassigned() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              void test(@ImmutableInstance Object input, Object unknown) {
                if (input instanceof CharSequence text) {
                  @ImmutableInstance Object alias = text;
                }
                if (input instanceof CharSequence changed) {
                  changed = new StringBuilder();
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Object bad = changed;
                }
                if (unknown instanceof CharSequence other) {
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Object bad = other;
                }
                switch (input) {
                  case CharSequence text -> { @ImmutableInstance Object alias = text; }
                  default -> {}
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void recordPatternsUseOnlyTheMatchingAccessorContract() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              record Row(Object first, @ImmutableInstance Object second) {}
              record Outer(Row row) {}
              void test(Object value) {
                if (value instanceof Row(Object first, Object second)) {
                  @ImmutableInstance Object good = second;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Object bad = first;
                }
                switch (value) {
                  case Outer(Row(Object a, Object b)) -> {
                    @ImmutableInstance Object good = b;
                    // BUG: Diagnostic contains: must be immutable
                    @ImmutableInstance Object bad = a;
                  }
                  default -> {}
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void switchExpressionsCheckAllResults() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              void test(int n) {
                @ImmutableInstance Object good = switch (n) {
                  case 0 -> "zero";
                  case 1 -> { if (n > 0) yield List.of(); yield "other"; }
                  default -> throw new IllegalArgumentException();
                };
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object bad = switch (n) {
                  case 0 -> "zero";
                  default -> new StringBuilder();
                };
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object badYield = switch (n) {
                  case 0: yield "zero";
                  default: if (n > 0) yield new StringBuilder(); yield List.of();
                };
                @ImmutableInstance Object nested = switch (n) {
                  default -> {
                    Object ignored = switch (n) { default -> new StringBuilder(); };
                    yield List.of();
                  }
                };
              }
            }
            """)
        .doTest();
  }

  @Test
  public void streamSnapshots() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.HashMap;
            import java.util.List;
            import java.util.stream.Collector;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<String> stream, Collector<String, ?, List<String>> unknown) {
                @ImmutableInstance Object list = stream.toList();
                @ImmutableInstance Object collected = stream.collect(Collectors.toUnmodifiableList());
                @ImmutableInstance Object set = stream.collect(Collectors.toUnmodifiableSet());
                @ImmutableInstance Object map = stream.collect(Collectors.toUnmodifiableMap(s -> s, s -> s));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object supplied = stream.collect(Collectors.toCollection(ArrayList::new));
                @ImmutableInstance Object suppliedMap =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(Collectors.toMap(s -> s, s -> s, (a, b) -> b, () -> new HashMap<>()));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object unproven = stream.collect(unknown);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void biStreamSnapshots() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import java.util.HashMap;
            import java.util.stream.Collectors;

            class Test {
              void test(BiStream<String, Integer> stream) {
                @ImmutableInstance Object map = stream.toMap();
                @ImmutableInstance Object collected = stream.collect(BiCollectors.toMap());
                @ImmutableInstance Object grouped =
                    stream.collect(BiCollectors.toMap(Collectors.toUnmodifiableList()));
                @ImmutableInstance Object byReference = stream.collect(Collectors::toUnmodifiableMap);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object supplied = stream.collect(BiCollectors.toMap(() -> new HashMap<>()));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void biStreamCollectors_immutableAndMutableResults() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.collect.ImmutableBiMap;
            import com.google.common.collect.ImmutableMap;
            import com.google.guava.labs.collect.GuavaCollectors;
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import java.util.Comparator;
            import java.util.HashMap;
            import java.util.Map;
            import java.util.stream.Collectors;

            class Test {
              void test(BiStream<String, Integer> stream) {
                @ImmutableInstance Map<String, Integer> guavaRef =
                    stream.collect(ImmutableMap::toImmutableMap);
                @ImmutableInstance Map<String, Integer> guavaToMap =
                    stream.collect(GuavaCollectors.toImmutableMap());
                @ImmutableInstance Map<String, Integer> guavaMerged =
                    stream.collect(GuavaCollectors.toImmutableMap(Integer::sum));
                @ImmutableInstance Map<String, Integer> guavaBiMap =
                    stream.collect(ImmutableBiMap::toImmutableBiMap);
                @ImmutableInstance Object guavaMultimap =
                    stream.collect(GuavaCollectors.toImmutableListMultimap());
                @ImmutableInstance Object count = stream.collect(BiCollectors.counting());
                @ImmutableInstance Object max =
                    stream.collect(BiCollectors.maxByKey(Comparator.naturalOrder()));
                @ImmutableInstance Map<Integer, String> invertedImmutable =
                    stream.collect(BiCollectors.inverse(ImmutableMap::toImmutableMap));
                @ImmutableInstance Map<String, Integer> mappedImmutable =
                    stream.collect(
                        BiCollectors.mapping(
                            String::trim, v -> v + 1, ImmutableMap::toImmutableMap));
                @ImmutableInstance Map<String, Integer> thenImmutable =
                    stream.collect(
                        BiCollectors.collectingAndThen(
                            BiCollectors.toMap(() -> new HashMap<>()), ImmutableMap::copyOf));
                @ImmutableInstance Map<String, Integer> twoArgImmutable =
                    stream.collect(BiCollectors.toMap(() -> new HashMap<>()), ImmutableMap::copyOf);

                @ImmutableInstance Object concurrent =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(Collectors::toConcurrentMap);
                @ImmutableInstance Object groupedStream =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(BiCollectors.groupingBy((k, v) -> k.length()));
                @ImmutableInstance Object partitioned =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(BiCollectors.partitioningBy((k, v) -> v > 0));
                @ImmutableInstance Object stats =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(BiCollectors.summarizingInt((k, v) -> v));
                @ImmutableInstance Map<Integer, String> invertedMap =
                    stream.collect(BiCollectors.inverse(BiCollectors.toMap()));
                @ImmutableInstance Map<String, Integer> twoArgMapCopy =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(BiCollectors.toMap(() -> new HashMap<>()), Map::copyOf);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void biOptional() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.BiOptional;
            import com.google.mu.util.Both;

            class Test {
              void test(BiOptional<String, StringBuilder> optional, Both<String, String> both) {
                @ImmutableInstance Object value = optional;
                @ImmutableInstance Object created = BiOptional.of("a", 1);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object unproven = both;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectorsWithUnspecifiedMutabilityAreRejected() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<String> stream, BiStream<String, Integer> biStream) {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object list = stream.collect(Collectors.toList());
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object set = stream.collect(Collectors.toSet());
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object map = stream.collect(Collectors.toMap(s -> s, s -> s));
                @ImmutableInstance Object merged =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(Collectors.toMap(s -> s, s -> s, (a, b) -> b));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object byReference = biStream.collect(Collectors::toMap);
                // BiCollectors.toMap() is specified to return an unmodifiable map.
                @ImmutableInstance Object biMerged = biStream.collect(BiCollectors.toMap((a, b) -> b));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void record_canonicalConstructorParameterKeepsContractInside() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              record Compact(@ImmutableInstance List<String> values) {
                Compact {
                  @ImmutableInstance Object trusted = values;
                  values = List.copyOf(values);
                  // BUG: Diagnostic contains: must be immutable
                  values = new ArrayList<>(values);
                }
              }
              record Explicit(@ImmutableInstance List<String> values) {
                Explicit(@ImmutableInstance List<String> values) {
                  @ImmutableInstance Object trusted = values;
                  this.values = values;
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void record_explicitConstructorWithoutAnnotationMustCopy() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              record Copying(@ImmutableInstance List<String> values) {
                Copying(List<String> values) {
                  this.values = List.copyOf(values);
                }
              }
              record Leaking(@ImmutableInstance List<String> values) {
                Leaking(List<String> values) {
                  // BUG: Diagnostic contains: must be immutable
                  this.values = values;
                }
              }
              void test() {
                @ImmutableInstance Object values = new Copying(new ArrayList<>()).values();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void record_canonicalConstructorCalledIndirectly() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;
            import java.util.function.Function;

            class Test {
              record Implicit(int id, @ImmutableInstance Object value) {
                Implicit(String text) {
                  this(1, text);
                }
                Implicit(StringBuilder builder) {
                  // BUG: Diagnostic contains: must be immutable
                  this(1, builder);
                }
              }
              record Compact(@ImmutableInstance Object value) {
                Compact {}
              }
              Function<String, Compact> safe = Compact::new;
              // BUG: Diagnostic contains: must be immutable
              Function<Object, Compact> unsafe = Compact::new;
            }
            """)
        .doTest();
  }

  public record CompiledImplicit(int id, @ImmutableInstance Object value) {}

  public record CompiledCompact(int id, @ImmutableInstance Object value) {
    public CompiledCompact {}
  }

  public record CompiledExplicit(int id, @ImmutableInstance Object value) {
    public CompiledExplicit(int id, @ImmutableInstance Object value) {
      this.id = id;
      this.value = value;
    }
  }

  @Test
  public void record_canonicalConstructorFromClassFile() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.errorprone.ImmutableInstanceCheckTest.CompiledCompact;
            import com.google.mu.errorprone.ImmutableInstanceCheckTest.CompiledExplicit;
            import com.google.mu.errorprone.ImmutableInstanceCheckTest.CompiledImplicit;

            class Test {
              void test(Object unknown) {
                @ImmutableInstance Object implicit = new CompiledImplicit(1, "a").value();
                @ImmutableInstance Object compact = new CompiledCompact(1, "a").value();
                @ImmutableInstance Object explicit = new CompiledExplicit(1, "a").value();
                // BUG: Diagnostic contains: must be immutable
                new CompiledImplicit(1, new StringBuilder());
                // BUG: Diagnostic contains: must be immutable
                new CompiledCompact(1, new StringBuilder());
                // BUG: Diagnostic contains: must be immutable
                new CompiledExplicit(1, new StringBuilder());
                if (unknown instanceof CompiledImplicit(int id, Object value)) {
                  @ImmutableInstance Object bound = value;
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void annotatedMugApis() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.collect.MoreCollections;
            import com.google.mu.util.Optionals;
            import com.google.mu.util.graph.Walker;
            import java.util.List;
            import java.util.Optional;

            class Test {
              void test(Optional<String> optional, List<String> unknown) {
                @ImmutableInstance Object set = Optionals.asSet(optional);
                @ImmutableInstance Object order =
                    Walker.inGraph((String s) -> null).topologicalOrderFrom("a");
                @ImmutableInstance Object filtered =
                    MoreCollections.filter(List.of("a"), s -> s.isEmpty());
                // BUG: Diagnostic contains: must be immutable
                MoreCollections.filter(unknown, s -> s.isEmpty());
              }
            }
            """)
        .doTest();
  }

  @Test
  public void arrays_cannotBeAnnotated() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              // BUG: Diagnostic contains: cannot be applied to an array
              @ImmutableInstance Object[] field;
              // BUG: Diagnostic contains: cannot be applied to an array
              void set(@ImmutableInstance int[] array) {}
              // BUG: Diagnostic contains: cannot be applied to an array
              @ImmutableInstance String[] names() { return null; }
              // BUG: Diagnostic contains: cannot be applied to an array
              record Row(@ImmutableInstance Object[] values) {}
              void test() {
                // BUG: Diagnostic contains: cannot be applied to an array
                @ImmutableInstance Object[] local = null;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void varargsCannotBeAnnotated() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              // BUG: Diagnostic contains: cannot be applied to an array
              Test(@ImmutableInstance List<String>... lists) {}
              // BUG: Diagnostic contains: cannot be applied to an array
              void log(String format, @ImmutableInstance Object... args) {}
              // BUG: Diagnostic contains: cannot be applied to an array
              void ints(@ImmutableInstance int... values) {}
              // BUG: Diagnostic contains: cannot be applied to an array
              void arrays(@ImmutableInstance Object[]... values) {}
              // BUG: Diagnostic contains: cannot be applied to an array
              record Row(@ImmutableInstance String... names) {}
              // BUG: Diagnostic contains: cannot be applied to an array
              interface Sink { void put(@ImmutableInstance Object... values); }
              // BUG: Diagnostic contains: cannot be applied to an array
              Sink sink = (@ImmutableInstance Object... values) -> {};
            }
            """)
        .doTest();
  }

  @Test
  public void fixedParameterBeforeUnannotatedVarargsIsStillChecked() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;
            import java.util.function.BiConsumer;

            class Test {
              static void log(@ImmutableInstance List<String> names, Object... args) {}
              void test(List<String> unknown, Object[] array) {
                log(List.of());
                log(List.of(), array);
                log(List.of(), unknown, new StringBuilder());
                // BUG: Diagnostic contains: must be immutable
                log(unknown, "x", "y");
                // BUG: Diagnostic contains: must be immutable
                BiConsumer<List<String>, Object> logger = Test::log;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void arrayElementsRequireImmutableTypes() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              static void store(@ImmutableInstance Object value) {}
              void unannotated(Object... args) {
                // BUG: Diagnostic contains: must be immutable
                store(args[0]);
                for (Object arg : args) {
                  // BUG: Diagnostic contains: must be immutable
                  store(arg);
                }
              }
              void others(String[] strings, @ImmutableInstance List<Object> list) {
                for (Object string : strings) {
                  store(string);
                }
                for (Object element : list) {
                  // BUG: Diagnostic contains: must be immutable
                  store(element);
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void methodReferences_statelessOrBoundToImmutableReceiverAreImmutable() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.io.Serializable;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.concurrent.atomic.AtomicInteger;
            import java.util.function.Function;
            import java.util.function.IntFunction;
            import java.util.function.Supplier;

            class Test {
              private static final AtomicInteger STATIC_COUNTER = new AtomicInteger();
              private static final List<String> STATIC_LIST = List.of("a");

              @Immutable interface PureRunnable { void run(); }
              interface DefaultMethod { default String label() { return "x"; } }
              static class StaticNested {}
              class InstanceInner {}

              @Immutable record ImmutableRecord(int value) implements DefaultMethod {
                class Inner {}
                void ok() {
                  @ImmutableInstance Supplier<Integer> self = this::value;
                  @ImmutableInstance Supplier<String> ifaceSuper = DefaultMethod.super::label;
                  @ImmutableInstance Supplier<Inner> inner = Inner::new;
                }
                void localClassCapturesAreRejected(AtomicInteger counter) {
                  class Local { int next() { return counter.incrementAndGet(); } }
                  record LocalRecord(int x) {}
                  @ImmutableInstance IntFunction<LocalRecord> localRecord = LocalRecord::new;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Supplier<Local> local = Local::new;
                }
              }

              @Immutable
              static class ImmutableBase {
                String describe() { return "base"; }
              }

              @Immutable
              static final class ImmutableSub extends ImmutableBase {
                Supplier<String> fromSuper() {
                  @ImmutableInstance Supplier<String> s = super::describe;
                  return s;
                }
                class Nested {
                  @ImmutableInstance Supplier<String> outerSuper = ImmutableSub.super::describe;
                }
              }

              static class MutableWithDefault implements DefaultMethod {
                void test() {
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Supplier<String> s = super::toString;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Supplier<String> iface = DefaultMethod.super::label;
                }
                class Nested {
                  @ImmutableInstance Supplier<String> outerSuper =
                      // BUG: Diagnostic contains: must be immutable
                      MutableWithDefault.super::toString;
                }
              }

              void test(
                  Object unknown,
                  String text,
                  AtomicInteger counter,
                  @ImmutableInstance List<String> immutableList,
                  List<String> mutableList) {
                @ImmutableInstance Function<Object, String> unbound = Object::toString;
                @ImmutableInstance Function<String, Integer> staticRef = Integer::parseInt;
                @ImmutableInstance Supplier<List<String>> topLevelCtor = ArrayList::new;
                @ImmutableInstance Supplier<StaticNested> staticNestedCtor = StaticNested::new;
                @ImmutableInstance IntFunction<int[]> arrayCtor = int[]::new;
                @ImmutableInstance Object castRef =
                    (Function<Object, String> & Serializable) Object::toString;
                @ImmutableInstance Supplier<String> boundToString = text::trim;
                @ImmutableInstance Supplier<Integer> boundToAnnotated = immutableList::size;
                @ImmutableInstance Supplier<Integer> boundToFactory = List.of("a")::size;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<Integer> boundToStaticFinal = STATIC_LIST::size;
                @ImmutableInstance PureRunnable immutableInterfaceLambda = () -> {};
                @ImmutableInstance Object castImmutableInterface =
                    (PureRunnable & Serializable) () -> {};

                @ImmutableInstance Supplier<Integer> staticCounter =
                    // BUG: Diagnostic contains: must be immutable
                    STATIC_COUNTER::incrementAndGet;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<Integer> staticCounterRead = STATIC_COUNTER::get;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<Integer> paramCounter = counter::incrementAndGet;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<String> boundToUnknown = unknown::toString;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<Integer> boundToMutable = mutableList::size;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<String> boundToMutableThis = this::toString;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<InstanceInner> mutableInner = InstanceInner::new;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Runnable lambda = () -> {};
                @ImmutableInstance Supplier<Integer> lambdaUsingStatic =
                    // BUG: Diagnostic contains: must be immutable
                    () -> STATIC_COUNTER.incrementAndGet();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object castLambda = (Runnable & Serializable) () -> {};
              }

              static void staticLocalClass(AtomicInteger counter) {
                class Local { int next() { return counter.incrementAndGet(); } }
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<Local> local = Local::new;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void jdkFactories_emptyAndGroupingCollectors() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;
            import java.util.TreeMap;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<String> stream) {
                @ImmutableInstance Object copies = Collections.nCopies(3, "a");
                @ImmutableInstance Object sortedSet = Collections.emptySortedSet();
                @ImmutableInstance Object navigableMap = Collections.emptyNavigableMap();
                @ImmutableInstance Object singleton = Collections.singleton("a");
                @ImmutableInstance Object singletonMap = Collections.singletonMap("k", "v");
                @ImmutableInstance Object emptySet = Collections.emptySet();
                @ImmutableInstance Object emptyMap = Collections.emptyMap();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object groups = stream.collect(Collectors.groupingBy(String::length));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object parts = stream.collect(Collectors.partitioningBy(String::isEmpty));
                @ImmutableInstance Object supplied =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(Collectors.groupingBy(String::length, TreeMap::new, Collectors.toList()));
                @ImmutableInstance Object manual =
                    // BUG: Diagnostic contains: must be immutable
                    stream.<List<String>>collect(ArrayList::new, List::add, List::addAll);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void unmodifiableWrappers_ofFreshOrImmutableCollections() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.HashSet;
            import java.util.LinkedHashMap;
            import java.util.List;
            import java.util.Map;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              static class CustomList<E> extends ArrayList<E> {}
              void test(
                  List<String> list, Map<String, String> map, Stream<String> stream,
                  @ImmutableInstance List<String> immutable) {
                @ImmutableInstance Object copy = Collections.unmodifiableList(new ArrayList<>(list));
                @ImmutableInstance Object mapCopy = Collections.unmodifiableMap(new LinkedHashMap<>(map));
                @ImmutableInstance Object empty = Collections.unmodifiableSet(new HashSet<>());
                @ImmutableInstance Object wrapped = Collections.unmodifiableList(immutable);
                @ImmutableInstance Object collected =
                    Collections.unmodifiableList(stream.collect(Collectors.toUnmodifiableList()));
                @ImmutableInstance Object collectedFresh =
                    Collections.unmodifiableList(stream.collect(Collectors.toList()));
                @ImmutableInstance Object collectedFreshMap =
                    Collections.unmodifiableMap(stream.collect(Collectors.toMap(s -> s, s -> s)));
                @ImmutableInstance Object mapped =
                    Collections.unmodifiableList(
                        stream.collect(Collectors.mapping(String::trim, Collectors.toList())));
                @ImmutableInstance Object filtered =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.filtering(
                                s -> !s.isEmpty(),
                                Collectors.flatMapping(Stream::of, Collectors.toSet())),
                            Collections::unmodifiableSet));
                @ImmutableInstance Object mappedShared =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableList(
                        stream.collect(
                            Collectors.mapping(String::trim, Collectors.toCollection(() -> list))));
                @ImmutableInstance Object collectedShared =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableList(stream.collect(Collectors.toCollection(() -> list)));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object view = Collections.unmodifiableList(list);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object anonymous = Collections.unmodifiableList(new ArrayList<>(list) {});
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object custom = Collections.unmodifiableList(new CustomList<String>());
              }
            }
            """)
        .doTest();
  }

  @Test
  public void unmodifiableWrappers_ofArraysAsList() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Arrays;
            import java.util.Collection;
            import java.util.Collections;
            import java.util.List;

            class Test {
              void test(String[] array, int[] ints, boolean flag) {
                @ImmutableInstance List<String> varargs =
                    Collections.unmodifiableList(Arrays.asList("a", "b", "c"));
                @ImmutableInstance Collection<String> asCollection =
                    Collections.unmodifiableCollection(Arrays.asList("a", "b"));
                @ImmutableInstance List<String> single =
                    Collections.unmodifiableList(Arrays.asList("a"));
                @ImmutableInstance List<String> empty =
                    Collections.unmodifiableList(Arrays.asList());
                @ImmutableInstance List<String> withNull =
                    Collections.unmodifiableList(Arrays.asList("a", null));
                @ImmutableInstance List<String> freshArray =
                    Collections.unmodifiableList(Arrays.asList(new String[] {"a", "b"}));
                @ImmutableInstance List<int[]> primitiveArrayElement =
                    Collections.unmodifiableList(Arrays.asList(ints));
                @ImmutableInstance List<String[]> nestedArrayElement =
                    Collections.unmodifiableList(Arrays.<String[]>asList(array));
                @ImmutableInstance List<String> aliasedArray =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableList(Arrays.asList(array));
                @ImmutableInstance List<String> conditionalArray =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableList(
                        Arrays.asList(flag ? new String[] {"a"} : array));
                @ImmutableInstance List<String> unwrapped =
                    // BUG: Diagnostic contains: must be immutable
                    Arrays.asList("a", "b");
              }
            }
            """)
        .doTest();
  }

  @Test
  public void unmodifiableWrappers_ofEnumSet() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collection;
            import java.util.Collections;
            import java.util.EnumSet;
            import java.util.Set;

            class Test {
              enum Color { RED, GREEN, BLUE }

              void test(EnumSet<Color> existing, Collection<Color> collection, Color[] rest) {
                @ImmutableInstance Set<Color> of =
                    Collections.unmodifiableSet(EnumSet.of(Color.RED, Color.BLUE));
                @ImmutableInstance Set<Color> ofVarargs =
                    Collections.unmodifiableSet(EnumSet.of(Color.RED, rest));
                @ImmutableInstance Set<Color> all =
                    Collections.unmodifiableSet(EnumSet.allOf(Color.class));
                @ImmutableInstance Set<Color> none =
                    Collections.unmodifiableSet(EnumSet.noneOf(Color.class));
                @ImmutableInstance Set<Color> range =
                    Collections.unmodifiableSet(EnumSet.range(Color.RED, Color.BLUE));
                @ImmutableInstance Set<Color> copyEnumSet =
                    Collections.unmodifiableSet(EnumSet.copyOf(existing));
                @ImmutableInstance Set<Color> copyCollection =
                    Collections.unmodifiableSet(EnumSet.copyOf(collection));
                @ImmutableInstance Set<Color> complement =
                    Collections.unmodifiableSet(EnumSet.complementOf(existing));
                @ImmutableInstance Collection<Color> asCollection =
                    Collections.unmodifiableCollection(EnumSet.of(Color.RED));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Set<Color> unwrapped = EnumSet.of(Color.RED);
                @ImmutableInstance Set<Color> aliased =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableSet(existing);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void enumConstructorArguments() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              enum Level {
                LOW("a"),
                // BUG: Diagnostic contains: must be immutable
                HIGH(new StringBuilder()),
                // BUG: Diagnostic contains: must be immutable
                CUSTOM(new StringBuilder()) {};

                Level(@ImmutableInstance Object value) {}
              }
            }
            """)
        .doTest();
  }

  @Test
  public void innerAndLocalClassConstructors() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              class Inner {
                Inner(@ImmutableInstance Object value) {}
              }
              void test(Test outer, Object captured) {
                outer.new Inner("a");
                // BUG: Diagnostic contains: must be immutable
                outer.new Inner(new StringBuilder());
                class Local {
                  Local(@ImmutableInstance Object value) {
                    Object used = captured;
                  }
                }
                new Local("a");
                // BUG: Diagnostic contains: must be immutable
                new Local(new StringBuilder());
              }
            }
            """)
        .doTest();
  }

  @Test
  public void genericMethodsAndConstructors() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              <T> Test(@ImmutableInstance T value) {}
              <T> void set(@ImmutableInstance T value) {}
              void test() {
                new <Object>Test("a");
                this.<Object>set("a");
                // BUG: Diagnostic contains: must be immutable
                new Test(new StringBuilder());
                // BUG: Diagnostic contains: must be immutable
                set(new StringBuilder());
              }
            }
            """)
        .doTest();
  }

  @Test
  public void instanceMethodReferences() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.function.BiConsumer;
            import java.util.function.Consumer;

            class Test {
              void set(@ImmutableInstance Object value) {}
              BiConsumer<Test, String> unbound = Test::set;
              // BUG: Diagnostic contains: must be immutable
              BiConsumer<Test, Object> unsafeUnbound = Test::set;
              Consumer<String> bound = this::set;
              // BUG: Diagnostic contains: must be immutable
              Consumer<Object> unsafeBound = this::set;
            }
            """)
        .doTest();
  }

  @Test
  public void catchAndTryWithResources() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.io.Closeable;
            import java.io.IOException;

            class Test {
              void test(Closeable resource) throws IOException {
                // BUG: Diagnostic contains: must be immutable
                try (@ImmutableInstance Closeable closed = resource) {}
                try {
                  resource.close();
                // BUG: Diagnostic contains: must be immutable
                } catch (@ImmutableInstance RuntimeException e) {}
              }
            }
            """)
        .doTest();
  }

  @Test
  public void suppressWarnings() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              static void store(@ImmutableInstance Object value) {}
              @SuppressWarnings("ImmutableInstanceCheck")
              void onMethod() {
                store(new StringBuilder());
              }
              void onVariable() {
                @SuppressWarnings("ImmutableInstanceCheck")
                @ImmutableInstance Object value = new StringBuilder();
                // BUG: Diagnostic contains: must be immutable
                store(new StringBuilder());
              }
            }
            """)
        .doTest();
  }

  @Test
  public void overrides_inheritReturnContractButNotParameterContract() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              static void store(@ImmutableInstance Object value) {}
              interface Api {
                @ImmutableInstance List<String> names();
                void put(@ImmutableInstance Object value);
              }
              static class Impl implements Api {
                @Override public List<String> names() {
                  // BUG: Diagnostic contains: must be immutable
                  return new ArrayList<>();
                }
                @Override public void put(Object value) {
                  // BUG: Diagnostic contains: must be immutable
                  store(value);
                }
              }
              void test(Impl impl, Api api) {
                @ImmutableInstance Object names = impl.names();
                impl.put(new StringBuilder());
                // BUG: Diagnostic contains: must be immutable
                api.put(new StringBuilder());
              }
            }
            """)
        .doTest();
  }

  @Test
  public void patterns_guardsOldStyleSwitchAndNegatedInstanceof() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              static void store(@ImmutableInstance Object value) {}
              record Box<T>(@ImmutableInstance T value) {}
              void test(Object unknown, @ImmutableInstance Object safe) {
                if (unknown instanceof Box<?>(var value)) {
                  store(value);
                }
                switch (safe) {
                  case CharSequence text when text.length() > 0 -> store(text);
                  default -> {}
                }
                switch (unknown) {
                  case CharSequence text:
                    // BUG: Diagnostic contains: must be immutable
                    store(text);
                    break;
                  default:
                }
                if (!(safe instanceof CharSequence text)) {
                  return;
                }
                store(text);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void assignments_parenthesizedTargetAndCompound() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              @ImmutableInstance Object field;
              void test(Object unknown, boolean flag) {
                // BUG: Diagnostic contains: must be immutable
                (field) = unknown;
                // BUG: Diagnostic contains: must be immutable
                this.field = (unknown);
                field = flag ? null : "a";
                field = (Object) null;
                @ImmutableInstance String text = "a";
                text += unknown;
              }
            }
            """)
        .doTest();
  }

  public static class CompiledOuter {
    @ImmutableInstance public List<String> names;

    @ImmutableInstance
    public static List<String> shared() {
      return null;
    }

    public class Inner {
      public Inner(@ImmutableInstance Object value, int n) {}
    }

    public interface Api {
      void put(int n, @ImmutableInstance Object value);
    }

    public static class Generic<T> {
      public <U> Generic(int n, @ImmutableInstance U value) {}
    }
  }

  @Test
  public void classFiles_fieldsMethodsAndInnerClasses() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.errorprone.ImmutableInstanceCheckTest.CompiledOuter;
            import java.util.List;

            class Test {
              static void store(@ImmutableInstance Object value) {}
              void test(CompiledOuter outer, CompiledOuter.Api api, List<String> unknown) {
                outer.new Inner("a", 1);
                outer.new Inner("a", 1) {};
                // BUG: Diagnostic contains: must be immutable
                outer.new Inner(new StringBuilder(), 1);
                // BUG: Diagnostic contains: must be immutable
                outer.new Inner(new StringBuilder(), 1) {};
                new CompiledOuter.Generic<String>(1, "a");
                // BUG: Diagnostic contains: must be immutable
                new CompiledOuter.Generic<String>(1, unknown);
                // BUG: Diagnostic contains: must be immutable
                outer.names = unknown;
                store(outer.names);
                store(CompiledOuter.shared());
                // BUG: Diagnostic contains: must be immutable
                api.put(1, unknown);
                CompiledOuter.Api lambda = (n, value) -> store(value);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void lambdas_explicitParameterTypesAndIntersectionCasts() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.io.Serializable;

            class Test {
              static void store(@ImmutableInstance Object value) {}
              interface Sink { void put(@ImmutableInstance Object value); }
              Sink annotated = (@ImmutableInstance Object value) -> store(value);
              Sink typed = (Object value) -> store(value);
              Runnable intersection = (Runnable & Serializable) () -> {};
            }
            """)
        .doTest();
  }

  @Test
  public void unannotatedAliases_doNotInheritTheContract() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.collect.ImmutableList;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              @ImmutableInstance static final List<String> NAMES = List.of("a");
              static final List<String> ALIAS = NAMES;
              final List<String> field = ALIAS;
              void send(@ImmutableInstance List<String> names) {}
              @ImmutableInstance List<String> get() {
                final List<String> local = List.of("a");
                send(NAMES);
                ImmutableList<String> typed = ImmutableList.of("a");
                send(typed);
                // BUG: Diagnostic contains: must be immutable
                send(local);
                // BUG: Diagnostic contains: must be immutable
                send(ALIAS);
                List<String> alias = NAMES;
                // BUG: Diagnostic contains: must be immutable
                send(alias);
                alias.clear();
                Runnable clear = field::clear;
                // BUG: Diagnostic contains: must be immutable
                return local;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void cyclicMethodReferenceInitializer_isNotFollowed() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              static boolean useDefault() { return true; }
              static void noop() {}
              final Runnable action = useDefault() ? Test::noop : this.action::run;
              // BUG: Diagnostic contains: must be immutable
              @ImmutableInstance Runnable copy = action;
            }
            """)
        .doTest();
  }

  @Test
  public void finalFields_requireImmutableTypeOrContract() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              static final List<String> CONSTANT = List.of("a");
              static final List<String> MUTABLE = new ArrayList<>();
              static final Object CYCLE_A = Test.CYCLE_B;
              static final Object CYCLE_B = Test.CYCLE_A;
              static List<String> notFinal = List.of("a");
              final List<String> instance = List.of("a");
              final List<String> assignedLater;
              Test() {
                assignedLater = List.of();
              }
              static class Nested {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object fromOuter = CONSTANT;
              }
              void test(Test other) {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object constant = CONSTANT;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object qualified = Test.CONSTANT;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object field = other.instance;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mutable = MUTABLE;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object cycle = CYCLE_A;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object reassignable = notFinal;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object later = assignedLater;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_cannotBeCalledOnImmutableInstances() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collection;
            import java.util.Deque;
            import java.util.List;
            import java.util.Map;

            class Test {
              @ImmutableInstance List<String> field;
              @ImmutableInstance Map<String, Integer> counts() { return Map.of(); }
              interface Sink { void accept(@ImmutableInstance List<String> values); }
              // BUG: Diagnostic contains: must not be modified
              Sink sink = values -> values.clear();
              void test(
                  @ImmutableInstance List<String> list,
                  @ImmutableInstance Map<String, Integer> map,
                  @ImmutableInstance Deque<String> deque) {
                // BUG: Diagnostic contains: must not be modified
                list.add("x");
                // BUG: Diagnostic contains: must not be modified
                list.addAll(List.of());
                // BUG: Diagnostic contains: must not be modified
                list.set(0, "x");
                // BUG: Diagnostic contains: must not be modified
                list.remove("x");
                // BUG: Diagnostic contains: must not be modified
                list.removeIf(String::isEmpty);
                // BUG: Diagnostic contains: must not be modified
                list.retainAll(List.of());
                // BUG: Diagnostic contains: must not be modified
                list.replaceAll(String::trim);
                // BUG: Diagnostic contains: must not be modified
                list.sort(null);
                // BUG: Diagnostic contains: must not be modified
                list.clear();
                // BUG: Diagnostic contains: must not be modified
                map.put("k", 1);
                // BUG: Diagnostic contains: must not be modified
                map.putIfAbsent("k", 1);
                // BUG: Diagnostic contains: must not be modified
                map.computeIfAbsent("k", k -> 1);
                // BUG: Diagnostic contains: must not be modified
                map.merge("k", 1, Integer::sum);
                // BUG: Diagnostic contains: must not be modified
                map.replace("k", 1);
                // BUG: Diagnostic contains: must not be modified
                deque.offerFirst("x");
                // BUG: Diagnostic contains: must not be modified
                deque.pollLast();
                // BUG: Diagnostic contains: must not be modified
                deque.push("x");
                // BUG: Diagnostic contains: must not be modified
                deque.pop();
                // BUG: Diagnostic contains: must not be modified
                field.clear();
                // BUG: Diagnostic contains: must not be modified
                this.field.clear();
                // BUG: Diagnostic contains: must not be modified
                counts().put("k", 1);
                // BUG: Diagnostic contains: must not be modified
                ((Collection<String>) list).clear();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_otherCallsAreAllowed() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.math.BigInteger;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              interface Settings {
                String settings();
                String address();
                String putative();
                String sorted();
              }
              void test(
                  @ImmutableInstance List<StringBuilder> list,
                  @ImmutableInstance Settings settings,
                  @ImmutableInstance String text,
                  @ImmutableInstance BigInteger number,
                  List<String> unknown,
                  Stream<String> stream) {
                list.get(0).setLength(0);
                list.subList(0, 1);
                list.contains(null);
                settings.settings();
                settings.address();
                settings.putative();
                settings.sorted();
                text.replace("a", "b");
                number.setBit(1);
                unknown.add("x");
                List<String> collected = stream.collect(Collectors.toCollection(ArrayList::new));
                collected.add("x");
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_matchTheFirstWordOrTheWordAfterAnd() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              interface Counter {
                int getAndSet(int value);
                boolean compareAndSet(int expected, int value);
                int compareAndExchange(int expected, int value);
                int incrementAndGet();
                int getAndIncrement();
                int accumulateAndGet(int value);
                String take();
                void drainTo(List<String> sink);
                void insertAt(int index);
                void append(String value);
                void deleteAll();
                void invalidateAll();
                void sortBy(String key);
              }
              void test(@ImmutableInstance Counter counter) {
                // BUG: Diagnostic contains: must not be modified
                counter.getAndSet(1);
                // BUG: Diagnostic contains: must not be modified
                counter.compareAndSet(1, 2);
                // BUG: Diagnostic contains: must not be modified
                counter.compareAndExchange(1, 2);
                // BUG: Diagnostic contains: must not be modified
                counter.incrementAndGet();
                // BUG: Diagnostic contains: must not be modified
                counter.getAndIncrement();
                // BUG: Diagnostic contains: must not be modified
                counter.accumulateAndGet(1);
                // BUG: Diagnostic contains: must not be modified
                counter.take();
                // BUG: Diagnostic contains: must not be modified
                counter.drainTo(List.of());
                // BUG: Diagnostic contains: must not be modified
                counter.insertAt(0);
                // BUG: Diagnostic contains: must not be modified
                counter.append("x");
                // BUG: Diagnostic contains: must not be modified
                counter.deleteAll();
                // BUG: Diagnostic contains: must not be modified
                counter.invalidateAll();
                // BUG: Diagnostic contains: must not be modified
                counter.sortBy("key");
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_nounsAndOtherWordsAreAllowed() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;
            import java.util.Map;
            import java.util.NavigableSet;
            import java.util.Set;

            class Test {
              interface View {
                Set<String> entrySet();
                boolean isSet();
                int nextSetBit(int from);
                String lastUpdated();
                List<String> sorted();
                String getAndThen();
              }
              void test(
                  @ImmutableInstance View view,
                  @ImmutableInstance Map<String, Integer> map,
                  @ImmutableInstance NavigableSet<String> set) {
                view.entrySet();
                view.isSet();
                view.nextSetBit(0);
                view.lastUpdated();
                view.sorted();
                view.getAndThen();
                map.keySet();
                map.entrySet();
                map.getOrDefault("k", 0);
                set.headSet("a");
                set.descendingSet();
                set.subSet("a", "b");
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_methodReferences() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;
            import java.util.function.BiConsumer;
            import java.util.function.Consumer;
            import java.util.function.Supplier;

            class Test {
              void test(@ImmutableInstance List<String> list, List<String> other) {
                // BUG: Diagnostic contains: must not be modified
                Consumer<String> adder = list::add;
                // BUG: Diagnostic contains: must not be modified
                other.forEach(list::add);
                Supplier<Integer> size = list::size;
                Consumer<String> unknown = other::add;
                BiConsumer<List<String>, String> unbound = List::add;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectingAndThen_wrapsOrCopiesTheNewCollection() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.List;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<String> stream) {
                @ImmutableInstance Object wrapped =
                    stream.collect(
                        Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList));
                @ImmutableInstance Object copied =
                    stream.collect(Collectors.collectingAndThen(Collectors.toList(), List::copyOf));
                @ImmutableInstance Object other =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(Collectors.collectingAndThen(Collectors.toList(), list -> list));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void typeVariablesAndIntersections() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.collect.ImmutableList;
            import com.google.mu.annotations.ImmutableInstance;
            import java.io.Serializable;
            import java.util.List;

            class Test {
              <E extends Enum<E>,
                      T extends ImmutableList<String>,
                      V extends ImmutableList<String> & Comparable<String>,
                      W extends List<String> & Serializable>
                  void test(
                      E e, T t, V v, W w, List<? extends ImmutableList<String>> lists, List<?> unknown) {
                @ImmutableInstance Object enumValue = e;
                @ImmutableInstance Object bounded = t;
                @ImmutableInstance Object intersection = v;
                @ImmutableInstance Object captured = lists.get(0);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mutableBounds = w;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object wildcard = unknown.get(0);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mugCoreTypesAndCollectors() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.collect.Chain;
            import com.google.mu.collect.ImmutableBitSet;
            import com.google.mu.collect.PrefixSearchTable;
            import com.google.mu.collect.Selection;
            import com.google.mu.util.Both;
            import com.google.mu.util.CaseBreaker;
            import com.google.mu.util.Ordinal;
            import com.google.mu.util.StringFormat;
            import com.google.mu.util.Substring;
            import com.google.mu.util.graph.ShortestPath;
            import com.google.mu.util.stream.Joiner;
            import com.google.mu.util.stream.MoreCollectors;
            import java.util.Collections;
            import java.util.stream.Stream;

            class Test {
              void test(
                  Chain<String> chain, ImmutableBitSet bits, PrefixSearchTable<String, String> table,
                  Substring.Match match, Substring.Pattern pattern, Substring.Prefix prefix,
                  Substring.RepeatingPattern repeating, StringFormat format, Ordinal ordinal,
                  CaseBreaker breaker, Joiner joiner, ShortestPath<String> path, Stream<String> stream,
                  Selection<String> selection, Both<String, String> both) {
                @ImmutableInstance Object a = chain;
                @ImmutableInstance Object b = bits;
                @ImmutableInstance Object c = table;
                @ImmutableInstance Object d = match;
                @ImmutableInstance Object e = pattern;
                @ImmutableInstance Object f = prefix;
                @ImmutableInstance Object g = repeating;
                @ImmutableInstance Object h = format;
                @ImmutableInstance Object i = ordinal;
                @ImmutableInstance Object j = breaker;
                @ImmutableInstance Object k = joiner;
                @ImmutableInstance Object l = path;
                @ImmutableInstance Object sorted =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(MoreCollectors.toListAndThen(Collections::sort));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object anyoneCanImplement = selection;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object functionalInterface = both;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void annotatedMugApis_entryAndNames() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.labs.regex.RegexPattern;
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.errorprone.regex.VulnerableRegexException;
            import com.google.mu.util.Both;

            class Test {
              void test(
                  Both<String, String> both, RegexPattern.PosixCharClass posix,
                  VulnerableRegexException e) {
                @ImmutableInstance Object alternatives = e.getSuggestedAlternatives();
                @ImmutableInstance Object entry = both.toEntry();
                @ImmutableInstance Object names = posix.names();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectingAndThen_requiresDownstreamCollectorCreatedInPlace() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.List;
            import java.util.Map;
            import java.util.function.Function;
            import java.util.stream.Collector;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<String> stream, Collector<String, ?, List<String>> downstream) {
                @ImmutableInstance Map<Integer, List<String>> grouped =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.groupingBy(String::length), Collections::unmodifiableMap));
                @ImmutableInstance List<String> fromVariable =
                    // BUG: Diagnostic contains: must be immutable
                    stream.collect(
                        Collectors.collectingAndThen(downstream, Collections::unmodifiableList));
                Collector<String, ?, List<String>> collector =
                    Collectors.collectingAndThen(Collectors.toList(), Collections::unmodifiableList);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> indirect = stream.collect(collector);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_methodReferencesWithoutValueReceiver() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.io.Serializable;
            import java.util.Arrays;
            import java.util.List;
            import java.util.function.Function;
            import java.util.function.IntFunction;
            import java.util.function.Supplier;

            class Test {
              void test(@ImmutableInstance List<String> list) {
                IntFunction<int[]> newArray = int[]::new;
                Function<int[], int[]> cloneArray = int[]::clone;
                Function<String[], List<String>> asList = Arrays::asList;
                Supplier<String> superToString = super::toString;
                Supplier<Integer> thisHashCode = this::hashCode;
                Supplier<Object> intersection = (Supplier<Object> & Serializable) Object::new;
                Supplier<Integer> size = list::size;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void record_implicitAccessorMustHonorInheritedReturnContract() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              interface View { @ImmutableInstance List<String> names(); }
              // BUG: Diagnostic contains: must be immutable
              record Bad(List<String> names) implements View {}
              record Good(@ImmutableInstance List<String> names) implements View {}
              record Snapshot(List<String> names) implements View {
                public List<String> names() { return List.copyOf(names); }
              }
              interface Source { @ImmutableInstance Object value(); }
              record Text(String value) implements Source {}
              // BUG: Diagnostic contains: must be immutable
              record Args(Object... value) implements Source {}
            }
            """)
        .doTest();
  }

  @Test
  public void collectingAndThen_copyDoesNotRequireFreshInputButViewDoes() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.List;
            import java.util.stream.Collector;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(List<String> shared, Collector<String, ?, List<String>> downstream) {
                @ImmutableInstance List<String> copy = Stream.of("a").collect(
                    Collectors.collectingAndThen(downstream, List::copyOf));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> view = Stream.of("b").collect(
                    Collectors.collectingAndThen(
                        Collectors.collectingAndThen(Collectors.toList(), ignored -> shared),
                        Collections::unmodifiableList));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> supplied = Stream.of("c").collect(
                    Collectors.collectingAndThen(
                        Collectors.toCollection(() -> shared), Collections::unmodifiableList));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void factoryMethodReferences() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;
            import java.util.stream.Stream;

            class Test {
              interface Copy { @ImmutableInstance List<String> copy(List<String> input); }
              interface Empty { @ImmutableInstance List<String> get(); }
              interface Collect { @ImmutableInstance List<String> list(Stream<String> stream); }
              Copy copy = List::copyOf;
              Empty empty = List::of;
              Collect collect = Stream::toList;
              // BUG: Diagnostic contains: must be immutable
              Copy view = Collections::unmodifiableList;
              // BUG: Diagnostic contains: must be immutable
              Empty mutable = ArrayList::new;
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_unboundReceivers() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              interface Action { void act(@ImmutableInstance List<String> list); }
              // BUG: Diagnostic contains: must not be modified
              Action clear = List::clear;
              Action read = List::size;
            }
            """)
        .doTest();
  }

  @Test
  public void lambda_reassignmentDoesNotDisableMutationChecks() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              interface Action { void run(@ImmutableInstance List<String> list); }
              Action action = list -> {
                // BUG: Diagnostic contains: must not be modified
                list.clear();
                list = List.of();
                // BUG: Diagnostic contains: must not be modified
                list.add("x");
              };
            }
            """)
        .doTest();
  }

  @Test
  public void collectingAndThen_wrapsFreshJdkCollection() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.HashSet;
            import java.util.List;
            import java.util.Set;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test() {
                @ImmutableInstance List<String> list = Stream.of("a").collect(
                    Collectors.collectingAndThen(
                        Collectors.toCollection(ArrayList::new), Collections::unmodifiableList));
                @ImmutableInstance Set<String> set = Stream.of("a").collect(
                    Collectors.collectingAndThen(
                        Collectors.toCollection(HashSet::new), Collections::unmodifiableSet));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> bare = Stream.of("a").collect(
                    Collectors.toCollection(ArrayList::new));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void arrayTypeArgumentCannotBeAssigned() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              static class Box<T> { @ImmutableInstance T value; }
              interface Sink<T> { void add(@ImmutableInstance T value); }
              void test(Box<Object[]> box) {
                // BUG: Diagnostic contains: must be immutable
                box.value = new Object[] {"x"};
              }
              Sink<Object[]> sink = value -> {
                // BUG: Diagnostic contains: must be immutable
                value = new Object[] {"x"};
              };
            }
            """)
        .doTest();
  }

  @Test
  public void record_patternRejectsMutationsOnlyOnImmutableComponents() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              record Row(List<String> other, @ImmutableInstance List<String> names) {}
              void test(Object row) {
                if (row instanceof Row(var other, var names)) {
                  other.clear();
                  // BUG: Diagnostic contains: must not be modified
                  names.clear();
                  // BUG: Diagnostic contains: must not be modified
                  Runnable clear = names::clear;
                }
                if (row instanceof Row(var other, var names)) {
                  names = new ArrayList<>();
                  names.clear();
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void patterns_typeBindingsRejectMutationOfImmutableSource() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collection;
            import java.util.List;

            class Test {
              void test(
                  @ImmutableInstance Object o, @ImmutableInstance Collection<String> c, Object unknown) {
                if (o instanceof List<?> list) {
                  @ImmutableInstance Object same = list;
                  list.size();
                  // BUG: Diagnostic contains: must not be modified
                  list.clear();
                }
                switch (c) {
                  // BUG: Diagnostic contains: must not be modified
                  case List<String> list -> list.clear();
                  default -> {}
                }
                int n = switch (c) {
                  case List<String> list -> {
                    // BUG: Diagnostic contains: must not be modified
                    Runnable clear = list::clear;
                    yield 1;
                  }
                  default -> 0;
                };
                if (unknown instanceof List<?> list) {
                  list.clear();
                }
                if (o instanceof List<?> list) {
                  list = (List<?>) unknown;
                  list.clear();
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_assignmentConditionalAndSwitchReceivers() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.Objects;

            class Test {
              void test(
                  int n, @ImmutableInstance List<String> a, @ImmutableInstance List<String> b,
                  List<String> x, List<String> y) {
                // BUG: Diagnostic contains: must not be modified
                (a = List.of("a")).clear();
                // BUG: Diagnostic contains: must not be modified
                Objects.requireNonNull(a = List.of("a")).clear();
                // BUG: Diagnostic contains: must not be modified
                (n == 0 ? (a = List.of("a")) : x).clear();
                // BUG: Diagnostic contains: must not be modified
                ((List<String>) (a = List.of("a"))).clear();
                // BUG: Diagnostic contains: must not be modified
                (x = (a = List.of("a"))).clear();
                // BUG: Diagnostic contains: must not be modified
                (a = List.copyOf(x)).subList(0, 1).clear();
                (x = List.copyOf(a)).subList(0, 1).clear();
                Objects.requireNonNull(x = List.of("a")).clear();
                // BUG: Diagnostic contains: must not be modified
                (n == 0 ? a : b).clear();
                // BUG: Diagnostic contains: must not be modified
                (n == 0 ? x : b).clear();
                // BUG: Diagnostic contains: must not be modified
                (switch (n) { case 0 -> a; default -> { yield x; } }).clear();
                (n == 0 ? x : y).clear();
                (switch (n) { case 0 -> x; default -> y; }).clear();
                (x = new ArrayList<>()).clear();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void unmodifiableWrappers_ofFreshCollectionsFromMugCombinators() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.Both;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import com.google.mu.util.stream.MoreCollectors;
            import java.util.Collections;
            import java.util.Comparator;
            import java.util.List;
            import java.util.Map;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(
                  Stream<String> strings, Stream<Map<String, Integer>> maps,
                  BiStream<String, Integer> pairs, List<String> shared) {
                @ImmutableInstance List<String> smallest =
                    Collections.unmodifiableList(
                        strings.collect(
                            MoreCollectors.allMin(Comparator.naturalOrder(), Collectors.toList())));
                @ImmutableInstance List<String> largest =
                    Collections.unmodifiableList(
                        strings.collect(
                            MoreCollectors.allMax(Comparator.naturalOrder(), Collectors.toList())));
                @ImmutableInstance Map<String, Integer> mapped =
                    Collections.unmodifiableMap(
                        strings.collect(
                            MoreCollectors.mapping(s -> Both.of(s, 1), Collectors::toMap)));
                @ImmutableInstance Map<String, Integer> flatMapped =
                    Collections.unmodifiableMap(
                        strings.collect(
                            MoreCollectors.flatMapping(s -> BiStream.of(s, 1), Collectors::toMap)));
                @ImmutableInstance Map<String, Integer> flattened =
                    Collections.unmodifiableMap(
                        maps.collect(MoreCollectors.flatteningMaps(Collectors::toMap)));
                @ImmutableInstance List<String> keys =
                    Collections.unmodifiableList(
                        pairs.collect(BiCollectors.mapping((k, v) -> k, Collectors.toList())));
                @ImmutableInstance List<String> flatKeys =
                    Collections.unmodifiableList(
                        pairs.collect(
                            BiCollectors.flatMapping((k, v) -> Stream.of(k), Collectors.toList())));
                @ImmutableInstance Map<Integer, String> inverted =
                    Collections.unmodifiableMap(
                        pairs.collect(BiCollectors.inverse(Collectors::toMap)));
                @ImmutableInstance List<String> sharedKeys =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableList(
                        pairs.collect(
                            BiCollectors.mapping(
                                (k, v) -> k, Collectors.toCollection(() -> shared))));
                @ImmutableInstance List<String> finished =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableList(
                        strings.collect(
                            MoreCollectors.mapping(s -> s, Collectors.toList(), list -> shared)));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void unmodifiableWrappers_weakHashMapCanLoseEntries() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.HashMap;
            import java.util.Map;
            import java.util.WeakHashMap;

            class Test {
              @ImmutableInstance Map<Object, String> strong = Collections.unmodifiableMap(new HashMap<>());
              @ImmutableInstance Map<Object, String> weak =
                  // BUG: Diagnostic contains: must be immutable
                  Collections.unmodifiableMap(new WeakHashMap<>());
            }
            """)
        .doTest();
  }

  @Test
  public void assignmentExpressionHasTheAssignedValue() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              @ImmutableInstance List<String> field;
              static void send(@ImmutableInstance Object value) {}
              void test(@ImmutableInstance List<String> list, List<String> unknown) {
                send(field = list);
                @ImmutableInstance Object copy = (field = List.of());
                List<String> local;
                // BUG: Diagnostic contains: must be immutable
                send(local = new ArrayList<>());
                // BUG: Diagnostic contains: must be immutable
                send(field = unknown);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void nullable_nullIsAnImmutableValue() {
    helper.addSourceLines(
            "Test.java",
            """
            import static java.lang.annotation.ElementType.FIELD;
            import static java.lang.annotation.ElementType.LOCAL_VARIABLE;
            import static java.lang.annotation.ElementType.METHOD;
            import static java.lang.annotation.ElementType.PARAMETER;
            import static java.lang.annotation.ElementType.TYPE_USE;

            import com.google.mu.annotations.ImmutableInstance;
            import java.lang.annotation.Target;
            import java.util.List;
            import java.util.Optional;

            class Test {
              @Target(TYPE_USE) @interface Nullable {}
              @Target({FIELD, PARAMETER, METHOD, LOCAL_VARIABLE}) @interface NullableDecl {}

              @Nullable @ImmutableInstance List<String> typeUseField = null;
              @NullableDecl @ImmutableInstance List<String> declarationField;

              static void typeUse(@Nullable @ImmutableInstance List<String> list) {}
              static void declaration(@NullableDecl @ImmutableInstance List<String> list) {}

              @ImmutableInstance @Nullable List<String> find(
                  boolean flag, @Nullable @ImmutableInstance List<String> list) {
                if (flag) return null;
                return list;
              }

              @NullableDecl @ImmutableInstance List<String> findOrEmpty(boolean flag) {
                return flag ? null : List.of();
              }

              void test(
                  @Nullable List<String> unknown, @Nullable @ImmutableInstance List<String> known) {
                typeUse(null);
                declaration(null);
                typeUse(known);
                declaration(find(true, known));
                declarationField = null;
                @Nullable @ImmutableInstance List<String> local = null;
                local = known;
                // BUG: Diagnostic contains: must be immutable
                typeUse(unknown);
                // BUG: Diagnostic contains: must be immutable
                typeUseField = unknown;
                // BUG: Diagnostic contains: must not be modified
                if (known != null) known.clear();
                // BUG: Diagnostic contains: must be immutable
                typeUse(Optional.ofNullable(known).orElse(null));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void switchExpressions_nestedSwitchOwnsItsYields() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              void test(int n, List<String> unknown) {
                @ImmutableInstance Object ignoresNested = switch (n) {
                  case 0 -> {
                    Object local = switch (n) { default -> { yield unknown; } };
                    yield "zero";
                  }
                  default -> { yield List.of(); }
                };
                @ImmutableInstance Object nestedResult = switch (n) {
                  case 0 -> { yield switch (n) { case 1 -> "one"; default -> { yield List.of(); } }; }
                  default -> "other";
                };
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object badNestedResult = switch (n) {
                  case 0 -> { yield switch (n) { case 1 -> "one"; default -> { yield unknown; } }; }
                  default -> "other";
                };
              }
            }
            """)
        .doTest();
  }

  @Test
  public void viewsOfImmutableCollections() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Comparator;
            import java.util.List;
            import java.util.Map;
            import java.util.NavigableMap;
            import java.util.NavigableSet;
            import java.util.ResourceBundle;
            import java.util.SequencedMap;
            import java.util.SortedMap;
            import java.util.SortedSet;

            class Test {
              void test(
                  @ImmutableInstance Map<String, String> map,
                  @ImmutableInstance List<String> list,
                  @ImmutableInstance SortedSet<String> sortedSet,
                  @ImmutableInstance NavigableSet<String> navigableSet,
                  @ImmutableInstance SortedMap<String, String> sortedMap,
                  @ImmutableInstance NavigableMap<String, String> navigableMap,
                  @ImmutableInstance SequencedMap<String, String> sequencedMap,
                  @ImmutableInstance ResourceBundle bundle,
                  @ImmutableInstance Comparator<String> comparator,
                  Map<String, String> unknownMap,
                  List<String> unknownList,
                  NavigableMap<String, String> unknownNavigableMap) {
                @ImmutableInstance Object keys = map.keySet();
                @ImmutableInstance Object values = map.values();
                @ImmutableInstance Object entries = map.entrySet();
                @ImmutableInstance Object sub = list.subList(0, 1);
                @ImmutableInstance Object reversedList = list.reversed();
                @ImmutableInstance Object nested = list.subList(0, 2).subList(0, 1);
                @ImmutableInstance Object ofKeys = Map.of("k", "v").keySet();
                @ImmutableInstance Object copiedKeys = Map.copyOf(unknownMap).keySet();
                @ImmutableInstance Object subSet = sortedSet.subSet("a", "z");
                @ImmutableInstance Object headSet = sortedSet.headSet("m");
                @ImmutableInstance Object tailSet = sortedSet.tailSet("m");
                @ImmutableInstance Object descSet = navigableSet.descendingSet();
                @ImmutableInstance Object revSet = navigableSet.reversed();
                @ImmutableInstance Object subMap = sortedMap.subMap("a", "z");
                @ImmutableInstance Object headMap = sortedMap.headMap("m");
                @ImmutableInstance Object tailMap = sortedMap.tailMap("m");
                @ImmutableInstance Object descMap = navigableMap.descendingMap();
                @ImmutableInstance Object navKeys = navigableMap.navigableKeySet();
                @ImmutableInstance Object descKeys = navigableMap.descendingKeySet();
                @ImmutableInstance Object revMap = navigableMap.reversed();
                @ImmutableInstance Object revSortedMap = sortedMap.reversed();
                @ImmutableInstance Object seqKeys = sequencedMap.sequencedKeySet();
                @ImmutableInstance Object seqValues = sequencedMap.sequencedValues();
                @ImmutableInstance Object seqEntries = sequencedMap.sequencedEntrySet();
                @ImmutableInstance Object seqRev = sequencedMap.reversed();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mutableKeys = unknownMap.keySet();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mutableSub = unknownList.subList(0, 1);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mutableReversed = unknownList.reversed();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object mutableDescMap = unknownNavigableMap.descendingMap();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object iterator = list.iterator();
                @ImmutableInstance Object bundleKeys = bundle.keySet();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object reversedComparator = comparator.reversed();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void primitivesAndVoidCannotBeAnnotated() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              // BUG: Diagnostic contains: cannot be applied to void
              @ImmutableInstance void set(List<String> names) { return; }
              // BUG: Diagnostic contains: cannot be applied to int
              @ImmutableInstance int size() { return 0; }
              // BUG: Diagnostic contains: cannot be applied to boolean
              void flag(@ImmutableInstance boolean on) {}
              // BUG: Diagnostic contains: cannot be applied to long
              @ImmutableInstance long field;
              // BUG: Diagnostic contains: cannot be applied to int
              record Row(@ImmutableInstance int id) {}
              interface Api {
                // BUG: Diagnostic contains: cannot be applied to void
                @ImmutableInstance void run();
              }
              void test() {
                // BUG: Diagnostic contains: cannot be applied to char
                @ImmutableInstance char local = 'a';
              }
              @ImmutableInstance Integer boxed() { return 1; }
              @ImmutableInstance List<String> names() { return List.of(); }
            }
            """)
        .doTest();
  }

  @Test
  public void functionalContracts_intersectionCastsWithMarkerFirst() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.io.Serializable;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              interface Source { @ImmutableInstance List<String> get(); }
              interface Sink { void accept(@ImmutableInstance List<String> list); }
              static void store(@ImmutableInstance Object value) {}

              void test() {
                // BUG: Diagnostic contains: must be immutable
                Source expr = (Serializable & Source) () -> new ArrayList<>();
                Source block = (Serializable & Source) () -> {
                  // BUG: Diagnostic contains: must be immutable
                  return new ArrayList<>();
                };
                // BUG: Diagnostic contains: must be immutable
                Source ref = (Serializable & Source) ArrayList::new;
                Source good = (Serializable & Source) List::of;
                // BUG: Diagnostic contains: must not be modified
                Sink lambdaMutate = (Serializable & Sink) list -> list.clear();
                // BUG: Diagnostic contains: must not be modified
                Sink refMutate = (Serializable & Sink) List::clear;
                Sink lambdaForward = (Serializable & Sink) list -> store(list);
                Sink refForward = (Serializable & Sink) Test::store;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void arrayMemberReferences_cannotSatisfyImmutableReturn() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              interface MakeFromInt { @ImmutableInstance Object make(int n); }
              interface CloneIntArray { @ImmutableInstance Object cloneIt(int[] a); }
              interface Factory<T> { @ImmutableInstance T get(); }

              void test() {
                // BUG: Diagnostic contains: must be immutable
                MakeFromInt ints = int[]::new;
                // BUG: Diagnostic contains: must be immutable
                MakeFromInt strings = String[]::new;
                // BUG: Diagnostic contains: must be immutable
                CloneIntArray clone = int[]::clone;
                // BUG: Diagnostic contains: must be immutable
                Factory<List<String>> mutable = ArrayList::new;
                Factory<String> string = String::new;
                // BUG: Diagnostic contains: must be immutable
                Factory<int[]> arrayLambda = () -> new int[0];
              }
            }
            """)
        .doTest();
  }

  @Test
  public void record_compactConstructorRejectsMutationAndMutableReassignment() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              record Bad(@ImmutableInstance List<String> names) {
                Bad {
                  // BUG: Diagnostic contains: must not be modified
                  names.clear();
                  // BUG: Diagnostic contains: must be immutable
                  names = new ArrayList<>();
                }
              }

              record Good(@ImmutableInstance List<String> names) {
                Good {
                  names = List.copyOf(names);
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void innerClassConstructors_memberReferencesAndNesting() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.errorprone.ImmutableInstanceCheckTest.CompiledOuter;
            import java.util.List;
            import java.util.function.BiFunction;
            import java.util.function.Function;
            import java.util.function.Supplier;

            class Test {
              class SourceOuter {
                class SourceInner {
                  SourceInner(@ImmutableInstance List<String> list) {}
                }
                void test() {
                  // BUG: Diagnostic contains: must be immutable
                  Function<List<String>, SourceInner> bad = SourceInner::new;
                }
              }

              static class SubCompiledOuter extends CompiledOuter {
                void test(CompiledOuter outer, Object unknown) {
                  // BUG: Diagnostic contains: must be immutable
                  BiFunction<Object, Integer, Inner> bad = Inner::new;
                  BiFunction<String, Integer, Inner> ok = Inner::new;
                  // BUG: Diagnostic contains: must be immutable
                  outer.new Inner(unknown, 1) {};
                  outer.new Inner("ok", 1) {};
                }
              }

              void localClassConstructor() {
                class Local {
                  Local(@ImmutableInstance List<String> list) {}
                }
                // BUG: Diagnostic contains: must be immutable
                Function<List<String>, Local> bad = Local::new;
              }

              record ImmutableOuter(int x) {
                class MutableMiddle {
                  int count;
                  class Deep {}
                  void test() {
                    // BUG: Diagnostic contains: must be immutable
                    @ImmutableInstance Supplier<Deep> deep = Deep::new;
                  }
                }
                void anonymousInRecord() {
                  new Object() {
                    int count;
                    // BUG: Diagnostic contains: must be immutable
                    @ImmutableInstance Supplier<String> s = super::toString;
                  };
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void varDeclarations_checkInferredTypeAndInitializer() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              void test() {
                @ImmutableInstance var ok = List.of("a");
                @ImmutableInstance var typedNull = (List<String>) null;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance var mutable = new ArrayList<>();
                // BUG: Diagnostic contains: cannot be applied to an array
                @ImmutableInstance var array = new int[0];
                // BUG: Diagnostic contains: cannot be applied to int
                @ImmutableInstance var primitive = 42;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void edgeCases_throwingSwitchMultiCatchWildcardsAndDiamondFields() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.ImmutableTypeParameter;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              @ImmutableInstance static final List<String> BASE = List.of("a");

              static class Holder<@ImmutableTypeParameter T> {
                void capture(List<? extends T> list) {
                  @ImmutableInstance Object first = list.get(0);
                }
              }

              void test(int n, boolean flag, List<String> mutable) {
                @ImmutableInstance List<String> diamond = flag ? BASE : BASE;
                @ImmutableInstance List<String> throwing = switch (n) {
                  case 0 -> List.of("a");
                  default -> { throw new IllegalStateException(); }
                };
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> badThrowing = switch (n) {
                  case 0 -> mutable;
                  default -> { throw new IllegalStateException(); }
                };
                try {
                  throw new IllegalArgumentException();
                // BUG: Diagnostic contains: must be immutable
                } catch (@ImmutableInstance IllegalArgumentException | IllegalStateException e) {}
              }
            }
            """)
        .doTest();
  }

  @Test
  public void nullChecks_passTheCheckedValueThrough() {
    helper.addSourceLines(
            "Test.java",
            """
            import static com.google.common.base.MoreObjects.firstNonNull;
            import static com.google.common.base.Preconditions.checkNotNull;
            import static com.google.common.base.Verify.verifyNotNull;
            import static java.util.Objects.requireNonNull;
            import static java.util.Objects.requireNonNullElse;
            import static java.util.Objects.requireNonNullElseGet;

            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              @ImmutableInstance private final List<String> names;

              Test(@ImmutableInstance List<String> names, List<String> mutable) {
                this.names = requireNonNull(names);
                @ImmutableInstance List<String> withMessage = requireNonNull(names, "names");
                @ImmutableInstance List<String> lazyMessage = requireNonNull(names, () -> "names");
                @ImmutableInstance List<String> checked = checkNotNull(names, "%s", "names");
                @ImmutableInstance List<String> verified = verifyNotNull(names);
                @ImmutableInstance List<String> defaulted = requireNonNullElse(names, List.of());
                @ImmutableInstance List<String> first = firstNonNull(names, List.of());
                @ImmutableInstance List<String> nested = requireNonNull(checkNotNull(List.of("a")));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> required = requireNonNull(mutable);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> checkedMutable = checkNotNull(mutable, "mutable");
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> verifiedMutable = verifyNotNull(mutable);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> mutableDefault = requireNonNullElse(names, mutable);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> mutableValue = requireNonNullElse(mutable, names);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> mutableSecond = firstNonNull(names, mutable);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> mutableFirst = firstNonNull(mutable, names);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> lazy = requireNonNullElseGet(names, () -> names);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void nullChecks_mutatorsOnTheCheckedValueAreRejected() {
    helper.addSourceLines(
            "Test.java",
            """
            import static com.google.common.base.MoreObjects.firstNonNull;
            import static com.google.common.base.Preconditions.checkNotNull;
            import static java.util.Objects.requireNonNull;

            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;
            import java.util.function.Consumer;

            class Test {
              void test(@ImmutableInstance List<String> names, List<String> mutable) {
                // BUG: Diagnostic contains: add() looks like a mutator
                requireNonNull(names).add("a");
                // BUG: Diagnostic contains: clear() looks like a mutator
                checkNotNull(names, "names").clear();
                // BUG: Diagnostic contains: add() looks like a mutator
                Consumer<String> adder = requireNonNull(names)::add;
                if (requireNonNull(names) instanceof List<?> list) {
                  // BUG: Diagnostic contains: clear() looks like a mutator
                  list.clear();
                }
                // BUG: Diagnostic contains: clear() looks like a mutator
                firstNonNull(mutable, names).clear();
                requireNonNull(names).size();
                requireNonNull(mutable).add("a");
                firstNonNull(mutable, mutable).clear();
                Consumer<String> mutableAdder = requireNonNull(mutable)::add;
                if (requireNonNull(mutable) instanceof List<?> list) {
                  list.clear();
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void conditional_bothBranchesMustBeImmutable() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              void test(boolean flag, List<String> mutable) {
                @ImmutableInstance List<String> both = flag ? List.of("a") : List.of();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> mutableTrue = flag ? mutable : List.of();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> mutableFalse = flag ? List.of() : mutable;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void assignmentExpression_toUnannotatedVariableHasTheAssignedValue() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              static void send(@ImmutableInstance Object value) {}
              void test(List<String> unknown) {
                List<String> local;
                send(local = List.of());
                // BUG: Diagnostic contains: must be immutable
                send(local = unknown);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void arrays_fromGenericContractsAreRejected() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              interface Source<T> { @ImmutableInstance T get(); }
              interface Sink<T> { void accept(@ImmutableInstance T value); }
              static void send(@ImmutableInstance Object value) {}
              void test(Source<int[]> arrays, Source<String> strings) {
                send(strings.get());
                // BUG: Diagnostic contains: must be immutable
                send(arrays.get());
                // BUG: Diagnostic contains: must be immutable
                Source<int[]> arrayCopy = arrays::get;
                // BUG: Diagnostic contains: must be immutable
                Sink<int[]> arraySink = array -> send(array);
                Sink<String> stringSink = string -> send(string);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void finalFields_ofAnotherTopLevelClassAreNotFollowed() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Constants {
              static final List<String> NAMES = List.of("a");
              @ImmutableInstance static final List<String> ANNOTATED = List.of("a");
            }

            class Test {
              static class Nested {
                static final List<String> NAMES = List.of("a");
              }
              void test() {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> nested = Nested.NAMES;
                @ImmutableInstance List<String> annotated = Constants.ANNOTATED;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> other = Constants.NAMES;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void annotatedBindingsAndLoopVariables_acceptedFromImmutableSources() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              record Row(@ImmutableInstance List<String> names, List<String> others) {}
              void test(
                  @ImmutableInstance Object value,
                  Object unknown,
                  String[] strings,
                  Object[] objects) {
                if (value instanceof @ImmutableInstance List<?> list) {}
                // BUG: Diagnostic contains: must be immutable
                if (unknown instanceof @ImmutableInstance List<?> list) {}
                if (unknown instanceof Row(@ImmutableInstance List<String> names, var others)) {}
                // BUG: Diagnostic contains: must be immutable
                if (unknown instanceof Row(var names, @ImmutableInstance List<String> others)) {}
                for (@ImmutableInstance Object element : strings) {}
                // BUG: Diagnostic contains: must be immutable
                for (@ImmutableInstance Object element : objects) {}
              }
            }
            """)
        .doTest();
  }

  @Test
  public void methodReferences_annotatedReturnsAndImmutableReceiverTypes() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              interface Source<T> { @ImmutableInstance T get(); }
              interface Sink<T> { void accept(@ImmutableInstance T value); }
              @Immutable record Counter(int count) {
                Counter increment() { return new Counter(count + 1); }
              }
              @ImmutableInstance List<String> names() { return List.of(); }
              List<String> unknown() { return new ArrayList<>(); }
              void test() {
                Source<List<String>> annotated = this::names;
                // BUG: Diagnostic contains: must be immutable
                Source<List<String>> unannotated = this::unknown;
                Sink<Counter> immutableType = Counter::increment;
                // BUG: Diagnostic contains: clear() looks like a mutator
                Sink<List<String>> mutableType = List::clear;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void subViewsOfImmutableCollections_onlyJdkMethods() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.AbstractList;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              static class Registry extends AbstractList<String> {
                private final List<String> names = new ArrayList<>();
                @Override public String get(int index) { return names.get(index); }
                @Override public int size() { return names.size(); }
                @Override public List<String> subList(int from, int to) { return names; }
              }
              void test(@ImmutableInstance List<String> list, @ImmutableInstance Registry custom) {
                @ImmutableInstance List<String> sub = list.subList(0, 1);
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> customSub = custom.subList(0, 1);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectingAndThen_wrapsOnlyNewJdkCollectionFromCollectors() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;
            import java.util.function.Supplier;
            import java.util.stream.Collector;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              static class Tracked<T> extends ArrayList<T> {}
              static <T> Collector<T, ?, List<T>> toCollection(Supplier<List<T>> factory) {
                return Collectors.toCollection(factory);
              }
              void test(List<String> shared) {
                @ImmutableInstance List<String> fresh = Stream.of("a").collect(
                    Collectors.collectingAndThen(
                        Collectors.toCollection(ArrayList::new), Collections::unmodifiableList));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> customClass = Stream.of("a").collect(
                    Collectors.collectingAndThen(
                        Collectors.toCollection(Tracked::new), Collections::unmodifiableList));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> sharedView = Stream.of("a").collect(
                    Collectors.collectingAndThen(
                        Collectors.toCollection(shared::reversed), Collections::unmodifiableList));
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> customCollector = Stream.of("a").collect(
                    Collectors.collectingAndThen(
                        toCollection(ArrayList::new), Collections::unmodifiableList));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectingAndThen_setAndMapCopies() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.HashMap;
            import java.util.HashSet;
            import java.util.Map;
            import java.util.Set;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test() {
                @ImmutableInstance Set<String> set = Stream.of("a").collect(
                    Collectors.collectingAndThen(
                        Collectors.toCollection(HashSet::new), Set::copyOf));
                @ImmutableInstance Map<String, String> map = Stream.of("a").collect(
                    Collectors.collectingAndThen(
                        Collectors.toMap(s -> s, s -> s, (a, b) -> a, HashMap::new), Map::copyOf));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void annotationsAreImmutable() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              void test(Deprecated annotation, Class<?> type) {
                @ImmutableInstance Object direct = annotation;
                @ImmutableInstance Object found = type.getAnnotation(Deprecated.class);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void jdkFactories_entryAndEmptySortedCollections() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.Map;
            import java.util.NavigableSet;
            import java.util.SortedMap;

            class Test {
              void test() {
                @ImmutableInstance Map.Entry<String, Integer> entry = Map.entry("a", 1);
                @ImmutableInstance SortedMap<String, String> map = Collections.emptySortedMap();
                @ImmutableInstance NavigableSet<String> set = Collections.emptyNavigableSet();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_updateDecrementAndTransfer() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              interface Account {
                void updateBalance();
                int decrementAndGet();
                void transferTo(Account other);
                int balance();
              }
              void test(@ImmutableInstance Account account, Account other) {
                // BUG: Diagnostic contains: updateBalance() looks like a mutator
                account.updateBalance();
                // BUG: Diagnostic contains: decrementAndGet() looks like a mutator
                account.decrementAndGet();
                // BUG: Diagnostic contains: transferTo() looks like a mutator
                account.transferTo(other);
                account.balance();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_collectionsModifyFirstArgument() {
    helper.addSourceLines(
            "Test.java",
            """
            import static java.util.Collections.sort;

            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.List;

            class Test {
              interface Action { void run(@ImmutableInstance List<String> list); }

              static void reverse(List<String> list) {}

              void test(
                  @ImmutableInstance List<String> list, List<String> mutable, boolean flag) {
                // BUG: Diagnostic contains: sort() looks like a mutator
                sort(list);
                // BUG: Diagnostic contains: sort() looks like a mutator
                Collections.sort(flag ? list : mutable);
                // BUG: Diagnostic contains: sort() looks like a mutator
                Action inLambda = l -> Collections.sort(l);
                // BUG: Diagnostic contains: sort() looks like a mutator
                Collections.sort(list, String::compareTo);
                // BUG: Diagnostic contains: reverse() looks like a mutator
                Collections.reverse(list.subList(0, 2));
                // BUG: Diagnostic contains: shuffle() looks like a mutator
                Collections.shuffle(list);
                // BUG: Diagnostic contains: swap() looks like a mutator
                Collections.swap(list, 0, 1);
                // BUG: Diagnostic contains: fill() looks like a mutator
                Collections.fill(list, "x");
                // BUG: Diagnostic contains: copy() looks like a mutator
                Collections.copy(list, mutable);
                // BUG: Diagnostic contains: rotate() looks like a mutator
                Collections.rotate(list, 1);
                // BUG: Diagnostic contains: replaceAll() looks like a mutator
                Collections.replaceAll(list, "x", "y");
                // BUG: Diagnostic contains: addAll() looks like a mutator
                Collections.addAll(list, "x", "y");

                Collections.copy(mutable, list);
                Collections.sort(mutable);
                Collections.sort(flag ? mutable : null);
                Collections.binarySearch(list, "x");
                reverse(list);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_collectionsMethodReferences() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.List;
            import java.util.function.Consumer;

            class Test {
              interface Action { void run(@ImmutableInstance List<String> list); }
              interface Copy { void copy(List<String> dest, @ImmutableInstance List<String> src); }

              // BUG: Diagnostic contains: reverse() looks like a mutator
              Action reverse = Collections::reverse;
              Consumer<List<String>> sort = Collections::sort;
              Copy copy = Collections::copy;
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_staticMethodsDoNotModifyTheInstance() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              static class Config {
                static void setDefault(String value) {}
                void setValue(String value) {}
              }
              void test(@ImmutableInstance Config config) {
                config.setDefault("a");
                // BUG: Diagnostic contains: setValue() looks like a mutator
                config.setValue("a");
              }
            }
            """)
        .doTest();
  }

  @Test
  public void unmodifiableWrappers_anonymousSubclassIsNotAJdkCollection() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;

            class Test {
              void test(List<String> names) {
                @ImmutableInstance List<String> copy =
                    Collections.unmodifiableList(new ArrayList<>(names));
                @ImmutableInstance List<String> anonymous =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableList(new ArrayList<>(names) {});
              }
            }
            """)
        .doTest();
  }

  @Test
  public void jdkCollectors_mappingFilteringAndFlatMappingFollowTheDownstream() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<String> strings) {
                @ImmutableInstance Object mapped =
                    strings.collect(Collectors.mapping(s -> s, Collectors.toUnmodifiableList()));
                @ImmutableInstance Object unspecifiedMapped =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(Collectors.mapping(s -> s, Collectors.toList()));
                @ImmutableInstance Object mutableMapped =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.mapping(s -> s, Collectors.toCollection(ArrayList::new)));

                @ImmutableInstance Object filtered =
                    strings.collect(
                        Collectors.filtering(s -> true, Collectors.toUnmodifiableList()));
                @ImmutableInstance Object mutableFiltered =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.filtering(s -> true, Collectors.toCollection(ArrayList::new)));

                @ImmutableInstance Object flatMapped =
                    strings.collect(
                        Collectors.flatMapping(s -> Stream.of(s), Collectors.toUnmodifiableList()));
                @ImmutableInstance Object mutableFlatMapped =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.flatMapping(
                            s -> Stream.of(s), Collectors.toCollection(ArrayList::new)));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void moreCollectors_combinatorsFollowTheDownstream() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.Both;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import com.google.mu.util.stream.MoreCollectors;
            import java.util.ArrayList;
            import java.util.Comparator;
            import java.util.HashMap;
            import java.util.Map;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<Map<String, Integer>> maps, Stream<String> strings) {
                @ImmutableInstance Object flattenedMaps =
                    maps.collect(MoreCollectors.flatteningMaps(BiCollectors.toMap()));
                @ImmutableInstance Object mutableFlattenedMaps =
                    // BUG: Diagnostic contains: must be immutable
                    maps.collect(
                        MoreCollectors.flatteningMaps(BiCollectors.toMap(() -> new HashMap<>())));

                @ImmutableInstance Object flatMapped =
                    strings.collect(
                        MoreCollectors.flatMapping(s -> BiStream.of(s, 1), BiCollectors.toMap()));
                @ImmutableInstance Object mutableFlatMapped =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        MoreCollectors.flatMapping(
                            s -> BiStream.of(s, 1), BiCollectors.toMap(() -> new HashMap<>())));

                @ImmutableInstance Object mapped =
                    strings.collect(
                        MoreCollectors.mapping(s -> Both.of(s, 1), BiCollectors.toMap()));
                @ImmutableInstance Object mutableMapped =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        MoreCollectors.mapping(
                            s -> Both.of(s, 1), BiCollectors.toMap(() -> new HashMap<>())));

                @ImmutableInstance Object smallest =
                    strings.collect(
                        MoreCollectors.allMin(
                            Comparator.naturalOrder(), Collectors.toUnmodifiableList()));
                @ImmutableInstance Object mutableSmallest =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        MoreCollectors.allMin(
                            Comparator.naturalOrder(), Collectors.toCollection(ArrayList::new)));

                @ImmutableInstance Object largest =
                    strings.collect(
                        MoreCollectors.allMax(
                            Comparator.naturalOrder(), Collectors.toUnmodifiableList()));
                @ImmutableInstance Object mutableLargest =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        MoreCollectors.allMax(
                            Comparator.naturalOrder(), Collectors.toCollection(ArrayList::new)));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void biCollectors_combinatorsFollowTheDownstream() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.Both;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import java.util.ArrayList;
            import java.util.HashMap;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(BiStream<String, Integer> pairs) {
                // mapping(BiFunction, Collector)
                @ImmutableInstance Object keys =
                    pairs.collect(
                        BiCollectors.mapping((k, v) -> k, Collectors.toUnmodifiableList()));
                @ImmutableInstance Object mutableKeys =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.mapping(
                            (k, v) -> k, Collectors.toCollection(ArrayList::new)));

                // mapping(BiFunction, BiFunction, BiCollector)
                @ImmutableInstance Object biMapped =
                    pairs.collect(
                        BiCollectors.mapping((k, v) -> k, (k, v) -> v, BiCollectors.toMap()));
                @ImmutableInstance Object mutableBiMapped =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.mapping(
                            (k, v) -> k, (k, v) -> v, BiCollectors.toMap(() -> new HashMap<>())));

                // mapping(Function, Function, BiCollector)
                @ImmutableInstance Object remapped =
                    pairs.collect(BiCollectors.mapping(k -> k, v -> v, BiCollectors.toMap()));
                @ImmutableInstance Object mutableRemapped =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.mapping(
                            k -> k, v -> v, BiCollectors.toMap(() -> new HashMap<>())));

                // mapping(BiFunction returning Both, BiCollector)
                @ImmutableInstance Object swapped =
                    pairs.collect(
                        BiCollectors.mapping((k, v) -> Both.of(v, k), BiCollectors.toMap()));
                @ImmutableInstance Object mutableSwapped =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.mapping(
                            (k, v) -> Both.of(v, k), BiCollectors.toMap(() -> new HashMap<>())));

                // flatMapping(BiFunction returning Stream, Collector)
                @ImmutableInstance Object flatKeys =
                    pairs.collect(
                        BiCollectors.flatMapping(
                            (k, v) -> Stream.of(k), Collectors.toUnmodifiableList()));
                @ImmutableInstance Object mutableFlatKeys =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.flatMapping(
                            (k, v) -> Stream.of(k), Collectors.toCollection(ArrayList::new)));

                // flatMapping(BiFunction returning BiStream, BiCollector)
                @ImmutableInstance Object flatPairs =
                    pairs.collect(
                        BiCollectors.flatMapping(
                            (k, v) -> BiStream.of(k, v), BiCollectors.toMap()));
                @ImmutableInstance Object mutableFlatPairs =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.flatMapping(
                            (k, v) -> BiStream.of(k, v),
                            BiCollectors.toMap(() -> new HashMap<>())));

                @ImmutableInstance Object inverted =
                    pairs.collect(BiCollectors.inverse(BiCollectors.toMap()));
                @ImmutableInstance Object mutableInverted =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(BiCollectors.inverse(BiCollectors.toMap(() -> new HashMap<>())));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void biCollectors_collectingAndThenFollowsTheFinisher() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import java.util.Collections;
            import java.util.HashMap;
            import java.util.Map;

            class Test {
              void test(BiStream<String, Integer> pairs) {
                @ImmutableInstance Object copied =
                    pairs.collect(
                        BiCollectors.collectingAndThen(
                            BiCollectors.toMap(() -> new HashMap<>()), Map::copyOf));
                @ImmutableInstance Object wrapped =
                    pairs.collect(
                        BiCollectors.collectingAndThen(
                            BiCollectors.toMap(), Collections::unmodifiableMap));
                @ImmutableInstance Object wrappedMutable =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.collectingAndThen(
                            BiCollectors.toMap(() -> new HashMap<>()),
                            Collections::unmodifiableMap));
                @ImmutableInstance Object unchanged =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(BiCollectors.collectingAndThen(BiCollectors.toMap(), map -> map));

                // The overloads that finish a BiStream or a pair of results aren't followed.
                @ImmutableInstance Object fromStream =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(BiCollectors.collectingAndThen(stream -> stream.toMap()));
                @ImmutableInstance Object fromPair =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.collectingAndThen(
                            BiCollectors.partitioningBy((k, v) -> v > 0, BiCollectors.toMap()),
                            (positive, others) -> positive));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void moreCollectors_mappingWithOutputMapperFollowsTheFinisher() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.stream.MoreCollectors;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<String> strings, List<String> shared) {
                @ImmutableInstance Object copied =
                    strings.collect(
                        MoreCollectors.mapping(
                            s -> s, Collectors.toCollection(() -> shared), List::copyOf));
                @ImmutableInstance Object wrapped =
                    strings.collect(
                        MoreCollectors.mapping(
                            s -> s,
                            Collectors.toCollection(ArrayList::new),
                            Collections::unmodifiableList));
                @ImmutableInstance Object wrappedShared =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        MoreCollectors.mapping(
                            s -> s,
                            Collectors.toCollection(() -> shared),
                            Collections::unmodifiableList));
                @ImmutableInstance Object unchanged =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        MoreCollectors.mapping(s -> s, Collectors.toList(), list -> list));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void moreCollectors_collectingAndThenIsNotFollowed() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.stream.MoreCollectors;
            import java.util.List;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(Stream<String> strings) {
                // Its finisher takes a pair of results. No copy or wrapper is recognized for it.
                @ImmutableInstance Object fromPair =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        MoreCollectors.collectingAndThen(
                            MoreCollectors.partitioningBy(s -> s.isEmpty(), Collectors.toList()),
                            (empty, others) -> empty));
                @ImmutableInstance Object pairOfLists =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        MoreCollectors.collectingAndThen(
                            MoreCollectors.partitioningBy(s -> s.isEmpty(), Collectors.toList()),
                            List::of));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void records_areImmutableOnlyIfAnnotated() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;

            class Test {
              record Plain(String name) {}
              @Immutable record Annotated(String name) {}
              void test(Plain plain, Annotated annotated) {
                @ImmutableInstance Object annotatedValue = annotated;
                @ImmutableInstance Object newAnnotated = new Annotated("a");
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object plainValue = plain;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object newPlain = new Plain("a");
              }
            }
            """)
        .doTest();
  }

  @Test
  public void protoMessages_collectionAccessorsAreImmutable() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
            import com.google.protobuf.ListValue;
            import com.google.protobuf.Struct;
            import com.google.protobuf.Value;
            import java.util.List;
            import java.util.Map;

            class Test {
              void test(
                  ListValue list,
                  ListValue.Builder listBuilder,
                  Struct struct,
                  Struct.Builder structBuilder,
                  FileDescriptorProto file) {
                @ImmutableInstance List<Value> repeatedMessages = list.getValuesList();
                @ImmutableInstance Map<String, Value> mapField = struct.getFieldsMap();
                @ImmutableInstance Object allFields = list.getAllFields();
                @ImmutableInstance List<String> repeatedStrings = file.getDependencyList();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<Value> listFromBuilder = listBuilder.getValuesList();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Map<String, Value> mapFromBuilder = structBuilder.getFieldsMap();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object builderFromMessage = list.toBuilder();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object bytes = list.toByteArray();
                @ImmutableInstance Object field =
                    // BUG: Diagnostic contains: must be immutable
                    list.getField(ListValue.getDescriptor().findFieldByNumber(1));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void protoEnumsAndAnnotationImplementationsAreImmutable() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.protobuf.Internal;
            import com.google.protobuf.NullValue;
            import com.google.protobuf.ProtocolMessageEnum;
            import java.lang.annotation.Annotation;

            class Test {
              static class OverrideImpl implements Override {
                @Override public Class<? extends Annotation> annotationType() {
                  return Override.class;
                }
              }
              void test(
                  NullValue generated, ProtocolMessageEnum protoEnum, Internal.EnumLite lite) {
                @ImmutableInstance Object generatedEnum = generated;
                @ImmutableInstance Object protocolMessageEnum = protoEnum;
                @ImmutableInstance Object enumLite = lite;
                @ImmutableInstance Object annotationImpl = new OverrideImpl();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectionsReturnedByImmutableInstances_fromMethodsWithoutParameters() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.collect.ImmutableList;
            import com.google.common.collect.Multimap;
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayDeque;
            import java.util.ArrayList;
            import java.util.Collection;
            import java.util.Deque;
            import java.util.HashMap;
            import java.util.List;
            import java.util.Map;
            import java.util.NavigableMap;
            import java.util.Optional;
            import java.util.SequencedCollection;
            import java.util.SortedSet;
            import java.util.TreeMap;
            import java.util.TreeSet;
            import java.util.concurrent.ConcurrentHashMap;
            import java.util.concurrent.ConcurrentMap;

            class Test {
              @Immutable
              static class Config {
                private final ImmutableList<String> names = ImmutableList.of();
                List<String> names() { return names; }
                Map<String, String> labels() { return Map.of(); }
                Collection<String> all() { return names; }
                Iterable<String> iterable() { return names; }
                List<String> namesWith(String extra) { return new ArrayList<>(names); }
                <L extends List<String>> L unchecked() { return null; }
                static List<String> defaults() { return new ArrayList<>(); }
                ArrayList<String> arrayList() { return new ArrayList<>(names); }
                HashMap<String, String> hashMap() { return new HashMap<>(); }
                ConcurrentMap<String, String> concurrentMap() { return new ConcurrentHashMap<>(); }
                Deque<String> deque() { return new ArrayDeque<>(names); }
                SortedSet<String> sortedSet() { return new TreeSet<>(names); }
                NavigableMap<String, String> navigableMap() { return new TreeMap<>(); }
                SequencedCollection<String> sequenced() { return names; }
              }
              static class Mutable {
                List<String> names() { return new ArrayList<>(); }
              }
              void test(
                  Config config,
                  Mutable mutable,
                  Optional<List<String>> optional,
                  @ImmutableInstance Multimap<String, String> multimap) {
                @ImmutableInstance List<String> names = config.names();
                @ImmutableInstance Map<String, String> labels = config.labels();
                @ImmutableInstance Collection<String> all = config.all();
                @ImmutableInstance List<String> reversed = config.names().reversed();
                @ImmutableInstance Object asMap = multimap.asMap();
                @ImmutableInstance Collection<String> sortedSet = config.sortedSet();
                @ImmutableInstance Map<String, String> navigableMap = config.navigableMap();
                @ImmutableInstance Collection<String> sequenced = config.sequenced();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Object iterable = config.iterable();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> withParameter = config.namesWith("a");
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> typeVariable = config.unchecked();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> fromStatic = Config.defaults();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> fromMutable = mutable.names();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> content = optional.get();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> arrayList = config.arrayList();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Map<String, String> hashMap = config.hashMap();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Map<String, String> concurrentMap = config.concurrentMap();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Collection<String> deque = config.deque();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectionAccessors_implicitReceiverIsTheEnclosingInstance() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              interface Named { default List<String> names() { return List.of(); } }
              @Immutable static final class Config implements Named {
                @ImmutableInstance List<String> implicit() { return names(); }
                @ImmutableInstance List<String> explicit() { return this.names(); }
                class Nested {
                  @ImmutableInstance List<String> outer = names();
                }
              }
              static class Mutable implements Named {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance final List<String> implicit = names();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance final List<String> explicit = this.names();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectionAccessors_methodReferencesCheckTheReceiver() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;
            import java.util.Optional;

            class Test {
              interface Getter { @ImmutableInstance List<String> get(); }
              interface Read<T> { @ImmutableInstance List<String> read(T source); }
              interface Trusted<T> { @ImmutableInstance List<String> read(@ImmutableInstance T t); }
              interface Named { default List<String> names() { return List.of(); } }
              @Immutable static final class Config implements Named {
                Getter fromSuper() { return Named.super::names; }
              }
              void test(Config config, @ImmutableInstance Named trusted, Named unknown,
                  Optional<List<String>> optional) {
                Getter lambda = () -> config.names();
                Getter bound = config::names;
                Getter annotated = trusted::names;
                Read<Config> unbound = Named::names;
                Trusted<Named> annotatedParam = Named::names;
                // BUG: Diagnostic contains: must be immutable
                Getter mutable = unknown::names;
                // BUG: Diagnostic contains: must be immutable
                Read<Named> unknownParam = Named::names;
                // BUG: Diagnostic contains: must be immutable
                Getter generic = optional::get;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectionAccessors_superReceiverIsTheEnclosingInstance() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              interface Getter { @ImmutableInstance List<String> get(); }
              interface Named { default List<String> names() { return List.of(); } }
              @Immutable static class Base {
                List<String> items() { return List.of(); }
              }
              @Immutable static final class Config extends Base implements Named {
                @ImmutableInstance List<String> fromSuperclass() { return super.items(); }
                @ImmutableInstance List<String> fromInterface() { return Named.super.names(); }
                Getter lambda() { return () -> Named.super.names(); }
                Getter reference() { return Named.super::names; }
              }
              static class MutableBase {
                List<String> items() { return new ArrayList<>(); }
              }
              static class Mutable extends MutableBase implements Named {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> fromSuperclass() { return super.items(); }
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> fromInterface() { return Named.super.names(); }
                // BUG: Diagnostic contains: must be immutable
                Getter lambda() { return () -> Named.super.names(); }
                // BUG: Diagnostic contains: must be immutable
                Getter reference() { return Named.super::names; }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void superReceiver_plainSuperInClassWithoutSuperclass() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.function.Supplier;

            class Test {
              @Immutable static final class Config {
                @ImmutableInstance Supplier<String> describe() { return super::toString; }
              }
              static class Mutable {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance Supplier<String> describe() { return super::toString; }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void finalFields_accessorsOnImmutableOwnersDoNotImplyAContract() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              interface Named { default List<String> names() { return List.of(); } }
              @Immutable static final class ImmutableOwner implements Named {
                final List<String> fromSuper = Named.super.names();
                final List<String> implicit = names();
              }
              static class MutableOwner implements Named {
                final List<String> fromSuper = Named.super.names();
                final List<String> implicit = names();
              }
              static class MutableUser {
                void use(ImmutableOwner owner) {
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance List<String> fromSuper = owner.fromSuper;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance List<String> implicit = owner.implicit;
                }
              }
              @Immutable static final class ImmutableUser {
                void use(MutableOwner owner) {
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance List<String> fromSuper = owner.fromSuper;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance List<String> implicit = owner.implicit;
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void recordPatterns_collectionComponentsOfImmutableRecords() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              record Row(List<String> names, Object other) {}
              record Outer(@ImmutableInstance Row row, Row plain) {}
              void test(@ImmutableInstance Row row, Row unknown, Object value) {
                @ImmutableInstance List<String> fromCall = row.names();
                if (row instanceof Row(var names, var other)) {
                  @ImmutableInstance List<String> fromPattern = names;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Object notCollection = other;
                }
                if (unknown instanceof Row(var names, var other)) {
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance List<String> fromUnknown = names;
                }
                if (value instanceof Outer(Row(var names, var other), Row(var plainNames, var x))) {
                  @ImmutableInstance List<String> nested = names;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance List<String> nestedPlain = plainNames;
                }
                switch (row) {
                  case Row(var names, var other) -> {
                    @ImmutableInstance List<String> fromSwitch = names;
                  }
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void recordPatterns_collectionComponentsOfImmutableRecordTypes() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              @Immutable record Row(List<String> names, Object other) {}
              record Outer(Row row) {}
              void test(Object o, Outer outer) {
                @ImmutableInstance List<String> fromCall = ((Row) o).names();
                if (o instanceof Row(var names, var other)) {
                  @ImmutableInstance List<String> fromPattern = names;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Object notCollection = other;
                }
                if (outer instanceof Outer(Row(var names, var other))) {
                  @ImmutableInstance List<String> fromNested = names;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance Object nestedNotCollection = other;
                }
                switch (o) {
                  case Row(var names, var other) -> {
                    @ImmutableInstance List<String> fromSwitch = names;
                  }
                  default -> {}
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_onViewsOfImmutableInstances() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;
            import java.util.Map;

            class Test {
              @ImmutableInstance List<String> names() { return List.of(); }
              void test(
                  @ImmutableInstance Map<String, String> map,
                  @ImmutableInstance List<String> list,
                  Map<String, String> mutableMap,
                  List<String> mutableList) {
                // BUG: Diagnostic contains: clear() looks like a mutator
                map.keySet().clear();
                // BUG: Diagnostic contains: removeIf() looks like a mutator
                map.entrySet().removeIf(entry -> true);
                // BUG: Diagnostic contains: clear() looks like a mutator
                list.subList(0, 1).clear();
                // BUG: Diagnostic contains: add() looks like a mutator
                list.reversed().add("a");
                // BUG: Diagnostic contains: clear() looks like a mutator
                names().subList(0, 1).reversed().clear();
                // BUG: Diagnostic contains: add() looks like a mutator
                Runnable adder = () -> map.values().add("a");
                map.keySet().size();
                map.get("a").trim();
                mutableMap.keySet().clear();
                mutableList.subList(0, 1).clear();
                mutableList.reversed().add("a");
                List.copyOf(mutableList).subList(0, 1).clear();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_onRecordPatternBindingsOfDeclaredImmutableRecords() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              record Row(List<String> names, StringBuilder text) {}
              void test(@ImmutableInstance Row row, Row unknown) {
                // BUG: Diagnostic contains: add() looks like a mutator
                row.names().add("a");
                if (row instanceof Row(var names, var text)) {
                  // BUG: Diagnostic contains: add() looks like a mutator
                  names.add("a");
                  text.append("a");
                }
                if (unknown instanceof Row(var names, var text)) {
                  names.add("a");
                }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void subViews_implicitReceiverIsTheEnclosingInstance() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;

            class Test {
              @Immutable abstract static class Names implements List<String> {
                @ImmutableInstance List<String> implicit() { return subList(0, 1); }
                @ImmutableInstance List<String> explicit() { return this.subList(0, 1); }
              }
              abstract static class MutableNames implements List<String> {
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> implicit() { return subList(0, 1); }
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> explicit() { return this.subList(0, 1); }
              }
            }
            """)
        .doTest();
  }

  @Test
  public void methodReferences_returnWhatTheCallWouldReturn() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.List;
            import java.util.Objects;

            class Test {
              interface FromImmutable {
                @ImmutableInstance List<String> apply(@ImmutableInstance List<String> list);
              }
              interface FromAny {
                @ImmutableInstance List<String> apply(List<String> list);
              }
              interface SubList {
                @ImmutableInstance List<String> apply(
                    @ImmutableInstance List<String> list, int from, int to);
              }
              interface BoundSubList {
                @ImmutableInstance List<String> apply(int from, int to);
              }
              void test(@ImmutableInstance List<String> immutable, List<String> mutable) {
                FromImmutable wrap = Collections::unmodifiableList;
                FromImmutable check = Objects::requireNonNull;
                FromImmutable reversed = List::reversed;
                SubList subList = List::subList;
                BoundSubList boundOk = immutable::subList;
                FromAny copy = List::copyOf;
                // BUG: Diagnostic contains: must be immutable
                FromAny wrapAny = Collections::unmodifiableList;
                // BUG: Diagnostic contains: must be immutable
                FromAny checkAny = Objects::requireNonNull;
                // BUG: Diagnostic contains: must be immutable
                FromAny reversedAny = List::reversed;
                // BUG: Diagnostic contains: must be immutable
                BoundSubList boundBad = mutable::subList;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectingAndThen_finisherReturnsWhatTheCallWouldReturn() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.HashMap;
            import java.util.List;
            import java.util.Map;
            import java.util.Objects;
            import java.util.SortedMap;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(
                  Stream<String> strings,
                  @ImmutableInstance SortedMap<List<String>, String> immutableMap,
                  SortedMap<List<String>, String> mutableMap) {
                @ImmutableInstance Object keys =
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toUnmodifiableMap(s -> s, s -> s), Map::keySet));
                @ImmutableInstance Object checked =
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toUnmodifiableList(), Objects::requireNonNull));
                @ImmutableInstance Object singleton =
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toCollection(ArrayList::new),
                            Collections::singletonList));
                @ImmutableInstance Object immutableHead =
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toCollection(ArrayList::new), immutableMap::headMap));
                @ImmutableInstance Object mutableHead =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toList(), mutableMap::headMap));
                @ImmutableInstance Object mutableKeys =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toMap(s -> s, s -> s, (a, b) -> a, HashMap::new),
                            Map::keySet));
                @ImmutableInstance Object unspecifiedKeys =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toMap(s -> s, s -> s), Map::keySet));
                @ImmutableInstance Object unspecifiedChecked =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toList(), Objects::requireNonNull));
                @ImmutableInstance Object viewOfNewList =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toCollection(ArrayList::new), List::reversed));
                @ImmutableInstance Object checkedNewList =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.toCollection(ArrayList::new), Objects::requireNonNull));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_collectorEligibilityDoesNotImposeAContract() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collections;
            import java.util.List;
            import java.util.Objects;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              interface Names { List<String> names(); }
              static List<String> collect() { return Stream.of("a").collect(Collectors.toList()); }
              void test() {
                Names source = Test::collect;
                source.names().clear();
                Runnable clearNames = source.names()::clear;
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> rejected = source.names();
                @ImmutableInstance List<String> names =
                    Stream.of("a").collect(Collectors.toUnmodifiableList());
                // BUG: Diagnostic contains: clear() looks like a mutator
                names.clear();
                Stream.of("a").collect(Collectors.toList()).add("b");
                List<String> collected = Stream.of("a").collect(Collectors.toList());
                collected.add("b");
                Runnable clear = collected::clear;
                collected.subList(0, 1).clear();
                Stream.of("a").collect(Collectors.mapping(String::trim, Collectors.toSet())).clear();
                Stream.of("a").collect(Collectors.toMap(s -> s, s -> s)).clear();
                Stream.of("a").collect(Collectors.collectingAndThen(
                    Collectors.toList(), Objects::requireNonNull)).clear();
                Stream.of("a").collect(Collectors.collectingAndThen(
                    Collectors.toList(), Collections::unmodifiableList))
                    .clear();
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> rejectedAlias = collected;
                @ImmutableInstance List<String> retained =
                    Stream.of("a").collect(Collectors.toUnmodifiableList());
                // BUG: Diagnostic contains: clear() looks like a mutator
                Runnable clearRetained = retained::clear;
                // BUG: Diagnostic contains: clear() looks like a mutator
                retained.subList(0, 1).clear();
                // BUG: Diagnostic contains: clear() looks like a mutator
                (retained = Stream.of("b").collect(Collectors.toUnmodifiableList())).clear();
                Stream.of("a").collect(Collectors.toUnmodifiableList()).clear();
                Stream.of("a").toList().clear();
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_requireAContractNotJustAnImmutableSource() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.collect.ImmutableList;
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Collections;
            import java.util.List;

            class Test {
              final List<String> field = List.of("a");
              @Immutable static final class Config {
                List<String> names() { return new ArrayList<>(); }
                void test(
                    boolean flag,
                    Config other,
                    @ImmutableInstance List<String> declared,
                    List<String> mutable) {
                  // BUG: Diagnostic contains: add() looks like a mutator
                  declared.add("a");
                  names().add("a");
                  this.names().add("a");
                  other.names().add("a");
                  List<String> alias = declared;
                  alias.add("a");
                  Runnable clearAlias = alias::clear;
                  Runnable clearCopy = List.copyOf(declared)::clear;
                  List.of("a").add("b");
                  Collections.unmodifiableList(new ArrayList<>()).add("a");
                  List<String> guava = ImmutableList.of("a");
                  guava.add("b");
                  // BUG: Diagnostic contains: clear() looks like a mutator
                  (flag ? declared : mutable).subList(0, 1).clear();
                  List<String> maybe = flag ? declared : mutable;
                  maybe.clear();
                  // BUG: Diagnostic contains: clear() looks like a mutator
                  Runnable clear = (flag ? declared : mutable)::clear;
                  List<String> assigned;
                  (assigned = List.of("a")).clear();
                  List<String> nullableImmutable = flag ? List.of("a") : null;
                  if (nullableImmutable != null) {
                    nullableImmutable.add("b");
                  }
                  List<String> base = List.of("a");
                  List<String> diamond = flag ? base : base;
                  // BUG: Diagnostic contains: must be immutable
                  @ImmutableInstance List<String> rejectedDiamond = diamond;
                  diamond.add("b");
                }
              }
              void mutateField() {
                field.add("b");
              }
            }
            """)
        .doTest();
  }

  @Test
  public void mutators_allowedOnNullableMutableMethodRefsAndCycles() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;

            class Test {
              @FunctionalInterface interface Remover { void remove(String key); }
              static void evict(String key) {}
              final List<String> a = this.b;
              final List<String> b = this.a;

              void test(boolean flag, List<String> mutable) {
                List<String> nullableMutable = flag ? new ArrayList<>() : null;
                if (nullableMutable != null) {
                  nullableMutable.add("x");
                }
                ((List<String>) null).add("x");
                Remover remover = Test::evict;
                remover.remove("k");
                @ImmutableInstance Remover annotated = Test::evict;
                // BUG: Diagnostic contains: remove() looks like a mutator
                annotated.remove("k");
                // BUG: Diagnostic contains: must be immutable
                @ImmutableInstance List<String> cyclic = a;
                a.add("x");
                mutable.add("x");
              }
            }
            """)
        .doTest();
  }

  @Test
  public void methodReferences_nullChecksReturningEitherArgument() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.List;
            import java.util.Objects;

            class Test {
              interface BothImmutable {
                @ImmutableInstance List<String> apply(
                    @ImmutableInstance List<String> value, @ImmutableInstance List<String> other);
              }
              interface FirstImmutable {
                @ImmutableInstance List<String> apply(
                    @ImmutableInstance List<String> value, List<String> other);
              }
              void test() {
                BothImmutable both = Objects::requireNonNullElse;
                // BUG: Diagnostic contains: must be immutable
                FirstImmutable first = Objects::requireNonNullElse;
              }
            }
            """)
        .doTest();
  }

  @Test
  public void biCollectors_collectingAndThenWithBiFunctionFinisher() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.Both;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import java.util.Map;
            import java.util.SortedSet;

            abstract class Test {
              @ImmutableInstance abstract Both<SortedSet<String>, String> pair(
                  Map<String, Integer> map);
              void test(BiStream<String, Integer> pairs) {
                @ImmutableInstance Object head =
                    // BUG: Diagnostic contains: must be immutable
                    pairs.collect(
                        BiCollectors.collectingAndThen(
                            BiCollectors.collectingAndThen(BiCollectors.toMap(), this::pair),
                            SortedSet::headSet));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void collectingAndThen_finisherReturningImmutableType() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.common.collect.ImmutableList;
            import com.google.errorprone.annotations.Immutable;
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.List;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              @Immutable
              static final class ImmutableRow {
                private final ImmutableList<String> names;
                ImmutableRow(List<String> names) { this.names = ImmutableList.copyOf(names); }
                List<String> names() { return names; }
              }

              static final class MutableRow {
                private final List<String> names;
                MutableRow(List<String> names) { this.names = names; }
                List<String> names() { return names; }
              }

              void test(Stream<String> strings) {
                @ImmutableInstance List<String> reversed =
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.collectingAndThen(
                                Collectors.toCollection(ArrayList::new), ImmutableList::copyOf),
                            List::reversed));
                @ImmutableInstance List<String> fromCtor =
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.collectingAndThen(
                                Collectors.toCollection(ArrayList::new), ImmutableRow::new),
                            ImmutableRow::names));
                @ImmutableInstance List<String> fromMutableCtor =
                    // BUG: Diagnostic contains: must be immutable
                    strings.collect(
                        Collectors.collectingAndThen(
                            Collectors.collectingAndThen(
                                Collectors.toCollection(ArrayList::new), MutableRow::new),
                            MutableRow::names));
              }
            }
            """)
        .doTest();
  }

  @Test
  public void jdkCollections_collectionSequencedAndSet() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.ArrayList;
            import java.util.Arrays;
            import java.util.Collection;
            import java.util.Collections;
            import java.util.LinkedHashSet;
            import java.util.List;
            import java.util.SequencedCollection;
            import java.util.SequencedSet;
            import java.util.Set;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(
                  Collection<String> input,
                  SequencedCollection<String> sequenced,
                  Set<String> set,
                  SequencedSet<String> sequencedSet,
                  Stream<String> stream) {
                @ImmutableInstance Collection<String> collectionCopy =
                    Collections.unmodifiableCollection(new ArrayList<>(input));
                @ImmutableInstance Collection<String> collectionCollected =
                    Collections.unmodifiableCollection(stream.collect(Collectors.toList()));
                @ImmutableInstance Collection<String> collectionThen =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.toList(), Collections::unmodifiableCollection));
                @ImmutableInstance Collection<String> aliasedCollection =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableCollection(input);

                @ImmutableInstance SequencedCollection<String> seqLiteral = List.of("a", "b");
                @ImmutableInstance SequencedCollection<String> seqCopy = List.copyOf(input);
                @ImmutableInstance SequencedCollection<String> seqStream = stream.toList();
                @ImmutableInstance SequencedCollection<String> seqListCopy =
                    Collections.unmodifiableSequencedCollection(new ArrayList<>(input));
                @ImmutableInstance SequencedCollection<String> seqSetCopy =
                    Collections.unmodifiableSequencedCollection(new LinkedHashSet<>(input));
                @ImmutableInstance SequencedCollection<String> seqAsList =
                    Collections.unmodifiableSequencedCollection(Arrays.asList("a", "b"));
                @ImmutableInstance SequencedCollection<String> seqCollected =
                    Collections.unmodifiableSequencedCollection(
                        stream.collect(Collectors.toList()));
                @ImmutableInstance SequencedCollection<String> seqThen =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.toCollection(LinkedHashSet::new),
                            Collections::unmodifiableSequencedCollection));
                @ImmutableInstance SequencedCollection<String> aliasedSeq =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableSequencedCollection(sequenced);

                @ImmutableInstance Set<String> setCopy =
                    Collections.unmodifiableSet(new LinkedHashSet<>(input));
                @ImmutableInstance Set<String> setCollected =
                    Collections.unmodifiableSet(stream.collect(Collectors.toSet()));
                @ImmutableInstance Set<String> setThen =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.toSet(), Collections::unmodifiableSet));
                @ImmutableInstance Set<String> aliasedSet =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableSet(set);

                @ImmutableInstance SequencedSet<String> seqSetEmpty = Collections.emptySortedSet();
                @ImmutableInstance SequencedSet<String> seqSetCopied =
                    Collections.unmodifiableSequencedSet(new LinkedHashSet<>(input));
                @ImmutableInstance SequencedSet<String> seqSetCollected =
                    Collections.unmodifiableSequencedSet(
                        stream.collect(
                            Collectors.<String, LinkedHashSet<String>>toCollection(
                                LinkedHashSet::new)));
                @ImmutableInstance SequencedSet<String> seqSetThen =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.toCollection(LinkedHashSet::new),
                            Collections::unmodifiableSequencedSet));
                @ImmutableInstance SequencedSet<String> aliasedSeqSet =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableSequencedSet(sequencedSet);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void jdkCollections_sortedAndNavigableSets() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import java.util.Collection;
            import java.util.Collections;
            import java.util.NavigableSet;
            import java.util.SortedSet;
            import java.util.TreeSet;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              void test(
                  Collection<String> input,
                  SortedSet<String> sortedSet,
                  NavigableSet<String> navigableSet,
                  Stream<String> stream) {
                @ImmutableInstance SortedSet<String> sortedEmpty = Collections.emptySortedSet();
                @ImmutableInstance SortedSet<String> sortedCopy =
                    Collections.unmodifiableSortedSet(new TreeSet<>(input));
                @ImmutableInstance SortedSet<String> sortedCollected =
                    Collections.unmodifiableSortedSet(
                        stream.collect(Collectors.toCollection(TreeSet::new)));
                @ImmutableInstance SortedSet<String> sortedThen =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.toCollection(TreeSet::new),
                            Collections::unmodifiableSortedSet));
                @ImmutableInstance SortedSet<String> aliasedSorted =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableSortedSet(sortedSet);

                @ImmutableInstance NavigableSet<String> navEmpty = Collections.emptyNavigableSet();
                @ImmutableInstance NavigableSet<String> navCopy =
                    Collections.unmodifiableNavigableSet(new TreeSet<>(input));
                @ImmutableInstance NavigableSet<String> navCollected =
                    Collections.unmodifiableNavigableSet(
                        stream.collect(Collectors.toCollection(TreeSet::new)));
                @ImmutableInstance NavigableSet<String> navThen =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.toCollection(TreeSet::new),
                            Collections::unmodifiableNavigableSet));
                @ImmutableInstance NavigableSet<String> aliasedNav =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableNavigableSet(navigableSet);
              }
            }
            """)
        .doTest();
  }

  @Test
  public void jdkCollections_mapSequencedSortedAndNavigableMaps() {
    helper.addSourceLines(
            "Test.java",
            """
            import com.google.mu.annotations.ImmutableInstance;
            import com.google.mu.util.stream.BiCollectors;
            import com.google.mu.util.stream.BiStream;
            import java.util.Collections;
            import java.util.EnumMap;
            import java.util.HashMap;
            import java.util.LinkedHashMap;
            import java.util.List;
            import java.util.Map;
            import java.util.NavigableMap;
            import java.util.SequencedMap;
            import java.util.SortedMap;
            import java.util.TreeMap;
            import java.util.stream.Collectors;
            import java.util.stream.Stream;

            class Test {
              enum Key { A, B }

              void test(
                  Map<String, String> map,
                  EnumMap<Key, String> enumMap,
                  SequencedMap<String, String> sequencedMap,
                  SortedMap<String, String> sortedMap,
                  NavigableMap<String, String> navigableMap,
                  Stream<String> stream,
                  BiStream<String, String> biStream) {
                @ImmutableInstance Map<String, String> mergedMap =
                    stream.collect(Collectors.toUnmodifiableMap(s -> s, s -> s, (a, b) -> b));
                @ImmutableInstance Map<String, String> hashMapCopy =
                    Collections.unmodifiableMap(new HashMap<>(map));
                @ImmutableInstance Map<Key, String> enumMapCopy =
                    Collections.unmodifiableMap(new EnumMap<>(enumMap));
                @ImmutableInstance Map<Integer, List<String>> groupedMap =
                    Collections.unmodifiableMap(
                        stream.collect(Collectors.groupingBy(String::length)));
                @ImmutableInstance Map<Boolean, List<String>> partitionedMap =
                    Collections.unmodifiableMap(
                        stream.collect(Collectors.partitioningBy(String::isEmpty)));
                @ImmutableInstance Map<String, String> collectedMapThen =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.toMap(s -> s, s -> s), Collections::unmodifiableMap));
                @ImmutableInstance Map<Boolean, List<String>> partitionedMapThen =
                    stream.collect(
                        Collectors.collectingAndThen(
                            Collectors.partitioningBy(String::isEmpty),
                            Collections::unmodifiableMap));
                @ImmutableInstance Map<String, String> biCollectedMap =
                    Collections.unmodifiableMap(biStream.collect(Collectors::toMap));
                @ImmutableInstance Map<String, String> biCollectedMapThen =
                    biStream.collect(
                        BiCollectors.collectingAndThen(
                            Collectors::toMap, Collections::unmodifiableMap));
                @ImmutableInstance Map<String, String> aliasedMap =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableMap(map);

                @ImmutableInstance SequencedMap<String, String> seqMapEmpty =
                    Collections.emptySortedMap();
                @ImmutableInstance SequencedMap<String, String> seqMapCopy =
                    Collections.unmodifiableSequencedMap(new LinkedHashMap<>(map));
                @ImmutableInstance SequencedMap<String, String> aliasedSeqMap =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableSequencedMap(sequencedMap);

                @ImmutableInstance SortedMap<String, String> sortedMapEmpty =
                    Collections.emptySortedMap();
                @ImmutableInstance SortedMap<String, String> sortedMapCopy =
                    Collections.unmodifiableSortedMap(new TreeMap<>(map));
                @ImmutableInstance SortedMap<String, String> aliasedSortedMap =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableSortedMap(sortedMap);

                @ImmutableInstance NavigableMap<String, String> navMapEmpty =
                    Collections.emptyNavigableMap();
                @ImmutableInstance NavigableMap<String, String> navMapCopy =
                    Collections.unmodifiableNavigableMap(new TreeMap<>(map));
                @ImmutableInstance NavigableMap<String, String> aliasedNavMap =
                    // BUG: Diagnostic contains: must be immutable
                    Collections.unmodifiableNavigableMap(navigableMap);
              }
            }
            """)
        .doTest();
  }
}
