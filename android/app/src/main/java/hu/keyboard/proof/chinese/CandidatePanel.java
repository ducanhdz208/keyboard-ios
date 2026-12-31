// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.chinese;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import hu.keyboard.proof.R;
import hu.keyboard.proof.chinese.PinyinDecoder.Candidate;
import hu.keyboard.proof.keyboard.KeyboardLayoutMetrics;
import hu.keyboard.proof.keyboard.KeyboardProofView;
import java.util.List;
import java.util.function.Consumer;

/** Everything that the open pinyin may stand for, line by line in place of the keys. */
public final class CandidatePanel extends LinearLayout {
  private final boolean dark, glass, blurred;
  private final Consumer<Candidate> pick;
  private final LinearLayout lines;
  private final ScrollView scroll;
  private final View less;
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
    setPadding(0, dp(8), 0, 0); // The service sets the sides.
    LayoutParams beside = new LayoutParams(0, -1, 1);
    beside.leftMargin = dp(10);
    addView(scroll, beside);
    // Where the arrow was that opened this, and like it.
    less =
        new View(context) {
          private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

          @Override
          protected void onDraw(Canvas canvas) {
            float scale = getWidth() / CandidateRow.ARROW;
            canvas.scale(scale, scale);
            paint.setColor(dark ? Color.WHITE : 0xff1c1c1e);
            CandidateRow.drawArrow(canvas, paint, CandidateRow.ARROW / 2, getHeight() / scale / 2, -8.5f);
          }
        };
    less.setContentDescription(context.getString(R.string.cancel));
    less.setOnClickListener(view -> close.run());
    addView(less, new LayoutParams(0, 0));
  }

  @Override
  protected void onMeasure(int width, int height) {
    // The arrow is as large as in the strip, which has the same room between the sides.
    float scale = (MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight()) / 1179f;
    less.getLayoutParams().width = Math.round(CandidateRow.ARROW * scale);
    less.getLayoutParams().height = Math.round(120 * scale);
    super.onMeasure(width, height);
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

  /** The columns of a line. Each text takes as many as it needs, so that all lines stand in the same ones. */
  private static final int COLUMNS = 6;

  /** Puts as many into each line as have room. */
  private void lineUp(int width) {
    linedUp = width;
    lines.removeAllViews();
    LinearLayout line = null;
    int room = 0, column = width / COLUMNS;
    for (Candidate one : shown) {
      TextView cell = cell(one.text(), 20);
      int needed = (int) cell.getPaint().measureText(one.text()) + dp(18);
      int wanted = Math.min(COLUMNS, (needed + column - 1) / column);
      if (line == null || wanted > room) {
        line = new LinearLayout(getContext());
        lines.addView(line, new LayoutParams(-1, dp(50)));
        View rule = new View(getContext());
        rule.setBackgroundColor(dark ? 0x28ffffff : 0x18000000);
        lines.addView(rule, new LayoutParams(-1, 1));
        room = COLUMNS;
      }
      room -= wanted;
      cell.setOnClickListener(view -> pick.accept(one));
      line.addView(cell, new LayoutParams(wanted * column, -1));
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
    KeyboardProofView.drawSurface(canvas, 0, getHeight() / scale, tint, dark,
        KeyboardLayoutMetrics.landscape(getResources()), 1f);
    canvas.restore();
  }
}
