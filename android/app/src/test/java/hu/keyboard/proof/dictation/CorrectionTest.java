// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;

import java.util.List;
import java.util.function.Predicate;
import org.junit.Test;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.TypingModels;

public final class CorrectionTest {
  private static final List<String> NOTHING = List.of();
  private static final Predicate<String> NAMES =
      TypingModels.names(TypingData.ENGLISH_WORDS, TypingData.SYLLABLES);

  @Test
  public void namesAndNumbersAreCorrectedAtOnce() {
    for (String[] said :
        new String[][] {
          {"Hello, I am Gemini. Jimmy, not Gemini.", "Hello, I am Jimmy."},
          {"Hello. Tôi là được rồi. Hello, I am Gemini. Jimmy, not Gemini.", "Hello. Tôi là được rồi. Hello, I am Jimmy."},
          {"Hello, I am Gemini Jimmy, not Gemini. How are you?", "Hello, I am Jimmy. How are you?"},
          {"I am Gemini. Not Gemini, Jimmy.", "I am Jimmy."},
          {"Mua 2 ly trà sữa. 3 ly, chứ không phải 2.", "Mua 3 ly trà sữa."},
          {"Gặp lúc 7 giờ nhé. Lúc 8 giờ, không phải 7 giờ.", "Gặp lúc 8 giờ nhé."},
          {"Gửi cho Lan nhé. Không phải Lan mà là Linh.", "Gửi cho Linh nhé."},
          {"Tao ở Hà Nội. Đà Nẵng chứ không phải Hà Nội", "Tao ở Đà Nẵng."},
          {"Mày là Gemini hả? Jimmy, không phải Gemini.", "Mày là Jimmy hả?"},
          {"Tao tên Gemini. Jimmy, không phải Gemini. Lớp 10. 11, không phải 10.", "Tao tên Jimmy. Lớp 11."},
        })
      assertEquals(said[1], Correction.plain(said[0], NAMES));
  }

  /** What only a model can carry out, and what is no correction at all. */
  @Test
  public void otherSentencesStay() {
    for (String text :
        List.of(
            "It's a cat, not a dog.", "Nó là bạn tao chứ không phải người yêu đâu.", "Tao không phải Jimmy.",
            "Gửi cho Lan nhé. Tao nhầm, không phải Lan.", "Gửi cho Lan nhé. Không phải Lan, tao không biết ai.",
            "Mua 2 cái nhé. Tao có 3 cái, không phải 2.", "Tao đang ở nhà. Không phải tao, thằng Nam làm đó.",
            "I live in Hanoi. Saigon, not Hanoi, is my home.", "Jimmy, not Gemini.", "Tao ở nhà. Trường, không phải nhà.",
            "I am Jimmy. Jimmy, not Jimmy."))
      assertEquals(text, Correction.plain(text, NAMES));
  }

  @Test
  public void asksOnlyWhenWordsMayCorrectOthers() {
    for (String text :
        List.of(
            "7 giờ. À nhầm, 8 giờ.", "7 giờ nhầm 8 giờ.", "Mai tao đi Đà Nẵng. Ý tao là Đà Lạt.", "7 giờ nha. Khoan, 8 giờ.",
            "Mua 2 cái. À quên, 3 cái.", "Tên tao là Gemini. Jimmy mới đúng.", "Tên tao là Gemini. Jimmy chứ.",
            "Tao ở nhà. Trường, không phải nhà.", "Tao ở nhà. Sửa nhà thành trường.", "Tao ở nhà. Không phải nhà mà là trường.", "I am Gemini. Jimmy, not Jiminy.",
            "I will come. Scratch that.", "Mai gặp nhé. Xóa câu vừa rồi.", "Chiều nay đi bơi. Bỏ chữ chiều nay đi.",
            "My name is Gemini. No, Jimmy.", "Let's meet at 5. Make it 6.", "Send it to Tom. I meant Tim.",
            "I will be there at 5. No wait, make it 6."))
      assertTrue(text, Correction.due(text, "", NAMES));
    for (String text :
        List.of(
            "", "Mai mình đi học nhé.", "I will bring a notebook.", "Bố mẹ khỏe không?", "Nothing knotty here.",
            "There is no milk left.", "Tao ăn no rồi.", "It's a cat, not a dog.", "She is my friend, not girlfriend.",
            "Nó là bạn tao chứ không phải người yêu đâu.", "Tao gửi bài rồi. Xóa cái file cũ đi nhé.",
            "Mình họp lúc 2 giờ. Đổi lịch sang thứ ba giúp mình nhé.", "Tao đang ở nhà. Không phải tao, thằng Nam làm đó.",
            "Mày đi không? Đi chứ.", "Mày nhầm rồi, hôm nay thứ tư mà.", "Đáp án sai rồi. Phải là B chứ.",
            "I am Gemini. I mean,", "Tao ở nhà. Không phải nhà.", "Tao mệt. Mai không phải đi học.", "I'm tired, but not sure why.", "Wait for me."))
      assertFalse(text, Correction.due(text, "", NAMES));
  }

  @Test
  public void looksAtTheSameWordsOnce() {
    String seen = "Gặp Tom. I mean Tim.";
    assertTrue(Correction.due(seen, "", NAMES));
    assertFalse(Correction.due(seen, seen, NAMES));
    assertFalse(Correction.due(seen + " Mai gặp nhé.", seen, NAMES));
    assertTrue(Correction.due(seen + " Mai gặp nhé. À nhầm, mốt.", seen, NAMES));
    assertTrue("The text has changed before it", Correction.due("Gặp Tam. I mean Tim.", seen, NAMES));
  }

  @Test
  public void aLongTextIsCutAtASentence() {
    String sentence = "Hôm nay trời đẹp nên mình đi chơi công viên với cả nhà. ";
    String text = sentence.repeat(40);
    int start = Correction.start(text);
    assertTrue(text.length() - start <= 700);
    assertTrue(text.substring(start).strip().startsWith("Hôm nay"));
    assertEquals(0, Correction.start(sentence));
  }

  @Test
  public void madeUpWordsAreRefused() {
    String text = "Hello, I am Gemini. Jimmy, not Gemini.";
    assertTrue(Correction.plausible(text, NOTHING, "Hello, I am Jimmy."));
    assertTrue(Correction.plausible(text, NOTHING, text));
    assertFalse(Correction.plausible(text, NOTHING, "Hello, I am Jimmy. Nice to meet you!"));
    assertFalse("Nobody asked to delete it", Correction.plausible(text, NOTHING, ""));
    assertTrue(Correction.plausible("I will come. Scratch that.", NOTHING, ""));
    assertTrue(Correction.plausible("Gửi cho Lan.", List.of("Gửi cho Lan.", "Linh chứ"), "Gửi cho Linh."));
    assertFalse(
        "Only a command takes away the end",
        Correction.plausible("Tao gửi bài rồi. À nhầm, chưa gửi.", NOTHING, "Tao gửi bài rồi."));
    assertFalse("Too much is gone", Correction.plausible("a b c d ".repeat(6) + "no wait e", NOTHING, "e"));
  }
}
