// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import org.junit.Test;

public final class OnlineKeyTest {
  private static final String OLD = "AIza" + "x".repeat(35), NEW = "AQ." + "Ab8-_z".repeat(8);

  @Test
  public void findsTheKeyInWhatWasCopied() {
    assertEquals(OLD, OnlineKey.find(OLD));
    assertEquals(NEW, OnlineKey.find("  this is my API key: " + NEW + "\n"));
    assertEquals(NEW, OnlineKey.find("\"" + NEW + "\","));
  }

  @Test
  public void takesNothingElse() {
    assertEquals("", OnlineKey.find(""));
    assertEquals("", OnlineKey.find("Mai mình đi học nhé"));
    assertEquals("", OnlineKey.find("AQ.short"));
    assertEquals("", OnlineKey.find("https://example.com/" + "a".repeat(60)));
  }
}
