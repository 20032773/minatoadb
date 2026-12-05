package org.adaway.ui.prefs;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import androidx.annotation.AttrRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import org.adaway.R;

/**
 * This class is a preference screen with a Material 3 Expressive look: each category is a group of
 * rounded tonal cards and each icon is drawn in a tonal circle, like Android 16 settings.
 */
public abstract class M3PreferenceFragment extends PreferenceFragmentCompat {
    /**
     * The icon circle tones, one per category: container and content color attributes.
     */
    private static final int[][] ICON_TONES = {
            {com.google.android.material.R.attr.colorPrimaryContainer, com.google.android.material.R.attr.colorOnPrimaryContainer},
            {com.google.android.material.R.attr.colorTertiaryContainer, com.google.android.material.R.attr.colorOnTertiaryContainer},
            {com.google.android.material.R.attr.colorSecondaryContainer, com.google.android.material.R.attr.colorOnSecondaryContainer},
    };

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        setDivider(null);
        RecyclerView listView = getListView();
        listView.addItemDecoration(new GroupDecoration(requireContext(), this::getVisiblePreferences));
        listView.setClipToPadding(false);
        listView.setPadding(0, 0, 0, dp(requireContext(), 24));
        decorateIcons(getPreferenceScreen(), -1);
    }

    /**
     * Show the list and text preferences in Material 3 dialogs instead of the AndroidX
     * Preference library dialogs (AppCompat style).
     */
    @Override
    public void onDisplayPreferenceDialog(@NonNull Preference preference) {
        if (preference instanceof ListPreference) {
            showListDialog((ListPreference) preference);
        } else if (preference instanceof EditTextPreference) {
            showEditTextDialog((EditTextPreference) preference);
        } else {
            super.onDisplayPreferenceDialog(preference);
        }
    }

    private void showListDialog(ListPreference preference) {
        CharSequence[] entries = preference.getEntries();
        CharSequence[] values = preference.getEntryValues();
        if (entries == null || values == null) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getDialogTitle(preference))
                .setSingleChoiceItems(entries, preference.findIndexOfValue(preference.getValue()), (dialog, which) -> {
                    dialog.dismiss();
                    String value = values[which].toString();
                    if (preference.callChangeListener(value)) {
                        preference.setValue(value);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showEditTextDialog(EditTextPreference preference) {
        View content = getLayoutInflater().inflate(R.layout.preference_edit_text_m3, null);
        TextInputLayout inputLayout = content.findViewById(R.id.preferenceInputLayout);
        TextInputEditText editText = content.findViewById(R.id.preferenceEditText);
        CharSequence message = preference.getDialogMessage();
        if (message != null) {
            inputLayout.setHelperText(message);
        }
        String text = preference.getText();
        editText.setText(text);
        editText.setSelection(text == null ? 0 : text.length());
        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getDialogTitle(preference))
                .setView(content)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    String value = editText.getText() == null ? "" : editText.getText().toString();
                    if (preference.callChangeListener(value)) {
                        preference.setText(value);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        // Show the keyboard with the dialog
        dialog.setOnShowListener(d -> {
            editText.requestFocus();
            androidx.core.view.WindowCompat.getInsetsController(dialog.getWindow(), editText)
                    .show(androidx.core.view.WindowInsetsCompat.Type.ime());
        });
        dialog.show();
    }

    private static CharSequence getDialogTitle(androidx.preference.DialogPreference preference) {
        return preference.getDialogTitle() != null ? preference.getDialogTitle() : preference.getTitle();
    }

    /**
     * Get the visible preferences in list order, as the preference adapter lays them out
     * (categories are items too).
     */
    private List<Preference> getVisiblePreferences() {
        List<Preference> preferences = new ArrayList<>();
        addVisiblePreferences(getPreferenceScreen(), preferences);
        return preferences;
    }

    private static void addVisiblePreferences(@Nullable PreferenceGroup group, List<Preference> preferences) {
        if (group == null) {
            return;
        }
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (!preference.isVisible()) {
                continue;
            }
            preferences.add(preference);
            if (preference instanceof PreferenceCategory) {
                addVisiblePreferences((PreferenceGroup) preference, preferences);
            }
        }
    }

    /**
     * Put each preference icon in a tonal circle, the tone depending on its category.
     */
    private void decorateIcons(@Nullable PreferenceGroup group, int categoryIndex) {
        if (group == null) {
            return;
        }
        int category = categoryIndex;
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (preference instanceof PreferenceCategory) {
                category++;
                decorateIcons((PreferenceGroup) preference, category);
            } else {
                // Show the current choice of list preferences
                if (preference instanceof ListPreference && preference.getSummaryProvider() == null
                        && preference.getSummary() == null) {
                    preference.setSummaryProvider(ListPreference.SimpleSummaryProvider.getInstance());
                }
                Drawable icon = preference.getIcon();
                if (icon != null) {
                    preference.setIcon(iconBadge(icon, ICON_TONES[Math.max(category, 0) % ICON_TONES.length]));
                }
            }
        }
    }

    private Drawable iconBadge(Drawable icon, int[] tone) {
        Context context = requireContext();
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(color(context, tone[0]));
        int size = dp(context, 40);
        circle.setSize(size, size);
        Drawable tintedIcon = icon.mutate();
        tintedIcon.setTintList(ColorStateList.valueOf(color(context, tone[1])));
        LayerDrawable badge = new LayerDrawable(new Drawable[]{circle, tintedIcon});
        int inset = dp(context, 9);
        badge.setLayerInset(1, inset, inset, inset, inset);
        return badge;
    }

    private static int color(Context context, @AttrRes int attr) {
        return MaterialColors.getColor(context, attr, 0);
    }

    private static int dp(Context context, int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics());
    }

    /**
     * Lay out the preferences of a category as a group of cards: large outer corners, small inner
     * corners and a small gap between items.
     */
    private static class GroupDecoration extends RecyclerView.ItemDecoration {
        private final int margin;
        private final int gap;
        private final int categoryGap;
        private final float largeRadius;
        private final float smallRadius;
        private final int cardColor;
        private final int rippleColor;

        private final java.util.function.Supplier<List<Preference>> preferences;

        GroupDecoration(Context context, java.util.function.Supplier<List<Preference>> preferences) {
            this.preferences = preferences;
            this.margin = dp(context, 16);
            this.gap = dp(context, 2);
            this.categoryGap = dp(context, 12);
            this.largeRadius = dp(context, 24);
            this.smallRadius = dp(context, 6);
            this.cardColor = color(context, com.google.android.material.R.attr.colorSurfaceContainer);
            this.rippleColor = color(context, com.google.android.material.R.attr.colorOnSurface) & 0x1FFFFFFF;
        }

        @Override
        public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent,
                                   @NonNull RecyclerView.State state) {
            int position = parent.getChildAdapterPosition(view);
            List<Preference> items = this.preferences.get();
            if (position == RecyclerView.NO_POSITION || position >= items.size()) {
                return;
            }
            Preference preference = items.get(position);
            outRect.left = this.margin;
            outRect.right = this.margin;
            if (preference instanceof PreferenceCategory) {
                outRect.top = position == 0 ? 0 : this.categoryGap;
                view.setBackground(null);
                return;
            }
            boolean hasPrevious = position > 0 && isGroupItem(items, position - 1);
            boolean hasNext = position + 1 < items.size() && isGroupItem(items, position + 1);
            outRect.top = hasPrevious ? this.gap : 0;
            float top = hasPrevious ? this.smallRadius : this.largeRadius;
            float bottom = hasNext ? this.smallRadius : this.largeRadius;
            float[] radii = {top, top, top, top, bottom, bottom, bottom, bottom};
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadii(radii);
            shape.setColor(this.cardColor);
            GradientDrawable mask = new GradientDrawable();
            mask.setCornerRadii(radii);
            mask.setColor(0xFFFFFFFF);
            view.setBackground(new RippleDrawable(ColorStateList.valueOf(this.rippleColor), shape, mask));
        }

        private static boolean isGroupItem(List<Preference> items, int position) {
            return !(items.get(position) instanceof PreferenceCategory);
        }
    }
}
