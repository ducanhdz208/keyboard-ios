// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.Toast;
import hu.keyboard.proof.keyboard.Wallpaper;
import hu.keyboard.proof.ui.IosPage;
import hu.keyboard.proof.ui.IosUi;

/** Real editors of every common kind, to try the keyboard in. */
public final class TypingActivity extends Activity {
  private IosUi ui;
  private IosPage page;

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    getWindow().setDecorFitsSystemWindows(false);
    ui = new IosUi(this);
    page =
        new IosPage(
            ui, getString(R.string.try_keyboard), getString(R.string.back_settings), this::finish);
    page.wallpaper(new Wallpaper(ui));
    int text = InputType.TYPE_CLASS_TEXT;
    int message = text | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
    int number = InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
    field(R.id.test_message, getString(R.string.message), message, EditorInfo.IME_ACTION_NONE, 5);
    field(R.id.test_search, getString(R.string.search), text, EditorInfo.IME_ACTION_SEARCH, 1);
    field(R.id.test_number, getString(R.string.number), number, EditorInfo.IME_ACTION_NEXT, 1);
    field(
        R.id.test_password,
        getString(R.string.password),
        text | InputType.TYPE_TEXT_VARIATION_PASSWORD,
        EditorInfo.IME_ACTION_DONE,
        1);
    field(
        R.id.test_email, "E-mail", text | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, EditorInfo.IME_ACTION_GO, 1);
    setContentView(page);

    WindowInsetsController bars = getWindow().getDecorView().getWindowInsetsController();
    int lightBars =
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    if (bars != null) bars.setSystemBarsAppearance(ui.dark ? 0 : lightBars, lightBars);
  }

  private void field(int id, String name, int type, int action, int lines) {
    page.section(name);
    EditText field = new EditText(this);
    field.setId(id);
    field.setContentDescription(name);
    field.setInputType(type);
    field.setImeOptions(action);
    field.setMinLines(lines);
    field.setMaxLines(lines);
    ui.style(field, 17, ui.ink, ui.regular);
    field.setBackground(null);
    field.setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15));
    if (lines > 1) field.setGravity(Gravity.TOP | Gravity.START);
    page.add(field);
    field.setOnEditorActionListener(
        (view, asked, event) -> {
          if (asked != EditorInfo.IME_ACTION_SEARCH) return false;
          Toast.makeText(this, R.string.search_action_works, Toast.LENGTH_SHORT).show();
          return true;
        });
  }
}
