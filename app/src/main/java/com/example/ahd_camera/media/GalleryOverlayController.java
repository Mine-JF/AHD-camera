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
    private android.widget.PopupWindow datePopup;
    private boolean videos;
    private long fromSec, untilSec;
    private String selectedVolume;

    public GalleryOverlayController(Activity activity, View root, Runnable closed, Runnable mediaSettings) {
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
        root.findViewById(R.id.gallery_media_settings).setOnClickListener(v -> mediaSettings.run());
        root.findViewById(R.id.gallery_tab_photos).setOnClickListener(v -> chooseTab(false));
        root.findViewById(R.id.gallery_tab_videos).setOnClickListener(v -> chooseTab(true));
        root.findViewById(R.id.gallery_date_start).setOnClickListener(v -> chooseDate(true));
        root.findViewById(R.id.gallery_date_end).setOnClickListener(v -> chooseDate(false));
        root.findViewById(R.id.gallery_search).setOnClickListener(v -> load());
        root.findViewById(R.id.gallery_volume).setOnClickListener(v -> chooseVolume());
        root.findViewById(R.id.gallery_reset).setOnClickListener(v -> {
            fromSec = untilSec = 0;
            ((TextView) root.findViewById(R.id.gallery_date_start)).setText(R.string.album_date_start);
            ((TextView) root.findViewById(R.id.gallery_date_end)).setText(R.string.album_date_end);
            for (int id : new int[]{R.id.gallery_name, R.id.gallery_min, R.id.gallery_max})
                ((TextView) root.findViewById(id)).setText("");
            selectedVolume = null;
            ((TextView) root.findViewById(R.id.gallery_volume)).setText(R.string.album_volume);
            load();
        });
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

    public boolean hasOpenMediaOrDatePicker() {
        return media.getVisibility() == View.VISIBLE || (datePopup != null && datePopup.isShowing());
    }

    public boolean isMediaCardFocused() {
        View focused = root.findFocus();
        return focused != null && list.findContainingItemView(focused) != null;
    }

    public boolean isVisible() { return root.getVisibility() == View.VISIBLE; }

    public void show(boolean videoTab) {
        root.setVisibility(View.VISIBLE);
        showBrowser();
        selectTab(videoTab);
        updateTabHighlight(false, videoTab);
    }

    private void chooseTab(boolean videoTab) {
        selectTab(videoTab);
        updateTabHighlight(true, videoTab);
    }

    private void updateTabHighlight(boolean userSelected, boolean videoTab) {
        root.findViewById(R.id.gallery_tab_photos).setActivated(userSelected && !videoTab);
        root.findViewById(R.id.gallery_tab_videos).setActivated(userSelected && videoTab);
    }

    private void selectTab(boolean videoTab) {
        if (videos != videoTab) {
            generation++;
            adapter.submitItems(java.util.Collections.emptyList());
            empty.setText("");
            ((TextView) root.findViewById(R.id.gallery_result_count)).setText("");
        }
        videos = videoTab;
        ((android.widget.RadioGroup) root.findViewById(R.id.gallery_media_tabs))
                .check(videos ? R.id.gallery_tab_videos : R.id.gallery_tab_photos);
        ((TextView) root.findViewById(R.id.gallery_result_type))
                .setText(videos ? R.string.album_video_type : R.string.album_photo_type);
        root.findViewById(R.id.gallery_min).setEnabled(videos);
        root.findViewById(R.id.gallery_max).setEnabled(videos);
        load();
    }

    private void chooseDate(boolean start) {
        if (datePopup != null) datePopup.dismiss();
        TextView anchor = root.findViewById(start ? R.id.gallery_date_start : R.id.gallery_date_end);
        android.view.ContextThemeWrapper theme = new android.view.ContextThemeWrapper(
                activity, android.R.style.Theme_Material_NoActionBar);
        View panel = android.view.LayoutInflater.from(theme).inflate(R.layout.view_album_date_dropdown, null);
        android.widget.CalendarView calendar = panel.findViewById(R.id.album_dropdown_calendar);
        java.util.Calendar selected = java.util.Calendar.getInstance();
        long bound = start ? fromSec : untilSec;
        if (bound != 0) {
            selected.setTimeInMillis(bound * 1000);
            if (!start) selected.add(java.util.Calendar.DAY_OF_MONTH, -1);
        }
        calendar.setDate(selected.getTimeInMillis(), false, true);
        float density = root.getResources().getDisplayMetrics().density;
        int width = Math.max(Math.round(294 * density), Math.min(anchor.getWidth(), Math.round(340 * density)));
        android.widget.PopupWindow popup = new android.widget.PopupWindow(panel, width,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setInputMethodMode(android.widget.PopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setElevation(8 * density);
        popup.setOnDismissListener(() -> {
            if (datePopup == popup) datePopup = null;
            if (isVisible() && anchor.isShown()) {
                anchor.setFocusableInTouchMode(true);
                anchor.requestFocus();
            }
        });
        calendar.setOnDateChangeListener((view, year, month, day) -> {
            applyDate(start, year, month, day);
            popup.dismiss();
        });
        panel.findViewById(R.id.album_date_today).setOnClickListener(v -> {
            java.util.Calendar today = java.util.Calendar.getInstance();
            applyDate(start, today.get(java.util.Calendar.YEAR), today.get(java.util.Calendar.MONTH),
                    today.get(java.util.Calendar.DAY_OF_MONTH));
            popup.dismiss();
        });
        panel.findViewById(R.id.album_date_clear).setOnClickListener(v -> {
            if (start) fromSec = 0; else untilSec = 0;
            anchor.setText(start ? R.string.album_date_start : R.string.album_date_end);
            popup.dismiss();
        });
        datePopup = popup;
        popup.showAsDropDown(anchor);
    }

    private void applyDate(boolean start, int year, int month, int day) {
        java.util.Calendar date = java.util.Calendar.getInstance();
        date.clear();
        date.set(year, month, day);
        String label = new java.text.SimpleDateFormat("yyyy/MM/dd", java.util.Locale.ROOT).format(date.getTime());
        if (start) fromSec = date.getTimeInMillis() / 1000;
        else {
            date.add(java.util.Calendar.DAY_OF_MONTH, 1);
            untilSec = date.getTimeInMillis() / 1000;
        }
        ((TextView) root.findViewById(start ? R.id.gallery_date_start : R.id.gallery_date_end)).setText(label);
    }

    private void chooseVolume() {
        List<String> volumes = StorageUtils.getMountedRemovableVolumeNames(activity);
        String[] labels = new String[volumes.size() + 1];
        labels[0] = activity.getString(R.string.album_all);
        for (int i = 0; i < volumes.size(); i++) labels[i + 1] = volumes.get(i);
        new androidx.appcompat.app.AlertDialog.Builder(activity).setTitle(R.string.album_volume)
                .setItems(labels, (dialog, index) -> {
                    selectedVolume = index == 0 ? null : volumes.get(index - 1);
                    ((TextView) root.findViewById(R.id.gallery_volume)).setText(labels[index]);
                    load();
                }).show();
    }

    private String field(int id) {
        return ((TextView) root.findViewById(id)).getText().toString().trim();
    }

    private double minutes(int id, double fallback) {
        String value = field(id);
        return value.isEmpty() ? fallback : Double.parseDouble(value.replace(',', '.'));
    }

    private void load() {
        final boolean videoTab = videos;
        final long from = fromSec, until = untilSec;
        final String volumeFilter = selectedVolume;
        final String keyword = field(R.id.gallery_name).toLowerCase(java.util.Locale.ROOT);
        final double min, max;
        try {
            min = videoTab ? minutes(R.id.gallery_min, 0) : 0;
            max = videoTab ? minutes(R.id.gallery_max, Double.MAX_VALUE) : Double.MAX_VALUE;
            if (min < 0 || max < min || !Double.isFinite(min) || !Double.isFinite(max)
                    || (from != 0 && until != 0 && from >= until)) throw new NumberFormatException();
        } catch (NumberFormatException error) {
            android.widget.Toast.makeText(activity, R.string.album_bad_range, android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        empty.setText(R.string.gallery_overlay_loading);
        final int request = ++generation;
        loader.execute(() -> {
            List<GalleryItem> items = new ArrayList<>();
            boolean failed = false;
            try {
                for (String volume : StorageUtils.getMountedRemovableVolumeNames(activity)) {
                    if (volumeFilter != null && !volumeFilter.equals(volume)) continue;
                    Uri collection = videoTab ? MediaStore.Video.Media.getContentUri(volume)
                            : MediaStore.Images.Media.getContentUri(volume);
                    String[] projection = videoTab ? new String[]{"_id", "_display_name", "date_modified", "duration"}
                            : new String[]{"_id", "_display_name", "date_modified"};
                    try (Cursor cursor = activity.getContentResolver().query(collection, projection,
                            null, null, "date_modified DESC")) {
                        if (cursor == null) continue;
                        while (cursor.moveToNext()) {
                            long id = cursor.getLong(0), modified = cursor.getLong(2);
                            if ((from != 0 && modified < from) || (until != 0 && modified >= until)) continue;
                            String name = cursor.getString(1);
                            if (!keyword.isEmpty() && (name == null || !name.toLowerCase(java.util.Locale.ROOT).contains(keyword))) continue;
                            if (videoTab) {
                                double duration = cursor.getLong(3) / 60000.0;
                                if (duration < min || duration > max) continue;
                            }
                            items.add(new GalleryItem(Uri.withAppendedPath(collection, String.valueOf(id)),
                                    name == null ? "—" : name, volume, videoTab ? 3 : 1, modified));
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
                        : items.isEmpty() ? activity.getString(videoTab ? R.string.album_video_empty : R.string.album_photo_empty) : "");
                ((TextView) root.findViewById(R.id.gallery_result_count)).setText(
                        activity.getString(R.string.album_results, items.size()));
            });
        });
    }

    public void hide() {
        if (datePopup != null) datePopup.dismiss();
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
        if (datePopup != null && datePopup.isShowing()) {
            if ("BACK".equals(command) || "BACK_LONG".equals(command) || "MENU".equals(command) || "HOME".equals(command)) {
                datePopup.dismiss();
            }
            return;
        }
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
            if (focused != null && focused.isEnabled() && focused.isClickable()
                    && !(focused instanceof android.widget.EditText)) focused.performClick();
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
        View focused = root.findFocus();
        if (focused != null) {
            int direction = delta == -3 ? View.FOCUS_UP : delta == 3 ? View.FOCUS_DOWN : delta < 0 ? View.FOCUS_LEFT : View.FOCUS_RIGHT;
            View next = focused.focusSearch(direction);
            View current = next;
            while (current != null && current != root) {
                android.view.ViewParent parent = current.getParent();
                current = parent instanceof View ? (View) parent : null;
            }
            if (current == root && next != focused && next.requestFocus()) return;
        }
        if (adapter.getItemCount() == 0) return;
        int position = Math.max(0, Math.min(adapter.getItemCount() - 1, adapter.getSelectedPosition() + delta));
        adapter.setSelectedPosition(position);
        focus(position);
    }

    public void release() { hide(); loader.shutdownNow(); adapter.release(); }
}
