// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.TypingModels;

public final class LiveTranscriptTest {
  private final LiveTranscript text =
      new LiveTranscript(TypingModels.names(TypingData.ENGLISH_WORDS, TypingData.SYLLABLES));

  private void say(String heard, String settled) {
    text.hear(heard);
    text.settle(settled);
  }

  @Test
  public void guessesReplaceEachOtherUntilAPause() {
    text.hear("May mình đi ");
    assertEquals("May mình đi", text.text());
    text.hear("Mai mình đi học ");
    assertEquals("Mai mình đi học", text.text());
    text.settle("Mai mình đi học nhé.");
    assertEquals("Mai mình đi học nhé", text.text());
    text.hear(" Nhớ mang theo ");
    assertEquals("Mai mình đi học nhé nhớ mang theo", text.text());
    text.settle(" Nhớ mang theo sách.");
    assertEquals("Mai mình đi học nhé nhớ mang theo sách", text.text());
    assertEquals("Mai mình đi học nhé. Nhớ mang theo sách.", text.whole());
  }

  @Test
  public void spokenMarksStayOverManyPieces() {
    say("Em chào anh {phẩy} Em gửi anh file nhé {chấm}", "Em chào anh, em gửi anh file nhé.");
    say(" Anh xem giúp em {phẩy} cảm ơn anh {dấu chấm than}", " Anh xem giúp em, cảm ơn anh!");
    say(" Có gì anh gọi em nha.", " Có gì anh gọi em nha.");
    assertEquals("Em chào anh, em gửi anh file nhé. Anh xem giúp em, cảm ơn anh! Có gì anh gọi em nha", text.text());
  }

  @Test
  public void aMarkHeardOnceIsNotLost() {
    text.hear("I will bring pizza {period}");
    assertEquals("I will bring pizza.", text.text());
    say("I will bring pizza ", "I will bring pizza.");
    assertEquals("I will bring pizza.", text.text());
  }

  @Test
  public void aGuessThatWasFarFromCompleteSaysNothingAboutTheEnd() {
    text.hear("Xong {chấm}");
    say("Xong chấm bài cho lớp mình chưa", "Xong chấm bài cho lớp mình chưa?");
    assertEquals("Xong chấm bài cho lớp mình chưa?", text.text());
  }

  @Test
  public void aCorrectionTakesThePlaceOfTheTextItWasMadeFor() {
    say("Hello, I am Gemini {period} Jimmy,", "Hello, I am Gemini. Jimmy,");
    say(" not Gemini.", " not Gemini.");
    assertEquals("Hello I am Gemini. Jimmy not Gemini", text.text());
    assertEquals(List.of("Hello, I am Gemini {period} Jimmy,", "not Gemini."), text.pieces());
    String asked = text.whole();
    assertEquals("Hello, I am Gemini. Jimmy, not Gemini.", asked);
    // Meanwhile the speaker went on.
    say(" Nice to meet you", " Nice to meet you.");
    text.correct(asked, "Hello, I am Jimmy.");
    assertEquals("Hello I am Jimmy. Nice to meet you", text.text());
    assertEquals("Hello, I am Jimmy. Nice to meet you.", text.whole());
    text.correct("Something else", "gone");
    assertEquals("Hello I am Jimmy. Nice to meet you", text.text());
  }

  @Test
  public void aCorrectionMayRemoveEverything() {
    say("Mua hai quả táo.", "Mua hai quả táo.");
    say(" Xóa câu vừa rồi.", " Xóa câu vừa rồi.");
    text.correct(text.whole(), "");
    assertEquals("", text.text());
    text.hear(" Mua ba quả cam ");
    assertEquals("Mua ba quả cam", text.text());
  }
}
