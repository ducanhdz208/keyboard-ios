// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;
import hu.keyboard.proof.KeyboardSettings;
import hu.keyboard.proof.R;
import hu.keyboard.proof.keyboard.KeyboardLayoutMetrics;
import hu.keyboard.proof.keyboard.KeyboardProofView;

/** The search field, cancel button and results between the editor and the letter keys. */
@SuppressLint("ViewConstructor")
public final class EmojiSearchPanel extends LinearLayout {
  private final SearchField field;
  private final EmojiResults results;
  private final LinearLayout controls;
  private final boolean dark;
  private final int tint;
  private final Paint cutout;

  public EmojiSearchPanel(Context context, KeyboardSettings settings, Runnable expand, Runnable cancel,
      Consumer<EmojiCatalog.Entry> select) {
    super(context);
    dark = settings.dark(getResources());
    boolean blur = settings.blurActive();
    boolean glass = blur && settings.liquidGlass();
    int ink = dark ? Color.WHITE : Color.BLACK;
    tint = KeyboardProofView.boardTint(dark, glass, blur);
    setOrientation(VERTICAL);
    setWillNotDraw(false);
    setSideInset(0);

    field = new SearchField(context, dark);
    field.setSingleLine();
    field.setEllipsize(TextUtils.TruncateAt.START);
    field.setGravity(Gravity.CENTER_VERTICAL);
    field.setHint(R.string.search_emoji);
    field.setHintTextColor(dark ? 0xffacacac : 0xff626268);
    field.setTextColor(ink);
    field.setTextSize(16);
    field.setBackground(null);
    field.setPadding(px(14), 0, px(14), 0);
    field.setOnClickListener(tap -> expand.run());
    if (glass) {
      // Replace the tint beneath the field. Stacking two translucent layers would obscure the app.
      cutout = new Paint(Paint.ANTI_ALIAS_FLAG);
      cutout.setXfermode(KeyboardProofView.REPLACE);
      cutout.setColor(KeyboardProofView.glassFill(dark));
      field.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> invalidate());
    } else {
      cutout = null;
      GradientDrawable fill = new GradientDrawable();
      int solid = dark ? 0xff444444 : Color.WHITE;
      fill.setColor(blur ? (dark ? 0xe0444444 : 0xf0ffffff) : solid);
      fill.setCornerRadius(px(20));
      field.setBackground(fill);
    }

    controls = new LinearLayout(context);
    controls.setGravity(Gravity.CENTER_VERTICAL);
    controls.addView(field, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
    controls.addView(cancelButton(cancel), LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT);
    addView(controls, LayoutParams.MATCH_PARENT, px(40));
    results = new EmojiResults(context, ink, settings.language(), select);
    addView(results, LayoutParams.MATCH_PARENT, px(48));
  }

  private TextView cancelButton(Runnable cancel) {
    var button = new TextView(getContext());
    button.setGravity(Gravity.CENTER);
    button.setPaddingRelative(px(10), 0, px(4), 0);
    button.setText(getResources().getText(R.string.cancel));
    button.setTextColor(dark ? 0xff68b3ff : 0xff0063cd);
    button.setOnClickListener(tap -> cancel.run());
    return button;
  }

  public void showQuery(String text) {
    field.setText(text);
  }

  public void setSideInset(int inset) {
    int side = px(12) + inset;
    setPadding(side, px(11), side, 0);
  }

  public void show(EmojiCatalog.Found match) {
    showQuery(match.text());
    results.show(match.emoji());
  }

  private int px(int dp) {
    return Math.round(getResources().getDisplayMetrics().density * dp);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    float scale = getWidth() / 1179f;
    if (scale <= 0) return;
    int previous = canvas.save();
    canvas.scale(scale, scale);
    KeyboardProofView.drawSurface(
        canvas, 0, getHeight() / scale, tint, dark, KeyboardLayoutMetrics.landscape(getResources()), 1f, false);
    canvas.restoreToCount(previous);
    if (cutout == null || field.getWidth() == 0) return;
    int x = controls.getLeft(), y = controls.getTop(), radius = px(20);
    canvas.drawRoundRect(x + field.getLeft(), y + field.getTop(), x + field.getRight(), y + field.getBottom(),
        radius, radius, cutout);
  }
}
