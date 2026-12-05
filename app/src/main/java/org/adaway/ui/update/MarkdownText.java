package org.adaway.ui.update;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * This class renders the small Markdown subset used by release notes: headings, bullets, bold,
 * inline code and links.
 */
final class MarkdownText {
    private static final Pattern INLINE = Pattern.compile("\\*\\*(.+?)\\*\\*|`([^`]+)`|\\[([^\\]]+)]\\(([^)\\s]+)\\)");

    private MarkdownText() {
    }

    /**
     * Render release notes.
     *
     * @param markdown The release notes in Markdown.
     * @return The styled text.
     */
    static CharSequence render(String markdown) {
        SpannableStringBuilder builder = new SpannableStringBuilder();
        String[] lines = markdown.replace("\r", "").split("\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("#")) {
                String title = trimmed.replaceFirst("^#+\\s*", "");
                if (builder.length() > 0) {
                    builder.append('\n');
                }
                int start = builder.length();
                appendInline(builder, title);
                builder.setSpan(new StyleSpan(Typeface.BOLD), start, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                builder.setSpan(new RelativeSizeSpan(1.15F), start, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                int indent = line.indexOf(trimmed.charAt(0)) / 2;
                builder.append("  ".repeat(Math.max(indent, 0))).append("•  ");
                appendInline(builder, trimmed.substring(2));
            } else if (trimmed.startsWith(">")) {
                appendInline(builder, trimmed.replaceFirst("^>\\s*", ""));
            } else {
                appendInline(builder, line);
            }
            builder.append('\n');
        }
        // Remove trailing line breaks
        while (builder.length() > 0 && builder.charAt(builder.length() - 1) == '\n') {
            builder.delete(builder.length() - 1, builder.length());
        }
        return builder;
    }

    private static void appendInline(SpannableStringBuilder builder, String text) {
        Matcher matcher = INLINE.matcher(text);
        int last = 0;
        while (matcher.find()) {
            builder.append(text, last, matcher.start());
            int start = builder.length();
            if (matcher.group(1) != null) {
                builder.append(matcher.group(1));
                builder.setSpan(new StyleSpan(Typeface.BOLD), start, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else if (matcher.group(2) != null) {
                builder.append(matcher.group(2));
                builder.setSpan(new TypefaceSpan("monospace"), start, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else {
                builder.append(matcher.group(3));
                builder.setSpan(new URLSpan(matcher.group(4)), start, builder.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            last = matcher.end();
        }
        builder.append(text, last, text.length());
    }
}
