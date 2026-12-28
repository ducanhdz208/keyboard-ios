// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public final class EmojiQueryTest {
  private final EmojiQuery query = new EmojiQuery();

  private String type(String keys, boolean vietnamese) {
    for (char key : keys.toCharArray()) query.type(String.valueOf(key), vietnamese);
    return query.text();
  }

  @Test
  public void telexWritesTheMarks() {
    assertEquals("cười", type("cuwowif", true));
    query.clear();
    assertEquals("sinh nhật", type("sinh nhaatj", true));
    assertEquals("sinh nhaatj", query.typed());
  }

  @Test
  public void anEnglishWordKeepsItsKeys() {
    type("heart", true);
    assertEquals("heart", query.typed());
    query.clear();
    assertEquals("cuwowif", type("cuwowif", false));
  }

  @Test
  public void deletingTakesOneLetter() {
    type("sinh nhaatj", true);
    query.delete(false);
    assertEquals("sinh nhậ", query.text());
    assertEquals("sinh nhật", type("t", true));
    for (int i = 0; i < 20; i++) query.delete(false);
    assertTrue(query.isEmpty());
    type("mef", true);
    assertEquals("mè", query.text());
  }

  @Test
  public void everyWordKeepsItsKeys() {
    type("heart red Usa", true);
    assertEquals("heảt red Úa", query.text());
    assertEquals("heart red usa", query.typed());
  }

  @Test
  public void anExtraLetterGoesWithoutATrace() {
    String[] words = {"heart", "rose", "horse", "usa", "coffee", "red heart", "heart red", "birthday", "tree", "beer", "cat"};
    for (String word : words) {
      query.clear();
      type(word, true);
      String text = query.text();
      // The field shows what Telex makes of the keys, as with "heảtb", which finds nothing.
      query.type("b", true);
      query.delete(false);
      assertEquals(word, query.typed());
      assertEquals(text, query.text());
      // The field shows the keys, as only they find something: "hearts", which is "heát" for Telex.
      for (String key : "bsfrxjzwaeod".split("")) {
        query.type(key, true);
        query.delete(true);
        assertEquals(word + " and " + key, word, query.typed());
        assertEquals(text, query.text());
      }
    }
  }

  @Test
  public void deletingGoesBackThroughTheKeysOrTheLetters() {
    type("red heart", true);
    StringBuilder keys = new StringBuilder("red heart");
    while (keys.length() > 0) {
      assertEquals(keys.toString(), query.typed());
      query.delete(true);
      keys.setLength(keys.length() - 1);
    }
    assertTrue(query.isEmpty());

    type("hoafn", true);
    assertEquals("hoàn", query.text());
    query.delete(false);
    assertEquals("hòa", query.text());
    assertEquals("hoaf", query.typed());
    query.delete(false);
    assertEquals("hò", query.text());
    assertEquals("A mark that no first keys make stands for itself", "hò", query.typed());
    query.delete(false);
    query.delete(false);
    assertTrue(query.isEmpty());
    query.delete(false);
    query.delete(true);
    assertEquals("", query.typed());
  }

  @Test
  public void whatIsNoWordIsDeletedToo() {
    for (String value : List.of("a", "🙂", "🙂")) query.type(value, false);
    assertEquals("a🙂🙂", query.text());
    query.delete(false);
    assertEquals("a🙂", query.typed());
    query.delete(true);
    query.delete(true);
    assertTrue(query.isEmpty());
  }

  @Test
  public void nothingTypedIsNothingToDelete() {
    for (boolean vietnamese : new boolean[] {false, true}) {
      query.type("", vietnamese);
      assertTrue(query.isEmpty());
      query.delete(false);
      type("ab", vietnamese);
      query.type("", vietnamese);
      query.delete(false);
      assertEquals("It takes the letter before", "a", query.text());
      query.clear();
    }
  }
}
