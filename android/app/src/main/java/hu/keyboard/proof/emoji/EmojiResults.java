// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof.emoji;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityManager;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import hu.keyboard.proof.R;

/**
 * The row of emoji that a search found. Its cells stay from key to key: making them anew took longer than the
 * search itself.
 */
@SuppressLint("ViewConstructor")
final class EmojiResults extends HorizontalScrollView {
  /** So many emoji stand in the row at once; a last cell leads on to the next ones. */
  private static final int PAGE = 40;

  private final LinearLayout row;
  private final List<TextView> cells = new ArrayList<>();
  private final TextView onward, nothing;
  private final String language;
  private final Consumer<EmojiCatalog.Entry> chosen;
  private List<EmojiCatalog.Entry> found = List.of();
  private int from;

  EmojiResults(Context context, int ink, String language, Consumer<EmojiCatalog.Entry> chosen) {
    super(context);
    this.language = language;
    this.chosen = chosen;
    setHorizontalScrollBarEnabled(false);
    row = new LinearLayout(context);
    addView(row);
    onward = new TextView(context);
    onward.setTextSize(24);
    onward.setTextColor(ink);
    onward.setGravity(Gravity.CENTER);
    onward.setOnClickListener(v -> page(from + PAGE < found.size() ? from + PAGE : 0));
    row.addView(onward, new LinearLayout.LayoutParams(dp(48), -1));
    nothing = new TextView(context);
    nothing.setText(R.string.no_results);
    nothing.setTextColor(ink);
    nothing.setGravity(Gravity.CENTER_VERTICAL);
    nothing.setPadding(dp(12), 0, 0, 0);
    row.addView(nothing, new LinearLayout.LayoutParams(-2, -1));
    onward.setVisibility(GONE);
    nothing.setVisibility(GONE);
  }

  void show(List<EmojiCatalog.Entry> found) {
    this.found = found;
    page(0);
  }

  private void page(int start) {
    from = start;
    scrollTo(0, 0);
    int count = Math.min(PAGE, found.size() - from);
    while (cells.size() < count) cells.add(cell());
    for (int i = 0; i < cells.size(); i++) {
      TextView cell = cells.get(i);
      cell.setVisibility(i < count ? VISIBLE : GONE);
      if (i >= count) continue;
      EmojiCatalog.Entry entry = found.get(from + i);
      if (entry == cell.getTag()) continue;
      cell.setTag(entry);
      cell.setText(entry.emoji);
      cell.setContentDescription(entry.keywords(language));
    }
    boolean more = from + PAGE < found.size();
    onward.setText(more ? "…" : "↺");
    onward.setVisibility(more || from > 0 ? VISIBLE : GONE);
    nothing.setVisibility(found.isEmpty() ? VISIBLE : GONE);
    announce();
  }

  /** Tells screen readers that the whole row is new. Android 13 and 14 do so for one cell, and the others stay as read. */
  private void announce() {
    AccessibilityManager manager = getContext().getSystemService(AccessibilityManager.class);
    if (manager == null || !manager.isEnabled()) return;
    AccessibilityEvent event = new AccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
    event.setContentChangeTypes(AccessibilityEvent.CONTENT_CHANGE_TYPE_SUBTREE);
    sendAccessibilityEventUnchecked(event);
  }

  private TextView cell() {
    TextView cell = new TextView(getContext());
    cell.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 25);
    cell.setIncludeFontPadding(false);
    cell.setSingleLine();
    cell.setTypeface(EmojiCatalog.font(getContext()));
    cell.setGravity(Gravity.CENTER);
    cell.setOnClickListener(v -> chosen.accept((EmojiCatalog.Entry) v.getTag()));
    row.addView(cell, cells.size(), new LinearLayout.LayoutParams(dp(48), -1));
    return cell;
  }

  private int dp(int value) {
    return Math.round(value * getResources().getDisplayMetrics().density);
  }
}
