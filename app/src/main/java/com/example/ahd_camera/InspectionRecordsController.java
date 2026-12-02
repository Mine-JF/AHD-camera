package com.example.ahd_camera;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

final class InspectionRecordsController {
    private final Camera_view activity;
    private final SharedPreferences prefs;
    private final ActivityResultLauncher<String> export;
    private JSONArray tasks;
    private int active;
    private View root;

    InspectionRecordsController(Camera_view activity) {
        this.activity = activity;
        prefs = activity.getSharedPreferences("inspection_records", 0);
        try { tasks = new JSONArray(prefs.getString("tasks", "[]")); }
        catch (JSONException e) { tasks = new JSONArray(); }
        active = prefs.getInt("active", tasks.length() - 1);
        export = activity.registerForActivityResult(new ActivityResultContracts.CreateDocument("text/plain"), this::writeReport);
    }

    void bind(View root) {
        this.root = root;
        root.findViewById(R.id.record_new).setOnClickListener(v -> createTask());
        root.findViewById(R.id.record_edit).setOnClickListener(v -> editNotes());
        root.findViewById(R.id.record_history).setOnClickListener(v -> history());
        root.findViewById(R.id.record_export).setOnClickListener(v -> {
            JSONObject item = tasks.optJSONObject(active);
            if (item == null) return;
            boolean saved = prefs.edit().putString("export_snapshot", report(item)).commit();
            if (!saved) { toast(R.string.record_failed); return; }
            try { export.launch(item.optString("id") + ".txt"); }
            catch (RuntimeException e) {
                prefs.edit().remove("export_snapshot").apply();
                toast(R.string.record_failed);
            }
        });
        refresh();
    }

    void refresh() {
        JSONObject task = tasks.optJSONObject(active);
        String none = activity.getString(R.string.record_none);
        label(R.id.record_heading, task == null ? activity.getString(R.string.record_empty)
                : activity.getString(R.string.record_task, task.optString("id")));
        label(R.id.record_name_value, task == null ? none : value(task, "name"));
        label(R.id.record_target_value, task == null ? none : value(task, "target"));
        label(R.id.record_media_value, activity.getString(R.string.record_no_media));
        label(R.id.record_notes_value, task == null ? none : value(task, "notes"));
        root.findViewById(R.id.record_edit).setEnabled(task != null);
        root.findViewById(R.id.record_export).setEnabled(task != null);
        root.findViewById(R.id.record_history).setEnabled(tasks.length() > 0);
    }

    private void createTask() {
        showTaskForm(true);
    }

    private void editNotes() {
        showTaskForm(false);
    }

    private void showTaskForm(boolean create) {
        final int index = active;
        JSONObject current = tasks.optJSONObject(index);
        if (!create && current == null) return;

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(24), dp(24), dp(24));
        card.setBackgroundResource(R.drawable.board_time_modal_frame);
        // Park focus on the card so opening the modal does not select a button or show the IME.
        card.setFocusableInTouchMode(true);

        TextView title = new TextView(activity);
        title.setText(create ? R.string.record_new : R.string.record_edit);
        title.setTextColor(0xFFEDF5F9);
        title.setTextSize(24);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(title);

        EditText name = create ? addTaskField(card, R.string.record_name, true, 120, 18) : null;
        EditText target = create ? addTaskField(card, R.string.record_target, true, 120, 12) : null;
        EditText notes = addTaskField(card, R.string.record_notes, false, 4000, create ? 12 : 20);
        if (!create) notes.setText(current.optString("notes"));

        TextView save = noteAction(card, R.string.login_save, 16);
        TextView close = noteAction(card, create ? android.R.string.cancel : R.string.board_time_close, 6);
        View[] controls = create ? new View[]{name, target, notes, save, close}
                : new View[]{notes, save, close};
        android.app.Dialog dialog = new android.app.Dialog(activity);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(card);
        dialog.setContentView(scroll);
        save.setOnClickListener(v -> {
            if (!create) {
                if (saveTask(index, null, null, notes)) dialog.dismiss();
                return;
            }
            String taskName = name.getText().toString().trim();
            if (taskName.isEmpty()) {
                name.setError(activity.getString(R.string.record_name_required));
                name.requestFocus();
                return;
            }
            if (saveTask(tasks.length(), taskName, target.getText().toString().trim(), notes)) dialog.dismiss();
        });
        close.setOnClickListener(v -> dialog.dismiss());
        dialog.setOnKeyListener((d, key, event) -> {
            View focused = dialog.getCurrentFocus();
            switch (key) {
                case android.view.KeyEvent.KEYCODE_BUTTON_10:
                case android.view.KeyEvent.KEYCODE_BUTTON_11:
                case android.view.KeyEvent.KEYCODE_BUTTON_12:
                case android.view.KeyEvent.KEYCODE_BUTTON_13:
                    if (event.getAction() == android.view.KeyEvent.ACTION_DOWN) {
                        int direction = (key == android.view.KeyEvent.KEYCODE_BUTTON_10
                                || key == android.view.KeyEvent.KEYCODE_BUTTON_12) ? -1 : 1;
                        int position = -1;
                        for (int i = 0; i < controls.length; i++) {
                            if (controls[i] == focused) { position = i; break; }
                        }
                        int next = position < 0 ? 0
                                : Math.max(0, Math.min(controls.length - 1, position + direction));
                        controls[next].requestFocus();
                    }
                    return true;
                case android.view.KeyEvent.KEYCODE_BUTTON_7:
                    if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) {
                        if (focused == save || focused == close) focused.performClick();
                        else if (focused instanceof EditText) {
                            android.view.inputmethod.InputMethodManager ime =
                                    activity.getSystemService(android.view.inputmethod.InputMethodManager.class);
                            if (ime != null) ime.showSoftInput(focused, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
                        }
                    }
                    return true;
                case android.view.KeyEvent.KEYCODE_BUTTON_Z:
                case android.view.KeyEvent.KEYCODE_ESCAPE:
                    if (event.getAction() == android.view.KeyEvent.ACTION_UP && !event.isCanceled()) dialog.dismiss();
                    return true;
                default: return false;
            }
        });
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        card.requestFocus();
        dialog.show();
        if (window != null) {
            window.setLayout(Math.min(dp(468), (int) (activity.getResources().getDisplayMetrics().widthPixels * 0.88f)), -2);
        }
    }

    private TextView noteAction(LinearLayout card, int label, int topMargin) {
        TextView button = new TextView(activity);
        button.setText(label);
        button.setTextColor(0xFFEDF5F9);
        button.setTextSize(18);
        button.setGravity(android.view.Gravity.CENTER);
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setFocusableInTouchMode(true);
        button.setBackgroundResource(R.drawable.board_device_tile);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, dp(48));
        params.topMargin = dp(topMargin);
        card.addView(button, params);
        return button;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private boolean saveTask(int index, String name, String target, EditText notes) {
        try {
            JSONArray next = new JSONArray(tasks.toString());
            JSONObject item = name == null ? next.getJSONObject(index) : new JSONObject();
            if (name != null) {
                item.put("id", String.format(Locale.ROOT, "PIPE-%03d", index + 1));
                item.put("name", name);
                item.put("target", target);
            }
            item.put("notes", notes.getText().toString().trim());
            next.put(index, item);
            if (prefs.edit().putString("tasks", next.toString()).putInt("active", index).commit()) {
                tasks = next;
                active = index;
                refresh();
                return true;
            }
        } catch (JSONException error) { /* Report the same save failure below. */ }
        toast(R.string.record_save_failed);
        return false;
    }

    private EditText addTaskField(LinearLayout card, int hint, boolean singleLine, int max, int topMargin) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setSingleLine(singleLine);
        if (!singleLine) {
            field.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            field.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        }
        field.setTextColor(0xFFEDF5F9);
        field.setHintTextColor(0xFF9FB0BB);
        field.setTextSize(18);
        field.setBackgroundResource(R.drawable.board_time_field);
        field.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(singleLine ? 52 : 112));
        params.topMargin = dp(topMargin);
        card.addView(field, params);
        field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(max)});
        return field;
    }

    private void history() {
        String[] labels = new String[tasks.length()];
        for (int i = 0; i < labels.length; i++) {
            JSONObject item = tasks.optJSONObject(i);
            labels[i] = item == null ? "—" : item.optString("id") + " · " + item.optString("name");
        }
        new AlertDialog.Builder(activity).setTitle(R.string.record_history)
                .setSingleChoiceItems(labels, active, (dialog, index) -> {
                    active = index;
                    prefs.edit().putInt("active", index).apply();
                    refresh();
                    dialog.dismiss();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private String report(JSONObject item) {
        return activity.getString(R.string.record_task, item.optString("id")) + "\n\n"
                + activity.getString(R.string.record_name) + ": " + value(item, "name") + "\n"
                + activity.getString(R.string.record_target) + ": " + value(item, "target") + "\n"
                + activity.getString(R.string.record_media) + ": " + activity.getString(R.string.record_no_media) + "\n\n"
                + activity.getString(R.string.record_notes) + ":\n" + value(item, "notes") + "\n";
    }

    private void writeReport(Uri uri) {
        String snapshot = prefs.getString("export_snapshot", null);
        prefs.edit().remove("export_snapshot").apply();
        if (uri == null) return;
        try {
            if (snapshot == null) throw new IOException("No report snapshot");
            try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "wt")) {
                if (out == null) throw new IOException("Cannot open report");
                out.write(snapshot.getBytes(StandardCharsets.UTF_8));
            }
            toast(R.string.record_saved);
        } catch (IOException | RuntimeException e) { toast(R.string.record_failed); }
    }

    private String value(JSONObject item, String key) {
        String text = item.optString(key);
        return text.isEmpty() ? activity.getString(R.string.record_none) : text;
    }
    private void label(int id, String value) { ((TextView) root.findViewById(id)).setText(value); }
    private void toast(int message) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }
}
