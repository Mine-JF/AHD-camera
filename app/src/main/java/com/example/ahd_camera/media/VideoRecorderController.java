package com.example.ahd_camera.media;

import com.example.ahd_camera.camera.PreviewFrameComposer;
import com.example.ahd_camera.storage.StorageUtils;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;
import android.view.View;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public final class VideoRecorderController {

    public interface Callback {
        void onRecordingStarted(Uri uri);

        void onRecordingStopped(Uri uri);

        void onRecordingFailed(String error);
    }

    private static final String TAG = "VideoRecorderController";
    private static final int FRAME_RATE = 10;
    private static final int I_FRAME_INTERVAL = 1;
    private static final long FRAME_INTERVAL_MS = 1000L / FRAME_RATE;

    private final Context context;
    private final Handler mainHandler = new Handler(android.os.Looper.getMainLooper());

    private HandlerThread recorderThread;
    private Handler recorderHandler;
    private volatile boolean recording;
    private final AtomicBoolean frameInFlight = new AtomicBoolean();
    private int[] argbPixels;
    private byte[] nv12Pixels;
    private MediaCodec encoder;
    private MediaMuxer muxer;
    private ParcelFileDescriptor fileDescriptor;
    private Uri outputUri;
    private int trackIndex = -1;
    private long segmentDurationUs;
    private long segmentStartUs = -1L;
    private MediaFormat encodedFormat;
    private long recordingStartNs;
    private long lastPresentationTimeUs;
    private int videoWidth;
    private int videoHeight;
    private View sourceView;
    private View overlayView;
    private Callback callback;
    private final MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();

    public VideoRecorderController(Context context) {
        this.context = context.getApplicationContext();
    }

    public void toggleRecording(View sourceView, View overlayView, Callback callback) {
        if (recording) {
            stopRecording();
        } else {
            start(sourceView, overlayView, callback);
        }
    }

    public boolean isRecording() {
        return recording;
    }

    private void start(View sourceView, View overlayView, Callback callback) {
        this.sourceView = sourceView;
        this.overlayView = overlayView;
        this.callback = callback;
        if (sourceView == null || sourceView.getWidth() <= 0 || sourceView.getHeight() <= 0) {
            notifyRecordingFailed("preview view is not ready");
            return;
        }

        try {
            android.content.SharedPreferences prefs = MediaSavePreferences.store(context);
            String mime = prefs.getBoolean("hevc", false) && MediaSavePreferences.supportsHevc()
                    ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
            int minutes = prefs.getInt("segment_minutes", 0);
            segmentDurationUs = minutes > 0 && minutes <= 60 ? minutes * 60_000_000L : 0L;
            segmentStartUs = -1L;
            encodedFormat = null;
            videoWidth = even(sourceView.getWidth());
            videoHeight = even(sourceView.getHeight());
            argbPixels = new int[videoWidth * videoHeight];
            nv12Pixels = new byte[videoWidth * videoHeight * 3 / 2];
            outputUri = createVideoUri();
            fileDescriptor = context.getContentResolver().openFileDescriptor(outputUri, "rw");
            if (fileDescriptor == null) {
                throw new IOException("openFileDescriptor returned null");
            }

            MediaFormat format = MediaFormat.createVideoFormat(mime, videoWidth, videoHeight);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            format.setInteger(MediaFormat.KEY_BIT_RATE, videoWidth * videoHeight * 4);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, FRAME_RATE);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL);

            encoder = MediaCodec.createEncoderByType(mime);
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            encoder.start();

            muxer = new MediaMuxer(
                    fileDescriptor.getFileDescriptor(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            );

            recorderThread = new HandlerThread("video-recorder-thread");
            recorderThread.start();
            recorderHandler = new Handler(recorderThread.getLooper());
            trackIndex = -1;
            recordingStartNs = android.os.SystemClock.elapsedRealtimeNanos();
            lastPresentationTimeUs = -1;
            recording = true;

            Log.i(TAG, "start: uri=" + outputUri + ", size=" + videoWidth + "x" + videoHeight);
            notifyRecordingStarted(outputUri);
            recorderHandler.post(captureFrameRunnable);
        } catch (IOException | RuntimeException e) {
            Log.e(TAG, "start: failed", e);
            releaseResources(true);
            notifyRecordingFailed(e.getMessage() == null ? "start recording failed" : e.getMessage());
        }
    }

    private final Runnable captureFrameRunnable = new Runnable() {
        @Override
        public void run() {
            if (!recording || sourceView == null) {
                return;
            }
            if (frameInFlight.compareAndSet(false, true)) {
                mainHandler.post(() -> {
                    if (!recording) {
                        frameInFlight.set(false);
                        return;
                    }
                    try {
                        Bitmap bitmap = PreviewFrameComposer.compose(sourceView, overlayView);
                        if (recorderHandler != null) {
                            long ptsUs = (android.os.SystemClock.elapsedRealtimeNanos()
                                    - recordingStartNs) / 1000;
                            recorderHandler.post(() -> encodeBitmap(bitmap, ptsUs));
                        } else {
                            bitmap.recycle();
                            frameInFlight.set(false);
                        }
                    } catch (RuntimeException e) {
                        frameInFlight.set(false);
                        Log.e(TAG, "captureFrameRunnable: capture failed", e);
                        stopRecordingWithError(e.getMessage() == null ? "capture frame failed" : e.getMessage());
                    }
                });
            }
            if (recorderHandler != null) {
                recorderHandler.postDelayed(this, FRAME_INTERVAL_MS);
            }
        }
    };

    private void encodeBitmap(Bitmap bitmap, long capturePtsUs) {
        if (!recording || encoder == null) {
            bitmap.recycle();
            frameInFlight.set(false);
            return;
        }
        try {
            int inputIndex = encoder.dequeueInputBuffer(10_000);
            if (inputIndex >= 0) {
                ByteBuffer inputBuffer = encoder.getInputBuffer(inputIndex);
                if (inputBuffer != null) {
                    inputBuffer.clear();
                    byte[] yuvData = argbToNv12(bitmap, videoWidth, videoHeight);
                    inputBuffer.put(yuvData);
                    long ptsUs = Math.max(lastPresentationTimeUs + 1, capturePtsUs);
                    encoder.queueInputBuffer(inputIndex, 0, yuvData.length, ptsUs, 0);
                    lastPresentationTimeUs = ptsUs;
                }
            }
            bitmap.recycle();
            frameInFlight.set(false);
            drainEncoder(false);
        } catch (RuntimeException e) {
            if (!bitmap.isRecycled()) bitmap.recycle();
            frameInFlight.set(false);
            Log.e(TAG, "encodeBitmap: failed", e);
            stopRecordingWithError(e.getMessage() == null ? "encode frame failed" : e.getMessage());
        }
    }

    public void stopRecording() {
        if (!recording) {
            Log.d(TAG, "stopRecording: not recording");
            return;
        }
        recording = false;
        frameInFlight.set(false);
        if (recorderHandler != null) {
            // Keep already queued bitmap cleanup tasks; dropping them leaks frame bitmaps.
            recorderHandler.removeCallbacks(captureFrameRunnable);
            recorderHandler.post(() -> {
                try {
                    drainEncoder(true);
                    releaseResources(false);
                    notifyRecordingStopped(outputUri);
                } catch (RuntimeException error) {
                    stopRecordingWithError(error.toString());
                }
            });
        } else {
            releaseResources(false);
            notifyRecordingStopped(outputUri);
        }
    }

    private void stopRecordingWithError(String error) {
        Log.e(TAG, "stopRecordingWithError: " + error);
        recording = false;
        frameInFlight.set(false);
        releaseResources(true);
        notifyRecordingFailed(error);
    }

    private void drainEncoder(boolean endOfStream) {
        if (encoder == null) {
            return;
        }
        if (endOfStream) {
            int inputIndex = encoder.dequeueInputBuffer(10_000);
            if (inputIndex >= 0) {
                encoder.queueInputBuffer(inputIndex, 0, 0,
                        lastPresentationTimeUs + 1,
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            }
        }

        long drainDeadline = android.os.SystemClock.elapsedRealtime() + 2500L;
        while (true) {
            int outputIndex = encoder.dequeueOutputBuffer(bufferInfo, 10_000);
            if (outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream || android.os.SystemClock.elapsedRealtime() >= drainDeadline) {
                    break;
                }
            } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (muxer != null && trackIndex == -1) {
                    encodedFormat = encoder.getOutputFormat();
                    trackIndex = muxer.addTrack(encodedFormat);
                    muxer.start();
                    Log.d(TAG, "drainEncoder: muxer started, trackIndex=" + trackIndex);
                }
            } else if (outputIndex >= 0) {
                ByteBuffer outputBuffer = encoder.getOutputBuffer(outputIndex);
                try {
                    if (outputBuffer != null && bufferInfo.size > 0 && muxer != null && trackIndex >= 0
                            && (bufferInfo.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        long pts = bufferInfo.presentationTimeUs;
                        if (segmentStartUs < 0) segmentStartUs = pts;
                        if (!endOfStream && segmentDurationUs > 0 && pts - segmentStartUs >= segmentDurationUs
                                && (bufferInfo.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0) {
                            rotateSegment();
                            segmentStartUs = pts;
                        }
                        outputBuffer.position(bufferInfo.offset);
                        outputBuffer.limit(bufferInfo.offset + bufferInfo.size);
                        bufferInfo.presentationTimeUs = pts - segmentStartUs;
                        muxer.writeSampleData(trackIndex, outputBuffer, bufferInfo);
                    }
                } finally {
                    encoder.releaseOutputBuffer(outputIndex, false);
                }

                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break;
                }
            }
        }
    }

    private Uri createVideoUri() throws IOException {
        String volumeName = StorageUtils.getPreferredRemovableVolumeName(context);
        if (volumeName == null) {
            throw new IOException("no removable storage");
        }
        String fileName = "VID_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)
                .format(new Date()) + ".mp4";
        ContentValues values = new ContentValues();
        values.put(MediaStore.Video.Media.DISPLAY_NAME, fileName);
        values.put(MediaStore.Video.Media.MIME_TYPE, "video/mp4");
        values.put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/AHD_Camera");
        values.put(MediaStore.Video.Media.IS_PENDING, 1);
        Uri uri = context.getContentResolver().insert(MediaStore.Video.Media.getContentUri(volumeName), values);
        if (uri == null) {
            throw new IOException("createVideoUri insert returned null");
        }
        return uri;
    }

    private void releaseResources(boolean deleteOutput) {
        Log.d(TAG, "releaseResources: deleteOutput=" + deleteOutput + ", uri=" + outputUri);
        if (encoder != null) {
            try {
                encoder.stop();
            } catch (RuntimeException ignored) {
            }
            encoder.release();
            encoder = null;
        }
        finishSegment(deleteOutput);
        if (recorderHandler != null) {
            recorderHandler.removeCallbacksAndMessages(null);
            recorderHandler = null;
        }
        if (recorderThread != null) {
            recorderThread.quitSafely();
            recorderThread = null;
        }
        trackIndex = -1;
        recordingStartNs = 0;
        lastPresentationTimeUs = -1;
        argbPixels = null;
        nv12Pixels = null;
        sourceView = null;
        overlayView = null;
    }

    private void rotateSegment() {
        finishSegment(false);
        outputUri = null;
        trackIndex = -1;
        try {
            outputUri = createVideoUri();
            fileDescriptor = context.getContentResolver().openFileDescriptor(outputUri, "rw");
            if (fileDescriptor == null) throw new IOException("Could not open next video segment");
            muxer = new MediaMuxer(fileDescriptor.getFileDescriptor(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            trackIndex = muxer.addTrack(encodedFormat);
            muxer.start();
        } catch (IOException e) {
            throw new IllegalStateException("Could not start next video segment", e);
        }
    }

    private void finishSegment(boolean deleteOutput) {
        if (muxer != null) {
            try {
                if (trackIndex >= 0) {
                    muxer.stop();
                }
            } catch (RuntimeException error) {
                deleteOutput = true;
                Log.e(TAG, "Could not finish video segment", error);
            }
            muxer.release();
            muxer = null;
        }
        if (fileDescriptor != null) {
            try {
                fileDescriptor.close();
            } catch (IOException ignored) {
            }
            fileDescriptor = null;
        }
        if (outputUri != null) {
            deleteOutput |= trackIndex < 0;
            if (deleteOutput) {
                context.getContentResolver().delete(outputUri, null, null);
            } else {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Video.Media.IS_PENDING, 0);
                context.getContentResolver().update(outputUri, values, null, null);
            }
        }
    }

    private int even(int value) {
        return value % 2 == 0 ? value : value - 1;
    }

    private byte[] argbToNv12(Bitmap bitmap, int width, int height) {
        int[] argb = argbPixels;
        bitmap.getPixels(argb, 0, width, 0, 0, width, height);
        byte[] yuv = nv12Pixels;
        int yIndex = 0;
        int uvIndex = width * height;

        for (int j = 0; j < height; j++) {
            for (int i = 0; i < width; i++) {
                int color = argb[j * width + i];
                int r = (color >> 16) & 0xFF;
                int g = (color >> 8) & 0xFF;
                int b = color & 0xFF;

                int y = clamp((66 * r + 129 * g + 25 * b + 128) >> 8) + 16;
                yuv[yIndex++] = (byte) clamp(y);
                if (j % 2 == 0 && i % 2 == 0) {
                    int u = clamp(((-38 * r - 74 * g + 112 * b + 128) >> 8) + 128);
                    int v = clamp(((112 * r - 94 * g - 18 * b + 128) >> 8) + 128);
                    yuv[uvIndex++] = (byte) u;
                    yuv[uvIndex++] = (byte) v;
                }
            }
        }
        return yuv;
    }

    private int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private void notifyRecordingStarted(Uri uri) {
        if (callback == null || uri == null) {
            return;
        }
        mainHandler.post(() -> callback.onRecordingStarted(uri));
    }

    private void notifyRecordingStopped(Uri uri) {
        if (callback == null || uri == null) {
            return;
        }
        mainHandler.post(() -> callback.onRecordingStopped(uri));
    }

    private void notifyRecordingFailed(String error) {
        if (callback == null) {
            return;
        }
        mainHandler.post(() -> callback.onRecordingFailed(error));
    }
}
