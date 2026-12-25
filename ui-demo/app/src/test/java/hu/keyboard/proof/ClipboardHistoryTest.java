// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.Test;

public final class ClipboardHistoryTest {
  /** Stand for the encryption, which only a phone has. */
  private static final UnaryOperator<String>
      SEAL = text -> Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)),
      OPEN = text -> new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8);

  private static List<String> texts(ClipboardHistory history) {
    return history.items().stream().map(ClipboardHistory.Item::text).collect(java.util.stream.Collectors.toList());
  }

  @Test
  public void newestCopyComesFirstAndCopyingAgainMovesItUp() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("first synthetic", 1, false);
    history.add("second synthetic", 2, false);
    history.add("first synthetic", 3, false);
    assertEquals(List.of("first synthetic", "second synthetic"), texts(history));
    assertEquals(3, history.items().get(0).time());
  }

  @Test
  public void blankAndOversizedCopiesAreNotKept() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("  \n ", 1, false);
    history.add(null, 2, false);
    history.add("x".repeat(ClipboardHistory.MAX_CHARS + 1), 3, false);
    assertTrue(history.items().isEmpty());
  }

  @Test
  public void pinnedItemsStayOnTopAndAreNeverPushedOut() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("keep me", 0, false);
    history.togglePin("keep me");
    for (int i = 1; i <= ClipboardHistory.LIMIT + 5; i++) history.add("synthetic " + i, i, false);
    assertEquals(ClipboardHistory.LIMIT, history.items().size());
    assertEquals("keep me", history.items().get(0).text());
    assertTrue(history.items().get(0).pinned());
    assertEquals("synthetic " + (ClipboardHistory.LIMIT + 5), history.items().get(1).text());
    assertFalse(texts(history).contains("synthetic 1"));
  }

  @Test
  public void unpinningReturnsTheItemToTheTopOfTheRecentItems() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("a", 1, false);
    history.add("b", 2, false);
    history.add("c", 3, false);
    history.togglePin("a");
    history.togglePin("b");
    assertEquals(List.of("b", "a", "c"), texts(history));
    assertEquals(2, history.pinnedCount());
    history.togglePin("b");
    assertEquals(List.of("a", "b", "c"), texts(history));
    assertEquals(1, history.pinnedCount());
  }

  @Test
  public void copyingAPinnedItemAgainKeepsItPinned() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("pinned", 1, false);
    history.togglePin("pinned");
    history.add("other", 2, false);
    history.add("pinned", 3, false);
    assertEquals(List.of("pinned", "other"), texts(history));
    assertTrue(history.items().get(0).pinned());
  }

  @Test
  public void aDeletedClipIsNotAddedAgainWhileItIsStillOnTheClipboard() {
    ClipboardHistory history = new ClipboardHistory();
    assertFalse(history.seen("t100"));
    history.add("synthetic", 1, false);
    history.remove("synthetic");
    assertTrue(history.seen("t100"));
    assertFalse(history.seen("t200"));
  }

  @Test
  public void roundTripKeepsTextOrderPinsAndTheLastSeenClip() {
    ClipboardHistory history = new ClipboardHistory();
    history.seen("t42");
    history.add("line one\nline two\twith tab \\ and backslash\r", 10, false);
    history.add("plain", 20, false);
    history.togglePin("plain");
    ClipboardHistory copy = ClipboardHistory.decode(history.encode(SEAL), OPEN);
    assertEquals(history.items(), copy.items());
    assertTrue(copy.seen("t42"));
  }

  @Test
  public void damagedDataGivesAnEmptyOrPartialList() {
    assertTrue(ClipboardHistory.decode("not a history", OPEN).items().isEmpty());
    assertTrue(ClipboardHistory.decode(null, OPEN).items().isEmpty());
    ClipboardHistory partial =
        ClipboardHistory.decode("clipboard-v1\nt1\nbad line\nx\t0\tbroken time\n5\t0\tkept\n", OPEN);
    assertEquals(List.of("kept"), texts(partial));
  }

  @Test
  public void passwordsAndCodesAreKeptButNotAsPlainText() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("oldest", 1, false);
    history.add("synthetic password\twith a tab", 2, true);
    history.add("between", 3, false);
    history.add("123 456", 4, true);
    history.togglePin("synthetic password\twith a tab");
    String saved = history.encode(SEAL);
    assertFalse(saved, saved.contains("password") || saved.contains("123 456"));
    assertEquals(history.items(), ClipboardHistory.decode(saved, OPEN).items());
    // On a phone without a working keystore they last until the app ends, and the rest stays.
    ClipboardHistory without = ClipboardHistory.decode(history.encode(text -> ""), text -> "");
    assertEquals(List.of("between", "oldest"), texts(without));
    assertEquals("The same for what another phone encrypted",
        List.of("between", "oldest"), texts(ClipboardHistory.decode(saved, text -> "")));
  }

  @Test
  public void whatWasASecretOnceStaysOne() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("synthetic password", 1, true);
    history.add("synthetic password", 2, false);
    history.togglePin("synthetic password");
    assertTrue(history.items().get(0).secret());
    assertFalse(history.encode(SEAL).contains("password"));
  }

  @Test
  public void listsFromEarlierVersionsAreRead() {
    ClipboardHistory old = ClipboardHistory.decode("clipboard-v1\nt7\n5\t1\tpinned\n6\t0\tplain\n", OPEN);
    assertEquals(List.of("pinned", "plain"), texts(old));
    assertTrue(old.items().get(0).pinned());
    assertTrue(old.seen("t7"));
  }
}
