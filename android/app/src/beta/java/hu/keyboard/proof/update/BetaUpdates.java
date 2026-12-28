// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.update;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.PowerManager;
import android.util.Log;
import hu.keyboard.proof.KeyboardSettings;
import hu.keyboard.proof.Secret;

/**
 * Keeps the developer beta up to date by itself. It looks for a new beta every few hours while the phone is on
 * Wi-Fi, downloads it and lets it in once the screen is off, as an update ends the keyboard for a moment.
 */
public final class BetaUpdates extends JobService {
  private static final String TAG = "BetaUpdates";
  private static final int REGULAR = 1, NOW = 2;
  private static final long EVERY_MS = 2 * 60 * 60 * 1000L;
  /** The one that waits for the screen to go off. Main thread only. */
  static Updates waiting;
  private static boolean listening;
  /** One for all jobs, as each has connections and a receiver of its own. Tests put in their own. */
  static Updates updates;
  /** The job that it works for now, or null. */
  private static JobParameters running;

  /** The keyboard has started, which it also does after the phone has and after every update. */
  static void start(Context context) {
    Context app = context.getApplicationContext();
    JobScheduler jobs = app.getSystemService(JobScheduler.class);
    ComponentName service = new ComponentName(app, BetaUpdates.class);
    if (jobs.getPendingJob(REGULAR) == null)
      jobs.schedule(
          new JobInfo.Builder(REGULAR, service)
              .setPeriodic(EVERY_MS)
              .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
              .build());
    if (listening) return;
    jobs.schedule(
        new JobInfo.Builder(NOW, service)
            .setMinimumLatency(20_000)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            .build());
    watchScreen(app);
  }

  /** Listens for the screen going off, also when a job woke the app before the keyboard ever started. */
  private static void watchScreen(Context context) {
    if (listening) return;
    listening = true;
    context
        .getApplicationContext()
        .registerReceiver(
            new BroadcastReceiver() {
              @Override
              public void onReceive(Context context, Intent intent) {
                letIn();
              }
            },
            new IntentFilter(Intent.ACTION_SCREEN_OFF));
  }

  private static void letIn() {
    Updates ready = waiting;
    waiting = null;
    if (ready != null) ready.commit();
  }

  @Override
  public boolean onStartJob(JobParameters parameters) {
    KeyboardSettings settings = new KeyboardSettings(this);
    boolean wanted = settings.enabled("update_auto", true) && !Secret.GITHUB.read(this).isEmpty();
    // Without this Android would ask each time, and with the screen off nobody is there to answer.
    boolean allowed = getPackageManager().canRequestPackageInstalls();
    if (running != null || waiting != null || !wanted || !allowed) return false;
    watchScreen(this);
    if (updates == null) updates = Updates.create(this);
    running = parameters;
    updates.listen(this::follow);
    if (updates.check(Updates.installed(this))) return true;
    leave();
    return false;
  }

  private void follow() {
    if (running == null) return;
    switch (updates.state()) {
      case AVAILABLE -> updates.fetch();
      case READY -> {
        Log.i(TAG, "Ready: " + updates.version());
        waiting = updates;
        jobFinished(leave(), false);
        if (!getSystemService(PowerManager.class).isInteractive()) letIn();
      }
      case CURRENT, OFFLINE, FAILED -> jobFinished(leave(), false);
      default -> {}
    }
  }

  /** The job is over. Nothing holds on to this service any longer. */
  private static JobParameters leave() {
    JobParameters done = running;
    running = null;
    updates.listen(() -> {});
    return done;
  }

  @Override
  public boolean onStopJob(JobParameters parameters) {
    if (running != null && running.getJobId() == parameters.getJobId()) {
      leave();
      updates.cancel();
    }
    return true; // Wi-Fi went away: again when it is back.
  }
}
