package com.example.ahd_camera.media;

import com.example.ahd_camera.common.Utils;
import com.example.ahd_camera.input.HardwareKeySourceFilter;
import com.example.ahd_camera.input.OkHomeKeyHandler;
import com.example.ahd_camera.R;
import com.example.ahd_camera.storage.StorageUtils;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class GalleryActivity extends AppCompatActivity {

    private static final String TAG = "GalleryActivity";
    private static final int GRID_SPAN_COUNT = 3;
    public static final String EXTRA_VIDEO_PLAYBACK = "video_playback";
    private static final int PAGE_SIZE = 8;
    private boolean videoPlayback;
    private int page;
    private final List<GalleryItem> allVideos = new ArrayList<>();

    private RecyclerView recyclerView;
    private TextView emptyView;
    private GalleryAdapter adapter;
    private final ExecutorService galleryLoader = Executors.newSingleThreadExecutor();
    private volatile int galleryLoadGeneration;
    private final OkHomeKeyHandler okHomeKeyHandler = new OkHomeKeyHandler(
            this::openSelectedItem, () -> OkHomeKeyHandler.returnToPreview(this));

    private final ActivityResultLauncher<String[]> mediaPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                Log.d(TAG, "mediaPermissionLauncher: result=" + result);
                loadGalleryItems();
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        Log.d(TAG, "onCreate: enter");
        Utils.prepareFullscreenWindow(getWindow());
        super.onCreate(savedInstanceState);
        videoPlayback = getIntent().getBooleanExtra(EXTRA_VIDEO_PLAYBACK, false);
        setContentView(videoPlayback ? R.layout.activity_video_playback : R.layout.activity_gallery);

        recyclerView = findViewById(R.id.gallery_recycler_view);
        emptyView = findViewById(R.id.gallery_empty_text);
        adapter = new GalleryAdapter(getContentResolver(), this::openPreview, videoPlayback);

        recyclerView.setLayoutManager(new GridLayoutManager(this, videoPlayback ? 1 : GRID_SPAN_COUNT));
        recyclerView.setAdapter(adapter);
        if (videoPlayback) {
            findViewById(R.id.playback_previous).setOnClickListener(v -> changePage(-1));
            findViewById(R.id.playback_next).setOnClickListener(v -> changePage(1));
            updatePlaybackPath();
            renderVideoPage();
        }
        Log.d(TAG, "onCreate: recycler initialized");
    }

    @Override
    protected void onResume() {
        super.onResume();
        Log.d(TAG, "onResume: ensure permission and load");
        Utils.hideSystemUI(getWindow());
        if (!StorageUtils.hasMountedRemovableStorage(this)) {
            if (videoPlayback) {
                allVideos.clear();
                updatePlaybackPath();
                renderVideoPage();
                return;
            }
            adapter.submitItems(Collections.emptyList());
            emptyView.setText(R.string.storage_insert_usb);
            return;
        }
        ensureMediaPermissionAndLoad();
    }

    @Override
    protected void onPause() {
        galleryLoadGeneration++;
        okHomeKeyHandler.cancel();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        galleryLoader.shutdownNow();
        okHomeKeyHandler.cancel();
        if (adapter != null) {
            adapter.release();
        }
        super.onDestroy();
    }

    private void ensureMediaPermissionAndLoad() {
        if (hasMediaReadPermission()) {
            Log.d(TAG, "ensureMediaPermissionAndLoad: permission granted");
            loadGalleryItems();
            return;
        }

        Log.w(TAG, "ensureMediaPermissionAndLoad: request permission");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            mediaPermissionLauncher.launch(videoPlayback ? new String[]{Manifest.permission.READ_MEDIA_VIDEO}
                    : new String[]{
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO
            });
        } else {
            mediaPermissionLauncher.launch(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE});
        }
    }

    private boolean hasMediaReadPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return (videoPlayback || ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES)
                    == PackageManager.PERMISSION_GRANTED
                    )
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void loadGalleryItems() {
        int generation = ++galleryLoadGeneration;
        galleryLoader.execute(() -> {
            if (generation != galleryLoadGeneration) return;
            List<GalleryItem> items = queryGalleryItems();
            runOnUiThread(() -> {
                if (generation == galleryLoadGeneration && !isFinishing() && !isDestroyed()) {
                    showItems(items);
                }
            });
        });
    }

    private List<GalleryItem> queryGalleryItems() {
        List<GalleryItem> items = new ArrayList<>();
        List<String> removableVolumes = StorageUtils.getMountedRemovableVolumeNames(this);
        if (removableVolumes.isEmpty()) {
            Log.w(TAG, "loadGalleryItems: no mounted removable external volumes");
            return items;
        }

        for (String volumeName : removableVolumes) {
            loadGalleryItemsFromVolume(volumeName, items);
        }
        Collections.sort(items, Comparator.comparingLong((GalleryItem item) -> item.dateModifiedSec).reversed());
        Log.d(TAG, "loadGalleryItems: total count=" + items.size()
                + ", removableVolumes=" + removableVolumes);

        return items;
    }

    private void loadGalleryItemsFromVolume(String volumeName, List<GalleryItem> items) {
        Uri collection = MediaStore.Files.getContentUri(volumeName);
        String[] projection = {
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.MEDIA_TYPE,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.SIZE
        };
        String selection = MediaStore.Files.FileColumns.MEDIA_TYPE + "=? OR "
                + MediaStore.Files.FileColumns.MEDIA_TYPE + "=?";
        String[] selectionArgs = {
                String.valueOf(MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE),
                String.valueOf(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO)
        };
        if (videoPlayback) {
            selection = MediaStore.Files.FileColumns.MEDIA_TYPE + "=?";
            selectionArgs = new String[]{String.valueOf(MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO)};
        }
        String sortOrder = MediaStore.Files.FileColumns.DATE_MODIFIED + " DESC";

        try (Cursor cursor = getContentResolver().query(
                collection, projection, selection, selectionArgs, sortOrder)) {
            if (cursor == null) {
                Log.w(TAG, "loadGalleryItemsFromVolume: cursor is null, volume=" + volumeName);
                return;
            }

            int idIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID);
            int typeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE);
            int nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME);
            int dateIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED);
            int sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE);

            while (cursor.moveToNext()) {
                long id = cursor.getLong(idIndex);
                int mediaType = cursor.getInt(typeIndex);
                String displayName = cursor.getString(nameIndex);
                long dateModifiedSec = cursor.getLong(dateIndex);
                long sizeBytes = cursor.getLong(sizeIndex);
                Uri itemUri = mediaType == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                        ? MediaStore.Video.Media.getContentUri(volumeName)
                        : MediaStore.Images.Media.getContentUri(volumeName);
                Uri contentUri = Uri.withAppendedPath(itemUri, String.valueOf(id));
                items.add(new GalleryItem(
                        contentUri,
                        displayName == null ? "Unnamed" : displayName,
                        buildSubtitle(dateModifiedSec, sizeBytes, volumeName),
                        mediaType,
                        dateModifiedSec
                ));
            }
            Log.d(TAG, "loadGalleryItemsFromVolume: volume=" + volumeName
                    + ", accumulatedCount=" + items.size());
        } catch (SecurityException e) {
            Log.e(TAG, "loadGalleryItemsFromVolume: permission denied, volume=" + volumeName, e);
        } catch (RuntimeException e) {
            Log.e(TAG, "loadGalleryItemsFromVolume: query failed, volume=" + volumeName, e);
        }
    }

    private String buildSubtitle(long dateModifiedSec, long sizeBytes, String volumeName) {
        String date = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(new Date(dateModifiedSec * 1000L));
        return date + "  " + formatSize(sizeBytes);
    }

    private String formatSize(long sizeBytes) {
        if (sizeBytes <= 0) {
            return "0B";
        }
        if (sizeBytes < 1024 * 1024) {
            return (sizeBytes / 1024) + "KB";
        }
        return String.format(Locale.US, "%.1fMB", sizeBytes / 1024f / 1024f);
    }

    private void showItems(List<GalleryItem> items) {
        if (videoPlayback) {
            allVideos.clear();
            if (StorageUtils.hasMountedRemovableStorage(this)) allVideos.addAll(items);
            updatePlaybackPath();
            renderVideoPage();
            return;
        }
        if (!StorageUtils.hasMountedRemovableStorage(this)) {
            adapter.submitItems(Collections.emptyList());
            emptyView.setText(R.string.storage_insert_usb);
            return;
        }
        adapter.submitItems(items);
        emptyView.setText(items.isEmpty() ? getString(R.string.gallery_empty) : "");
        if (!items.isEmpty()) {
            recyclerView.post(() -> focusGalleryItem(adapter.getSelectedPosition()));
        }
    }

    private void updatePlaybackPath() {
        android.os.storage.StorageManager manager = getSystemService(android.os.storage.StorageManager.class);
        List<String> paths = new ArrayList<>();
        if (manager != null) {
            for (android.os.storage.StorageVolume volume : manager.getStorageVolumes()) {
                if (volume.isRemovable() && volume.getDirectory() != null
                        && (android.os.Environment.MEDIA_MOUNTED.equals(volume.getState())
                        || android.os.Environment.MEDIA_MOUNTED_READ_ONLY.equals(volume.getState()))) {
                    paths.add(volume.getDirectory().getAbsolutePath());
                }
            }
        }
        ((TextView) findViewById(R.id.playback_path)).setText("path: "
                + (paths.isEmpty() ? getString(R.string.storage_insert_usb) : android.text.TextUtils.join(" | ", paths)));
    }

    private void changePage(int delta) {
        int pages = Math.max(1, (allVideos.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = (page + delta + pages) % pages;
        renderVideoPage();
    }

    private void renderVideoPage() {
        int pages = Math.max(1, (allVideos.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        page = Math.min(page, pages - 1);
        int start = page * PAGE_SIZE;
        adapter.submitItems(new ArrayList<>(allVideos.subList(start,
                Math.min(start + PAGE_SIZE, allVideos.size()))));
        if (adapter.getItemCount() > 0) {
            adapter.setSelectedPosition(0);
            recyclerView.post(() -> focusGalleryItem(0));
        }
        emptyView.setText(!StorageUtils.hasMountedRemovableStorage(this)
                ? getString(R.string.storage_insert_usb)
                : allVideos.isEmpty() ? getString(R.string.playback_no_files) : "");
        ((TextView) findViewById(R.id.playback_page)).setText(
                String.format(Locale.US, "Page%03d/%03d", page + 1, pages));
    }

    public void handleRemoteCommand(String command) {
        switch (command) {
            case "UP_DOWN": moveSelection(videoPlayback ? -1 : -GRID_SPAN_COUNT); break;
            case "DOWN_DOWN": moveSelection(videoPlayback ? 1 : GRID_SPAN_COUNT); break;
            case "LEFT_DOWN": if (videoPlayback) changePage(-1); else moveSelection(-1); break;
            case "RIGHT_DOWN": if (videoPlayback) changePage(1); else moveSelection(1); break;
            case "OK": openSelectedItem(); break;
            case "HOME": case "MENU": case "BACK": finish(); break;
            default: break;
        }
    }

    private void focusGalleryItem(int position) {
        if (position == RecyclerView.NO_POSITION) {
            Log.w(TAG, "focusGalleryItem: invalid position");
            return;
        }
        Log.d(TAG, "focusGalleryItem: position=" + position);
        recyclerView.scrollToPosition(position);
        RecyclerView.ViewHolder holder = recyclerView.findViewHolderForAdapterPosition(position);
        if (holder != null) {
            holder.itemView.requestFocus();
            return;
        }
        recyclerView.post(() -> {
            RecyclerView.ViewHolder delayedHolder = recyclerView.findViewHolderForAdapterPosition(position);
            if (delayedHolder != null) {
                delayedHolder.itemView.requestFocus();
            } else {
                Log.w(TAG, "focusGalleryItem: holder still not attached, position=" + position);
            }
        });
    }

    private void openPreview(GalleryItem item) {
        Log.d(TAG, "openPreview: uri=" + item.uri + ", isVideo=" + item.isVideo());
        Intent intent = new Intent(this, MediaPreviewActivity.class);
        intent.setData(item.uri);
        intent.putExtra(MediaPreviewActivity.EXTRA_IS_VIDEO, item.isVideo());
        intent.putExtra(MediaPreviewActivity.EXTRA_TITLE, item.displayName);
        startActivity(intent);
    }

    private void moveSelection(int delta) {
        int current = adapter.getSelectedPosition();
        if (current == RecyclerView.NO_POSITION) {
            Log.w(TAG, "moveSelection: no selected item");
            return;
        }
        int next = Math.max(0, Math.min(current + delta, adapter.getItemCount() - 1));
        if (next == current) {
            Log.d(TAG, "moveSelection: keep current=" + current);
            return;
        }
        adapter.setSelectedPosition(next);
        focusGalleryItem(next);
    }

    private void openSelectedItem() {
        int position = adapter.getSelectedPosition();
        if (position == RecyclerView.NO_POSITION || position >= adapter.getItemCount()) {
            Log.w(TAG, "openSelectedItem: invalid position=" + position);
            return;
        }
        GalleryItem item = adapter.getItem(position);
        openPreview(item);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (!HardwareKeySourceFilter.isBoardKey(event)) {
            return true;
        }
        if (okHomeKeyHandler.handle(event)) return true;
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            switch (event.getKeyCode()) {
                case KeyEvent.KEYCODE_ESCAPE:
                case KeyEvent.KEYCODE_BUTTON_Z:
                case KeyEvent.KEYCODE_BUTTON_3:
                    Log.d(TAG, "dispatchKeyEvent: exit gallery");
                    finish();
                    return true;
                case KeyEvent.KEYCODE_BUTTON_2:
                    Log.d(TAG, "dispatchKeyEvent: open selected item");
                    openSelectedItem();
                    return true;
                case KeyEvent.KEYCODE_BUTTON_12:
                    if (videoPlayback) changePage(-1); else moveSelection(-1);
                    return true;
                case KeyEvent.KEYCODE_BUTTON_13:
                    if (videoPlayback) changePage(1); else moveSelection(1);
                    return true;
                case KeyEvent.KEYCODE_BUTTON_10:
                    moveSelection(videoPlayback ? -1 : -GRID_SPAN_COUNT);
                    return true;
                case KeyEvent.KEYCODE_BUTTON_11:
                    moveSelection(videoPlayback ? 1 : GRID_SPAN_COUNT);
                    return true;
                default:
                    break;
            }
        }
        return super.dispatchKeyEvent(event);
    }
}
