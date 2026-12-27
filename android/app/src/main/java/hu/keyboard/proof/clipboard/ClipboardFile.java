// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.clipboard;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import hu.keyboard.proof.Secret;

/**
 * Where the clipboard list is kept: a private file that is encrypted as a whole, as any copy may be a password.
 * Neither the storage nor the keystore answers at once, so all of this is done on a thread of its own. It is one for
 * all keyboards that Android starts, which keeps what they read and write in order.
 */
public final class ClipboardFile {
  /** The first line of the file. Up to version 1.7.1 the list itself began there, with only some of it encrypted. */
  private static final String SEALED = "clipboard-sealed\n";

  private static final ExecutorService WORK =
      Executors.newSingleThreadExecutor(task -> new Thread(task, "clipboard"));
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  /** Another one in tests, for a keystore that does not work. */
  public static volatile Envelope envelope = new Envelope(Secret::seal, Secret::open);
  /** How often the list was deleted: what was to be written before that is not. Guarded by the class. */
  private static int deletions;

  private ClipboardFile() {}

  public static File of(Context context) {
    return new File(context.getNoBackupFilesDir(), "clipboard_history.txt");
  }

  /** The list in the file, or an empty one, which is {@link ClipboardHistory#unread} if there is one all the same. */
  public static CompletableFuture<ClipboardHistory> read(Context context) {
    File file = of(context);
    int before = deletions();
    return CompletableFuture.supplyAsync(() -> read(file, before), WORK);
  }

  private static ClipboardHistory read(File file, int before) {
    try {
      String data = new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8);
      if (data.startsWith(SEALED)) {
        String list = patiently(() -> envelope.open(data.substring(SEALED.length())));
        return list == null ? ClipboardHistory.unreadable() : ClipboardHistory.decode(list, text -> "");
      }
      // An earlier version left most of it readable, so it is written anew at once.
      boolean[] whole = {true};
      ClipboardHistory history =
          ClipboardHistory.decode(
              data,
              secrets -> {
                String text = patiently(() -> Secret.open(secrets));
                whole[0] = !text.isEmpty();
                return text;
              });
      if (whole[0]) write(file, history.encode(), before);
      return history;
    } catch (FileNotFoundException none) {
      return new ClipboardHistory();
    } catch (IOException | RuntimeException damaged) {
      Log.w("ClipboardFile", "Unreadable: " + damaged.getClass().getSimpleName());
      return ClipboardHistory.unreadable();
    }
  }

  /** A busy keystore may turn down a question that it answers a moment later. */
  private static String patiently(Supplier<String> question) {
    String answer = question.get();
    if (answer != null && !answer.isEmpty()) return answer;
    SystemClock.sleep(150);
    return question.get();
  }

  /**
   * Reads a list once more that could not be read, and adds what was copied since then. Until that works its file stays
   * as it is. Main thread only, like the list itself.
   *
   * @param done runs once the whole list is there
   */
  public static void recover(Context context, ClipboardHistory history, Runnable done) {
    File file = of(context);
    int before = deletions();
    WORK.execute(
        () -> {
          ClipboardHistory saved = read(file, before);
          if (saved.unread()) return;
          MAIN.post(
              () -> {
                if (deletions() != before || !history.unread()) return;
                history.recover(saved);
                write(context, history);
                done.run();
              });
        });
  }

  /** Writes the list as it is now, a little later. */
  public static void write(Context context, ClipboardHistory history) {
    if (history.unread()) {
      recover(context, history, () -> {});
      return;
    }
    File file = of(context);
    ClipboardHistory now = history.copy();
    int before = deletions();
    WORK.execute(() -> write(file, now.encode(), before));
  }

  private static void write(File file, String text, int before) {
    String sealed = patiently(() -> envelope.seal(text));
    // Without a keystore the list lasts until the app ends, as it is never written as it is. The last one that could
    // be written stays: nothing else is left of it once the app has ended.
    if (sealed.isEmpty()) return;
    synchronized (ClipboardFile.class) {
      if (deletions != before) return;
      AtomicFile target = new AtomicFile(file);
      FileOutputStream out = null;
      try {
        out = target.startWrite();
        out.write((SEALED + sealed).getBytes(StandardCharsets.UTF_8));
        target.finishWrite(out);
      } catch (IOException failed) {
        if (out != null) target.failWrite(out);
      }
    }
  }

  private static synchronized int deletions() {
    return deletions;
  }

  /** Deletes the list at once, with what is still to be written. */
  public static synchronized void delete(Context context) {
    deletions++;
    new AtomicFile(of(context)).delete();
  }
}
