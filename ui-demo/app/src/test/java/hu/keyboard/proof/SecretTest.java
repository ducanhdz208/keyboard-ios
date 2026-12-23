// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import static org.junit.Assert.*;

import org.junit.Test;

/** All of these are made up. */
public final class SecretTest {
  private static final String OLD = "AIza" + "x".repeat(35), NEW = "AQ." + "Ab8-_z".repeat(8);
  private static final String TOKEN = "github_pat_" + "Ab1_".repeat(20), CLASSIC = "ghp_" + "a1".repeat(18);

  @Test
  public void findsTheKeyInWhatWasCopied() {
    assertEquals(OLD, Secret.GOOGLE.find(OLD));
    assertEquals(NEW, Secret.GOOGLE.find("  this is my API key: " + NEW + "\n"));
    assertEquals(NEW, Secret.GOOGLE.find("\"" + NEW + "\","));
    assertEquals(TOKEN, Secret.GITHUB.find("token: " + TOKEN + "\n"));
  }

  @Test
  public void takesNothingElse() {
    for (Secret one : Secret.values())
      for (String text : new String[] {"", "Mai mình đi học nhé", "AQ.short", "github_pat_short", "https://example.com/" + "a".repeat(60)})
        assertEquals("", one.find(text));
    assertEquals("", Secret.GOOGLE.find(TOKEN));
    assertEquals("", Secret.GITHUB.find(NEW));
    assertEquals("A classic token opens every repository", "", Secret.GITHUB.find(CLASSIC));
  }

  @Test
  public void theClipboardListKeepsNoSecrets() {
    ClipboardHistory history = new ClipboardHistory();
    for (String text : new String[] {OLD, "my key is " + NEW, TOKEN, CLASSIC}) {
      history.add(text, 1);
      assertTrue(text, history.items().isEmpty());
    }
    history.add("Mai mình đi học nhé", 2);
    String saved = history.encode() + "3\t1\t" + TOKEN + "\n";
    assertEquals("One from an earlier version goes", 1, ClipboardHistory.decode(saved).items().size());
  }

  @Test
  public void onlyHigherNumbersAreNewer() {
    assertTrue(Updates.newer("1.4.3", "1.4.2"));
    assertTrue(Updates.newer("1.10.0", "1.9.9"));
    assertTrue(Updates.newer("2.0", "1.99.99"));
    for (String same : new String[] {"1.4.2", "1.4.1", "1.3.9", "1.4", "", "latest", "0.99.99"})
      assertFalse(same, Updates.newer(same, "1.4.2"));
    assertFalse(Updates.newer("1.4.2-beta", "1.4.2"));
  }
}
