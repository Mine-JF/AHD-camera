package com.example.ahd_camera.device;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.media.ToneGenerator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class BoardKeySound {
    private final SharedPreferences prefs;
    private final ExecutorService audioWorker = Executors.newSingleThreadExecutor();
    private ToneGenerator tone;
    private int currentVolume = -1;
    private boolean closed;

    public BoardKeySound(Context context) {
        prefs = context.getSharedPreferences("board_key_sound", Context.MODE_PRIVATE);
    }

    public boolean enabled() { return prefs.getBoolean("enabled", true); }
    public int volume() { return Math.max(0, Math.min(100, prefs.getInt("volume", 50))); }
    public void setEnabled(boolean enabled) { prefs.edit().putBoolean("enabled", enabled).apply(); }
    public void setVolume(int volume) { prefs.edit().putInt("volume", volume).apply(); }

    public void playKey() { if (enabled()) preview(); }

    public void preview() {
        int volume = volume();
        if (closed || volume == 0) return;
        audioWorker.execute(() -> {
            try {
                if (tone == null || currentVolume != volume) {
                    releaseTone();
                    tone = new ToneGenerator(AudioManager.STREAM_SYSTEM, volume);
                    currentVolume = volume;
                }
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 45);
            } catch (RuntimeException error) {
                android.util.Log.w("BoardKeySound", "Could not play key tone", error);
            }
        });
    }

    public void close() {
        if (closed) return;
        closed = true;
        audioWorker.execute(this::releaseTone);
        audioWorker.shutdown();
    }

    private void releaseTone() {
        if (tone != null) {
            tone.release();
            tone = null;
        }
    }
}
