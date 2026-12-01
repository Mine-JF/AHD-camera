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
        root.findViewById(R.id.record_new).setOnClickListener(v -> edit(true));
        root.findViewById(R.id.record_edit).setOnClickListener(v -> edit(false));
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

    private void edit(boolean create) {
        JSONObject current = tasks.optJSONObject(active);
        if (!create && current == null) return;
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (20 * activity.getResources().getDisplayMetrics().density);
        form.setPadding(padding, 0, padding, 0);
        EditText name = field(R.string.record_name, true, 120);
        EditText target = field(R.string.record_target, true, 120);
        EditText notes = field(R.string.record_notes, false, 4000);
        if (create) {
            form.addView(name);
            form.addView(target);
        } else {
            notes.setText(current.optString("notes"));
        }
        form.addView(notes);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(create ? R.string.record_new : R.string.record_edit)
                .setView(form).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.login_save, null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            if (create && title.isEmpty()) {
                name.setError(activity.getString(R.string.record_name_required));
                name.requestFocus();
                return;
            }
            try {
                JSONArray next = new JSONArray(tasks.toString());
                int index = create ? next.length() : active;
                JSONObject item = create ? new JSONObject() : next.getJSONObject(index);
                if (create) {
                    item.put("id", String.format(Locale.ROOT, "PIPE-%03d", index + 1));
                    item.put("name", title);
                    item.put("target", target.getText().toString().trim());
                }
                item.put("notes", notes.getText().toString().trim());
                next.put(index, item);
                if (!prefs.edit().putString("tasks", next.toString()).putInt("active", index).commit()) {
                    toast(R.string.record_save_failed);
                    return;
                }
                tasks = next;
                active = index;
                refresh();
                dialog.dismiss();
            } catch (JSONException error) { toast(R.string.record_save_failed); }
        }));
        dialog.show();
    }

    private EditText field(int hint, boolean singleLine, int max) {
        EditText field = new EditText(activity);
        field.setHint(hint);
        field.setSingleLine(singleLine);
        if (!singleLine) field.setMinLines(3);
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
