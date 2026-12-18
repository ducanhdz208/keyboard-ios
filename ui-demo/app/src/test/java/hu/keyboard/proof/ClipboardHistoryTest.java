// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class ClipboardHistoryTest {
  private static List<String> texts(ClipboardHistory history) {
    return history.items().stream().map(ClipboardHistory.Item::text).collect(java.util.stream.Collectors.toList());
  }

  @Test
  public void newestCopyComesFirstAndCopyingAgainMovesItUp() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("first synthetic", 1);
    history.add("second synthetic", 2);
    history.add("first synthetic", 3);
    assertEquals(List.of("first synthetic", "second synthetic"), texts(history));
    assertEquals(3, history.items().get(0).time());
  }

  @Test
  public void blankAndOversizedCopiesAreNotKept() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("  \n ", 1);
    history.add(null, 2);
    history.add("x".repeat(ClipboardHistory.MAX_CHARS + 1), 3);
    assertTrue(history.items().isEmpty());
  }

  @Test
  public void pinnedItemsStayOnTopAndAreNeverPushedOut() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("keep me", 0);
    history.togglePin("keep me");
    for (int i = 1; i <= ClipboardHistory.LIMIT + 5; i++) history.add("synthetic " + i, i);
    assertEquals(ClipboardHistory.LIMIT, history.items().size());
    assertEquals("keep me", history.items().get(0).text());
    assertTrue(history.items().get(0).pinned());
    assertEquals("synthetic " + (ClipboardHistory.LIMIT + 5), history.items().get(1).text());
    assertFalse(texts(history).contains("synthetic 1"));
  }

  @Test
  public void unpinningReturnsTheItemToTheTopOfTheRecentItems() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("a", 1);
    history.add("b", 2);
    history.add("c", 3);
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
    history.add("pinned", 1);
    history.togglePin("pinned");
    history.add("other", 2);
    history.add("pinned", 3);
    assertEquals(List.of("pinned", "other"), texts(history));
    assertTrue(history.items().get(0).pinned());
  }

  @Test
  public void aDeletedClipIsNotAddedAgainWhileItIsStillOnTheClipboard() {
    ClipboardHistory history = new ClipboardHistory();
    assertFalse(history.seen("t100"));
    history.add("synthetic", 1);
    history.remove("synthetic");
    assertTrue(history.seen("t100"));
    assertFalse(history.seen("t200"));
  }

  @Test
  public void roundTripKeepsTextOrderPinsAndTheLastSeenClip() {
    ClipboardHistory history = new ClipboardHistory();
    history.seen("t42");
    history.add("line one\nline two\twith tab \\ and backslash\r", 10);
    history.add("plain", 20);
    history.togglePin("plain");
    ClipboardHistory copy = ClipboardHistory.decode(history.encode());
    assertEquals(history.items(), copy.items());
    assertTrue(copy.seen("t42"));
  }

  @Test
  public void damagedDataGivesAnEmptyOrPartialList() {
    assertTrue(ClipboardHistory.decode("not a history").items().isEmpty());
    assertTrue(ClipboardHistory.decode(null).items().isEmpty());
    ClipboardHistory partial =
        ClipboardHistory.decode("clipboard-v1\nt1\nbad line\nx\t0\tbroken time\n5\t0\tkept\n");
    assertEquals(List.of("kept"), texts(partial));
  }
}
