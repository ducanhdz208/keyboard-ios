// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.typing;

import static org.junit.Assert.*;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;

public final class TextReplacementsTest {
  private static TextReplacements with(String shortcut, String phrase) {
    return TextReplacements.empty().put(shortcut, phrase);
  }

  private static List<String> shortcuts(TextReplacements value) {
    return value.entries().stream().map(TextReplacements.Entry::shortcut).collect(Collectors.toList());
  }

  private static void assertRefused(Runnable action) {
    assertThrows(IllegalArgumentException.class, action::run);
  }

  /** A list with as many entries as there may be. */
  private static TextReplacements full() {
    StringBuilder rows = new StringBuilder();
    for (int i = 0; i < TextReplacements.MAX_ENTRIES; i++) rows.append('s').append(i).append("\tphrase\n");
    return TextReplacements.empty().mergeImport(rows.toString()).merged();
  }

  @Test
  public void emptyHasNothingToExpand() {
    TextReplacements empty = TextReplacements.empty();
    assertTrue(empty.isEmpty());
    assertEquals(0, empty.size());
    assertEquals(List.of(), empty.entries());
    assertNull(empty.expand("omw"));
    assertNull(empty.expand(""));
    assertNull(empty.expand(null));
  }

  @Test
  public void onlyWholeShortcutsExpand() {
    TextReplacements list = with("omw", "On my way!");
    assertEquals("On my way!", list.expand("omw"));
    assertNull(list.expand("om"));
    assertNull(list.expand("omww"));
    assertNull(list.expand(""));
    assertNull(list.expand(null));
  }

  @Test
  public void shortcutsThatDifferInCaseAreOne() {
    TextReplacements list = with("OMW", "On my way!").put("brb", "be right back").put("omw", "On my way");
    assertEquals(2, list.size());
    assertEquals(List.of("brb", "omw"), shortcuts(list));
    assertEquals("On my way", list.expand("Omw"));
  }

  @Test
  public void entriesAreSortedWithoutRegardToCase() {
    TextReplacements list = with("b", "two").put("C", "three").put("a", "one").put("@@", "me@example.com");
    assertEquals(List.of("@@", "a", "b", "C"), shortcuts(list));
  }

  @Test
  public void aChangeMakesAnotherList() {
    TextReplacements one = with("omw", "On my way!");
    TextReplacements two = one.put("brb", "be right back");
    TextReplacements none = two.remove("OMW").remove("brb").remove("never there");
    assertEquals(1, one.size());
    assertEquals(2, two.size());
    assertTrue(none.isEmpty());
    assertThrows(UnsupportedOperationException.class, () -> one.entries().clear());
  }

  @Test
  public void unusableEntriesAreRefused() {
    TextReplacements empty = TextReplacements.empty();
    for (String shortcut : new String[] {null, "", " ", "a b", " ab", "a\tb", "a\nb", "a\u00a0b"}) {
      assertRefused(() -> empty.put(shortcut, "phrase"));
    }
    for (String phrase : new String[] {null, "", " \n "}) assertRefused(() -> empty.put("a", phrase));
    String longest = "s".repeat(TextReplacements.MAX_SHORTCUT);
    String most = "p".repeat(TextReplacements.MAX_PHRASE);
    assertEquals(most, empty.put(longest, most).expand(longest));
    assertRefused(() -> empty.put(longest + "s", "phrase"));
    assertRefused(() -> empty.put("a", most + "p"));
  }

  @Test
  public void theListHoldsNoMoreThanItsLimit() {
    TextReplacements full = full();
    assertEquals(TextReplacements.MAX_ENTRIES, full.size());
    assertRefused(() -> full.put("more", "phrase"));
    assertEquals("changed", full.put("S0", "changed").expand("s0"));
    assertEquals("phrase", full.remove("s0").put("more", "phrase").expand("more"));

    TextReplacements.ImportResult some = full.mergeImport("more\tphrase\ns1\tchanged\n");
    assertEquals(1, some.imported());
    assertEquals(TextReplacements.MAX_ENTRIES, some.merged().size());
    assertNull(some.merged().expand("more"));
    assertEquals("changed", some.merged().expand("s1"));

    // The rows are good, there is only no room for them.
    assertEquals(0, full.mergeImport("more\tphrase\n").imported());
  }

  @Test
  public void aLowercasePhraseTakesTheCaseOfTheShortcutTyped() {
    TextReplacements list = with("ko", "không").put("brb", "be right back");
    assertEquals("không", list.expand("ko"));
    assertEquals("Không", list.expand("Ko"));
    assertEquals("KHÔNG", list.expand("KO"));
    assertEquals("không", list.expand("kO"));
    assertEquals("Be right back", list.expand("Brb"));
    assertEquals("BE RIGHT BACK", list.expand("BRB"));
    assertEquals("Xin chào", with("@hi", "xin chào").expand("@Hi"));
    assertEquals("Wait. ok", with("w", "wait. ok").expand("W"));
  }

  @Test
  public void aShortcutOfOneLetterGivesATitleCaseAtMost() {
    TextReplacements list = with("k", "không");
    assertEquals("không", list.expand("k"));
    assertEquals("Không", list.expand("K"));
    assertEquals("Không", with("k@", "không").expand("K@"));
  }

  @Test
  public void aPhraseWithItsOwnCaseStaysAsItIs() {
    String[] phrases = {
      "On my way!", "me@example.com", "www.example.com", "example.com/a", "a\\b", "snake_case", "mailto:someone",
      "phòng 12", "(maybe)", "¯\\_(ツ)_/¯", " spaced", "iPhone"
    };
    for (String phrase : phrases) {
      TextReplacements list = with("mail", phrase);
      assertEquals(phrase, list.expand("mail"));
      assertEquals(phrase, list.expand("Mail"));
      assertEquals(phrase, list.expand("MAIL"));
    }
  }

  @Test
  public void composedAndDecomposedLettersAreTheSame() {
    String composed = "\u0111\u1ebf", decomposed = "\u0111e\u0302\u0301";
    TextReplacements one = with(composed, "đến nơi");
    assertEquals("đến nơi", one.expand(decomposed));
    assertEquals("ĐẾN NƠI", one.expand("\u0110E\u0302\u0301"));
    TextReplacements other = with(decomposed, "đến nơi");
    assertEquals("đến nơi", other.expand(composed));
    assertEquals(List.of(composed), shortcuts(other));
    assertEquals(1, other.put(composed, "đi").size());
    assertTrue(other.remove(composed).isEmpty());
  }

  @Test
  public void aDecomposedPhraseIsNotTakenApart() {
    String phrase = "a\u0300.b";
    assertEquals(phrase, with("x", phrase).expand("X"));
  }

  @Test
  public void jsonKeepsEveryCharacter() {
    String address = "12 Đường Láng\nHà Nội \"nhà xanh\"\t\\o/ https://example.com 😀";
    TextReplacements list = with("@@", "me@example.com").put("dc", address);
    TextReplacements read = TextReplacements.fromJson(list.toJson());
    assertEquals(list.entries(), read.entries());
    assertEquals(address, read.expand("dc"));
    assertTrue(TextReplacements.fromJson(TextReplacements.empty().toJson()).isEmpty());
  }

  @Test
  public void fromJsonRefusesWhatToJsonDoesNotWrite() {
    String good = with("omw", "On my way!").toJson();
    String[] bad = {
      null, "", "text", "{}", good.substring(0, good.length() - 2), good + "x", "[1]",
      "[{\"shortcut\":\"a b\",\"phrase\":\"c\"}]", "[{\"shortcut\":\"a\"}]"
    };
    for (String json : bad) assertRefused(() -> TextReplacements.fromJson(json));
  }

  @Test
  public void importAcceptsAnArrayAnObjectAndTabSeparatedLines() {
    TextReplacements list = with("omw", "old").put("kept", "as it was");

    TextReplacements.ImportResult array =
        list.mergeImport("[{\"shortcut\":\"@@\",\"phrase\":\"me@example.com\"}]");
    assertEquals(1, array.imported());
    assertEquals(3, array.merged().size());
    assertEquals("me@example.com", array.merged().expand("@@"));

    TextReplacements.ImportResult object =
        list.mergeImport("  {\"OMW\":\"On my way!\",\"brb\":\"be right\\nback\"}\n");
    assertEquals(2, object.imported());
    assertEquals(3, object.merged().size());
    assertEquals("On my way!", object.merged().expand("omw"));
    assertEquals("be right\nback", object.merged().expand("brb"));
    assertEquals("as it was", object.merged().expand("kept"));

    TextReplacements.ImportResult lines =
        list.mergeImport("# comment\nko\tkhông\nsdt1\t0901234567\ntab\ta\tb\n");
    assertEquals(3, lines.imported());
    assertEquals("không", lines.merged().expand("ko"));
    assertEquals("0901234567", lines.merged().expand("sdt1"));
    assertEquals("a\tb", lines.merged().expand("tab"));

    assertEquals(2, list.size());
    assertEquals("old", list.expand("omw"));
  }

  @Test
  public void shortcutsThatLookLikeACommentOrJsonAreImportedFromLines() {
    TextReplacements merged =
        TextReplacements.empty().mergeImport("[a]\tfirst\n{b}\tsecond\n#c\tthird\n").merged();
    assertEquals("first", merged.expand("[a]"));
    assertEquals("second", merged.expand("{b}"));
    assertEquals("third", merged.expand("#c"));
  }

  @Test
  public void importReadsAByteOrderMarkAndWindowsLineEnds() {
    TextReplacements.ImportResult lines =
        TextReplacements.empty().mergeImport("\ufeffko\tkhông\r\nomw\tOn my way!\r\n");
    assertEquals(2, lines.imported());
    assertEquals(List.of("ko", "omw"), shortcuts(lines.merged()));
    assertEquals("không", lines.merged().expand("ko"));
    assertEquals("On my way!", lines.merged().expand("omw"));

    TextReplacements json =
        TextReplacements.empty().mergeImport("\ufeff[\r\n{\"shortcut\":\"a\",\"phrase\":\"b\"}\r\n]\r\n").merged();
    assertEquals("b", json.expand("a"));
  }

  @Test
  public void importSkipsBadRows() {
    TextReplacements.ImportResult lines =
        TextReplacements.empty()
            .mergeImport("no tab\n\tno shortcut\nempty\t\ntwo words\tphrase\n\n ok \tfine\n");
    assertEquals(1, lines.imported());
    assertEquals(List.of("ok"), shortcuts(lines.merged()));

    TextReplacements.ImportResult array =
        TextReplacements.empty()
            .mergeImport(
                "[1, null, {\"shortcut\":\"a\"}, {\"phrase\":\"b\"}, {\"shortcut\":5,\"phrase\":\"b\"},"
                    + " {\"shortcut\":\"a b\",\"phrase\":\"c\"}, {\"shortcut\":\"ok\",\"phrase\":\"fine\"}]");
    assertEquals(1, array.imported());
    assertEquals(List.of("ok"), shortcuts(array.merged()));

    TextReplacements.ImportResult object =
        TextReplacements.empty().mergeImport("{\"a\":1,\"b\":null,\"c\":[],\"d d\":\"x\",\"ok\":\"fine\"}");
    assertEquals(1, object.imported());
    assertEquals(List.of("ok"), shortcuts(object.merged()));
  }

  @Test
  public void importOfGarbageIsRefused() {
    TextReplacements list = with("omw", "On my way!");
    String[] garbage = {
      null,
      "",
      "\ufeff",
      "hello world",
      "# only a comment\n",
      "{oops",
      "{\n\t\"a\": \"b\",\n",
      "[]",
      "{}",
      "[1,2]",
      "\u0000\u0001\u0002PK\u0003\u0004",
      "[".repeat(100_000),
      "a\t" + "b".repeat((int) TextReplacements.MAX_IMPORT_BYTES)
    };
    for (String text : garbage) assertRefused(() -> list.mergeImport(text));
  }
}
