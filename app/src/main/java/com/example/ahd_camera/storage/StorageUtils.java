package com.example.ahd_camera.storage;

import android.content.Context;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;
import android.util.Log;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 外部可移除存储工具类。
 * 统一管理 U 盘 / SD 卡检测，避免图库、拍照、录像各写一套判断逻辑。
 */
public final class StorageUtils {

    private static final String TAG = "StorageUtils";
    private static final long LOG_INTERVAL_MS = 10_000L;
    private static final java.util.Map<String, Long> logTimes = new java.util.HashMap<>();
    private static Set<String> cachedMediaVolumes = Collections.emptySet();
    private static String cachedVolumeSignature = "";
    private static long mediaVolumesCheckedAt;
    private static boolean mediaVolumesCached;

    private static void logPeriodic(int priority, String key, String message, Throwable... errors) {
        long now = android.os.SystemClock.elapsedRealtime();
        synchronized (logTimes) {
            Long last = logTimes.get(key);
            if (last != null && now - last < LOG_INTERVAL_MS) return;
            logTimes.put(key, now);
        }
        Log.println(priority, TAG, message + (errors.length == 0 ? ""
                : "\\n" + Log.getStackTraceString(errors[0])));
    }

    // Reuse only fully indexed, unchanged volume snapshots. Always inspect mounted
    // volumes first so a physical insert/remove bypasses the cache immediately.
    private static synchronized Set<String> indexedVolumes(Context context, List<StorageVolume> volumes) {
        StringBuilder signature = new StringBuilder();
        boolean allIndexed = true;
        for (StorageVolume volume : volumes) {
            String name = volume.getMediaStoreVolumeName();
            signature.append(volume.getUuid()).append(':').append(volume.getState())
                    .append(':').append(name).append(';');
            if (volume.isRemovable()
                    && (Environment.MEDIA_MOUNTED.equals(volume.getState())
                    || Environment.MEDIA_MOUNTED_READ_ONLY.equals(volume.getState()))
                    && name != null && !cachedMediaVolumes.contains(name)) allIndexed = false;
        }
        long now = android.os.SystemClock.elapsedRealtime();
        if (!mediaVolumesCached || !signature.toString().equals(cachedVolumeSignature)
                || !allIndexed || now - mediaVolumesCheckedAt >= LOG_INTERVAL_MS) {
            cachedMediaVolumes = new HashSet<>(MediaStore.getExternalVolumeNames(context));
            cachedVolumeSignature = signature.toString();
            mediaVolumesCheckedAt = now;
            mediaVolumesCached = true;
        }
        return new HashSet<>(cachedMediaVolumes);
    }

    private StorageUtils() {
    }

    public static boolean hasMountedRemovableStorage(Context context) {
        return !getMountedRemovableVolumeNames(context).isEmpty();
    }

    public static boolean hasWritableRemovableStorage(Context context) {
        return getPreferredRemovableVolumeName(context) != null;
    }

    public static String getPreferredRemovableVolumeName(Context context) {
        List<String> volumeNames = getMountedSdCardVolumeNames(context);
        if (volumeNames.isEmpty()) {
            logPeriodic(Log.WARN, "storage_1", "getPreferredRemovableVolumeName: no removable volume");
            return null;
        }
        StorageManager manager = context.getSystemService(StorageManager.class);
        if (manager != null) {
            for (String volumeName : volumeNames) {
                for (StorageVolume volume : manager.getStorageVolumes()) {
                    if (volumeName.equals(volume.getMediaStoreVolumeName())
                            && Environment.MEDIA_MOUNTED.equals(volume.getState())) {
                        logPeriodic(Log.DEBUG, "storage_2", "getPreferredRemovableVolumeName: volumeName=" + volumeName);
                        return volumeName;
                    }
                }
            }
        }
        logPeriodic(Log.WARN, "storage_3", "getPreferredRemovableVolumeName: removable storage is read-only");
        return null;
    }

    /** Returns free space only for an identifiable, mounted SD card, not for a USB disk. */
    public static long getMountedSdAvailableBytes(Context context) {
        StorageManager manager = context.getSystemService(StorageManager.class);
        if (manager == null) return -1L;
        Set<String> mmcMounts = new HashSet<>();
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/mounts"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split(" ", 3);
                if (fields.length >= 2 && (fields[0].contains("public:179,") || fields[0].contains("mmcblk"))) {
                    mmcMounts.add(fields[1].substring(fields[1].lastIndexOf('/') + 1)
                            .toLowerCase(java.util.Locale.ROOT));
                }
            }
        } catch (IOException | SecurityException e) {
            logPeriodic(Log.DEBUG, "sd_capacity_mounts", "SD mount table not available", e);
        }
        for (StorageVolume volume : manager.getStorageVolumes()) {
            if (!volume.isRemovable() || (!Environment.MEDIA_MOUNTED.equals(volume.getState())
                    && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(volume.getState()))) continue;
            java.io.File directory = volume.getDirectory();
            if (directory == null) continue;
            String description = volume.getDescription(context).toLowerCase(java.util.Locale.ROOT);
            if (!mmcMounts.contains(directory.getName().toLowerCase(java.util.Locale.ROOT))
                    && !description.matches(".*\\bsd[ -]?card\\b.*")
                    && !description.replace(" ", "").contains("sd卡")) continue;
            try {
                return new android.os.StatFs(directory.getAbsolutePath()).getAvailableBytes();
            } catch (IllegalArgumentException | SecurityException e) {
                logPeriodic(Log.DEBUG, "sd_capacity_stat", "SD space not available", e);
            }
        }
        return -1L;
    }

    /** 优先使用 MMC/SD 卡；无法识别底层设备时保留原有可移除存储行为。 */
    public static List<String> getMountedSdCardVolumeNames(Context context) {
        List<String> volumes = getMountedRemovableVolumeNames(context);
        if (volumes.size() <= 1) {
            return volumes;
        }
        List<String> sdCards = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/mounts"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split(" ");
                if (fields.length < 2 || !(fields[0].contains("public:179,")
                        || fields[0].contains("mmcblk"))) {
                    continue;
                }
                for (String volume : volumes) {
                    if (fields[1].toLowerCase(java.util.Locale.US)
                            .contains(volume.toLowerCase(java.util.Locale.US))
                            && !sdCards.contains(volume)) {
                        sdCards.add(volume);
                    }
                }
            }
        } catch (IOException e) {
            logPeriodic(Log.WARN, "storage_4", "Unable to identify MMC mount; using removable volumes", e);
        }
        if (!sdCards.isEmpty()) {
            logPeriodic(Log.INFO, "storage_5", "Mounted SD card MediaStore volumes=" + sdCards);
            return sdCards;
        }
        logPeriodic(Log.WARN, "storage_6", "MMC mount not identified; using mounted removable volumes=" + volumes);
        return volumes;
    }

    public static List<String> getMountedRemovableVolumeNames(Context context) {
        StorageManager storageManager = context.getSystemService(StorageManager.class);
        if (storageManager == null) {
            logPeriodic(Log.WARN, "storage_7", "getMountedRemovableVolumeNames: storageManager is null");
            return Collections.emptyList();
        }

        List<StorageVolume> volumes = storageManager.getStorageVolumes();
        Set<String> mediaStoreVolumeNames = indexedVolumes(context, volumes);
        List<String> removableVolumeNames = new ArrayList<>();
        for (StorageVolume volume : volumes) {
            if (!volume.isRemovable()) {
                continue;
            }
            String state = volume.getState();
            if (!Environment.MEDIA_MOUNTED.equals(state)
                    && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(state)) {
                logPeriodic(Log.DEBUG, "storage_8", "getMountedRemovableVolumeNames: skip state=" + state);
                continue;
            }
            String volumeName = volume.getMediaStoreVolumeName();
            if (volumeName == null || volumeName.isEmpty()) {
                logPeriodic(Log.WARN, "storage_9", "getMountedRemovableVolumeNames: skip volume without MediaStore name");
                continue;
            }
            if (!mediaStoreVolumeNames.contains(volumeName)) {
                logPeriodic(Log.WARN, "storage_10", "getMountedRemovableVolumeNames: volume not indexed, volumeName=" + volumeName);
                continue;
            }
            removableVolumeNames.add(volumeName);
            logPeriodic(Log.DEBUG, "storage_11", "getMountedRemovableVolumeNames: add volumeName=" + volumeName
                    + ", uuid=" + volume.getUuid()
                    + ", directory=" + volume.getDirectory()
                    + ", description=" + volume.getDescription(context));
        }
        return removableVolumeNames;
    }
}
