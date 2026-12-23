/*****************************************************************************
 * Copyright (C) google.com                                                  *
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
package com.google.common.labs.parse;

import static com.google.common.labs.parse.Utils.checkArgument;
import static com.google.mu.util.stream.MoreStreams.iterateOnce;
import static java.util.Objects.requireNonNull;

import com.google.common.labs.regex.RegexPattern;
import com.google.mu.util.CharPredicate;
import com.google.mu.util.Substring;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** An abstraction over sequentially read characters. */
abstract class CharInput {
  int nestingLevel = 0;
  BacktrackingFuse backtrackingFuse = new BacktrackingFuse();

  /**
   * Reads the character at {@code index}, or returns -1 if {@code index} is at or past EOF.
   *
   * <p>{@code char} is unsigned, so a real character always widens into {@code [0, 65535]} and can
   * never be confused with the -1 sentinel. This mirrors the convention of {@link
   * java.io.Reader#read()}.
   */
  abstract int charAtOrEof(int index);

  /** Returns the index of {@code str} starting from {@code fromIndex}, or -1 if not found. */
  abstract int indexOf(String str, int fromIndex);

  /**
   * Returns the index of {@code str} lying entirely within {@code [fromIndex, untilIndex)}, or -1 if
   * not found. {@code untilIndex} can be past EOF.
   */
  abstract int indexOf(String str, int fromIndex, int untilIndex);

  /**
   * Matches the given regex pattern starting from {@code start} index. Returns null if no match is
   * found.
   */
  abstract RegexMatch match(Pattern pattern, RegexPattern.Metadata metadata, int start);

  /**
   * A successful regex match. {@code endIndex} is the exclusive end index in the input, which can
   * differ from {@code matcher.end()} for Reader-based input.
   */
  record RegexMatch(Matcher matcher, int endIndex) {
    String group(int group) {
      return matcher.group(group);
    }
  }

  final boolean startsWith(CharPredicate predicate, int index) {
    int c = charAtOrEof(index);
    return c >= 0 && predicate.test((char) c);
  }

  /** Do the characters starting from {@code index} start with {@code prefix}? */
  abstract boolean startsWith(String prefix, int index);

  /** Do the characters starting from {@code index} start with {@code prefix}, case insensitive? */
  abstract boolean startsWithCaseInsensitive(String prefix, int index);

  /** Is {@code index} the end of the input? */
  abstract boolean isEof(int index);

  final boolean isInRange(int index) {
    return !isEof(index);
  }

  /** Returns a snippet of string starting from {@code index} with at most {@code maxChars}. */
  abstract String snippet(int index, int maxChars);

  /**
   * Appends the characters in {@code [fromIndex, untilIndex)} to {@code builder}. It's assumed that
   * these characters have been read.
   */
  abstract void appendTo(StringBuilder builder, int fromIndex, int untilIndex);

  /** characters before {@code checkpointIndex} are no longer needed. */
  void markCheckpoint(int checkpointIndex) {
    backtrackingFuse = new BacktrackingFuse();
  }

  /**
   * Skips consecutive characters starting from {@code fromIndex} matching {@code condition} and
   * returns the ending index (first non-matching index or EOF).
   */
  abstract int skipWhile(CharPredicate condition, int from);

  /**
   * Returns the source position of the character at {@code at}. It's assumed that the index {@code
   * at} has been read.
   */
  abstract String sourcePosition(int at);

  /** An input backed by in-memory string. */
  static CharInput from(String text) {
    requireNonNull(text);
    return new CharInput() {
      @Override int charAtOrEof(int index) {
        return index < text.length() ? text.charAt(index) : -1;
      }

      @Override int indexOf(String str, int fromIndex) {
        return text.indexOf(str, fromIndex);
      }

      @Override int indexOf(String str, int fromIndex, int untilIndex) {
        return text.indexOf(str, fromIndex, Math.min(untilIndex, text.length()));
      }

      @Override RegexMatch match(Pattern pattern, RegexPattern.Metadata metadata, int start) {
        Matcher matcher = pattern.matcher(text);
        matcher.region(start, text.length());
        return matcher.lookingAt() ? new RegexMatch(matcher, matcher.end()) : null;
      }

      @Override boolean startsWith(String prefix, int index) {
        return text.startsWith(prefix, index);
      }

      @Override boolean startsWithCaseInsensitive(String prefix, int index) {
        // shorter.regionMatches(..., longer, ...) appears to be faster, according to benchmark.
        return prefix.regionMatches(/* ignoreCase= */ true, 0, text, index, prefix.length());
      }

      @Override int skipWhile(CharPredicate condition, int from) {
        return condition.skipLeading(text, from);
      }

      @Override boolean isEof(int index) {
        return index >= text.length();
      }

      @Override String snippet(int index, int maxLength) {
        return text.substring(index, Math.min(text.length(), index + maxLength));
      }

      @Override void appendTo(StringBuilder builder, int fromIndex, int untilIndex) {
        builder.append(text, fromIndex, untilIndex);
      }

      @Override String sourcePosition(int at) {
        int line = 1;
        int lineStartIndex = 0;
        for (Substring.Match match :
            iterateOnce(Substring.all('\n').match(text).takeWhile(m -> m.index() < at))) {
          lineStartIndex = match.index() + 1;
          line++;
        }
        return line + ":" + (at - lineStartIndex + 1);
      }
    };
  }

  /** A lazily-loaded input from {@code reader}. */
  static CharInput from(Reader reader) {
    return from(reader, /* bufferSize= */ 8192, /* compactionThreshold= */ 128 * 1024);
  }

  /**
   * A lazily-loaded input from {@code reader}.
   *
   * @param compactionThreshold compact the buffer if we have this number of chars no longer needed.
   */
  static CharInput from(Reader reader, int bufferSize, int compactionThreshold) {
    requireNonNull(reader);
    return new CharInput() {
      private final char[] temp = new char[bufferSize];
      private final StringBuilder chars = new StringBuilder();
      private int garbageCharCount = 0;

      @Override int charAtOrEof(int index) {
        ensureCharCount(index + 1);
        int p = toPhysicalIndex(index);
        return p < chars.length() ? chars.charAt(p) : -1;
      }

      @Override int indexOf(String str, int fromIndex) {
        checkArgument(fromIndex >= garbageCharCount, "fromIndex < %s", garbageCharCount);
        for (int i = fromIndex; ; ) {
          ensureCharCount(i + str.length());
          int fromPhysicalIndex = toPhysicalIndex(i);
          // If after expansion, we don't have enough chars, we've reached the end.
          if (fromPhysicalIndex + str.length() > chars.length()) {
            return -1;
          }
          int foundPhysicalIndex = chars.indexOf(str, fromPhysicalIndex);
          // if String.indeexOf() has found it, translate the physical index back to logical.
          if (foundPhysicalIndex >= fromPhysicalIndex) {
            return toLogicalIndex(foundPhysicalIndex);
          }
          // Assuming `str` is 5 chars, when we load the next page of characters, we can resume the
          // scan with the last 4 chars in the current page, just in case. All other chars are
          // provably useless.
          i = toLogicalIndex(chars.length() - str.length() + 1);
        }
      }

      @Override int indexOf(String str, int fromIndex, int untilIndex) {
        ensureCharCount(untilIndex);
        int from = toPhysicalIndex(fromIndex);
        int to = Math.min(toPhysicalIndex(untilIndex), chars.length());
        if (to - from < str.length()) {
          return -1;
        }
        // chars.indexOf() would scan all loaded chars past untilIndex.
        int found = chars.substring(from, to).indexOf(str);
        return found < 0 ? -1 : toLogicalIndex(from + found);
      }

      @Override RegexMatch match(Pattern pattern, RegexPattern.Metadata metadata, int start) {
        long requiredCharCount = (long) start + metadata.maxSize();
        if (requiredCharCount >= Integer.MAX_VALUE) {
          throw new UnsupportedOperationException(
              "regex with unbounded matching size is not supported on Reader-based input: "
                  + pattern);
        }
        ensureCharCount((int) requiredCharCount);
        Matcher matcher = pattern.matcher(chars);
        matcher.region(toPhysicalIndex(start), chars.length());
        return matcher.lookingAt() ? new RegexMatch(matcher, toLogicalIndex(matcher.end())) : null;
      }

      @Override boolean startsWith(String prefix, int index) {
        ensureCharCount(index + prefix.length());
        index = toPhysicalIndex(index);
        if (chars.length() < index + prefix.length()) {
          return false;
        }
        for (int i = 0; i < prefix.length(); i++) {
          if (prefix.charAt(i) != chars.charAt(index + i)) {
            return false;
          }
        }
        return true;
      }

      @Override boolean startsWithCaseInsensitive(String prefix, int index) {
        ensureCharCount(index + prefix.length());
        index = toPhysicalIndex(index);
        if (chars.length() < index + prefix.length()) {
          return false;
        }
        for (int i = 0; i < prefix.length(); i++) {
          char c1 = chars.charAt(index + i);
          char c2 = prefix.charAt(i);
          if (c1 == c2) {
            continue;
          }
          char u1 = Character.toUpperCase(c1);
          char u2 = Character.toUpperCase(c2);
          if (u1 == u2 || Character.toLowerCase(u1) == Character.toLowerCase(u2)) {
            continue;
          }
          return false;
        }
        return true;
      }

      @Override int skipWhile(CharPredicate condition, int from) {
        checkArgument(from >= garbageCharCount, "fromIndex < %s", garbageCharCount);
        for (int i = from; ; ) {
          ensureCharCount(i + 4);
          int p = toPhysicalIndex(i);
          if (p >= chars.length()) {
            return i;
          }
          int matched = condition.skipLeading(chars, p);
          i = toLogicalIndex(matched);
          if (matched < chars.length()) {
            return i;
          }
          int prevLen = chars.length();
          ensureCharCount(i + 1);
          if (chars.length() == prevLen) {
            return i;
          }
        }
      }

      @Override boolean isEof(int index) {
        ensureCharCount(index + 1);
        return toPhysicalIndex(index) >= chars.length();
      }

      @Override String snippet(int index, int maxLength) {
        ensureCharCount(index + maxLength);
        index = toPhysicalIndex(index);
        return chars.substring(index, Math.min(chars.length(), index + maxLength));
      }

      @Override void appendTo(StringBuilder builder, int fromIndex, int untilIndex) {
        builder.append(chars, toPhysicalIndex(fromIndex), toPhysicalIndex(untilIndex));
      }

      @Override void markCheckpoint(int checkpointIndex) {
        super.markCheckpoint(checkpointIndex);
        int unused = checkpointIndex - garbageCharCount;
        if (unused > compactionThreshold) {
          chars.delete(0, unused);
          garbageCharCount += unused;
        }
      }

      @Override String sourcePosition(int at) {
        return garbageCharCount > 0
            ? Integer.toString(at)
            : from(chars.toString()).sourcePosition(at);
      }

      private int toPhysicalIndex(int index) {
        index -= garbageCharCount;
        if (index < 0) {
          throw new IndexOutOfBoundsException("index must be at least " + garbageCharCount);
        }
        return index;
      }

      private int toLogicalIndex(int physical) {
        return garbageCharCount + physical;
      }

      private void ensureCharCount(int charCount) {
        for (int missing = charCount - garbageCharCount - chars.length(); missing > 0; ) {
          try {
            int loaded = reader.read(temp);
            if (loaded <= 0) { // no more to load
              break;
            }
            chars.append(temp, 0, loaded);
            missing -= loaded;
          } catch (IOException e) {
            throw new UncheckedIOException(e);
          }
        }
      }
    };
  }

  /** A fuse that will blow at excessive backtracking from recursive {@link Parser.Rule}s. */
  static final class BacktrackingFuse {
    private static final int MAX_BUDGET = maxBudget();
    private static final int MAX_TRACKED_INDEXES = 8192;

    private int indexWatermark = -1;
    private int budget = MAX_BUDGET;
    private Map<Integer, int[]> counts;

    /// Records a [Parser.Rule] entry at `index` and returns true if it trips the fuse.
    ///
    /// Entries are paid from a budget that refills as rules start further into the input. With the
    /// budget used up, entries are counted per index instead.
    boolean blowsAt(int index) {
      int reentryLimitPerIndex = 100;
      if (index > indexWatermark) {
        long refill = ((long) index - indexWatermark) * reentryLimitPerIndex;
        budget = (int) Math.min(MAX_BUDGET, budget + refill);
        indexWatermark = index;
        if (budget == MAX_BUDGET) {
          counts = null;
        }
      }
      if (budget > 0) {
        --budget;
        return false;
      }
      if (counts == null) {
        counts = new HashMap<>();
      } else if (counts.size() >= MAX_TRACKED_INDEXES) {
        counts.clear();
      }
      return ++counts.computeIfAbsent(index, k -> new int[1])[0] > reentryLimitPerIndex;
    }

    @SuppressWarnings("AssignmentExpression")
    private static int maxBudget() {
      int budget = 1000;
      // With assertions enabled (usually in tests), use a tiny budget so that entries are counted
      // per index almost at once, and poorly factored grammars are caught on small inputs.
      assert (budget = 2) >= 0;
      return budget;
    }
  }
}
