// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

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
    page.note(getString(R.string.typing_test_note));
    field(
        getString(R.string.message),
        InputType.TYPE_CLASS_TEXT
            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
        EditorInfo.IME_ACTION_NONE,
        4);
    field(getString(R.string.search), InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEARCH, 1);
    field(
        getString(R.string.number),
        InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL,
        EditorInfo.IME_ACTION_NEXT,
        1);
    field(
        getString(R.string.password_test),
        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
        EditorInfo.IME_ACTION_DONE,
        1);
    field("E-mail", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
        EditorInfo.IME_ACTION_GO, 1);
    setContentView(page);
    WindowInsetsController controller = getWindow().getDecorView().getWindowInsetsController();
    int lightBars =
        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    if (controller != null) controller.setSystemBarsAppearance(ui.dark ? 0 : lightBars, lightBars);
  }

  private void field(String name, int type, int action, int lines) {
    page.section(name);
    EditText field = new EditText(this);
    field.setContentDescription(name);
    field.setId(action == EditorInfo.IME_ACTION_GO ? R.id.test_email
        : action == EditorInfo.IME_ACTION_SEARCH ? R.id.test_search
        : action == EditorInfo.IME_ACTION_NEXT ? R.id.test_number
        : action == EditorInfo.IME_ACTION_DONE ? R.id.test_password : R.id.test_message);
    field.setInputType(type);
    field.setImeOptions(action);
    field.setMinLines(lines);
    field.setMaxLines(lines);
    ui.style(field, 17, ui.ink, ui.regular);
    field.setBackground(null);
    field.setPadding(ui.dp(16), ui.dp(15), ui.dp(16), ui.dp(15));
    if (lines > 1) field.setGravity(Gravity.TOP | Gravity.START);
    page.add(field);
    if (action == EditorInfo.IME_ACTION_SEARCH)
      field.setOnEditorActionListener(
          (view, id, event) -> {
            Toast.makeText(this, getString(R.string.search_action_works), Toast.LENGTH_SHORT).show();
            return true;
          });
  }
}
