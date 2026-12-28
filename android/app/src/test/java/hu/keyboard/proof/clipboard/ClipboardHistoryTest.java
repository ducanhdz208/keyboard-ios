// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.clipboard;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.Test;

public final class ClipboardHistoryTest {
  /** Stand for the keystore, which only a phone has. */
  private static final UnaryOperator<String>
      SEAL = text -> Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8)),
      OPEN = text -> new String(Base64.getDecoder().decode(text), StandardCharsets.UTF_8);

  private static String fail(String text) {
    throw new AssertionError("Nothing is encrypted on its own any more: " + text);
  }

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
    history.add("synthetic password", 30, true);
    ClipboardHistory copy = ClipboardHistory.decode(history.encode(), text -> fail(text));
    assertEquals(history.items(), copy.items());
    assertTrue(copy.items().get(1).secret());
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
  public void whatWasASecretOnceStaysOne() {
    ClipboardHistory history = new ClipboardHistory();
    history.add("synthetic password", 1, true);
    history.add("synthetic password", 2, false);
    history.togglePin("synthetic password");
    assertTrue(history.items().get(0).secret());
  }

  @Test
  public void listsFromEarlierVersionsAreRead() {
    ClipboardHistory old = ClipboardHistory.decode("clipboard-v1\nt7\n5\t1\tpinned\n6\t0\tplain\n", OPEN);
    assertEquals(List.of("pinned", "plain"), texts(old));
    assertTrue(old.items().get(0).pinned());
    assertTrue(old.seen("t7"));
  }

  /** It had the secrets apart from the list, and only them encrypted. */
  @Test
  public void theSecondVersionIsReadToo() {
    String sealed = SEAL.apply("synthetic password\\twith a tab\n123 456\n");
    String saved = "clipboard-v2\nt7\n" + sealed + "\n2\t3\t\n4\t2\t\n3\t0\tbetween\n1\t0\toldest\n";
    ClipboardHistory history = ClipboardHistory.decode(saved, OPEN);
    assertEquals(List.of("synthetic password\twith a tab", "123 456", "between", "oldest"), texts(history));
    assertTrue(history.items().get(0).pinned());
    assertTrue(history.items().get(1).secret());
    assertFalse(history.items().get(2).secret());
    assertEquals("What another phone encrypted is lost, the rest stays",
        List.of("between", "oldest"), texts(ClipboardHistory.decode(saved, text -> "")));
  }

  private static ClipboardHistory saved() {
    ClipboardHistory saved = new ClipboardHistory();
    saved.seen("t1");
    saved.add("old pinned", 1, false);
    saved.togglePin("old pinned");
    saved.add("old", 2, true);
    saved.add("older copy", 1, false);
    return saved;
  }

  /** The keystore was busy at the start; meanwhile the user has gone on copying. */
  @Test
  public void aListThatIsReadLateKeepsWhatWasCopiedSince() {
    ClipboardHistory history = ClipboardHistory.unreadable();
    assertTrue(history.unread() && history.copy().unread());
    assertFalse(history.seen("t2"));
    history.add("new", 3, false);
    history.add("new pinned", 4, false);
    history.togglePin("new pinned");
    history.add("old", 5, false);
    history.recover(saved());
    assertFalse(history.unread());
    assertEquals(List.of("new pinned", "old pinned", "old", "new", "older copy"), texts(history));
    assertTrue("Still a secret", history.items().get(2).secret());
    assertTrue(history.seen("t2"));
    history.recover(saved());
    assertEquals("Only once", 5, history.items().size());
  }

  /** What is on the clipboard was seen before the start: it may have been deleted from the list since. */
  @Test
  public void theClipOfBeforeIsNoNewCopy() {
    ClipboardHistory history = ClipboardHistory.unreadable();
    assertFalse(history.seen("t1"));
    history.add("deleted once", 9, false);
    history.recover(saved());
    assertEquals(texts(saved()), texts(history));
    ClipboardHistory untouched = ClipboardHistory.unreadable();
    untouched.recover(saved());
    assertTrue("It is not added again later either", untouched.seen("t1"));
    ClipboardHistory without = ClipboardHistory.unreadable();
    without.add("no clip at all", 9, false);
    without.recover(new ClipboardHistory());
    assertEquals(List.of("no clip at all"), texts(without));
  }

  @Test
  public void clearingTheListForgetsThatThereWasAnother() {
    ClipboardHistory history = ClipboardHistory.unreadable();
    history.clear();
    assertFalse(history.unread());
  }

  /** As many are pinned as the list holds, and those are never pushed out: there is no room for another one. */
  @Test
  public void aListFullOfPinnedItemsStaysAsItIsWhenItIsReadLate() {
    ClipboardHistory saved = new ClipboardHistory();
    saved.seen("t1");
    for (int i = 0; i < ClipboardHistory.LIMIT; i++) {
      saved.add("pinned " + i, i, false);
      saved.togglePin("pinned " + i);
    }
    ClipboardHistory history = ClipboardHistory.unreadable();
    assertFalse(history.seen("t2"));
    history.add("new", 100, false);
    history.add("new pinned", 101, false);
    history.togglePin("new pinned");
    history.recover(saved);
    assertFalse(history.unread());
    assertEquals(texts(saved), texts(history));
    assertEquals(ClipboardHistory.LIMIT, history.pinnedCount());
  }
}
