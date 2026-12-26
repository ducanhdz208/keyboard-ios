// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.content.Context;
import android.os.SystemClock;
import android.util.AtomicFile;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Where the clipboard list is kept: a private file that is encrypted as a whole, as any copy may be a password.
 * Neither the storage nor the keystore answers at once, so all of this is done on a thread of its own. It is one for
 * all keyboards that Android starts, which keeps what they read and write in order.
 */
final class ClipboardFile {
  /** The first line of the file. Up to version 1.7.1 the list itself began there, with only some of it encrypted. */
  private static final String SEALED = "clipboard-sealed\n";

  private static final ExecutorService WORK =
      Executors.newSingleThreadExecutor(task -> new Thread(task, "clipboard"));
  private static final Envelope ENVELOPE = new Envelope(Secret::seal, Secret::open);
  /** How often the list was deleted: what was to be written before that is not. Guarded by the class. */
  private static int deletions;

  private ClipboardFile() {}

  static File of(Context context) {
    return new File(context.getNoBackupFilesDir(), "clipboard_history.txt");
  }

  /** The list in the file, or an empty one. */
  static CompletableFuture<ClipboardHistory> read(Context context) {
    File file = of(context);
    int before = deletions();
    return CompletableFuture.supplyAsync(() -> read(file, before), WORK);
  }

  private static ClipboardHistory read(File file, int before) {
    try {
      String data = new String(new AtomicFile(file).readFully(), StandardCharsets.UTF_8);
      if (data.startsWith(SEALED)) return ClipboardHistory.decode(open(data.substring(SEALED.length())), text -> "");
      // An earlier version left most of it readable, so it is written anew at once.
      boolean[] whole = {true};
      ClipboardHistory history =
          ClipboardHistory.decode(
              data,
              secrets -> {
                String text = Secret.open(secrets);
                whole[0] = !text.isEmpty();
                return text;
              });
      if (whole[0]) write(file, history.encode(), before);
      return history;
    } catch (IOException missingOrUnreadable) {
      return new ClipboardHistory();
    } catch (RuntimeException damaged) {
      Log.w("ClipboardFile", "Unreadable: " + damaged.getClass().getSimpleName());
      return new ClipboardHistory();
    }
  }

  /** A busy keystore may turn down a question that it answers a moment later. */
  private static String open(String sealed) {
    String text = ENVELOPE.open(sealed);
    if (text != null) return text;
    SystemClock.sleep(150);
    return ENVELOPE.open(sealed);
  }

  /** Writes the list as it is now, a little later. */
  static void write(Context context, ClipboardHistory history) {
    File file = of(context);
    ClipboardHistory now = history.copy();
    int before = deletions();
    WORK.execute(() -> write(file, now.encode(), before));
  }

  private static void write(File file, String text, int before) {
    String sealed = ENVELOPE.seal(text);
    synchronized (ClipboardFile.class) {
      if (deletions != before) return;
      AtomicFile target = new AtomicFile(file);
      if (sealed.isEmpty()) {
        // Without a keystore the list lasts until the app ends; it is never written as it is.
        target.delete();
        return;
      }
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
  static synchronized void delete(Context context) {
    deletions++;
    new AtomicFile(of(context)).delete();
  }
}
