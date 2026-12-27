// SPDX-License-Identifier: GPL-3.0-only
package hu.keyboard.proof;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.URLSpan;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Displays the repository notice in one column. The license texts themselves stay verbatim. */
final class NoticeText {
  private static final Pattern LINK = Pattern.compile("\\[([^\\]]+)\\]\\(([^)]+)\\)");
  private static final int SPAN = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

  private NoticeText() {}

  static CharSequence format(String notice, String project) {
    var out = new SpannableStringBuilder();
    for (String block : notice.strip().split("\\n\\s*\\n")) {
      if (block.startsWith("# ")) continue; // Already the page title.
      if (block.startsWith("| ")) {
        // Each component gets a heading, then its source, license and local files.
        String[] rows = block.split("\\n");
        for (int i = 2; i < rows.length; i++) {
          String[] cells = rows[i].split("\\|");
          for (int j = 1; j < cells.length; j++) {
            out.append(j == 1 ? "\n\n" : "\n");
            if (j == 1) heading(out, cells[j].strip(), 1.1f);
            else inline(out, cells[j].strip(), project);
          }
        }
      } else {
        if (out.length() > 0) out.append("\n\n");
        if (block.startsWith("## ")) heading(out, block.substring(3), 1.25f);
        else inline(out, block.replace('\n', ' '), project);
      }
    }
    return out;
  }

  private static void heading(SpannableStringBuilder out, String title, float scale) {
    int start = out.length();
    out.append(title, new StyleSpan(Typeface.BOLD), SPAN);
    out.setSpan(new RelativeSizeSpan(scale), start, out.length(), SPAN);
  }

  private static void inline(SpannableStringBuilder out, String text, String project) {
    String line = text.replace("`", "").replace("**", "");
    Matcher link = LINK.matcher(line);
    int cursor = 0;
    while (link.find()) {
      out.append(line, cursor, link.start());
      String url = link.group(2);
      if (!url.startsWith("https://") && !url.startsWith("http://")) url = project + "/blob/main/" + url;
      out.append(link.group(1), new URLSpan(url), SPAN);
      cursor = link.end();
    }
    out.append(line, cursor, line.length());
  }
}
