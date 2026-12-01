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
    private final String[] patterns = {"yyyy/MM/dd", "MM/dd/yyyy", "dd/MM/yyyy"};
    private View root;
    private final Runnable closePage;

    public TimeSettingsController() {
        this(null);
    }

    public TimeSettingsController(Runnable closePage) {
        this.closePage = closePage;
    }
    private int formatIndex;
    private android.widget.PopupWindow picker;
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
        view.findViewById(R.id.time_pick_date).setOnClickListener(v -> openDatePicker());
        view.findViewById(R.id.time_pick_clock).setOnClickListener(v -> openTimePicker());
        view.findViewById(R.id.time_save).setOnClickListener(v -> save());
        view.findViewById(R.id.time_close).setOnClickListener(v -> {
            if (closePage != null) closePage.run();
            else if (view.getContext() instanceof Activity) ((Activity) view.getContext()).onBackPressed();
        });
        view.findViewById(R.id.time_auto_network).setOnClickListener(v -> {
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
        if (picker != null) picker.dismiss();
    }

    public boolean handleRemoteCommand(String command) {
        if (picker == null || !picker.isShowing()) return false;
        if ("BACK".equals(command) || "BACK_LONG".equals(command)) {
            picker.dismiss();
            return true;
        }
        return false;
    }

    private void openDatePicker() {
        if (picker != null) return;
        View anchor = root.findViewById(R.id.time_pick_date);
        View panel = inflateDropdown(R.layout.view_album_date_dropdown);
        android.widget.CalendarView calendar = panel.findViewById(R.id.album_dropdown_calendar);
        Calendar bound = Calendar.getInstance(draft.getTimeZone());
        bound.clear();
        bound.set(1970, Calendar.JANUARY, 1);
        calendar.setMinDate(bound.getTimeInMillis());
        bound.set(2099, Calendar.DECEMBER, 31);
        calendar.setMaxDate(bound.getTimeInMillis());
        calendar.setDate(Math.max(calendar.getMinDate(), Math.min(calendar.getMaxDate(),
                draft.getTimeInMillis())), false, true);
        android.widget.PopupWindow popup = createPicker(anchor, panel);
        calendar.setOnDateChangeListener((view, year, month, day) -> {
            applyDraftDate(year, month, day);
            popup.dismiss();
        });
        Button cancel = panel.findViewById(R.id.album_date_clear);
        cancel.setText(android.R.string.cancel);
        cancel.setOnClickListener(v -> popup.dismiss());
        panel.findViewById(R.id.album_date_today).setOnClickListener(v -> {
            Calendar today = Calendar.getInstance(draft.getTimeZone());
            int year = today.get(Calendar.YEAR);
            if (year >= 1970 && year <= 2099) {
                applyDraftDate(year, today.get(Calendar.MONTH), today.get(Calendar.DAY_OF_MONTH));
            }
            popup.dismiss();
        });
        popup.showAsDropDown(anchor);
    }

    private void applyDraftDate(int year, int month, int day) {
        autoTime = false;
        draft.set(year, month, day);
        refresh();
    }

    private void openTimePicker() {
        if (picker != null) return;
        View anchor = root.findViewById(R.id.time_pick_clock);
        View panel = inflateDropdown(R.layout.view_board_clock_dropdown);
        android.widget.TimePicker clock = panel.findViewById(R.id.board_dropdown_clock);
        clock.setIs24HourView(true);
        clock.setHour(draft.get(Calendar.HOUR_OF_DAY));
        clock.setMinute(draft.get(Calendar.MINUTE));
        android.widget.PopupWindow popup = createPicker(anchor, panel);
        panel.findViewById(R.id.board_clock_cancel).setOnClickListener(v -> popup.dismiss());
        panel.findViewById(R.id.board_clock_ok).setOnClickListener(v -> {
            clock.clearFocus();
            autoTime = false;
            draft.set(Calendar.HOUR_OF_DAY, clock.getHour());
            draft.set(Calendar.MINUTE, clock.getMinute());
            draft.set(Calendar.SECOND, 0);
            refresh();
            popup.dismiss();
        });
        popup.showAsDropDown(anchor);
    }

    private View inflateDropdown(int layout) {
        android.view.ContextThemeWrapper theme = new android.view.ContextThemeWrapper(
                root.getContext(), android.R.style.Theme_Material_NoActionBar);
        return android.view.LayoutInflater.from(theme).inflate(layout, null);
    }

    private android.widget.PopupWindow createPicker(View anchor, View panel) {
        float density = root.getResources().getDisplayMetrics().density;
        int width = Math.max(Math.round(294 * density), Math.min(anchor.getWidth(), Math.round(340 * density)));
        android.widget.PopupWindow popup = new android.widget.PopupWindow(panel, width,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setInputMethodMode(android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setElevation(8 * density);
        popup.setOnDismissListener(() -> {
            if (picker == popup) picker = null;
            if (active && anchor.isShown()) anchor.requestFocus();
        });
        picker = popup;
        return popup;
    }

    private void refresh() {
        android.widget.TextView mode = root.findViewById(R.id.time_current_mode);
        mode.setText(autoTime ? R.string.board_time_mode_auto : R.string.board_time_mode_manual);
        java.util.TimeZone zone = draft.getTimeZone();
        int offsetMinutes = zone.getOffset(draft.getTimeInMillis()) / 60_000;
        int magnitude = Math.abs(offsetMinutes);
        String utcOffset = String.format(Locale.ROOT, "%s%02d:%02d",
                offsetMinutes < 0 ? "-" : "+", magnitude / 60, magnitude % 60);
        Locale locale = root.getResources().getConfiguration().getLocales().get(0);
        String zoneName = zone.getDisplayName(zone.inDaylightTime(draft.getTime()), java.util.TimeZone.LONG, locale);
        android.widget.TextView zoneView = root.findViewById(R.id.time_zone_summary);
        zoneView.setText(root.getContext().getString(R.string.board_time_zone, zoneName, utcOffset));
        ((Button) root.findViewById(R.id.time_pick_date)).setText(formatDraft(patterns[formatIndex]));
        ((Button) root.findViewById(R.id.time_pick_clock)).setText(formatDraft("HH:mm:ss"));
        Button autoButton = root.findViewById(R.id.time_auto_network);
        autoButton.setText(autoTime ? R.string.time_auto_on : R.string.time_auto_off);
        autoButton.setActivated(autoTime);
    }

    private String formatDraft(String pattern) {
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat(pattern, Locale.ROOT);
        format.setTimeZone(draft.getTimeZone());
        return format.format(draft.getTime());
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
