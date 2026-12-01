package com.example.Settings;

import android.view.View;
import android.widget.CheckBox;
import android.widget.SeekBar;
import android.widget.TextView;
import com.example.ahd_camera.R;
import com.example.ahd_camera.device.BoardKeySound;

final class BoardKeySoundSettingsController implements SettingsContentController {
    private final BoardKeySound sound;
    private final Runnable close;

    BoardKeySoundSettingsController(BoardKeySound sound, Runnable close) {
        this.sound = sound;
        this.close = close;
    }

    @Override public void bind(View view) {
        CheckBox enabled = view.findViewById(R.id.board_key_sound_enabled);
        SeekBar bar = view.findViewById(R.id.board_key_sound_volume);
        TextView value = view.findViewById(R.id.board_key_sound_percent);
        enabled.setChecked(sound.enabled());
        enabled.setOnCheckedChangeListener((button, checked) -> sound.setEnabled(checked));
        bar.setKeyProgressIncrement(5);
        bar.setProgress(sound.volume());
        value.setText(view.getContext().getString(R.string.key_sound_percent, sound.volume()));
        bar.setOnSeekBarChangeListener(new SimpleSeekListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                value.setText(view.getContext().getString(R.string.key_sound_percent, progress));
                sound.setVolume(progress);
            }
        });
        view.findViewById(R.id.board_key_sound_test).setOnClickListener(v -> sound.preview());
        view.findViewById(R.id.board_key_sound_close).setOnClickListener(v -> close.run());
    }
}
