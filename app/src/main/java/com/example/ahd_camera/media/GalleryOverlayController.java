package com.example.ahd_camera.media;

import android.app.Activity;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.VideoView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.example.ahd_camera.R;
import com.example.ahd_camera.storage.StorageUtils;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Browses and plays removable-storage media without replacing the live camera Activity. */
public final class GalleryOverlayController {
    private final Activity activity;
    private final View root, browser, media;
    private final RecyclerView list;
    private final TextView empty;
    private final ImageView image;
    private final VideoView video;
    private final GalleryAdapter adapter;
    private final Runnable closed;
    private final ExecutorService loader = Executors.newSingleThreadExecutor();
    private int generation;
    private Bitmap displayedImage;
    private boolean videoPlaying;

    public GalleryOverlayController(Activity activity, View root, Runnable closed) {
        this.activity = activity;
        this.root = root;
        this.closed = closed;
        browser = root.findViewById(R.id.gallery_overlay_browser);
        media = root.findViewById(R.id.gallery_overlay_media);
        list = root.findViewById(R.id.gallery_recycler_view);
        empty = root.findViewById(R.id.gallery_empty_text);
        image = root.findViewById(R.id.gallery_overlay_image);
        video = root.findViewById(R.id.gallery_overlay_video);
        adapter = new GalleryAdapter(activity.getContentResolver(), this::open);
        list.setLayoutManager(new GridLayoutManager(activity, 3));
        list.setAdapter(adapter);
        root.findViewById(R.id.gallery_overlay_close).setOnClickListener(v -> hide());
        video.setOnPreparedListener(player -> {
            if (!isVisible() || media.getVisibility() != View.VISIBLE) return;
            video.start();
        });
        video.setOnErrorListener((player, what, extra) -> {
            showBrowser();
            empty.setText(R.string.gallery_overlay_failed);
            return true;
        });
    }

    public boolean isVisible() { return root.getVisibility() == View.VISIBLE; }

    public void show() {
        root.setVisibility(View.VISIBLE);
        showBrowser();
        empty.setText(R.string.gallery_overlay_loading);
        final int request = ++generation;
        loader.execute(() -> {
            List<GalleryItem> items = new ArrayList<>();
            boolean failed = false;
            try {
                for (String volume : StorageUtils.getMountedRemovableVolumeNames(activity)) {
                    Uri collection = MediaStore.Files.getContentUri(volume);
                    String[] projection = {"_id", "media_type", "_display_name", "date_modified"};
                    try (Cursor cursor = activity.getContentResolver().query(collection, projection,
                            "media_type=? OR media_type=?", new String[]{"1", "3"}, "date_modified DESC")) {
                        if (cursor == null) continue;
                        while (cursor.moveToNext()) {
                            long id = cursor.getLong(0), modified = cursor.getLong(3);
                            int type = cursor.getInt(1);
                            Uri base = type == 3 ? MediaStore.Video.Media.getContentUri(volume)
                                    : MediaStore.Images.Media.getContentUri(volume);
                            String name = cursor.getString(2);
                            items.add(new GalleryItem(Uri.withAppendedPath(base, String.valueOf(id)),
                                    name == null ? "—" : name, volume, type, modified));
                        }
                    }
                }
                items.sort(Comparator.comparingLong((GalleryItem item) -> item.dateModifiedSec).reversed());
            } catch (RuntimeException e) {
                android.util.Log.e("GalleryOverlay", "Media query failed", e);
                failed = true;
            }
            final boolean error = failed;
            activity.runOnUiThread(() -> {
                if (request != generation || !isVisible()) return;
                adapter.submitItems(items);
                empty.setText(error ? activity.getString(R.string.gallery_overlay_failed)
                        : !StorageUtils.hasMountedRemovableStorage(activity)
                        ? activity.getString(R.string.storage_insert_usb)
                        : items.isEmpty() ? activity.getString(R.string.gallery_empty) : "");
                if (!items.isEmpty()) focus(adapter.getSelectedPosition());
                else root.findViewById(R.id.gallery_overlay_close).requestFocus();
            });
        });
    }

    public void hide() {
        if (!isVisible()) return;
        generation++;
        showBrowser();
        root.setVisibility(View.GONE);
        closed.run();
    }

    private void showBrowser() {
        generation++;
        videoPlaying = false;
        video.stopPlayback();
        video.setVisibility(View.GONE);
        media.setVisibility(View.GONE);
        browser.setVisibility(View.VISIBLE);
        image.setImageDrawable(null);
        if (displayedImage != null) { displayedImage.recycle(); displayedImage = null; }
    }

    private void focus(int position) {
        if (position < 0 || position >= adapter.getItemCount()) return;
        list.scrollToPosition(position);
        list.post(() -> {
            RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
            if (isVisible() && media.getVisibility() != View.VISIBLE && holder != null)
                holder.itemView.requestFocus();
        });
    }

    private void open(GalleryItem item) {
        if (!isVisible()) return;
        int request = ++generation;
        browser.setVisibility(View.GONE);
        media.setVisibility(View.VISIBLE);
        if (item.isVideo()) {
            videoPlaying = true;
            image.setVisibility(View.GONE);
            video.setVisibility(View.VISIBLE);
            video.setVideoURI(item.uri);
            return;
        }
        image.setVisibility(View.VISIBLE);
        loader.execute(() -> {
            Bitmap result = null;
            try {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                try (InputStream stream = activity.getContentResolver().openInputStream(item.uri)) {
                    BitmapFactory.decodeStream(stream, null, options);
                }
                options.inSampleSize = 1;
                while (options.outWidth / options.inSampleSize > 1920
                        || options.outHeight / options.inSampleSize > 1080) options.inSampleSize *= 2;
                options.inJustDecodeBounds = false;
                try (InputStream stream = activity.getContentResolver().openInputStream(item.uri)) {
                    result = BitmapFactory.decodeStream(stream, null, options);
                }
            } catch (Exception e) { android.util.Log.e("GalleryOverlay", "Image decode failed", e); }
            final Bitmap loaded = result;
            activity.runOnUiThread(() -> {
                if (request != generation || !isVisible()) {
                    if (loaded != null) loaded.recycle();
                    return;
                }
                if (loaded == null) { showBrowser(); empty.setText(R.string.gallery_overlay_failed); return; }
                displayedImage = loaded;
                image.setImageBitmap(loaded);
            });
        });
    }

    public void handleCommand(String command) {
        if ("HOME".equals(command) || "MENU".equals(command)) { hide(); return; }
        if ("BACK".equals(command) || "BACK_LONG".equals(command)) {
            if (media.getVisibility() == View.VISIBLE) { showBrowser(); focus(adapter.getSelectedPosition()); }
            else hide();
            return;
        }
        if (media.getVisibility() == View.VISIBLE) {
            if ("OK".equals(command) && videoPlaying) {
                if (video.isPlaying()) video.pause(); else video.start();
            }
            return;
        }
        if ("OK".equals(command)) {
            View focused = root.findFocus();
            if (focused != null && focused.getId() == R.id.gallery_overlay_close) { hide(); return; }
            int position = adapter.getSelectedPosition();
            if (position >= 0 && position < adapter.getItemCount()) open(adapter.getItem(position));
            return;
        }
        int delta;
        switch (command) {
            case "UP_DOWN": delta = -3; break;
            case "DOWN_DOWN": delta = 3; break;
            case "LEFT_DOWN": delta = -1; break;
            case "RIGHT_DOWN": delta = 1; break;
            default: return;
        }
        if (adapter.getItemCount() == 0) return;
        int position = Math.max(0, Math.min(adapter.getItemCount() - 1, adapter.getSelectedPosition() + delta));
        adapter.setSelectedPosition(position);
        focus(position);
    }

    public void release() { hide(); loader.shutdownNow(); adapter.release(); }
}
