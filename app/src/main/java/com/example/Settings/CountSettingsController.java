package com.example.Settings;

import android.view.View;
import android.view.KeyEvent;
import com.example.ahd_camera.input.HardwareKeySourceFilter;
import android.widget.Button;
import android.widget.Toast;
import android.widget.EditText;
import android.content.SharedPreferences;
import androidx.appcompat.widget.ListPopupWindow;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import com.example.ahd_camera.R;
import com.example.ahd_camera.device.DistanceUnitPreference;

/** Unit selection changes display only; raw counter measurements are preserved. */
public class CountSettingsController implements SettingsContentController {
    private final Runnable exit;
    private boolean feet;
    private View root;
    private ListPopupWindow dropdown;
    private java.util.function.IntConsumer chooseItem;
    private int dropdownCount;
    private int cableLengthMeters;
    private EditText circumference;
    private EditText pulses;
    private boolean reversed;
    private final int[] lengths = {20, 30, 40, 50};
    public CountSettingsController() { this(null); }
    public CountSettingsController(Runnable exit) { this.exit = exit; }

    @Override public void bind(View view) {
        root = view;
        feet = DistanceUnitPreference.usesFeet(view.getContext());
        SharedPreferences preferences = view.getContext().getSharedPreferences("counter_settings", 0);
        cableLengthMeters = preferences.getInt("cable_length_m", 20);
        circumference = view.findViewById(R.id.count_circumference);
        circumference.setText(preferences.getString("circumference_mm", "582"));
        pulses = view.findViewById(R.id.count_pulses);
        if (pulses != null) {
            reversed = preferences.getBoolean("encoder_reversed", false);
            pulses.setText(String.valueOf(preferences.getInt("encoder_pulses", 100)));
            Button method = view.findViewById(R.id.count_method_select);
            method.setText(R.string.counter_encoder);
            method.setOnClickListener(v -> showDropdown(v,
                    new String[]{root.getContext().getString(R.string.counter_encoder)}, 0, which -> {}));
            view.findViewById(R.id.count_direction_select).setOnClickListener(v -> showDropdown(v,
                    new String[]{root.getContext().getString(R.string.counter_forward),
                            root.getContext().getString(R.string.counter_reverse)}, reversed ? 1 : 0, which -> {
                        reversed = which == 1;
                        refresh();
                    }));
            android.text.TextWatcher watcher = new android.text.TextWatcher() {
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                public void onTextChanged(CharSequence s, int start, int before, int count) { updatePulseSummary(); }
                public void afterTextChanged(android.text.Editable s) {}
            };
            circumference.addTextChangedListener(watcher);
            pulses.addTextChangedListener(watcher);
        }

        view.findViewById(R.id.count_length_select).setOnClickListener(v -> {
            String[] labels = new String[lengths.length];
            int checked = 0;
            for (int i = 0; i < lengths.length; i++) {
                labels[i] = lengthLabel(lengths[i]);
                if (lengths[i] == cableLengthMeters) checked = i;
            }
            showDropdown(v, labels, checked, which -> {
                        cableLengthMeters = lengths[which];
                        refresh();
                    });
        });
        view.findViewById(R.id.count_unit_select).setOnClickListener(v -> {
            String[] units = {view.getContext().getString(pulses == null ? R.string.count_metric_label : R.string.counter_meters),
                    view.getContext().getString(pulses == null ? R.string.count_imperial_label : R.string.counter_feet)};
            showDropdown(v, units, feet ? 1 : 0, which -> {
                        feet = which == 1;
                        refresh();
                    });
        });
        view.findViewById(R.id.count_save).setOnClickListener(v -> {
            String text = circumference.getText().toString().trim();
            double value;
            try { value = Double.parseDouble(text); }
            catch (NumberFormatException error) { value = Double.NaN; }
            if (!Double.isFinite(value) || value <= 0 || value > 1000000) {
                circumference.setError(view.getContext().getString(R.string.count_invalid_circumference));
                circumference.requestFocus();
                return;
            }
            SharedPreferences.Editor editor = preferences.edit().putInt("cable_length_m", cableLengthMeters)
                    .putString("circumference_mm", text);
            if (pulses != null) {
                int count = pulseCount();
                if (count < 1 || count > 1000000) {
                    pulses.setError(view.getContext().getString(R.string.counter_invalid_pulses));
                    pulses.requestFocus();
                    return;
                }
                editor.putInt("encoder_pulses", count).putBoolean("encoder_reversed", reversed);
            }
            if (!editor.commit()) {
                Toast.makeText(view.getContext(), R.string.time_save_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            DistanceUnitPreference.setUsesFeet(view.getContext(), feet);
            Toast.makeText(view.getContext(), R.string.count_saved, Toast.LENGTH_SHORT).show();
        });
        view.findViewById(R.id.count_exit).setOnClickListener(v -> {
            if (exit != null) exit.run();
            else if (view.getContext() instanceof android.app.Activity)
                ((android.app.Activity) view.getContext()).onBackPressed();
        });
        refresh();
    }

    private int pulseCount() {
        try { return Integer.parseInt(pulses.getText().toString().trim()); }
        catch (NumberFormatException e) { return 0; }
    }

    private void updatePulseSummary() {
        if (pulses == null) return;
        android.widget.TextView summary = root.findViewById(R.id.count_pulse_summary);
        int count = pulseCount();
        String input = circumference.getText().toString().trim();
        double mm;
        try { mm = Double.parseDouble(input); }
        catch (NumberFormatException e) { mm = 0; }
        boolean validCircumference = Double.isFinite(mm) && mm > 0 && mm <= 1000000;
        android.widget.TextView diagram = root.findViewById(R.id.count_encoder_circumference);
        diagram.setText(root.getContext().getString(R.string.board_encoder_circumference,
                validCircumference ? input : "—"));
        summary.setText(count > 0 && count <= 1000000 && validCircumference
                ? root.getContext().getString(R.string.counter_per_pulse, mm / count) : "—");
    }

    private void refresh() {
        if (pulses != null) {
            ((Button) root.findViewById(R.id.count_unit_select)).setText(feet ? R.string.counter_feet : R.string.counter_meters);
            ((Button) root.findViewById(R.id.count_length_select)).setText(lengthLabel(cableLengthMeters));
            ((Button) root.findViewById(R.id.count_direction_select)).setText(reversed ? R.string.counter_reverse : R.string.counter_forward);
            updatePulseSummary();
            return;
        }
        ((Button) root.findViewById(R.id.count_unit_select)).setText(
                root.getContext().getString(feet ? R.string.count_imperial_label
                        : R.string.count_metric_label) + "  ▾");
        ((Button) root.findViewById(R.id.count_length_select)).setText(
                root.getContext().getString(R.string.count_total_length) + ": "
                        + lengthLabel(cableLengthMeters) + "  ▾");
    }

    private String lengthLabel(int meters) {
        return feet ? String.format(java.util.Locale.US, "%.2f ft", meters / 0.3048)
                : meters + " m";
    }

    @Override public void onHide() {
        if (dropdown != null) {
            dropdown.setOnDismissListener(null);
            dropdown.dismiss();
        }
        dropdown = null;
        chooseItem = null;
    }

    private void showDropdown(View anchor, String[] labels, int checked,
            java.util.function.IntConsumer selection) {
        onHide();
        chooseItem = selection;
        dropdownCount = labels.length;
        dropdown = new ListPopupWindow(root.getContext());
        dropdown.setAnchorView(anchor);
        BoardDropdownSizing.fit(dropdown, anchor, labels);
        dropdown.setModal(true);
        dropdown.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        dropdown.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                android.graphics.Color.rgb(15, 23, 30)));
        dropdown.setListSelector(androidx.core.content.ContextCompat.getDrawable(
                root.getContext(), R.drawable.bg_counter_dropdown_selection));
        dropdown.setAdapter(new ArrayAdapter<>(root.getContext(),
                R.layout.item_counter_dropdown, labels));
        final ListPopupWindow openedDropdown = dropdown;
        dropdown.setOnDismissListener(() -> anchor.post(() -> {
            if (dropdown == openedDropdown && !openedDropdown.isShowing()
                    && root.isShown() && anchor.isAttachedToWindow()) {
                anchor.setFocusableInTouchMode(true);
                anchor.requestFocus();
            }
        }));
        dropdown.setOnItemClickListener((parent, row, position, id) -> {
            selection.accept(position);
            dropdown.dismiss();
        });
        dropdown.show();
        ListView list = dropdown.getListView();
        if (list != null) {
            list.setOnKeyListener((v, keyCode, event) -> {
                if (!HardwareKeySourceFilter.isBoardKey(event)) return false;
                String command;
                switch (keyCode) {
                    case KeyEvent.KEYCODE_BUTTON_10: command = "UP_DOWN"; break;
                    case KeyEvent.KEYCODE_BUTTON_11: command = "DOWN_DOWN"; break;
                    case KeyEvent.KEYCODE_BUTTON_12: command = "LEFT_DOWN"; break;
                    case KeyEvent.KEYCODE_BUTTON_13: command = "RIGHT_DOWN"; break;
                    case KeyEvent.KEYCODE_BUTTON_7: command = "OK"; break;
                    case KeyEvent.KEYCODE_BUTTON_Z:
                    case KeyEvent.KEYCODE_ESCAPE: command = "BACK"; break;
                    case KeyEvent.KEYCODE_BUTTON_3: command = "MENU"; break;
                    default: return true;
                }
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                    android.util.Log.d("CountSettings", "dropdown board key: " + command);
                    if ("MENU".equals(command)) {
                        openedDropdown.dismiss();
                        if (root.getContext() instanceof com.example.ahd_camera.Camera_view) {
                            ((com.example.ahd_camera.Camera_view) root.getContext())
                                    .handleRemoteCommand("MENU");
                        }
                    } else {
                        handleRemoteCommand(command);
                    }
                }
                return true;
            });
        }
        dropdown.setSelection(checked);
    }

    public boolean handleRemoteCommand(String command) {
        if (dropdown == null || !dropdown.isShowing()) return false;
        if ("HOME".equals(command)) { dropdown.dismiss(); return false; }
        ListView list = dropdown.getListView();
        if (list == null) return true;
        int selected = Math.max(0, list.getSelectedItemPosition());
        switch (command) {
            case "UP_DOWN":
                dropdown.setSelection((selected + dropdownCount - 1) % dropdownCount); break;
            case "DOWN_DOWN":
                dropdown.setSelection((selected + 1) % dropdownCount); break;
            case "OK":
                if (chooseItem != null) chooseItem.accept(selected);
                dropdown.dismiss();
                break;
            case "BACK": case "BACK_LONG": dropdown.dismiss(); return true;
            default: return true;
        }
        return true;
    }
}
