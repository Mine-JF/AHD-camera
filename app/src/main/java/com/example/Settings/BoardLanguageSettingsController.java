package com.example.Settings;

import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import com.example.ahd_camera.R;
import java.util.Locale;

final class BoardLanguageSettingsController implements SettingsContentController {
    private static final String[] TAGS = {"zh-CN", "zh-TW", "en", "ja", "ko", "de", "fr", "es", "it", "nl", "pl", "pt", "ru"};
    private static final String[] NAMES = {"简体中文", "繁體中文", "English", "日本語", "한국어", "Deutsch",
            "Français", "Español", "Italiano", "Nederlands", "Polski", "Português", "Русский"};
    private final Runnable close;
    private Button selector;
    private LinearLayout options;
    private View dropdown;
    private int selected;

    BoardLanguageSettingsController(Runnable close) { this.close = close; }

    @Override public void bind(View view) {
        Locale locale = AppCompatDelegate.getApplicationLocales().get(0);
        if (locale == null) locale = view.getResources().getConfiguration().getLocales().get(0);
        if ("zh".equals(locale.getLanguage())) {
            selected = "Hant".equals(locale.getScript()) || "TW".equals(locale.getCountry())
                    || "HK".equals(locale.getCountry()) || "MO".equals(locale.getCountry()) ? 1 : 0;
        } else {
            selected = 2;
            for (int i = 2; i < TAGS.length; i++) if (TAGS[i].equals(locale.getLanguage())) selected = i;
        }
        selector = view.findViewById(R.id.board_language_select);
        options = view.findViewById(R.id.board_language_options);
        dropdown = view.findViewById(R.id.board_language_dropdown);
        updateLabel();
        for (int i = 0; i < NAMES.length; i++) {
            final int index = i;
            Button item = new Button(view.getContext(), null, 0, R.style.BoardTimeButton);
            item.setText(NAMES[i]);
            item.setBackgroundResource(R.drawable.board_language_option_bg);
            item.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
            int inset = (int) (12 * view.getResources().getDisplayMetrics().density);
            item.setPaddingRelative(inset, 0, inset, 0);
            item.setTextSize(28);
            item.setAllCaps(false);
            item.setFocusableInTouchMode(true);
            item.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));
            float density = view.getResources().getDisplayMetrics().density;
            item.setMinHeight(Math.round(54 * density));
            item.setPaddingRelative(Math.round(12 * density), Math.round(8 * density),
                    Math.round(12 * density), Math.round(8 * density));
            item.setOnClickListener(v -> {
                selected = index;
                updateLabel();
                collapse();
            });
            options.addView(item);
        }
        selector.setOnClickListener(v -> {
            if (dropdown.getVisibility() == View.VISIBLE) collapse();
            else {
                dropdown.setVisibility(View.VISIBLE);
                options.getChildAt(selected).requestFocus();
            }
        });
        view.findViewById(R.id.board_language_close).setOnClickListener(v -> close.run());
        view.findViewById(R.id.board_language_save).setOnClickListener(v -> {
            close.run();
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(TAGS[selected]));
        });
    }

    boolean handleRemoteCommand(String command) {
        if (dropdown.getVisibility() != View.VISIBLE) return false;
        if ("BACK".equals(command) || "BACK_LONG".equals(command)) {
            collapse();
            return true;
        }
        if (!"UP_DOWN".equals(command) && !"DOWN_DOWN".equals(command)) return false;
        int index = options.indexOfChild(options.getFocusedChild());
        int delta = "UP_DOWN".equals(command) ? -1 : 1;
        options.getChildAt(Math.floorMod((index < 0 ? selected : index) + delta, NAMES.length)).requestFocus();
        return true;
    }

    private void updateLabel() { selector.setText(NAMES[selected]); }
    private void collapse() {
        dropdown.setVisibility(View.GONE);
        selector.requestFocus();
    }
}
