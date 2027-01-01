// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import hu.keyboard.proof.typing.Phrases;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Looks pinyin up on a thread of its own. The {@link PinyinDecoder} goes on from the keys of the last question. */
public final class PinyinEngine implements PinyinSession.Engine, AutoCloseable {
  /** All that is needed for Chinese. It never changes. */
  public record Models(PinyinWords words, Phrases phrases) {}

  /** So many whole sentences come first, and so many words after them. */
  private static final int SENTENCES = 3, WORDS = 90, NEXT = 20;

  private final Supplier<Models> models;
  private final Executor main;
  private final PinyinMemory memory;
  private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> new Thread(task, "pinyin"));
  /** Set once they are loaded. */
  private volatile Models loaded;
  // For the worker only.
  private PinyinDecoder decoder;
  private String before, keys = "";
  private int learned = -1;

  /** @param models loads them, which takes a while; null where they cannot be read */
  public PinyinEngine(Supplier<Models> models, PinyinMemory memory, Executor main) {
    this.models = models;
    this.memory = memory;
    this.main = main;
  }

  /** Loads the words before they are asked for. */
  public void prepare() {
    if (loaded == null && !worker.isShutdown()) worker.execute(this::open);
  }

  private boolean open() {
    if (loaded != null) return true;
    Models ready = models.get();
    if (ready == null) return false;
    decoder = new PinyinDecoder(ready.words, ready.phrases, memory);
    loaded = ready;
    return true;
  }

  @Override
  public String split(String keys) {
    Models ready = loaded;
    return ready == null ? keys : ready.words.split(keys);
  }

  @Override
  public Future<PinyinSession.Answer> ask(String before, String keys, Consumer<PinyinSession.Answer> reply) {
    if (worker.isShutdown()) return null;
    Callable<PinyinSession.Answer> work = () -> {
      PinyinSession.Answer answer = new PinyinSession.Answer(before, keys, open() ? look(before, keys) : List.of());
      main.execute(() -> reply.accept(answer));
      return answer;
    };
    return worker.submit(work);
  }

  private List<PinyinDecoder.Candidate> look(String before, String wanted) {
    int version = memory.version();
    if (!before.equals(this.before) || version != learned || keys.isEmpty() || wanted.isEmpty() || wanted.charAt(0) != keys.charAt(0)) {
      int[] context = loaded.words.context(before);
      decoder.start(context[0], context[1]);
      this.before = before;
      learned = version;
      keys = "";
    }
    while (!wanted.startsWith(keys)) {
      decoder.back();
      keys = keys.substring(0, keys.length() - 1);
    }
    for (int i = keys.length(); i < wanted.length(); i++) decoder.type(wanted.charAt(i));
    keys = wanted;
    if (keys.isEmpty()) return decoder.next(NEXT);
    Map<String, PinyinDecoder.Candidate> found = new LinkedHashMap<>();
    for (PinyinDecoder.Candidate one : decoder.sentences(SENTENCES)) found.put(one.text(), one);
    // No Chinese explains all the keys, so they may be a word of another language.
    if (found.isEmpty()) found.put(keys, new PinyinDecoder.Candidate(keys, keys.length(), 0));
    for (PinyinDecoder.Candidate one : decoder.words(WORDS)) found.putIfAbsent(one.text(), one);
    return new ArrayList<>(found.values());
  }

  @Override
  public void close() {
    worker.shutdownNow();
  }
}
