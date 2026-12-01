package com.example.Settings;

import android.view.View;
import android.widget.Button;
import android.widget.ArrayAdapter;
import androidx.appcompat.widget.ListPopupWindow;
import android.widget.Toast;
import com.example.ahd_camera.R;
import com.example.ahd_camera.media.MediaSavePreferences;

final class MediaSaveSettingsController implements SettingsContentController {
    private final Runnable close;
    private ListPopupWindow dropdown;
    private Runnable dismissDropdown;
    private int photo, codec, duration;
    private static final int[] MINUTES = {0, 5, 10, 15, 30};
    MediaSaveSettingsController(Runnable close) { this.close = close; }

    @Override public void bind(View view) {
        android.content.SharedPreferences prefs = MediaSavePreferences.store(view.getContext());
        photo = prefs.getBoolean("png", false) ? 0 : 1;
        boolean hevc = MediaSavePreferences.supportsHevc();
        codec = prefs.getBoolean("hevc", false) && hevc ? 1 : 0;
        duration = 0;
        for (int i = 0; i < MINUTES.length; i++) {
            if (MINUTES[i] == prefs.getInt("segment_minutes", 0)) duration = i;
        }
        String[] lengths = new String[MINUTES.length];
        lengths[0] = view.getContext().getString(R.string.media_save_continuous);
        for (int i = 1; i < MINUTES.length; i++) {
            lengths[i] = view.getContext().getString(R.string.media_save_minutes, MINUTES[i]);
        }
        View codecHint = view.findViewById(R.id.media_codec_hint);
        codecHint.setVisibility(hevc ? View.GONE : View.VISIBLE);
        bindDropdown(view, R.id.media_photo_choice,
                new String[]{"PNG", "JPEG"}, photo, index -> photo = index);
        bindDropdown(view, R.id.media_codec_choice,
                hevc ? new String[]{"H.264", "H.265"} : new String[]{"H.264"}, codec, index -> codec = index);
        bindDropdown(view, R.id.media_segment_choice, lengths, duration, index -> duration = index);
        view.findViewById(R.id.media_save_close).setOnClickListener(v -> close.run());
        view.findViewById(R.id.media_save_apply).setOnClickListener(v -> {
            prefs.edit().putBoolean("png", photo == 0).putBoolean("hevc", codec == 1)
                    .putInt("segment_minutes", MINUTES[duration]).apply();
            Toast.makeText(view.getContext(), R.string.media_save_done, Toast.LENGTH_SHORT).show();
            close.run();
        });
    }

    private void bindDropdown(View root, int fieldId, String[] labels, int selected,
            java.util.function.IntConsumer select) {
        Button field = root.findViewById(fieldId);
        field.setText(labels[selected]);
        field.setOnClickListener(v -> {
            onHide();
            ListPopupWindow popup = new ListPopupWindow(root.getContext());
            dropdown = popup;
            dismissDropdown = popup::dismiss;
            popup.setAnchorView(field);
            BoardDropdownSizing.fit(popup, field, labels);
            popup.setVerticalOffset(0);
            popup.setModal(true);
            popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(0xFF0F171E);
            bg.setStroke(Math.max(1, Math.round(root.getResources().getDisplayMetrics().density)), 0xFF527080);
            popup.setBackgroundDrawable(bg);
            popup.setListSelector(androidx.core.content.ContextCompat.getDrawable(root.getContext(),
                    R.drawable.bg_counter_dropdown_selection));
            popup.setAdapter(new ArrayAdapter<>(root.getContext(), R.layout.item_counter_dropdown, labels));
            java.util.function.IntConsumer pick = index -> {
                select.accept(index);
                field.setText(labels[index]);
                popup.dismiss();
            };
            popup.setOnItemClickListener((parent, row, index, id) -> pick.accept(index));
            popup.setOnDismissListener(() -> {
                if (dropdown != popup) return;
                dropdown = null;
                dismissDropdown = null;
                if (root.isShown()) field.requestFocus();
            });
            popup.show();
            int initial = Math.max(0, java.util.Arrays.asList(labels).indexOf(field.getText().toString()));
            popup.setSelection(initial);
            android.widget.ListView list = popup.getListView();
            if (list != null) list.setOnKeyListener((target, key, event) -> {
                if (!com.example.ahd_camera.input.HardwareKeySourceFilter.isBoardKey(event)) return false;
                boolean down = event.getAction() == android.view.KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0;
                int index = list.getSelectedItemPosition();
                if (index < 0) index = initial;
                switch (key) {
                    case android.view.KeyEvent.KEYCODE_BUTTON_10:
                    case android.view.KeyEvent.KEYCODE_BUTTON_11:
                        if (down) popup.setSelection(Math.floorMod(index
                                + (key == android.view.KeyEvent.KEYCODE_BUTTON_10 ? -1 : 1), labels.length));
                        return true;
                    case android.view.KeyEvent.KEYCODE_BUTTON_7:
                        if (down) pick.accept(index);
                        return true;
                    case android.view.KeyEvent.KEYCODE_BUTTON_Z:
                    case android.view.KeyEvent.KEYCODE_BUTTON_3:
                        if (down) popup.dismiss();
                        return true;
                    default: return false;
                }
            });
        });
    }

    @Override public void onHide() {
        if (dismissDropdown != null) dismissDropdown.run();
    }
}
