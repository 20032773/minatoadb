/*
 * Copyright (C) 2011-2012 Dominik Schürmann <dominik@dominikschuermann.de>
 *
 * This file is part of AdAway.
 *
 * AdAway is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * AdAway is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with AdAway.  If not, see <http://www.gnu.org/licenses/>.
 *
 */

package org.adaway.ui.help;

import android.os.Bundle;
import android.text.Html;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.method.LinkMovementMethod;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.RawRes;
import androidx.fragment.app.Fragment;

import org.adaway.R;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;

import static android.text.Html.FROM_HTML_MODE_LEGACY;

import timber.log.Timber;

public class HelpFragmentHtml extends Fragment {
    private static final String TAG = "Help";
    private static final String ARG_HTML_FILE = "htmlFile";

    /**
     * Create a new instance of HelpFragmentHtml, providing "htmlFile" as an argument.
     */
    static HelpFragmentHtml newInstance(@RawRes int htmlFile) {
        HelpFragmentHtml instance = new HelpFragmentHtml();

        // Supply html raw file input as an argument.
        Bundle args = new Bundle();
        args.putInt(ARG_HTML_FILE, htmlFile);
        instance.setArguments(args);

        return instance;
    }

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.help_fragment, container, false);
        String html = "";
        if (getArguments() != null) {
            try {
                html = readHtmlRawFile(getArguments().getInt(ARG_HTML_FILE));
            } catch (IOException e) {
                Timber.w("Failed to read help file.");
            }
        }
        // The page is an introduction followed by <h2> topics, each shown in its own card
        String[] parts = html.split("<h2>");
        TextView introTextView = view.findViewById(R.id.helpTextView);
        introTextView.setText(toSpanned(parts[0]));
        introTextView.setMovementMethod(LinkMovementMethod.getInstance());
        android.widget.LinearLayout sections = view.findViewById(R.id.helpSections);
        for (int i = 1; i < parts.length; i++) {
            int titleEnd = parts[i].indexOf("</h2>");
            if (titleEnd == -1) {
                continue;
            }
            String title = Html.fromHtml(parts[i].substring(0, titleEnd), FROM_HTML_MODE_LEGACY).toString();
            String body = parts[i].substring(titleEnd + "</h2>".length());
            View section = inflater.inflate(R.layout.help_section, sections, false);
            TextView titleTextView = section.findViewById(R.id.sectionTitle);
            TextView bodyTextView = section.findViewById(R.id.sectionBody);
            View chevron = section.findViewById(R.id.sectionChevron);
            titleTextView.setText(title);
            bodyTextView.setText(toSpanned(body));
            bodyTextView.setMovementMethod(LinkMovementMethod.getInstance());
            section.findViewById(R.id.sectionHeader).setOnClickListener(v -> {
                boolean expand = bodyTextView.getVisibility() != View.VISIBLE;
                bodyTextView.setVisibility(expand ? View.VISIBLE : View.GONE);
                chevron.animate().rotation(expand ? 180F : 0F).setDuration(200).start();
            });
            sections.addView(section);
        }
        return view;
    }

    /**
     * Convert help HTML to styled text, numbering the ordered list items (not supported by
     * {@link Html}) and removing the trailing blank lines.
     */
    private static Spanned toSpanned(String html) {
        StringBuilder numbered = new StringBuilder();
        java.util.regex.Matcher list = java.util.regex.Pattern.compile("(?s)<ol>(.*?)</ol>").matcher(html);
        int last = 0;
        while (list.find()) {
            numbered.append(html, last, list.start());
            java.util.regex.Matcher item = java.util.regex.Pattern.compile("(?s)<li>(.*?)</li>").matcher(list.group(1));
            int number = 1;
            while (item.find()) {
                numbered.append("<p>").append(number++).append(". ").append(item.group(1)).append("</p>");
            }
            last = list.end();
        }
        numbered.append(html.substring(last));
        // Bullets with some space after the dot
        String bulleted = numbered.toString()
                .replaceAll("(?s)<li>(.*?)</li>", "<p>•&nbsp;&nbsp;$1</p>")
                .replaceAll("</?ul>", "");
        Spanned spanned = Html.fromHtml(bulleted, Html.FROM_HTML_MODE_COMPACT);
        int end = spanned.length();
        while (end > 0 && Character.isWhitespace(spanned.charAt(end - 1))) {
            end--;
        }
        return (Spanned) spanned.subSequence(0, end);
    }

    private String readHtmlRawFile(@RawRes int resourceId) throws IOException {
        try (InputStream inputStream = getResources().openRawResource(resourceId);
             BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream))) {
            StringBuilder content = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                content.append(line).append('\n');
            }
            return content.toString();
        }
    }
}
