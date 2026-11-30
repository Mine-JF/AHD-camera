package com.example.Settings;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.SeekBar;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.ahd_camera.R;

import java.util.Arrays;
import java.util.List;

/** The same settings pages, hosted above the live camera preview. */
public final class SettingsOverlayController {
    private final AppCompatActivity activity;
    private final View overlay;
    private final View menu;
    private final FrameLayout content;
    private final List<String> entries;
    private View selectedTile;
    private SettingsContentController controller;
    private int activePage = -1;

    /** Refresh only settings resources; keep camera TextureViews and their session alive. */
    public void refreshLanguage() {
        int[] tiles = {R.id.settings_tile_language, R.id.settings_tile_counter,
                R.id.settings_tile_storage, R.id.settings_tile_reset, R.id.settings_tile_time,
                R.id.settings_tile_extra_2, R.id.settings_tile_extra_4};
        int[] labels = {R.string.settings_menu_language, R.string.settings_menu_count,
                R.string.settings_menu_storage_card, R.string.settings_menu_factory_reset,
                R.string.settings_menu_time, R.string.login_title, R.string.settings_menu_system_info};
        for (int i = 0; i < tiles.length; i++) {
            ((android.widget.TextView) overlay.findViewById(tiles[i])).setText(labels[i]);
        }
        android.widget.TextView title = overlay.findViewById(R.id.settings_overlay_title);
        if (title != null) title.setText(R.string.settings_title);
        if (isVisible() && content.getVisibility() == View.VISIBLE && activePage >= 0) {
            View focused = content.findFocus();
            int focusedId = focused == null ? View.NO_ID : focused.getId();
            showPage(activePage);
            View replacement = focusedId == View.NO_ID ? null : content.findViewById(focusedId);
            if (replacement != null) replacement.requestFocus();
            else enterContent();
        }
    }

    public SettingsOverlayController(AppCompatActivity activity, View overlay) {
        this.activity = activity;
        this.overlay = overlay;
        menu = overlay.findViewById(R.id.settings_tile_home);
        content = overlay.findViewById(R.id.overlay_right_content);
        entries = Arrays.asList(
                activity.getString(R.string.settings_menu_language),
                activity.getString(R.string.settings_menu_time),
                activity.getString(R.string.settings_menu_count),
                activity.getString(R.string.settings_menu_storage_card),
                activity.getString(R.string.settings_menu_display),
                activity.getString(R.string.settings_menu_sound),
                activity.getString(R.string.settings_menu_system_info),
                activity.getString(R.string.settings_menu_factory_reset));
        int[] tiles = {R.id.settings_tile_language, R.id.settings_tile_counter,
                R.id.settings_tile_storage, R.id.settings_tile_reset, R.id.settings_tile_time,
                R.id.settings_tile_extra_2, R.id.settings_tile_extra_4};
        int[] pages = {0, 2, 3, 7, 1, 8, 6};
        selectedTile = overlay.findViewById(tiles[0]);
        for (int i = 0; i < tiles.length; i++) {
            View tile = overlay.findViewById(tiles[i]);
            final int page = pages[i];
            tile.setOnClickListener(v -> {
                selectedTile = v;
                if (content.getVisibility() == View.VISIBLE) return;
                ((ViewGroup) menu).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
                content.setVisibility(View.VISIBLE);
                showPage(page);
                enterContent();
            });
        }
    }

    public boolean isVisible() {
        return overlay.getVisibility() == View.VISIBLE;
    }

    public void show() {
        if (isVisible()) return;
        overlay.setVisibility(View.VISIBLE);
        menu.setVisibility(View.VISIBLE);
        ((ViewGroup) menu).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
        content.setVisibility(View.GONE);
        menu.post(() -> selectedTile.requestFocus());
    }

    public void hide() {
        if (!isVisible()) return;
        if (controller != null) controller.onHide();
        controller = null;
        content.removeAllViews();
        overlay.setVisibility(View.GONE);
    }

    public void handleCommand(String command) {
        if (!isVisible()) return;
        if (controller instanceof CountSettingsController
                && ((CountSettingsController) controller).handleRemoteCommand(command)) return;
        if (controller instanceof TimeSettingsController
                && ((TimeSettingsController) controller).handleRemoteCommand(command)) return;
        if (controller instanceof StorageSettingsController
                && ((StorageSettingsController) controller).handleRemoteCommand(command)) return;
        if ("BACK".equals(command) || "BACK_LONG".equals(command)) {
            if (content.getVisibility() == View.VISIBLE) {
                if (controller != null) controller.onHide();
                controller = null;
                content.removeAllViews();
                content.setVisibility(View.GONE);
                menu.setVisibility(View.VISIBLE);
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
                    + (direction == View.FOCUS_LEFT ? -1 : 1))));
            return;
        }
        if (focused != null) {
            View next = focused.focusSearch(direction);
            if (next != null && inside(next, content)) next.requestFocus();
        }
    }

    private void showPage(int position) {
        activePage = position;
        content.setBackgroundColor(android.graphics.Color.TRANSPARENT);
        if (controller != null) controller.onHide();
        content.removeAllViews();
        int[] layouts = {R.layout.layout_language, R.layout.layout_time,
                R.layout.layout_date, R.layout.layout_sdcard, R.layout.layout_display,
                R.layout.layout_sound, R.layout.layout_system_info,
                R.layout.layout_factory_reset, R.layout.layout_login};
        View page = LayoutInflater.from(activity).inflate(layouts[position], content, false);
        content.addView(page);
        switch (position) {
            case 0: controller = new LanguageSettingsController(activity); break;
            case 1: controller = new TimeSettingsController(); break;
            case 2: controller = new CountSettingsController(() -> handleCommand("BACK")); break;
            case 3: controller = new StorageSettingsController(activity); break;
            case 4: controller = new DisplaySettingsController(); break;
            case 5: controller = new SoundSettingsController(activity); break;
            case 6: controller = new SystemInfoSettingsController(activity); break;
            case 8: controller = new LoginSettingsController(() -> handleCommand("BACK")); break;
            case 7: controller = new FactoryResetSettingsController(activity,
                    () -> handleCommand("BACK")); break;
            default: controller = new NoOpSettingsController();
        }
        controller.bind(page);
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
