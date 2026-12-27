// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.dictation;

import static org.junit.Assert.*;

import java.util.List;
import java.util.function.Predicate;
import org.junit.Test;
import hu.keyboard.proof.typing.TypingData;
import hu.keyboard.proof.typing.TypingModels;

/** What was heard and written comes from the live model itself. */
public final class SpokenTextTest {
  private static final Predicate<String> NAMES =
      TypingModels.names(TypingData.ENGLISH_WORDS, TypingData.SYLLABLES);

  /** Settles pieces one after the other: what was heard, then the whole text the model wrote. */
  private static String settled(String... pieces) {
    SpokenText text = SpokenText.EMPTY;
    for (int i = 0; i < pieces.length; i += 2) text = text.settle(pieces[i], pieces[i + 1], NAMES);
    return text.text();
  }

  private static String live(String guess) {
    return SpokenText.EMPTY.with(guess, false, NAMES).text();
  }

  @Test
  public void pausesMakeNoPunctuation() {
    assertEquals(
        "Hello tôi là được rồi hello I am Jimmy",
        settled(
            "Hello.", "Hello.",
            " Tôi là được rồi.", "Hello. Tôi là được rồi.",
            " Hello, I am Gemini.", "Hello. Tôi là được rồi. Hello, I am Gemini.",
            " Jimmy, not Gemini.", "Hello. Tôi là được rồi. Hello, I am Jimmy."));
    assertEquals(
        "Mai mình đi học nhé nhớ mang theo sách Toán và máy tính",
        settled(
            "Mai mình đi học nhé.", "Mai mình đi học nhé.",
            " Nhớ mang theo sách toán và máy tính.", "Mai mình đi học nhé. Nhớ mang theo sách Toán và máy tính."));
  }

  @Test
  public void spokenMarksStay() {
    assertEquals(
        "Xin chào, tôi tên là Nam. Hôm nay bạn khỏe không?",
        settled(
            "Xin chào { dấu phẩy } tôi tên là Nam { dấu chấm } Hôm nay bạn khỏe không { dấu chấm hỏi }",
            "Xin chào, tôi tên là Nam. Hôm nay bạn khỏe không?"));
    assertEquals(
        "Trời ơi! Sao giờ mới tới?",
        settled("Trời ơi { chấm than } sao giờ mới tới { chấm hỏi }", "Trời ơi! Sao giờ mới tới?"));
    assertEquals(
        "Em chào anh, em gửi anh file nhé. Anh xem giúp em, cảm ơn anh!",
        settled(
            "Em chào anh {phẩy} em gửi anh file nhé {chấm} Anh xem giúp em {dấu phẩy} cảm ơn anh {dấu chấm than}",
            "Em chào anh, em gửi anh file nhé. Anh xem giúp em nhé. Cảm ơn anh."));
    assertEquals(
        "It was a long period of time, but we made it!",
        settled(
            "It was a long period of time comma but we made it! {exclamation mark}",
            "It was a long period of time, but we made it!"));
    assertEquals(
        "Hey, are you free tonight? I will bring pizza.",
        settled(
            "Hey, comma are you free tonight? {question mark}", "Hey, are you free tonight?",
            " I will bring pizza. {period}", "Hey, are you free tonight? I will bring pizza."));
  }

  @Test
  public void theModelsOwnListsAndParagraphsGo() {
    assertEquals(
        "Mua giúp tao: trứng, sữa, bánh mì.",
        settled(
            "Mua giúp tao hai chấm trứng phẩy sữa phẩy bánh mì chấm.",
            "Mua giúp tao:\n- Trứng\n- Sữa\n- Bánh mì"));
    assertEquals(
        "Mua giúp tao trứng sữa bánh mì",
        settled("Mua giúp tao trứng, sữa, bánh mì.", "Mua giúp tao:\n- Trứng\n- Sữa\n- Bánh mì"));
    assertEquals("Con cảm ơn mẹ tối con về", settled("Con cảm ơn mẹ. Tối con về.", "Con cảm ơn mẹ.\n\nTối con về."));
  }

  @Test
  public void spokenLinesStartOne() {
    assertEquals(
        "Con cảm ơn mẹ.\nTối con về ăn cơm",
        settled("Con cảm ơn mẹ. Chấm xuống dòng tối con về ăn cơm.", "Con cảm ơn mẹ. Tối con về ăn cơm."));
    assertEquals(
        "Dear Team\nThe meeting is at 5.\n\nThanks",
        settled(
            "Dear team, new line the meeting is at 5 {period} New paragraph Thanks.",
            "Dear Team,\n\nThe meeting is at 5.\n\nThanks."));
  }

  /** A model that writes every word as spoken writes the names of the marks too. */
  @Test
  public void namesOfMarksInTheTextBecomeMarks() {
    assertEquals(
        "Con cảm ơn mẹ.\nTối con về ăn cơm",
        settled("Con cảm ơn mẹ. Chấm xuống dòng tối con về ăn cơm.", "Con cảm ơn mẹ. Chấm xuống dòng tối con về ăn cơm."));
    assertEquals(
        "Mua giúp tao: trứng, sữa, bánh mì.",
        settled(
            "Mua giúp tao hai chấm trứng phẩy sữa phẩy bánh mì chấm.",
            "Mua giúp tao hai chấm trứng phẩy sữa phẩy bánh mì chấm."));
    assertEquals(
        "It was a long period of time, but we made it!",
        settled(
            "It was a long period of time comma but we made it exclamation mark",
            "It was a long period of time, comma, but we made it exclamation mark."));
    assertEquals(
        "Dear team\nThe meeting is at 5.\n\nThanks",
        settled(
            "Dear team, new line the meeting is at 5 {period} New paragraph Thanks.",
            "Dear team, New line the meeting is at 5. New paragraph Thanks."));
    assertEquals(
        "Tối nay đi ăn phở nhé, nhớ rủ thêm Lan. Em chào anh, em gửi anh file nhé. Anh xem giúp em, cảm ơn anh!",
        settled(
            "Tối nay đi ăn phở nhé phẩy nhớ rủ thêm Lan chấm. Em chào anh phẩy em gửi anh file nhé chấm. Anh xem giúp em"
                + " dấu {phẩy} cảm ơn anh dấu chấm than.",
            "Tối nay đi ăn phở nhé, phẩy, nhớ rủ thêm Lan chấm. Em chào anh phẩy em gửi anh file nhé chấm. Anh xem giúp em"
                + " dấu phẩy. Cảm ơn anh dấu chấm than."));
  }

  /** Only the last mark is told as a spoken one; the ones before it turn into the recognizer's own. */
  @Test
  public void marksOfEarlierGuessesStay() {
    String guess = "";
    for (String next :
        new String[] {
          "Mẹ ơi", "Mẹ ơi {phẩy}", "Mẹ ơi, con về trễ", "Mẹ ơi, con về trễ nha {chấm}",
          "Mẹ ơi, con về trễ nha. Mẹ ăn cơm trước đi {chấm} than."
        }) guess = SpokenText.merge(guess, next);
    assertEquals("Mẹ ơi, {phẩy} con về trễ nha. {dấu chấm} Mẹ ăn cơm trước đi {chấm} than.", guess);
    assertEquals(
        "Mẹ ơi, con về trễ nha. Mẹ ăn cơm trước đi!", settled(guess, "Mẹ ơi, con về trễ nha. Mẹ ăn cơm trước đi."));
    assertEquals("Lan ơi, {phẩy} mai đi", SpokenText.merge("Lan ơi phẩy", "Lan ơi, mai đi"));
    assertEquals("Lan ơi phẩy mai đi", SpokenText.merge("Lan ơi phẩy", "Lan ơi phẩy mai đi"));
    assertEquals("Lan ơi {phẩy} mai đi", SpokenText.merge("Lan ơi {phẩy}", "Lan ơi {phẩy} mai đi"));
    assertEquals("We made it! {chấm than} Yes", SpokenText.merge("We made it! {exclamation_mark}", "We made it! Yes"));
    assertEquals("Mai đi", SpokenText.merge("Bay {phẩy}", "Mai đi"));
  }

  /** The model heard the mark, and the guess had another word for its name. */
  @Test
  public void misheardNamesOfMarksCount() {
    assertEquals(
        "Lan ơi, mai Nam có đi không? Nam bảo là bận rồi",
        settled("Lan ơi phải mai Nam có đi không? Nam bảo là bận rồi.", "Lan ơi, mai Nam có đi không? Nam bảo là bận rồi."));
    assertEquals("Hi John, I will be there at 5.", settled("Hi John, comet I will be there at 5 {period}", "Hi John, I will be there at 5."));
    assertEquals(
        "Dear Professor,\nI am writing to ask about the exam.\nThank you\nJimmy",
        settled(
            "Dear Professor Common Newline I am writing to ask about the exam period Newline Thank you Newline Jimmy",
            "Dear Professor, I am writing to ask about the exam. Thank you, Jimmy."));
    assertEquals("Mai phải đi học", settled("Mai phải đi học.", "Mai, phải đi học."));
    assertEquals("Mai đi học", settled("Mai phải đi học.", "Mai đi học."));
  }

  /** Sometimes the guesses already show the mark itself, and only the settled text tells its name. */
  @Test
  public void namesOnlyInTheSettledTextCountToo() {
    assertEquals(
        "It was a long period of time, but we made it!",
        settled("It was a long period of time, but we made it!", "It was a long period of time comma but we made it exclamation mark"));
    assertEquals(
        "Em chào anh, em gửi anh file nhé. Anh xem giúp em, cảm ơn anh!",
        settled(
            "Em chào anh {phẩy} Em gửi anh file nhé {chấm} Anh xem giúp em {phẩy} cảm ơn anh {dấu chấm than}",
            "Em chào anh phẩy em gửi anh file nhé chấm anh xem giúp em dấu phẩy cảm ơn anh dấu chấm than."));
    assertEquals("Cảm ơn anh!", settled("cảm ơn anh {dấu chấm}", "Cảm ơn anh dấu chấm than."));
    // A corrected text comes with all the names once more.
    SpokenText text = SpokenText.EMPTY.settle("Gặp 7 giờ {phẩy} nhớ nhé {chấm} à nhầm 8 giờ", "Gặp 7 giờ phẩy nhớ nhé chấm. À nhầm 8 giờ.", NAMES);
    assertEquals("Gặp 7 giờ, nhớ nhé. À nhầm 8 giờ", text.text());
    assertEquals("Gặp 8 giờ, nhớ nhé.", text.settle("", "Gặp 8 giờ phẩy nhớ nhé chấm.", NAMES).text());
    assertEquals("Gặp 8 giờ, nhớ nhé.", text.settle("", "Gặp 8 giờ, nhớ nhé.", NAMES).text());
    String whole = "Em gửi Lan file nhé chấm chị xem giúp em dấu chấm than.";
    text = SpokenText.EMPTY.settle("Em gửi Lan file nhé {chấm} Chị xem giúp em {dấu chấm}", whole, NAMES);
    assertEquals("Em gửi Lan file nhé. Chị xem giúp em!", text.text());
    assertEquals("Em gửi Linh file nhé. Chị xem giúp em!", text.settle("", whole.replace("Lan", "Linh"), NAMES).text());
  }

  /** At the end of what is said, or before a new sentence, they are hardly anything else. */
  @Test
  public void theWordForAFullStopEndsAnySentence() {
    for (String[] said :
        new String[][] {
          {"Dạ em cảm ơn cô chấm", "Dạ em cảm ơn cô."},
          {"Mai tao không đi được chấm", "Mai tao không đi được."},
          {"Tối nay đi ăn chấm", "Tối nay đi ăn."},
          {"See you next time period", "See you next time."},
          {"Xe hỏng rồi chấm Cho tao mượn xe mày nhé", "Xe hỏng rồi. Cho tao mượn xe mày nhé"},
          {"Tao về rồi chấm Số của Lan là gì", "Tao về rồi. Số của Lan là gì"},
        })
      assertEquals(said[1], settled(said[0], said[0] + "."));
  }

  @Test
  public void theSameWordsInTheTextStayWords() {
    assertEquals(
        "Cô giáo chấm bài xong rồi được 9.5 điểm",
        settled("Cô giáo chấm bài xong rồi được 9,5 điểm.", "Cô giáo chấm bài xong rồi, được 9.5 điểm."));
    assertEquals("It was a long period of time", settled("It was a long period of time.", "It was a long period of time."));
    for (String words :
        new String[] {
          "Cho xin thêm nước chấm", "Bài này thầy đang chấm", "Thầy Tú chấm thi", "Tao thích ăn chấm muối",
          "Để tao chấm cho mày xem", "Phiên bản hai chấm không", "It was a short period of time",
          "The trial period ends today", "Máy này ba chấm năm triệu"
        })
      assertEquals(words, settled(words, words + "."));
    assertEquals("Gặp lúc 7:30 sáng ngày 20/12", settled("Gặp lúc 7:30 sáng, ngày 20/12.", "Gặp lúc 7:30 sáng, ngày 20/12."));
    assertEquals("Call me at 5 p.m. today", settled("Call me at 5 p.m. today.", "Call me at 5 p.m. today."));
    // A model that writes them down instead of the mark is overruled where the recognizer is sure.
    assertEquals(
        "Tối nay đi ăn phở nhé, nhớ rủ thêm Lan.",
        settled("Tối nay đi ăn phở nhé {phẩy} nhớ rủ thêm Lan {chấm}", "Tối nay đi ăn phở nhé phẩy nhớ rủ thêm Lan chấm."));
  }

  @Test
  public void aQuestionMayHaveItsMark() {
    assertEquals("Mày ăn cơm chưa? Tao đói quá", settled("Mày ăn cơm chưa? Tao đói quá.", "Mày ăn cơm chưa? Tao đói quá."));
    assertEquals(
        "Lan ơi, mai Nam có đi không? Nam bảo là bận rồi",
        settled(
            "Lan ơi phẩy mai Nam có đi không? Nam bảo là bận rồi.",
            "Lan ơi, mai Nam có đi không? Nam bảo là bận rồi."));
  }

  @Test
  public void namesKeepTheirCapital() {
    assertEquals(
        "Tao ở Hà Nội Hà Nội hôm nay lạnh lắm Messenger của tao bị lỗi",
        settled(
            "Tao ở Hà Nội. Hà Nội hôm nay lạnh lắm.", "Tao ở Hà Nội. Hà Nội hôm nay lạnh lắm.",
            " Mẹ xin giờ của tao bị lỗi.", "Tao ở Hà Nội. Hà Nội hôm nay lạnh lắm. Messenger của tao bị lỗi."));
    assertEquals("Mai đi ăn nhé Linh cũng đi", settled("Mai đi ăn nhé. Linh cũng đi.", "Mai đi ăn nhé. Linh cũng đi."));
    assertEquals("Xong rồi Thắng ơi", settled("Xong rồi.", "Xong rồi.", " Thắng ơi.", "Xong rồi. Thắng ơi."));
    assertEquals("Xong rồi em ơi", settled("Xong rồi.", "Xong rồi.", " Em ơi.", "Xong rồi. Em ơi."));
    assertEquals("Fine I'm coming", settled("Fine.", "Fine.", " I'm coming.", "Fine. I'm coming."));
    assertEquals("Dùng USB nhé iPhone của tao", settled("Dùng USB nhé. iPhone của tao.", "Dùng USB nhé. iPhone của tao."));
  }

  @Test
  public void capitalsAfterAPauseGoButNamesStay() {
    assertEquals("Hello tôi là được rồi", settled("Hello.", "Hello.", " Tôi là. Được rồi.", "Hello. Tôi là Được rồi."));
    assertEquals("Gặp chị Phương rồi", settled("Gặp chị Phương rồi", "Gặp chị Phương rồi."));
    assertEquals("Đi Hồ Tây nhé", settled("Đi Hồ Tây nhé", "Đi Hồ Tây nhé."));
    assertEquals("Xem Để Mị chưa", settled("Xem Để Mị chưa", "Xem Để Mị chưa."));
  }

  @Test
  public void correctionsMoveTheMarksAlong() {
    assertEquals("I am Jimmy.", settled("I am Gemini {period}", "I am Gemini.", " Jimmy, not Gemini.", "I am Jimmy."));
    assertEquals(
        "Tối nay 8 giờ, nhớ nhé.",
        settled(
            "Tối nay 7 giờ {phẩy} nhớ nhé {chấm}", "Tối nay 7 giờ, nhớ nhé.",
            " À nhầm 8 giờ.", "Tối nay 8 giờ, nhớ nhé."));
    assertEquals(
        "Mua ba quả cam",
        settled(
            "Mua hai quả táo.", "Mua hai quả táo.",
            " {xóa câu vừa rồi}", "",
            " Mua ba quả cam.", "Mua ba quả cam."));
    assertEquals("Em chào anh", settled("Em chào anh {phẩy}", "Em chào anh,", " Bỏ dấu phẩy đi.", "Em chào anh"));
  }

  @Test
  public void aGuessShowsMarksAsSoonAsTheyAreSure() {
    assertEquals("Em chào anh", live("Em chào anh"));
    assertEquals("Em chào anh,", live("Em chào anh {phẩy}"));
    assertEquals("Em chào anh, em gửi anh file nhé.", live("Em chào anh {phẩy} em gửi anh file nhé {chấm}"));
    assertEquals("Em chào anh, em gửi anh file nhé. Anh xem giúp em", live("Em chào anh {phẩy} em gửi anh file nhé {chấm} Anh xem giúp em {dấu"));
    assertEquals("Anh xem giúp em, cảm", live("Anh xem giúp em dấu {phẩy} cảm"));
    assertEquals("Mai mình đi học nhé nhớ mang", live("Mai mình đi học nhé. Nhớ mang"));
    assertEquals("Mua: trứng, sữa", live("Mua hai chấm trứng phẩy sữa"));
    assertEquals("Cô chấm bài", live("Cô chấm bài"));
    assertEquals("Được chín phẩy năm điểm", live("Được chín phẩy năm điểm"));
    SpokenText before = SpokenText.EMPTY.settle("Hello.", "Hello.", NAMES);
    assertEquals("Hello tôi là", before.with(" Tôi là", false, NAMES).text());
    assertEquals("Hello Jimmy", before.with(" Jimmy", false, NAMES).text());
  }

  @Test
  public void aRecognizerWithoutASecondOpinion() {
    assertEquals("em gửi anh nhé.", SpokenText.EMPTY.with("em gửi anh nhé chấm", true, NAMES).text());
    assertEquals("cô chấm bài rồi", SpokenText.EMPTY.with("cô chấm bài rồi", true, NAMES).text());
    assertEquals("em chào anh, em đây", SpokenText.EMPTY.with("em chào anh dấu phẩy em đây", true, NAMES).text());
    assertEquals("dòng một\nDòng hai", SpokenText.EMPTY.with("dòng một xuống dòng dòng hai", true, NAMES).text());
  }

  @Test
  public void theWordListsTellNames() {
    for (String name : List.of("Jimmy", "Gemini", "Messenger", "Google", "Facebook", "London", "Monday", "Android"))
      assertTrue(name, NAMES.test(name));
    for (String word : List.of("Hello", "The", "May", "Will", "Mai", "Anh", "Long", "Tối", "Ok", "Meeting", "Xyzzyq"))
      assertFalse(word, NAMES.test(word));
  }

  @Test
  public void nothingGivesNothing() {
    assertEquals("", settled("", ""));
    assertEquals("", live("  "));
    assertTrue(SpokenText.EMPTY.isEmpty());
  }

  /** Google puts more than marks in braces, and once in a while something without a sense. */
  @Test
  public void bracesAroundAnythingElseAreWords() {
    for (String heard : new String[] {"dấu {xóa câu vừa rồi}", "dấu {_}", "dấu {}", "dấu {", "mẹ ơi dấu {phẩy ơi} con về"}) {
      LiveTranscript transcript = new LiveTranscript(word -> false);
      transcript.hear(heard);
      transcript.text();
      transcript.settle("mẹ ơi con về");
      assertEquals(heard, "mẹ ơi con về", transcript.text().toLowerCase().replace(",", ""));
    }
  }

  /** "foo_bar" is one written word, but two when it is heard. Marks after it went one word too far. */
  @Test
  public void marksFindTheirPlaceAfterAWordOfSeveralPieces() {
    assertEquals(
        "Mở file foo_bar, rồi lưu lại.",
        settled("Mở file foo bar phẩy rồi lưu lại {chấm}", "Mở file foo_bar phẩy rồi lưu lại dấu chấm."));
    assertEquals(
        "Gửi a_b_c cho Linh, mai xem", settled("Gửi a b c cho Linh phẩy mai xem", "Gửi a_b_c cho Linh phẩy mai xem."));
    assertEquals(
        "Gửi a_b_c cho Linh, mai xem",
        settled("Gửi a b c cho Linh mai xem", "Gửi a_b_c cho Linh phẩy mai xem.")); // Only the model has heard it.
    assertEquals("Run my_test, then stop", settled("Run my test then stop", "Run my_test comma then stop."));
    assertEquals("We made it!", settled("We made it", "We made it {exclamation_mark}"));
  }
}
