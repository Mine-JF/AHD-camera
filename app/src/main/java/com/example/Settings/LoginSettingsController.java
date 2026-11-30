package com.example.Settings;

import android.content.SharedPreferences;
import android.util.Base64;
import android.view.View;
import android.widget.EditText;
import android.widget.Toast;
import com.example.ahd_camera.R;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Configuration only: this page does not enforce a login gate yet. */
public final class LoginSettingsController implements SettingsContentController {
    private final Runnable exit;
    private boolean enabled;
    public LoginSettingsController(Runnable exit) { this.exit = exit; }
    @Override public void bind(View root) {
        SharedPreferences prefs = root.getContext().getSharedPreferences("login_settings", 0);
        enabled = prefs.getBoolean("enabled", false);
        EditText password = root.findViewById(R.id.login_password);
        EditText confirm = root.findViewById(R.id.login_confirm);
        Runnable sync = () -> {
            root.findViewById(R.id.login_on).setSelected(enabled);
            root.findViewById(R.id.login_off).setSelected(!enabled);
        };
        root.findViewById(R.id.login_on).setOnClickListener(v -> { enabled = true; sync.run(); });
        root.findViewById(R.id.login_off).setOnClickListener(v -> { enabled = false; sync.run(); });
        root.findViewById(R.id.login_exit).setOnClickListener(v -> exit.run());
        root.findViewById(R.id.login_save).setOnClickListener(v -> {
            String first = password.getText().toString();
            String second = confirm.getText().toString();
            boolean unchanged = first.isEmpty() && second.isEmpty() && prefs.contains("password_hash");
            if ((!first.isEmpty() || !second.isEmpty() || enabled && !unchanged)
                    && (first.length() < 4 || !first.equals(second))) {
                Toast.makeText(root.getContext(), R.string.login_invalid, Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                SharedPreferences.Editor edit = prefs.edit().putBoolean("enabled", enabled);
                if (!first.isEmpty()) {
                    byte[] salt = new byte[16];
                    new SecureRandom().nextBytes(salt);
                    char[] chars = first.toCharArray();
                    PBEKeySpec spec = new PBEKeySpec(chars, salt, 120000, 256);
                    byte[] hash;
                    try { hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                            .generateSecret(spec).getEncoded(); }
                    finally { spec.clearPassword(); Arrays.fill(chars, '\0'); }
                    edit.putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                            .putString("password_hash", Base64.encodeToString(hash, Base64.NO_WRAP));
                }
                edit.apply();
                password.setText("");
                confirm.setText("");
                Toast.makeText(root.getContext(), R.string.login_saved, Toast.LENGTH_SHORT).show();
            } catch (java.security.GeneralSecurityException error) {
                android.util.Log.e("LoginSettings", "Password configuration failed", error);
                Toast.makeText(root.getContext(), R.string.login_invalid, Toast.LENGTH_SHORT).show();
            }
        });
        sync.run();
    }
}
