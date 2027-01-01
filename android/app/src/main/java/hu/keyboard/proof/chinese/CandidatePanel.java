// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import hu.keyboard.proof.R;
import hu.keyboard.proof.chinese.PinyinDecoder.Candidate;
import hu.keyboard.proof.keyboard.KeyboardProofView;
import java.util.List;
import java.util.function.Consumer;

/** Everything that the open pinyin may stand for, line by line in place of the keys. */
public final class CandidatePanel extends LinearLayout {
  private final boolean dark, glass, blurred;
  private final Consumer<Candidate> pick;
  private final LinearLayout lines;
  private final ScrollView scroll;
  private List<Candidate> shown = List.of();
  private int linedUp;

  public CandidatePanel(
      Context context, boolean dark, boolean glass, boolean blurred, Consumer<Candidate> pick, Runnable close) {
    super(context);
    this.dark = dark;
    this.glass = glass && blurred;
    this.blurred = blurred;
    this.pick = pick;
    setWillNotDraw(false);
    lines = new LinearLayout(context);
    lines.setOrientation(VERTICAL);
    scroll = new ScrollView(context);
    scroll.setVerticalScrollBarEnabled(false);
    scroll.setPadding(0, 0, 0, dp(28)); // Above the line for gestures.
    scroll.setClipToPadding(false);
    scroll.addView(lines, new ScrollView.LayoutParams(-1, -2));
    addView(scroll, new LayoutParams(0, -1, 1));
    TextView less = cell("⌃", 32);
    less.setContentDescription(context.getString(R.string.cancel));
    less.setOnClickListener(view -> close.run());
    addView(less, new LayoutParams(dp(48), dp(48)));
  }

  public void show(List<Candidate> candidates) {
    shown = candidates;
    linedUp = 0;
    scroll.scrollTo(0, 0);
    if (scroll.getWidth() > 0) lineUp(scroll.getWidth());
  }

  @Override
  protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
    super.onLayout(changed, left, top, right, bottom);
    int width = scroll.getWidth();
    if (width > 0 && width != linedUp) post(() -> lineUp(width));
  }

  /** Puts as many into each line as have room, and lets them fill it. */
  private void lineUp(int width) {
    linedUp = width;
    lines.removeAllViews();
    LinearLayout line = null;
    int room = 0;
    for (Candidate one : shown) {
      TextView cell = cell(one.text(), 21);
      int wanted = Math.min(width, Math.max(dp(52), (int) cell.getPaint().measureText(one.text()) + dp(26)));
      if (line == null || wanted > room) {
        line = new LinearLayout(getContext());
        lines.addView(line, new LayoutParams(-1, dp(46)));
        View rule = new View(getContext());
        rule.setBackgroundColor(dark ? 0x28ffffff : 0x18000000);
        lines.addView(rule, new LayoutParams(-1, 1));
        room = width;
      }
      room -= wanted;
      cell.setOnClickListener(view -> pick.accept(one));
      line.addView(cell, new LayoutParams(wanted, -1, wanted));
    }
  }

  private TextView cell(String text, int size) {
    TextView cell = new TextView(getContext());
    CandidateRow.chinese(cell.getPaint());
    cell.setTextLocale(java.util.Locale.forLanguageTag("zh-Hans-CN"));
    cell.setText(text);
    // Like the labels of the keys it does not follow the font size of the phone.
    cell.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size);
    cell.setTextColor(dark ? Color.WHITE : 0xff1c1c1e);
    cell.setGravity(Gravity.CENTER);
    cell.setSingleLine();
    StateListDrawable ground = new StateListDrawable();
    ground.addState(new int[] {android.R.attr.state_pressed}, new ColorDrawable(dark ? 0x22ffffff : 0x14000000));
    cell.setBackground(ground);
    return cell;
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    // The same board as behind the letters, which is drawn on a width of 1179.
    float scale = getWidth() / 1179f;
    if (scale <= 0) return;
    canvas.save();
    canvas.scale(scale, scale);
    int tint = KeyboardProofView.boardTint(dark, glass, blurred);
    KeyboardProofView.drawSurface(canvas, 0, getHeight() / scale, tint, dark, false, 1f);
    canvas.restore();
  }
}
