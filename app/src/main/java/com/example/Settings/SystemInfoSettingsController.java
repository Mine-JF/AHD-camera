package com.example.Settings;
import android.content.Context;
import android.os.Build;
import android.view.View;
import android.widget.TextView;
import com.example.ahd_camera.R;
import java.text.DateFormat;
import java.util.Date;

public class SystemInfoSettingsController implements SettingsContentController {
    public SystemInfoSettingsController(Context context) { }
    @Override public void bind(View view) {
        ((TextView) view.findViewById(R.id.tv_sdk_info)).setText(Build.TIME > 0
                ? DateFormat.getDateTimeInstance().format(new Date(Build.TIME)) : "—");
        ((TextView) view.findViewById(R.id.tv_screen_info)).setText(Build.DISPLAY);
    }
}
