/*****************************************************************************
 * ------------------------------------------------------------------------- *
 * Licensed under the Apache License, Version 2.0 (the "License");           *
 * you may not use this file except in compliance with the License.          *
 * You may obtain a copy of the License at                                   *
 *                                                                           *
 * http://www.apache.org/licenses/LICENSE-2.0                                *
 *                                                                           *
 * Unless required by applicable law or agreed to in writing, software       *
 * distributed under the License is distributed on an "AS IS" BASIS,         *
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  *
 * See the License for the specific language governing permissions and       *
 * limitations under the License.                                            *
 *****************************************************************************/
package com.google.mu.benchmarks;

import static com.google.common.truth.Truth.assertThat;

import com.google.mu.util.StringFormat;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.concurrent.TimeUnit;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;
import org.openjdk.jmh.Main;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/**
 * Benchmarks direct varargs {@link StringFormat#format(Object...)} calls (0 and 9 arguments)
 * across argument types and lengths.
 *
 * <p>Results on JMH 1.37, JDK 24.0.1, arm64 macOS; 3 forks, 3x1s warmup, 5x1s measurement. Each
 * cell is the median ns/op of the 15 measured iterations. "Before" appends to a default-sized
 * {@code StringBuilder}; "Pre-sized" reserves the fragment lengths plus the exact length of each
 * {@code String} argument and 16 chars for any other argument. Speedup is {@code before /
 * pre-sized - 1}.
 *
 * <pre>{@code
 * Benchmark                Before   Pre-sized   Speedup
 * zeroArgs                    9.0         6.4      +41%
 * nineArgs_shortStrings      82.5        76.0       +9%
 * nineArgs_mediumStrings     89.3        73.7      +21%
 * nineArgs_longStrings      149.1        91.0      +64%
 * nineArgs_charSequences    125.7       108.1      +16%
 * nineArgs_smallInts         92.8       102.9      -10%
 * nineArgs_largeNumbers     301.2       291.7       +3%
 * nineArgs_shortObjects     120.6        87.7      +37%
 * nineArgs_longObjects      135.3       120.5      +12%
 * nineArgs_mixed            124.8       161.2      -23%
 * }</pre>
 *
 * <p>The pre-sized {@code nineArgs_shortStrings} iterations alternated between about 71 ns and
 * about 115 ns, so that cell is less reliable than the others. The cause of the {@code
 * nineArgs_mixed} slowdown is not known.
 */
@RunWith(JUnit4.class)
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1, timeUnit = TimeUnit.SECONDS)
@Measurement(iterations = 5, time = 1, timeUnit = TimeUnit.SECONDS)
@Fork(2)
public class StringFormatVarargsBenchmark {

  private static final StringFormat FORMAT_0 =
      new StringFormat("Operation completed successfully");
  private static final StringFormat FORMAT_9_COMMA =
      new StringFormat("{a}, {b}, {c}, {d}, {e}, {f}, {g}, {h}, {i}");
  private static final StringFormat FORMAT_9_PLUS =
      new StringFormat("{a} + {b} + {c} + {d} + {e} + {f} + {g} + {h} + {i}");
  private static final StringFormat FORMAT_9_KV =
      new StringFormat(
          "id={id}, user={user}, email={email}, host={host}, path={path},"
              + " method={method}, status={status}, region={region}, trace={trace}");
  private static final StringFormat FORMAT_9_MIXED =
      new StringFormat(
          "user={user}, id={id}, active={active}, score={score}, tag={tag},"
              + " count={count}, grade={grade}, note={note}, obj={obj}");

  private Object[] nineShortStrings;
  private Object[] nineMediumStrings;
  private Object[] nineLongStrings;
  private Object[] nineCharSequences;
  private Object[] nineSmallInts;
  private Object[] nineLargeNumbers;
  private Object[] nineShortObjects;
  private Object[] nineLongObjects;
  private Object[] nineMixed;

  @Before
  @Setup
  public void setupBenchmark() {
    nineShortStrings =
        new Object[] {"one", "two", "three", "four", "five", "six", "seven", "eight", "nine"};
    nineMediumStrings =
        new Object[] {
          "req-1234567890",
          "alice_smith",
          "alice.smith@example.com",
          "api.internal.example.com",
          "/v2/projects/demo/items",
          "POST",
          "200_OK",
          "us-central1",
          "trace-abcdef1234567890"
        };
    nineLongStrings = new Object[9];
    for (int i = 0; i < 9; i++) {
      nineLongStrings[i] = ("segment-" + i + "-").repeat(8);
    }
    nineCharSequences = new Object[9];
    for (int i = 0; i < 9; i++) {
      nineCharSequences[i] = new StringBuilder((String) nineMediumStrings[i]);
    }
    nineSmallInts = new Object[] {1, 2, 3, 4, 5, 6, 7, 8, 9};
    nineLargeNumbers =
        new Object[] {
          Long.MAX_VALUE,
          Long.MIN_VALUE,
          Integer.MIN_VALUE,
          123456789012345L,
          987654321,
          3.141592653589793,
          -1.23456789E12,
          BigInteger.valueOf(1234567890123456789L),
          new BigDecimal("12345.6789012345")
        };
    nineShortObjects = new Object[9];
    nineLongObjects = new Object[9];
    for (int i = 0; i < 9; i++) {
      nineShortObjects[i] = new Tag("tag-" + i);
      nineLongObjects[i] = new Tag(("object-payload-" + i + "-").repeat(3));
    }
    nineMixed =
        new Object[] {
          "alice_smith",
          9876543210123L,
          Boolean.TRUE,
          99.95,
          "premium-tier",
          42,
          'A',
          null,
          new Tag("request-context-abc-12345")
        };
  }

  @Benchmark
  public String zeroArgs() {
    return FORMAT_0.format();
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_shortStrings() {
    Object[] a = nineShortStrings;
    return FORMAT_9_COMMA.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_mediumStrings() {
    Object[] a = nineMediumStrings;
    return FORMAT_9_KV.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_longStrings() {
    Object[] a = nineLongStrings;
    return FORMAT_9_KV.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_charSequences() {
    Object[] a = nineCharSequences;
    return FORMAT_9_KV.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_smallInts() {
    Object[] a = nineSmallInts;
    return FORMAT_9_PLUS.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_largeNumbers() {
    Object[] a = nineLargeNumbers;
    return FORMAT_9_PLUS.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_shortObjects() {
    Object[] a = nineShortObjects;
    return FORMAT_9_COMMA.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_longObjects() {
    Object[] a = nineLongObjects;
    return FORMAT_9_COMMA.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Benchmark
  @SuppressWarnings("StringFormatArgsCheck")
  public String nineArgs_mixed() {
    Object[] a = nineMixed;
    return FORMAT_9_MIXED.format(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8]);
  }

  @Test
  public void verifyBenchmarkOutputs() {
    assertThat(zeroArgs()).isEqualTo("Operation completed successfully");
    assertThat(nineArgs_shortStrings())
        .isEqualTo("one, two, three, four, five, six, seven, eight, nine");
    assertThat(nineArgs_mediumStrings())
        .isEqualTo(
            "id=req-1234567890, user=alice_smith, email=alice.smith@example.com,"
                + " host=api.internal.example.com, path=/v2/projects/demo/items, method=POST,"
                + " status=200_OK, region=us-central1, trace=trace-abcdef1234567890");
    assertThat(nineArgs_charSequences()).isEqualTo(nineArgs_mediumStrings());
    assertThat(nineArgs_longStrings()).startsWith("id=segment-0-segment-0-");
    assertThat(nineArgs_smallInts()).isEqualTo("1 + 2 + 3 + 4 + 5 + 6 + 7 + 8 + 9");
    assertThat(nineArgs_largeNumbers())
        .isEqualTo(
            "9223372036854775807 + -9223372036854775808 + -2147483648 + 123456789012345 +"
                + " 987654321 + 3.141592653589793 + -1.23456789E12 + 1234567890123456789 +"
                + " 12345.6789012345");
    assertThat(nineArgs_shortObjects())
        .isEqualTo("tag-0, tag-1, tag-2, tag-3, tag-4, tag-5, tag-6, tag-7, tag-8");
    assertThat(nineArgs_longObjects()).startsWith("object-payload-0-");
    assertThat(nineArgs_mixed())
        .isEqualTo(
            "user=alice_smith, id=9876543210123, active=true, score=99.95, tag=premium-tier,"
                + " count=42, grade=A, note=null, obj=request-context-abc-12345");
  }

  private static final class Tag {
    private final String value;

    Tag(String value) {
      this.value = value;
    }

    @Override
    public String toString() {
      return value;
    }
  }

  public static void main(String[] args) throws Exception {
    Main.main(args);
  }
}
