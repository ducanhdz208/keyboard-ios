// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.update;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Updates from the project's releases on GitHub; {@link Channel} says which. The released app asks only while
 * the settings are open. An APK is installed if its checksum is the one that the release tells, and Android
 * takes it only with the same signature as this app and after the user has agreed.
 *
 * <p>Besides {@link OnlineDictation} this is the only class that uses the network. It fetches public files
 * and says nothing about the user or the phone.
 */
public final class Updates {
  public enum State { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, READY, CONFIRMING, OFFLINE, FAILED }

  /** A published version, what was written about it, and where its APK is. */
  record Release(String version, String text, String apk, String sum, long size) {}

  /**
   * Where new versions come from.
   *
   * @param latest what tells about the newest one, in the way of GitHub's API
   * @param files where the APKs of all of them are
   * @param token for a private repository, empty while there is none; null for a public one
   */
  record Source(String latest, String files, String token) {}

  private static final String TAG = "Updates";
  private static final String INSTALLED = "hu.keyboard.proof.INSTALLED";
  private static final long LARGEST = 200L << 20;

  private static Updates shared;

  /** One for the whole app, so that a download goes on when the page is drawn anew. */
  public static synchronized Updates get(Context context) {
    if (shared == null) shared = create(context);
    return shared;
  }

  static Updates create(Context context) {
    Context app = context.getApplicationContext();
    OkHttpClient client =
        new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .followSslRedirects(false) // Never from https to http.
            .build();
    return new Updates(app, client, () -> Channel.source(app));
  }

  /** The version of this app. */
  public static String installed(Context context) {
    try {
      return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
    } catch (android.content.pm.PackageManager.NameNotFoundException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private final Context context;
  private final OkHttpClient client;
  private final Supplier<Source> source;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private State state = State.IDLE;
  private Release release;
  private int percent;
  /** The question that is under way. Only its answer counts. */
  private Call call;
  /** The download that waits for {@link #commit} or for the user, or 0, and whether it need not wait. */
  private int session;
  private boolean atOnce;
  /** The download that Android has got. It takes a moment to answer, and each is handed over only once. */
  private int committed;
  /** Android's question whether to install that download, for when nobody could see it; else null. */
  private Intent question;
  private boolean refused;
  private Runnable listener = () -> {};
  private boolean registered;

  Updates(Context context, OkHttpClient client, Supplier<Source> source) {
    this.context = context;
    this.client = client;
    this.source = source;
  }

  /** Everything here is for the main thread. */
  public State state() {
    return state;
  }

  /** The version to update to, once there is one. */
  public String version() {
    return release == null ? "" : release.version();
  }

  public int percent() {
    return percent;
  }

  /** Whether GitHub did not take the token at the last question. */
  boolean refused() {
    return refused;
  }

  /** The token is gone, and with it what GitHub said about it. */
  void forgetRefusal() {
    refused = false;
  }

  /** What is new in that version, from the part of its text under this heading. */
  public String news(String heading) {
    return release == null ? "" : part(release.text(), heading);
  }

  /** @param changed runs whenever something else is to be shown */
  public void listen(Runnable changed) {
    listener = changed;
  }

  public void unlisten(Runnable changed) {
    if (listener == changed) listener = () -> {};
  }

  private void show(State next) {
    state = next;
    listener.run();
  }

  private boolean busy() {
    return state == State.CHECKING || state == State.DOWNLOADING;
  }

  /** Lets go of the connection. What was found before is still there. */
  void cancel() {
    if (call != null) call.cancel();
    call = null;
    if (busy()) show(state == State.CHECKING || release == null ? State.IDLE : State.AVAILABLE);
  }

  /** Runs what a connection has led to on the main thread, unless something else is asked by then. */
  private void answer(Call from, Runnable then) {
    handler.post(
        () -> {
          if (from == call) then.run();
        });
  }

  // ---- What there is ----

  /**
   * Asks for the newest version.
   *
   * @return whether somebody was asked
   */
  public boolean check(String installed) {
    if (busy()) return false;
    Source from = source.get();
    refused = false;
    if (from.token() != null && from.token().isEmpty()) return false; // Nobody to ask yet.
    Call question = client.newCall(request(from, from.latest(), "application/vnd.github+json"));
    call = question;
    show(State.CHECKING);
    question.enqueue(
        new Callback() {
          @Override
          public void onFailure(Call call, IOException error) {
            answer(call, () -> show(State.OFFLINE));
          }

          @Override
          public void onResponse(Call call, Response response) {
            try (response) {
              int code = response.code();
              Release found = code == 200 ? parse(response.body().string(), from) : null;
              answer(
                  call,
                  () -> {
                    // GitHub does not tell a repository that the token may not see from one that is not there.
                    refused = from.token() != null && (code == 401 || code == 403 || code == 404);
                    if (found != null) {
                      release = found;
                      show(newer(found.version(), installed) ? State.AVAILABLE : State.CURRENT);
                    } else show(State.FAILED);
                  });
            } catch (IOException error) {
              answer(call, () -> show(State.OFFLINE));
            } catch (RuntimeException broken) {
              Log.w(TAG, "Update check failed: " + broken.getClass().getSimpleName());
              answer(call, () -> show(State.FAILED));
            }
          }
        });
    return true;
  }

  private static Request request(Source from, String address, String accept) {
    Request.Builder request = new Request.Builder().url(address);
    if (from.token() != null)
      request
          .header("Authorization", "Bearer " + from.token()) // Not passed on to the server that has the file.
          .header("Accept", accept)
          .header("X-GitHub-Api-Version", "2022-11-28");
    return request.build();
  }

  /** The newest release, or null if it is not one of ours. */
  static Release parse(String json, Source from) {
    try {
      JSONObject latest = new JSONObject(json);
      String version = latest.getString("tag_name").replaceFirst("^v", "");
      JSONArray assets = latest.getJSONArray("assets");
      for (int i = 0; i < assets.length(); i++) {
        JSONObject asset = assets.getJSONObject(i);
        if (!asset.getString("name").equals("Keyboard-iOS-" + version + ".apk")) continue;
        String url = asset.getString(from.token() == null ? "browser_download_url" : "url"), sum = asset.getString("digest");
        long size = asset.getLong("size");
        boolean ours = url.startsWith(from.files()) && sum.matches("sha256:[0-9a-f]{64}");
        if (!ours || size <= 0 || size > LARGEST) return null;
        return new Release(version, latest.optString("body"), url, sum.substring(7), size);
      }
    } catch (JSONException unexpected) {
      Log.w(TAG, "Unexpected answer");
    }
    return null;
  }

  /** The lines of a text in Markdown under one of its headings; empty if it has no such heading. */
  static String part(String text, String heading) {
    StringBuilder part = new StringBuilder();
    boolean here = false;
    for (String line : text.split("\\R")) {
      if (line.startsWith("## ")) here = line.substring(3).trim().equals(heading);
      else if (here) part.append(line.replaceFirst("^[-*] ", "• ")).append('\n');
    }
    return part.toString().trim();
  }

  /** Whether version 1.10.0 is newer than 1.9.2. Betas such as 1.7.0-beta.2 come before 1.7.0 itself. */
  public static boolean newer(String version, String installed) {
    int[] a = numbers(version), b = numbers(installed);
    for (int i = 0; i < a.length; i++) if (a[i] != b[i]) return a[i] > b[i];
    return false;
  }

  /** The three numbers of a version and that of the beta; what else follows them does not count. */
  private static int[] numbers(String version) {
    int[] result = {0, 0, 0, Integer.MAX_VALUE};
    Matcher beta = BETA.matcher(version);
    if (beta.find()) result[3] = beta.group(1) == null ? 0 : Integer.parseInt(beta.group(1));
    String[] parts = version.replaceFirst("[^0-9.].*$", "").split("\\.");
    for (int i = 0; i < Math.min(3, parts.length); i++)
      if (parts[i].matches("\\d{1,6}")) result[i] = Integer.parseInt(parts[i]);
    return result;
  }

  private static final Pattern BETA = Pattern.compile("-beta(?:\\.(\\d{1,6}))?$");

  // ---- Getting it ----

  /**
   * Downloads the version that was found straight into Android's installer, which then asks the user. What is there
   * already is not downloaded again.
   */
  public void install() {
    atOnce = true;
    if (state == State.READY) commit();
    else if (state != State.CONFIRMING || !ask()) download();
  }

  /** Only downloads it: {@link #commit} lets it in. */
  void fetch() {
    atOnce = false;
    download();
  }

  /**
   * Shows Android's question. Android lets no app come up from behind, and says nothing then: whoever taps the update
   * once more is asked again.
   *
   * @return whether there is still something to ask about
   */
  private boolean ask() {
    if (question == null || context.getPackageManager().getPackageInstaller().getSessionInfo(session) == null) return false;
    try {
      context.startActivity(question);
      return true;
    } catch (RuntimeException gone) {
      Log.w(TAG, "Cannot ask: " + gone.getClass().getSimpleName());
      return false;
    }
  }

  /** Gives up the last download, so that Android does not keep it beside the next one. */
  private void drop() {
    if (session != 0) abandon(context.getPackageManager().getPackageInstaller(), session);
    session = 0;
    question = null;
  }

  /** Hands what was downloaded to Android, which ends this app to replace it. */
  void commit() {
    if (state != State.READY || committed == session) return;
    try (PackageInstaller.Session open = context.getPackageManager().getPackageInstaller().openSession(session)) {
      committed = session;
      open.commit(result(session));
    } catch (IOException | RuntimeException gone) {
      Log.w(TAG, "Not installed: " + gone.getClass().getSimpleName());
      show(State.FAILED);
    }
  }

  private void download() {
    if (busy() || release == null) return;
    drop();
    Release wanted = release;
    Source from = source.get();
    percent = 0;
    Call download = client.newCall(request(from, wanted.apk(), "application/octet-stream"));
    call = download;
    show(State.DOWNLOADING);
    download.enqueue(
        new Callback() {
          @Override
          public void onFailure(Call call, IOException error) {
            answer(call, () -> show(State.OFFLINE));
          }

          @Override
          public void onResponse(Call call, Response response) {
            try (response) {
              if (response.isSuccessful()) hand(wanted, call, response.body().byteStream());
              else answer(call, () -> show(State.FAILED));
            } catch (IOException | RuntimeException broken) {
              Log.w(TAG, "Update failed: " + broken.getClass().getSimpleName());
              answer(call, () -> show(State.FAILED));
            }
          }
        });
  }

  /** Downloads that were never let in, as when the app ended before, would take up room for days. */
  private static final long STALE_MS = 60 * 60 * 1000L;

  private void hand(Release wanted, Call from, InputStream in) throws IOException {
    PackageInstaller installer = context.getPackageManager().getPackageInstaller();
    for (PackageInstaller.SessionInfo old : installer.getMySessions())
      if (System.currentTimeMillis() - old.getCreatedMillis() > STALE_MS) abandon(installer, old.getSessionId());
    PackageInstaller.SessionParams params =
        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
    params.setAppPackageName(context.getPackageName());
    params.setSize(wanted.size());
    // Android lets an app update itself without a question if it has asked for this permission.
    if (context.checkSelfPermission(QUIETLY) == PackageManager.PERMISSION_GRANTED)
      params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
    int id = installer.createSession(params);
    boolean complete = false;
    try (PackageInstaller.Session open = installer.openSession(id)) {
      try (OutputStream out = open.openWrite("app", 0, wanted.size())) {
        if (!copy(in, out, wanted, from)) throw new IOException("Not the file that was published");
        open.fsync(out);
      }
      complete = true;
    } finally {
      if (!complete) abandon(installer, id);
    }
    handler.post(
        () -> {
          if (from != call) {
            abandon(installer, id); // Nobody waits for it any more.
            return;
          }
          session = id;
          show(State.READY);
          if (atOnce) commit();
        });
  }

  private static void abandon(PackageInstaller installer, int id) {
    try {
      installer.abandonSession(id);
    } catch (RuntimeException gone) {
      // Android has cleared it away already.
    }
  }

  private static final String QUIETLY = "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION";

  /** @return whether size and checksum are the published ones */
  private boolean copy(InputStream in, OutputStream out, Release wanted, Call from) throws IOException {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
    byte[] buffer = new byte[1 << 16];
    long done = 0;
    int told = 0;
    for (int n; (n = in.read(buffer)) >= 0; ) {
      done += n;
      if (done > wanted.size()) return false;
      digest.update(buffer, 0, n);
      out.write(buffer, 0, n);
      int now = (int) (done * 100 / wanted.size());
      if (now == told) continue;
      told = now;
      answer(
          from,
          () -> {
            if (state != State.DOWNLOADING) return;
            percent = now;
            listener.run();
          });
    }
    return done == wanted.size() && String.format("%064x", new BigInteger(1, digest.digest())).equals(wanted.sum());
  }

  private android.content.IntentSender result(int id) {
    register();
    return PendingIntent.getBroadcast(
            context,
            id,
            new Intent(INSTALLED).setPackage(context.getPackageName()),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE) // Android adds the status.
        .getIntentSender();
  }

  private synchronized void register() {
    if (registered) return;
    registered = true;
    context.registerReceiver(
        new BroadcastReceiver() {
          @Override
          public void onReceive(Context context, Intent intent) {
            installed(intent);
          }
        },
        new IntentFilter(INSTALLED),
        Context.RECEIVER_NOT_EXPORTED);
  }

  /** After a success nobody is here any more: Android has replaced the app. */
  private void installed(Intent intent) {
    int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
    // Android also tells of a download that was given up for another one.
    if (intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, session) != session) return;
    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
      if (state == State.CONFIRMING) return; // Two taps, and one question.
      question = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
      if (question == null) {
        show(State.FAILED);
        return;
      }
      question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
      show(State.CONFIRMING);
      if (!ask()) show(State.FAILED);
      return;
    }
    session = 0;
    question = null;
    if (status == PackageInstaller.STATUS_FAILURE_ABORTED) show(State.AVAILABLE);
    else if (status != PackageInstaller.STATUS_SUCCESS) {
      Log.w(TAG, "Not installed: " + status);
      show(State.FAILED);
    }
  }
}
