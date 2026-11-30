package com.example.Settings;

import android.content.Context;
import android.content.Intent;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.Toast;

import com.example.ahd_camera.R;

// The in-app Yes/No panel is the final confirmation; Android performs the reset.
public class FactoryResetSettingsController implements SettingsContentController {

    private static final String TAG = "FactoryReset";
    private static final String ACTION_FACTORY_RESET = "android.intent.action.FACTORY_RESET";
    private boolean resetRequested;

    private final Context context;
    private final Runnable onCancel;

    public FactoryResetSettingsController(Context context) {
        this(context, () -> {
            if (context instanceof android.app.Activity) {
                ((android.app.Activity) context).onBackPressed();
            }
        });
    }

    public FactoryResetSettingsController(Context context, Runnable onCancel) {
        this.context = context;
        this.onCancel = onCancel;
    }

    @Override
    public void bind(View view) {
        Button resetButton = view.findViewById(R.id.btn_factory_reset);
        View cancelButton = view.findViewById(R.id.btn_factory_reset_cancel);
        cancelButton.setOnClickListener(v -> onCancel.run());
        cancelButton.post(cancelButton::requestFocus);
        resetButton.setOnClickListener(v -> requestFactoryReset(resetButton));
    }

    private void requestFactoryReset(Button resetButton) {
        if (resetRequested) return;
        if (!"board".equals(com.example.ahd_camera.BuildConfig.FLAVOR)
                || context.checkSelfPermission("android.permission.MASTER_CLEAR")
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Log.e(TAG, "factory reset rejected: board flavor and MASTER_CLEAR grant required");
            Toast.makeText(context, R.string.settings_factory_reset_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            resetRequested = true;
            resetButton.setEnabled(false);
            Intent intent = new Intent(ACTION_FACTORY_RESET);
            intent.setPackage("android");
            intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            intent.putExtra("android.intent.extra.REASON",
                    context.getString(R.string.settings_factory_reset_reason));
            // Do not request formatting of the user's removable SD/USB media.
            intent.putExtra("android.intent.extra.WIPE_EXTERNAL_STORAGE", false);
            intent.putExtra("android.intent.extra.WIPE_ESIMS", false);
            context.sendBroadcast(intent);
            Log.w(TAG, "factory reset request sent to Android; external storage wipe=false");
        } catch (RuntimeException e) {
            resetRequested = false;
            resetButton.setEnabled(true);
            Log.e(TAG, "factory reset request failed", e);
            Toast.makeText(context, R.string.settings_factory_reset_failed, Toast.LENGTH_SHORT).show();
        }
    }
}
