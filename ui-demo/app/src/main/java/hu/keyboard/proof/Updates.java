// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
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
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Updates from the private repository that holds the released APKs, with a token of the user. It asks
 * only while the settings are open. An APK is installed if its checksum is the one GitHub tells, and
 * Android takes it only with the same signature as this app and after the user has agreed.
 *
 * <p>Besides {@link OnlineDictation} this is the only class that uses the network. It sends nothing but
 * the token, and that to GitHub's API alone.
 */
final class Updates {
  enum State { IDLE, CHECKING, CURRENT, AVAILABLE, DOWNLOADING, CONFIRMING, REFUSED, OFFLINE, FAILED }

  /** A published version, what was written about it, and where its APK is. */
  record Release(String version, String text, String asset, String sum, long size) {}

  private static final String TAG = "Updates";
  private static final String API = "https://api.github.com/repos/ducanhdz208/keyboard-ios-releases/";
  private static final String INSTALLED = "hu.keyboard.proof.INSTALLED";
  private static final long LARGEST = 200L << 20;

  private static Updates shared;

  /** One for the whole app, so that a download goes on when the page is drawn anew. */
  static synchronized Updates get(Context context) {
    if (shared == null)
      shared =
          new Updates(
              context.getApplicationContext(),
              new OkHttpClient.Builder()
                  .connectTimeout(10, TimeUnit.SECONDS)
                  .followSslRedirects(false) // Never from https to http.
                  .build(),
              API);
    return shared;
  }

  private final Context context;
  private final OkHttpClient client;
  private final String api;
  private final Handler handler = new Handler(Looper.getMainLooper());
  private State state = State.IDLE;
  private Release release;
  private int percent;
  private Runnable listener = () -> {};
  private boolean registered;

  Updates(Context context, OkHttpClient client, String api) {
    this.context = context;
    this.client = client;
    this.api = api;
  }

  /** Everything here is for the main thread. */
  State state() {
    return state;
  }

  /** The version to update to, once there is one. */
  String version() {
    return release == null ? "" : release.version();
  }

  int percent() {
    return percent;
  }

  /** What is new in that version, from the part of its text under this heading. */
  String news(String heading) {
    return release == null ? "" : part(release.text(), heading);
  }

  /** @param changed runs whenever something else is to be shown */
  void listen(Runnable changed) {
    listener = changed;
  }

  void unlisten(Runnable changed) {
    if (listener == changed) listener = () -> {};
  }

  private void show(State next) {
    state = next;
    listener.run();
  }

  /** The token was replaced or removed. */
  void reset() {
    if (state != State.DOWNLOADING && state != State.CONFIRMING) show(State.IDLE);
  }

  private boolean busy() {
    return state == State.CHECKING || state == State.DOWNLOADING;
  }

  // ---- What there is ----

  /** Asks for the newest version. */
  void check(String token, String installed) {
    if (busy()) return;
    show(State.CHECKING);
    client
        .newCall(request(api + "releases/latest", token, "application/vnd.github+json"))
        .enqueue(
            new Callback() {
              @Override
              public void onFailure(Call call, IOException error) {
                handler.post(() -> show(State.OFFLINE));
              }

              @Override
              public void onResponse(Call call, Response response) throws IOException {
                try (response) {
                  int code = response.code();
                  Release found = code == 200 ? parse(response.body().string(), api) : null;
                  handler.post(
                      () -> {
                        if (found != null) {
                          release = found;
                          show(newer(found.version(), installed) ? State.AVAILABLE : State.CURRENT);
                        } else show(refused(code) ? State.REFUSED : State.FAILED);
                      });
                }
              }
            });
  }

  private static Request request(String url, String token, String accept) {
    return new Request.Builder()
        .url(url)
        .header("Authorization", "Bearer " + token)
        .header("Accept", accept)
        .header("X-GitHub-Api-Version", "2022-11-28")
        .build();
  }

  /** GitHub does not tell a repository that the token may not see from one that is not there. */
  private static boolean refused(int code) {
    return code == 401 || code == 403 || code == 404;
  }

  /** The newest release, or null if it is not one of ours. */
  static Release parse(String json, String api) {
    try {
      JSONObject latest = new JSONObject(json);
      String version = latest.getString("tag_name").replaceFirst("^v", "");
      JSONArray assets = latest.getJSONArray("assets");
      for (int i = 0; i < assets.length(); i++) {
        JSONObject asset = assets.getJSONObject(i);
        if (!asset.getString("name").equals("Keyboard-iOS-" + version + ".apk")) continue;
        String url = asset.getString("url"), sum = asset.getString("digest");
        long size = asset.getLong("size");
        // The token goes along, so the address must be the one we expect.
        boolean ours = url.startsWith(api + "releases/assets/") && sum.matches("sha256:[0-9a-f]{64}");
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

  /** Whether version 1.10.0 is newer than 1.9.2; what follows the numbers does not count. */
  static boolean newer(String version, String installed) {
    int[] a = numbers(version), b = numbers(installed);
    for (int i = 0; i < 3; i++) if (a[i] != b[i]) return a[i] > b[i];
    return false;
  }

  private static int[] numbers(String version) {
    int[] result = new int[3];
    String[] parts = version.replaceFirst("[^0-9.].*$", "").split("\\.");
    for (int i = 0; i < Math.min(3, parts.length); i++)
      if (parts[i].matches("\\d{1,6}")) result[i] = Integer.parseInt(parts[i]);
    return result;
  }

  // ---- Getting it ----

  /** Downloads the version that was found straight into Android's installer, which then asks the user. */
  void install(String token) {
    if (busy() || release == null) return;
    Release wanted = release;
    percent = 0;
    show(State.DOWNLOADING);
    client
        .newCall(request(wanted.asset(), token, "application/octet-stream"))
        .enqueue(
            new Callback() {
              @Override
              public void onFailure(Call call, IOException error) {
                handler.post(() -> show(State.OFFLINE));
              }

              @Override
              public void onResponse(Call call, Response response) {
                try (response) {
                  if (response.isSuccessful()) hand(wanted, response.body().byteStream());
                  else {
                    int code = response.code();
                    handler.post(() -> show(refused(code) ? State.REFUSED : State.FAILED));
                  }
                } catch (IOException | RuntimeException broken) {
                  Log.w(TAG, "Update failed: " + broken.getClass().getSimpleName());
                  handler.post(() -> show(State.FAILED));
                }
              }
            });
  }

  private void hand(Release wanted, InputStream in) throws IOException {
    PackageInstaller installer = context.getPackageManager().getPackageInstaller();
    PackageInstaller.SessionParams params =
        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
    params.setAppPackageName(context.getPackageName());
    params.setSize(wanted.size());
    int id = installer.createSession(params);
    boolean committed = false;
    try (PackageInstaller.Session session = installer.openSession(id)) {
      try (OutputStream out = session.openWrite("app", 0, wanted.size())) {
        if (!copy(in, out, wanted)) throw new IOException("Not the file that was published");
        session.fsync(out);
      }
      session.commit(result(id));
      committed = true;
    } finally {
      if (!committed) installer.abandonSession(id);
    }
  }

  /** @return whether size and checksum are the published ones */
  private boolean copy(InputStream in, OutputStream out, Release wanted) throws IOException {
    MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
    byte[] buffer = new byte[1 << 16];
    long done = 0;
    for (int n; (n = in.read(buffer)) >= 0; ) {
      done += n;
      if (done > wanted.size()) return false;
      digest.update(buffer, 0, n);
      out.write(buffer, 0, n);
      int now = (int) (done * 100 / wanted.size());
      handler.post(
          () -> {
            if (state != State.DOWNLOADING || now == percent) return;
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
    if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
      Intent question = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
      if (question == null) {
        show(State.FAILED);
        return;
      }
      show(State.CONFIRMING);
      context.startActivity(question.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    } else if (status == PackageInstaller.STATUS_FAILURE_ABORTED) show(State.AVAILABLE);
    else if (status != PackageInstaller.STATUS_SUCCESS) {
      Log.w(TAG, "Not installed: " + status);
      show(State.FAILED);
    }
  }
}
