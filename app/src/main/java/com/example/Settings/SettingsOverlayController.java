package com.example.Settings;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.SeekBar;

import androidx.appcompat.app.AppCompatActivity;

import com.example.ahd_camera.R;


/** The same settings pages, hosted inside the dashboard. */
public final class SettingsOverlayController {
    private final AppCompatActivity activity;
    private final View overlay;
    private final View menu;
    private final FrameLayout content;
    private final SeekBar brightness;
    private static final int MIN_BRIGHTNESS = 10;
    private static final int MAX_BRIGHTNESS = 255;
    private final android.os.Handler brightnessHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private int pendingBrightness = -1;
    private final Runnable commitBrightness = this::writeSystemBrightness;
    private final com.example.ahd_camera.device.BoardKeySound keySound;
    private final Runnable resetDistance;
    private View selectedTile;
    private SettingsContentController controller;
    private int activePage = -1;
    private Runnable closeStandaloneMedia;

    /** Refresh only settings resources; keep camera TextureViews and their session alive. */
    public void refreshLanguage() {
        for (int i = 0; i < TILES.length; i++) {
            ((android.widget.TextView) overlay.findViewById(TILES[i])).setText(LABELS[i]);
        }
        ((android.widget.TextView) overlay.findViewById(R.id.settings_overlay_title)).setText(R.string.board_settings);
        refreshTileHints();
        if (isVisible() && content.getVisibility() == View.VISIBLE && activePage >= 0) {
            View focused = content.findFocus();
            int focusedId = focused == null ? View.NO_ID : focused.getId();
            showPage(activePage);
            View replacement = focusedId == View.NO_ID ? null : content.findViewById(focusedId);
            if (replacement != null) replacement.requestFocus();
            else enterContent();
        }
    }

    private static final int[] TILES = {R.id.settings_tile_time, R.id.settings_tile_language,
            R.id.settings_tile_counter, R.id.settings_tile_sound,
            R.id.settings_tile_reset, R.id.settings_tile_media};
    private static final int[] LABELS = {R.string.board_device_time, R.string.board_device_language,
            R.string.board_device_counter, R.string.board_device_sound,
            R.string.settings_menu_factory_reset, R.string.board_device_media};
    private static final int[] PAGES = {1, 0, 2, 5, 7, 9};

    public SettingsOverlayController(AppCompatActivity activity, View overlay, Runnable openGimbal, Runnable resetDistance,
                                     java.util.function.IntConsumer openDetails, com.example.ahd_camera.device.BoardKeySound keySound) {
        this.activity = activity;
        this.keySound = keySound;
        this.overlay = overlay;
        this.resetDistance = resetDistance;
        menu = overlay.findViewById(R.id.settings_tile_home);
        content = overlay.findViewById(R.id.overlay_right_content);
        content.setFocusable(false);
        overlay.findViewById(R.id.settings_tile_gimbal).setOnClickListener(v -> openGimbal.run());
        overlay.findViewById(R.id.settings_tile_connections).setOnClickListener(v -> openDetails.accept(1));
        overlay.findViewById(R.id.settings_tile_storage).setOnClickListener(v -> openDetails.accept(2));
        brightness = overlay.findViewById(R.id.device_brightness);
        syncBrightness();
        brightness.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) applyBrightness(progress);
            }
        });
        brightness.setContentDescription(activity.getString(R.string.board_device_brightness_hint));
        refreshTileHints();
        prepareFocus(menu);
        selectedTile = overlay.findViewById(TILES[0]);
        for (int i = 0; i < TILES.length; i++) {
            View tile = overlay.findViewById(TILES[i]);
            final int page = PAGES[i];
            tile.setOnClickListener(v -> {
                selectedTile = v;
                if (content.getVisibility() == View.VISIBLE) return;
                content.setVisibility(View.VISIBLE);
                showPage(page);
                enterContent();
            });
        }
    }

    private void refreshTileHints() {
        java.util.Locale locale = activity.getResources().getConfiguration().getLocales().get(0);
        String languageName = locale.getDisplayName(locale);
        if ("zh".equals(locale.getLanguage())) {
            languageName = "Hant".equals(locale.getScript())
                    || java.util.Arrays.asList("TW", "HK", "MO").contains(locale.getCountry())
                    ? "繁體中文" : "简体中文";
        }
        applyTileHint(R.id.settings_tile_time, R.string.board_device_time, R.string.board_device_time_hint);
        setTileHint(R.id.settings_tile_language, R.string.board_device_language,
                activity.getString(R.string.board_device_language_hint, languageName));
        applyTileHint(R.id.settings_tile_gimbal, R.string.board_device_gimbal, R.string.board_device_gimbal_hint);
        applyTileHint(R.id.settings_tile_counter, R.string.board_device_counter, R.string.board_device_counter_hint);
        applyTileHint(R.id.settings_tile_media, R.string.board_device_media, R.string.board_device_media_hint);
        applyTileHint(R.id.settings_tile_connections, R.string.board_device_connections, R.string.board_device_connections_hint);
        applyTileHint(R.id.settings_tile_storage, R.string.device_detail_storage, R.string.board_device_storage_hint);
        applyTileHint(R.id.settings_tile_sound, R.string.board_device_sound, R.string.board_device_sound_hint);
        applyTileHint(R.id.settings_tile_signal, R.string.board_device_signal, R.string.board_device_signal_hint);
        ((android.widget.TextView) overlay.findViewById(R.id.board_device_about_line))
                .setText(R.string.board_device_about_line);
    }

    private void applyTileHint(int id, int label, int hint) {
        setTileHint(id, label, activity.getString(hint));
    }

    private void setTileHint(int id, int label, String hint) {
        android.widget.TextView tile = overlay.findViewById(id);
        String title = activity.getString(label);
        android.text.SpannableString text = new android.text.SpannableString(title + "\n" + hint);
        int start = title.length() + 1;
        text.setSpan(new android.text.style.ForegroundColorSpan(0xFF9FB0BB), start, text.length(), 0);
        text.setSpan(new android.text.style.RelativeSizeSpan(0.83f), start, text.length(), 0);
        tile.setText(text);
    }

    public void syncBrightness() {
        if (pendingBrightness >= 0) return;
        android.content.SharedPreferences prefs = activity.getSharedPreferences("board_display", 0);
        int fallback = prefs.getInt("native_window_brightness", -1);
        if (fallback >= 0) {
            setWindowBrightness(fallback / (float) MAX_BRIGHTNESS);
            brightness.setProgress(toSliderLevel(fallback));
            return;
        }
        int value = android.provider.Settings.System.getInt(activity.getContentResolver(),
                android.provider.Settings.System.SCREEN_BRIGHTNESS, 204);
        brightness.setProgress(toSliderLevel(value));
    }

    private int toSliderLevel(int value) {
        float ratio = (value - MIN_BRIGHTNESS) / (float) (MAX_BRIGHTNESS - MIN_BRIGHTNESS);
        int max = brightness.getMax();
        return Math.max(0, Math.min(max, Math.round(ratio * max)));
    }

    private void applyBrightness(int level) {
        int max = Math.max(1, brightness.getMax());
        pendingBrightness = MIN_BRIGHTNESS + Math.round(
                Math.max(0, Math.min(max, level)) * (MAX_BRIGHTNESS - MIN_BRIGHTNESS) / (float) max);
        setWindowBrightness(pendingBrightness / (float) MAX_BRIGHTNESS);
        brightnessHandler.removeCallbacks(commitBrightness);
        brightnessHandler.postDelayed(commitBrightness, 180L);
    }

    public void flushBrightness() {
        brightnessHandler.removeCallbacks(commitBrightness);
        if (pendingBrightness >= 0) writeSystemBrightness();
    }

    private void writeSystemBrightness() {
        int value = pendingBrightness;
        if (value < 0) return;
        pendingBrightness = -1;
        android.content.ContentResolver resolver = activity.getContentResolver();
        boolean written = false;
        try {
            written = android.provider.Settings.System.putInt(resolver,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    && android.provider.Settings.System.putInt(resolver,
                    android.provider.Settings.System.SCREEN_BRIGHTNESS, value);
        } catch (RuntimeException error) {
            android.util.Log.w("BoardBrightness", "System write unavailable; keeping app window brightness", error);
        }
        android.content.SharedPreferences.Editor editor = activity.getSharedPreferences("board_display", 0).edit();
        if (written) {
            editor.remove("native_window_brightness");
            setWindowBrightness(android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        } else {
            editor.putInt("native_window_brightness", value);
        }
        editor.apply();
    }

    private void setWindowBrightness(float value) {
        android.view.Window window = activity.getWindow();
        android.view.WindowManager.LayoutParams attributes = window.getAttributes();
        if (attributes.screenBrightness != value) {
            attributes.screenBrightness = value;
            window.setAttributes(attributes);
        }
    }

    public boolean isVisible() {
        return overlay.getVisibility() == View.VISIBLE;
    }

    public void show() {
        if (isVisible()) return;
        syncBrightness();
        overlay.setVisibility(View.VISIBLE);
        overlay.findViewById(R.id.settings_overlay_title).setVisibility(View.VISIBLE);
        ((View) content.getParent()).setBackgroundResource(R.drawable.board_sticks_panel);
        menu.setVisibility(View.VISIBLE);
        menu.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        ((ViewGroup) menu).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        content.setVisibility(View.GONE);
        menu.post(() -> selectedTile.requestFocus());
    }

    public void showMediaSaveOverCurrentPage(Runnable close) {
        closeStandaloneMedia = close;
        overlay.setVisibility(View.VISIBLE);
        overlay.findViewById(R.id.settings_overlay_title).setVisibility(View.GONE);
        ((View) content.getParent()).setBackground(null);
        content.setVisibility(View.VISIBLE);
        showPage(9);
        enterContent();
    }

    public void hide() {
        if (!isVisible()) return;
        if (controller != null) controller.onHide();
        controller = null;
        content.removeAllViews();
        closeStandaloneMedia = null;
        overlay.setVisibility(View.GONE);
    }

    public void handleCommand(String command) {
        if (!isVisible()) return;
        if (controller instanceof BoardLanguageSettingsController
                && ((BoardLanguageSettingsController) controller).handleRemoteCommand(command)) return;
        if (controller instanceof CountSettingsController
                && ((CountSettingsController) controller).handleRemoteCommand(command)) return;
        if (controller instanceof TimeSettingsController
                && ((TimeSettingsController) controller).handleRemoteCommand(command)) return;
        if (controller instanceof StorageSettingsController
                && ((StorageSettingsController) controller).handleRemoteCommand(command)) return;
        if (closeStandaloneMedia != null && ("BACK".equals(command) || "BACK_LONG".equals(command)
                || "HOME".equals(command))) {
            closeStandaloneMedia.run();
            return;
        }
        if ("BACK".equals(command) || "BACK_LONG".equals(command)) {
            if (content.getVisibility() == View.VISIBLE) {
                if (controller != null) controller.onHide();
                controller = null;
                content.removeAllViews();
                content.setVisibility(View.GONE);
                menu.setVisibility(View.VISIBLE);
                menu.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                ((ViewGroup) menu).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
                selectedTile.requestFocus();
            } else {
                hide();
            }
            return;
        }
        if ("HOME".equals(command)) {
            hide();
            return;
        }
        View focused = activity.getCurrentFocus();
        boolean inContent = inside(focused, content);
        if ("OK".equals(command)) {
            if (inContent && focused != null) focused.performClick();
            else if (focused != null && inside(focused, menu)) focused.performClick();
            return;
        }
        int direction;
        switch (command) {
            case "UP_DOWN": direction = View.FOCUS_UP; break;
            case "DOWN_DOWN": direction = View.FOCUS_DOWN; break;
            case "LEFT_DOWN": direction = View.FOCUS_LEFT; break;
            case "RIGHT_DOWN": direction = View.FOCUS_RIGHT; break;
            default: return;
        }
        if (!inContent) {
            if (focused == brightness && (direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT)) {
                int next = Math.max(0, Math.min(brightness.getMax(), brightness.getProgress()
                        + (direction == View.FOCUS_LEFT ? -1 : 1)));
                if (next != brightness.getProgress()) {
                    brightness.setProgress(next);
                    applyBrightness(next);
                }
                return;
            }
            if (focused != null) {
                View next = focused.focusSearch(direction);
                if (next != null && inside(next, menu)) next.requestFocus();
            }
            return;
        }
        if (focused instanceof SeekBar && (direction == View.FOCUS_LEFT
                || direction == View.FOCUS_RIGHT)) {
            SeekBar bar = (SeekBar) focused;
            bar.setProgress(Math.max(0, Math.min(bar.getMax(), bar.getProgress()
                    + (direction == View.FOCUS_LEFT ? -1 : 1) * (bar.getId() == R.id.board_key_sound_volume ? 5 : 1))));
            return;
        }
        if (focused != null) {
            View next = focused.focusSearch(direction);
            if (next != null && inside(next, content)) next.requestFocus();
        }
    }

    private void showPage(int position) {
        activePage = position;
        boolean floatingPage = position == 0 || position == 1 || position == 2 || position == 5 || position == 9;
        menu.setVisibility(floatingPage && closeStandaloneMedia == null ? View.VISIBLE : View.GONE);
        menu.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        ((ViewGroup) menu).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        content.setBackgroundColor(floatingPage ? 0x65070C10 : android.graphics.Color.TRANSPARENT);
        content.setClickable(floatingPage);
        if (controller != null) controller.onHide();
        content.removeAllViews();
        int[] layouts = {R.layout.layout_board_language, R.layout.layout_time,
                R.layout.layout_board_counter, R.layout.layout_sdcard, R.layout.layout_display,
                R.layout.layout_board_key_sound, R.layout.layout_system_info,
                R.layout.layout_factory_reset, R.layout.layout_login, R.layout.layout_board_media_save};
        LayoutInflater inflater = LayoutInflater.from(activity);
        FrameLayout pageHost = content;
        if (floatingPage) {
            View modal = inflater.inflate(position == 2 ? R.layout.view_board_counter_modal : R.layout.view_board_time_modal, content, false);
            content.addView(modal);
            pageHost = modal.findViewById(R.id.board_time_modal_body);
        }
        View page = inflater.inflate(layouts[position], pageHost, false);
        pageHost.addView(page);
        switch (position) {
            case 0: controller = new BoardLanguageSettingsController(() -> handleCommand("BACK")); break;
            case 1: controller = new TimeSettingsController(() -> handleCommand("BACK")); break;
            case 2: controller = new CountSettingsController(() -> handleCommand("BACK")); break;
            case 3: controller = new StorageSettingsController(activity); break;
            case 4: controller = new DisplaySettingsController(); break;
            case 5: controller = new BoardKeySoundSettingsController(keySound, () -> handleCommand("BACK")); break;
            case 6: controller = new SystemInfoSettingsController(activity); break;
            case 9: controller = new MediaSaveSettingsController(() -> handleCommand("BACK")); break;
            case 8: controller = new LoginSettingsController(() -> handleCommand("BACK")); break;
            case 7: controller = new FactoryResetSettingsController(activity,
                    () -> handleCommand("BACK")); break;
            default: controller = new NoOpSettingsController();
        }
        controller.bind(page);
        if (position == 2) page.findViewById(R.id.count_reset_board).setOnClickListener(v -> resetDistance.run());
        controller.onShow();
        prepareFocus(page);
    }

    private void enterContent() {
        View first = firstFocusable(content);
        if (first != null) first.requestFocus();
    }

    private static void prepareFocus(View view) {
        if (view.isFocusable() && view.isEnabled()) view.setFocusableInTouchMode(true);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) prepareFocus(group.getChildAt(i));
        }
    }

    private static View firstFocusable(View view) {
        if (view.getVisibility() != View.VISIBLE) return null;
        if (view.isFocusable() && view.isEnabled()) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = firstFocusable(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static boolean inside(View child, View root) {
        while (child != null) {
            if (child == root) return true;
            ViewParent parent = child.getParent();
            child = parent instanceof View ? (View) parent : null;
        }
        return false;
    }
}
