package com.example.Settings;

import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import androidx.appcompat.widget.ListPopupWindow;
import com.example.ahd_camera.R;

/** Keep enlarged option labels readable, including translations longer than the anchor. */
final class BoardDropdownSizing {
    private BoardDropdownSizing() {}

    static void fit(ListPopupWindow popup, View anchor, String[] labels) {
        // Inflate against a parent so each setText() has valid LayoutParams after measurement.
        android.widget.FrameLayout measureParent = new android.widget.FrameLayout(anchor.getContext());
        TextView sample = (TextView) LayoutInflater.from(anchor.getContext())
                .inflate(R.layout.item_counter_dropdown, measureParent, false);
        int width = anchor.getWidth();
        int unspecified = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        for (String label : labels) {
            sample.setText(label);
            sample.measure(unspecified, unspecified);
            width = Math.max(width, sample.getMeasuredWidth());
        }
        Rect visible = new Rect();
        anchor.getWindowVisibleDisplayFrame(visible);
        int margin = Math.round(8 * anchor.getResources().getDisplayMetrics().density);
        if (visible.width() > 2 * margin) {
            width = Math.min(width + margin, visible.width() - 2 * margin);
            int[] location = new int[2];
            anchor.getLocationOnScreen(location);
            int left = Math.max(visible.left + margin,
                    Math.min(location[0], visible.right - margin - width));
            popup.setHorizontalOffset(left - location[0]);
        }
        popup.setWidth(width);
    }
}
