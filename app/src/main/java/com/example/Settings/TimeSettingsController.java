package com.example.Settings;

import android.app.Activity;
import android.app.AlarmManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;
import com.example.ahd_camera.R;
import java.util.Calendar;
import java.util.Locale;

/** Edits a draft; only Save changes the board clock. */
public class TimeSettingsController implements SettingsContentController {
    private final Calendar draft = Calendar.getInstance();
    private final int[] ids = {R.id.time_year, R.id.time_month, R.id.time_day,
            R.id.time_hour, R.id.time_minute, R.id.time_second};
    private final int[] fields = {Calendar.YEAR, Calendar.MONTH, Calendar.DAY_OF_MONTH,
            Calendar.HOUR_OF_DAY, Calendar.MINUTE, Calendar.SECOND};
    private final String[] patterns = {"yyyy/MM/dd", "MM/dd/yyyy", "dd/MM/yyyy"};
    private View root;
    private int formatIndex;
    private int editingIndex = -1;
    private boolean autoTime;
    private final android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean active;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (!active) return;
            if (autoTime) {
                draft.setTimeInMillis(System.currentTimeMillis());
                refresh();
            }
            handler.postDelayed(this, 1000);
        }
    };

    /** Enable the system's network time mode once, without overriding a later manual choice. */
    public static void initializeAutoTimeDefault(Context context) {
        if (!"board".equals(com.example.ahd_camera.BuildConfig.FLAVOR)) return;
        android.content.SharedPreferences preferences = context.getSharedPreferences("time_settings", 0);
        if (preferences.getBoolean("auto_time_initialized", false)) return;
        try {
            if (Settings.Global.putInt(context.getContentResolver(), Settings.Global.AUTO_TIME, 1)) {
                preferences.edit().putBoolean("auto_time_initialized", true).apply();
            }
        } catch (RuntimeException e) {
            Log.e("TimeSettings", "Initialize automatic time failed", e);
        }
    }

    @Override public void bind(View view) {
        root = view;
        initializeAutoTimeDefault(view.getContext());
        autoTime = Settings.Global.getInt(view.getContext().getContentResolver(),
                Settings.Global.AUTO_TIME, 1) != 0;
        draft.setTimeInMillis(System.currentTimeMillis());
        String pattern = view.getContext().getSharedPreferences("time_settings", 0)
                .getString("date_pattern", patterns[0]);
        for (int i = 0; i < patterns.length; i++) {
            if (patterns[i].equals(pattern)) formatIndex = i;
        }
        for (int i = 0; i < ids.length; i++) {
            final int index = i;
            view.findViewById(ids[i]).setOnClickListener(v -> {
                setEditing(editingIndex == index ? -1 : index);
            });
            view.findViewById(ids[i]).setOnFocusChangeListener((v, focused) -> {
                if (!focused && editingIndex == index) setEditing(-1);
            });
        }
        view.findViewById(R.id.time_date_format).setOnClickListener(v -> {
            formatIndex = (formatIndex + 1) % patterns.length;
            refresh();
        });
        view.findViewById(R.id.time_save).setOnClickListener(v -> save());
        view.findViewById(R.id.time_auto_network).setOnClickListener(v -> {
            setEditing(-1);
            autoTime = !autoTime;
            draft.setTimeInMillis(System.currentTimeMillis());
            refresh();
        });
        refresh();
    }

    @Override public void onShow() {
        active = true;
        handler.removeCallbacks(ticker);
        handler.post(ticker);
    }

    @Override public void onHide() {
        active = false;
        handler.removeCallbacks(ticker);
        setEditing(-1);
    }

    public boolean handleRemoteCommand(String command) {
        if (editingIndex < 0) return false;
        if ("BACK".equals(command) || "BACK_LONG".equals(command)) {
            setEditing(-1);
            return true;
        }
        if ("UP_DOWN".equals(command) || "DOWN_DOWN".equals(command)) {
            adjust(editingIndex, "UP_DOWN".equals(command) ? 1 : -1);
            return true;
        }
        if ("LEFT_DOWN".equals(command) || "RIGHT_DOWN".equals(command)
                || "HOME".equals(command)) setEditing(-1);
        return false;
    }

    private void setEditing(int index) {
        if (autoTime) index = -1;
        editingIndex = index;
        for (int i = 0; i < ids.length; i++) {
            root.findViewById(ids[i]).setActivated(i == index);
        }
    }

    private void adjust(int index, int delta) {
        long previous = draft.getTimeInMillis();
        draft.add(fields[index], delta);
        if (draft.get(Calendar.YEAR) < 1970 || draft.get(Calendar.YEAR) > 2099) {
            draft.setTimeInMillis(previous);
        }
        refresh();
    }

    private void refresh() {
        int[] values = {draft.get(Calendar.YEAR), draft.get(Calendar.MONTH) + 1,
                draft.get(Calendar.DAY_OF_MONTH), draft.get(Calendar.HOUR_OF_DAY),
                draft.get(Calendar.MINUTE), draft.get(Calendar.SECOND)};
        for (int i = 0; i < ids.length; i++) {
            root.findViewById(ids[i]).setEnabled(!autoTime);
            root.findViewById(ids[i]).setAlpha(autoTime ? 0.5f : 1f);
            ((Button) root.findViewById(ids[i])).setText(String.format(Locale.US,
                    i == 0 ? "%04d" : "%02d", values[i]));
        }
        String[] labels = root.getResources().getStringArray(R.array.time_date_formats);
        ((Button) root.findViewById(R.id.time_date_format)).setText(labels[formatIndex] + "  ↻");
        Button autoButton = root.findViewById(R.id.time_auto_network);
        autoButton.setText(autoTime ? R.string.time_auto_on : R.string.time_auto_off);
        autoButton.setActivated(autoTime);
    }

    private void save() {
        Context context = root.getContext();
        int oldAutoTime = Settings.Global.getInt(context.getContentResolver(),
                Settings.Global.AUTO_TIME, 1);
        boolean changedAutoTime = false;
        try {
            if (autoTime) {
                if (!Settings.Global.putInt(context.getContentResolver(), Settings.Global.AUTO_TIME, 1))
                    throw new IllegalStateException("AUTO_TIME write failed");
                context.getSharedPreferences("time_settings", 0).edit()
                        .putString("date_pattern", patterns[formatIndex])
                        .putBoolean("auto_time_initialized", true).apply();
                draft.setTimeInMillis(System.currentTimeMillis());
                refresh();
                Toast.makeText(context, R.string.time_auto_saved, Toast.LENGTH_LONG).show();
                return;
            }
            if (context.checkSelfPermission("android.permission.SET_TIME")
                    != PackageManager.PERMISSION_GRANTED) throw new SecurityException("SET_TIME missing");
            AlarmManager alarm = context.getSystemService(AlarmManager.class);
            if (alarm == null) throw new IllegalStateException("AlarmManager missing");
            if (oldAutoTime != 0) {
                if (!Settings.Global.putInt(context.getContentResolver(), Settings.Global.AUTO_TIME, 0))
                    throw new IllegalStateException("AUTO_TIME write failed");
                changedAutoTime = true;
            }
            draft.set(Calendar.MILLISECOND, 0);
            long requestedTime = draft.getTimeInMillis();
            alarm.setTime(requestedTime);
            if (Math.abs(System.currentTimeMillis() - requestedTime) > 2000)
                throw new IllegalStateException("Clock did not change");
            context.getSharedPreferences("time_settings", 0).edit()
                    .putString("date_pattern", patterns[formatIndex])
                    .putBoolean("auto_time_initialized", true).apply();
            Toast.makeText(context, R.string.time_saved, Toast.LENGTH_SHORT).show();
            Log.i("TimeSettings", "System clock and date format saved");
        } catch (RuntimeException e) {
            if (changedAutoTime) {
                try { Settings.Global.putInt(context.getContentResolver(),
                        Settings.Global.AUTO_TIME, oldAutoTime); }
                catch (RuntimeException restoreError) { Log.e("TimeSettings", "AUTO_TIME restore failed", restoreError); }
            }
            Log.e("TimeSettings", "Save failed", e);
            Toast.makeText(context, R.string.time_save_failed, Toast.LENGTH_LONG).show();
        }
    }
}
