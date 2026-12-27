// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.keyboard;

import static org.junit.Assert.*;

import org.junit.Test;
import hu.keyboard.proof.dictation.OnlineDictation;

public final class StallTest {
  @Test
  public void aLongReplayIsNoStall() {
    OnlineDictation.Stall stall = new OnlineDictation.Stall();
    for (long queue = 2_000_000; queue > 0; queue -= 60_000) assertFalse(stall.seen(queue));
    for (int i = 0; i < 20; i++) assertFalse("Little waits", stall.seen(40_000));
  }

  @Test
  public void aQueueThatOnlyGrowsIsOne() {
    OnlineDictation.Stall stall = new OnlineDictation.Stall();
    long queue = OnlineDictation.Stall.LONG;
    for (int i = 1; i < OnlineDictation.Stall.SECONDS; i++) assertFalse(stall.seen(queue += 43_000));
    assertTrue(stall.seen(queue + 43_000));
    assertFalse("It moves again", stall.seen(queue - 100_000));
  }
}
