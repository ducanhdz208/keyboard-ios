// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.vietnamese;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import hu.keyboard.proof.keyboard.CompositionSession;
import hu.keyboard.proof.typing.Typist;

/** Vietnamese typed without marks, with "Add marks" turned on. */
public final class MarksTest {
  private static Typist typist() {
    Typist typist = new Typist(true, 1);
    typist.session.setAutoTone(true);
    return typist;
  }

  private static void types(String keys, String text) {
    assertEquals(text, typist().tap(keys).editor.text);
  }

  @Test
  public void sentencesGetTheirMarks() {
    types("toi di hoc ", "tôi đi học ");
    types("hom nay may co di hoc khong ", "hôm nay mày có đi học không ");
    types("ngay mai troi co mua khong ", "ngày mai trời có mưa không ");
    types("Chuc mung sinh nhat ", "Chúc mừng sinh nhật ");
  }

  @Test
  public void theNextWordMayChooseAnotherMark() {
    Typist typist = typist().tap("ban ");
    assertEquals("bạn ", typist.editor.text);
    assertEquals("ban đêm ", typist.tap("dem ").editor.text);
    types("may tinh ", "máy tính ");
    types("dung lai ", "dừng lại ");
  }

  @Test
  public void whatHasMarksOrNeedsNoneStays() {
    types("khoong bieets ", "không biết ");
    types("ban ddeem ", "ban đêm ");
    types("toi co meeting ", "tôi có meeting ");
    types("ko dc ib nha ", "ko dc ib nha ");
    types("i think that you can do it ", "i think that you can do it ");
  }

  @Test
  public void slipsAreFixedAsWell() {
    types("toi khpng biet ", "tôi không biết ");
  }

  @Test
  public void marksComeWithoutAutoCorrectToo() {
    Typist typist = typist();
    typist.session.setAutocorrect(false);
    assertEquals("tôi khpng biết ", typist.tap("toi khpng biet ").editor.text);
  }

  @Test
  public void backspaceTakesTheMarksBackButTeachesNothing() {
    Typist typist = typist().tap("toi di hoc ");
    List<String> kept = new ArrayList<>();
    typist.session.setLearner(
        new CompositionSession.Learner() {
          public boolean knows(String word) {
            return false;
          }

          public void typed(String word, boolean inDictionary) {}

          public void kept(String word) {
            kept.add(word);
          }

          public void chosen(String word) {}

          public void mistaken(String word) {}

          public void taps(String keys, int[] x, int[] y) {}
        });
    assertTrue(typist.session.delete());
    assertEquals("tôi đi hoc", typist.editor.text);
    typist.tap(" nha ");
    assertTrue(typist.editor.text, typist.editor.text.startsWith("tôi đi hoc "));
    assertEquals(List.of(), kept);
  }
}
