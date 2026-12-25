// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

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
    query.delete();
    assertEquals("sinh nhậ", query.text());
    assertEquals("sinh nhật", type("t", true));
    for (int i = 0; i < 20; i++) query.delete();
    assertTrue(query.isEmpty());
    type("mef", true);
    assertEquals("mè", query.text());
  }
}
