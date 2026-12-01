package com.example.ahd_camera.media;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;

public final class MediaSavePreferences {
    private MediaSavePreferences() {}
    public static SharedPreferences store(Context context) {
        return context.getSharedPreferences("media_save_settings", Context.MODE_PRIVATE);
    }
    public static boolean supportsHevc() {
        try {
            for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
                if (!info.isEncoder()) continue;
                for (String mime : info.getSupportedTypes()) {
                    if (!MediaFormat.MIMETYPE_VIDEO_HEVC.equalsIgnoreCase(mime)) continue;
                    for (int color : info.getCapabilitiesForType(mime).colorFormats) {
                        if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) return true;
                    }
                }
            }
        } catch (RuntimeException e) {
            android.util.Log.w("MediaSaveSettings", "Encoder query failed", e);
        }
        return false;
    }
}
