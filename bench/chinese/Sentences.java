// SPDX-License-Identifier: GPL-3.0-only
import hu.keyboard.proof.chinese.*;
import hu.keyboard.proof.typing.Phrases;
import java.nio.file.*;
import java.util.*;

/** Types the pinyin of each line (text, tab, keys) and prints the text, the keys and ten answers. See run.sh. */
public class Sentences {
  public static void main(String[] args) throws Exception {
    long began = System.nanoTime();
    PinyinWords words = PinyinWords.load(Files.newInputStream(Path.of(args[0], "chinese/words.bin")));
    Phrases phrases = Phrases.load(Files.newInputStream(Path.of(args[0], "phrases/zh.bin")));
    System.err.printf("loaded in %d ms%n", (System.nanoTime() - began) / 1_000_000);
    PinyinDecoder decoder = new PinyinDecoder(words, phrases, null);
    List<Long> times = new ArrayList<>();
    StringBuilder out = new StringBuilder();
    for (String line : Files.readAllLines(Path.of(args[1]))) {
      String[] row = line.split("\t");
      decoder.start(Phrases.BREAK, Phrases.BREAK);
      for (char c : row[1].toCharArray()) {
        long key = System.nanoTime();
        decoder.type(c);
        decoder.sentences(5);
        decoder.words(30);
        times.add(System.nanoTime() - key);
      }
      out.append(row[0]).append('\t').append(row[1]);
      var found = args.length > 2 ? decoder.words(10) : decoder.sentences(10);
      for (var c : found) out.append('\t').append(c.text());
      out.append('\n');
    }
    System.out.print(out);
    Collections.sort(times);
    System.err.printf("%d keys, ms per key: median %.2f, 95%% %.2f, 99%% %.2f, most %.1f%n", times.size(),
        times.get(times.size() / 2) / 1e6, times.get(times.size() * 95 / 100) / 1e6,
        times.get(times.size() * 99 / 100) / 1e6, times.get(times.size() - 1) / 1e6);
    System.gc();
    System.err.printf("%d MB of heap in use%n", (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) >> 20);
    if (phrases == null || words == null) throw new AssertionError();
  }
}
