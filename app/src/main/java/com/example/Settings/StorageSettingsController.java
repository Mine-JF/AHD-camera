package com.example.Settings;

import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.StatFs;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.util.Log;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import com.example.ahd_camera.R;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Removable-disk information and selection; never falls back to internal storage. */
public class StorageSettingsController implements SettingsContentController {
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<StorageVolume> volumes = new ArrayList<>();
    private TextView status, free, total;
    private Button select, format;
    private String selectedKey;
    private AlertDialog dialog;
    private boolean active;
    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (!active) return;
            refresh();
            handler.postDelayed(this, 2000);
        }
    };

    public StorageSettingsController(Context context) { this.context = context; }

    @Override public void bind(View view) {
        status = view.findViewById(R.id.storage_status_value);
        free = view.findViewById(R.id.storage_free_value);
        total = view.findViewById(R.id.storage_total_value);
        select = view.findViewById(R.id.storage_disk_select);
        format = view.findViewById(R.id.btn_storage_format);
        select.setOnClickListener(v -> chooseDisk());
        format.setOnClickListener(v -> confirmFormat());
        refresh();
    }

    @Override public void onShow() {
        active = true;
        handler.removeCallbacks(poller);
        handler.post(poller);
    }

    @Override public void onHide() {
        active = false;
        handler.removeCallbacks(poller);
        if (dialog != null) dialog.dismiss();
        dialog = null;
    }

    private String key(StorageVolume volume) {
        return volume.getUuid() != null ? volume.getUuid()
                : String.valueOf(volume.getDirectory());
    }

    private void refresh() {
        try {
            volumes.clear();
            StorageManager manager = context.getSystemService(StorageManager.class);
            if (manager != null) {
                for (StorageVolume volume : manager.getStorageVolumes()) {
                    if (volume.isRemovable()) volumes.add(volume);
                }
            }
            StorageVolume chosen = null;
            for (StorageVolume volume : volumes) {
                if (key(volume).equals(selectedKey)) chosen = volume;
            }
            if (chosen == null && !volumes.isEmpty()) chosen = volumes.get(0);
            free.setText("—");
            total.setText("—");
            select.setEnabled(!volumes.isEmpty());
            format.setEnabled(false);
            if (chosen == null) {
                selectedKey = null;
                status.setText(R.string.settings_storage_none);
                select.setText(R.string.storage_select_disk);
                return;
            }
            selectedKey = key(chosen);
            select.setText(chosen.getDescription(context) + "  ▾");
            File directory = chosen.getDirectory();
            boolean mounted = Environment.MEDIA_MOUNTED.equals(chosen.getState())
                    || Environment.MEDIA_MOUNTED_READ_ONLY.equals(chosen.getState());
            status.setText(mounted
                    ? context.getString(R.string.storage_disk_ready, chosen.getDescription(context))
                    : context.getString(R.string.storage_disk_unavailable));
            if (mounted && directory != null) {
                StatFs stats = new StatFs(directory.getAbsolutePath());
                free.setText(bytes(stats.getAvailableBytes()));
                total.setText(bytes(stats.getTotalBytes()));
                format.setEnabled(Environment.MEDIA_MOUNTED.equals(chosen.getState()));
            }
        } catch (RuntimeException e) {
            Log.e("StorageSettings", "refresh failed", e);
            status.setText(R.string.settings_storage_manager_unavailable);
            format.setEnabled(false);
            select.setEnabled(false);
        }
    }

    private void chooseDisk() {
        refresh();
        if (volumes.isEmpty()) return;
        List<StorageVolume> snapshot = new ArrayList<>(volumes);
        String[] names = new String[snapshot.size()];
        int checked = 0;
        for (int i = 0; i < snapshot.size(); i++) {
            names[i] = snapshot.get(i).getDescription(context)
                    + " [" + key(snapshot.get(i)) + "]";
            if (key(snapshot.get(i)).equals(selectedKey)) checked = i;
        }
        dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.storage_select_disk)
                .setSingleChoiceItems(names, checked, (d, index) -> {
                    selectedKey = key(snapshot.get(index));
                    d.dismiss();
                    refresh();
                }).setNegativeButton(R.string.settings_no, (d, which) -> d.dismiss()).create();
        dialog.show();
    }

    private void confirmFormat() {
        refresh();
        if (!format.isEnabled()) return;
        dialog = new AlertDialog.Builder(context)
                .setTitle(R.string.settings_format_confirm_title)
                .setMessage(select.getText() + "\n"
                        + context.getString(R.string.settings_format_confirm_message))
                .setPositiveButton(R.string.settings_yes, (d, which) ->
                        Toast.makeText(context, R.string.settings_format_not_implemented,
                                Toast.LENGTH_SHORT).show())
                .setNegativeButton(R.string.settings_no, (d, which) -> d.dismiss()).create();
        dialog.show();
    }

    /** Route phone and board navigation to the open disk/confirmation dialog first. */
    public boolean handleRemoteCommand(String command) {
        if (dialog == null || !dialog.isShowing()) return false;
        if ("HOME".equals(command)) { dialog.dismiss(); return false; }
        int key;
        switch (command) {
            case "UP_DOWN": key = KeyEvent.KEYCODE_DPAD_UP; break;
            case "DOWN_DOWN": key = KeyEvent.KEYCODE_DPAD_DOWN; break;
            case "LEFT_DOWN": key = KeyEvent.KEYCODE_DPAD_LEFT; break;
            case "RIGHT_DOWN": key = KeyEvent.KEYCODE_DPAD_RIGHT; break;
            case "OK": key = KeyEvent.KEYCODE_DPAD_CENTER; break;
            case "BACK": case "BACK_LONG": dialog.dismiss(); return true;
            default: return true;
        }
        dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, key));
        dialog.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, key));
        return true;
    }

    private String bytes(long value) {
        if (value >= 1024L * 1024L * 1024L)
            return String.format(Locale.US, "%.1f GB", value / (1024d * 1024 * 1024));
        return String.format(Locale.US, "%.1f MB", value / (1024d * 1024));
    }
}
