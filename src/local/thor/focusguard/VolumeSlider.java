package local.thor.focusguard;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.media.AudioManager;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * One volume slider for one of the Thor's screens. AYN's firmware plays apps on the bottom screen at a
 * level of their own; the normal media volume then only counts for the top screen. Android does not let
 * this app write the bottom level itself, so that goes through the Thor Screen Volume app.
 */
class VolumeSlider extends LinearLayout {
    private static final String TAG = "ThorFocusGuard";
    private static final String BOTTOM_LEVEL = "secondary_screen_volume_level";
    private static final Uri HELPER = Uri.parse("content://local.thor.screenvolume");

    private final boolean bottom;
    private final AudioManager audio;
    private final SeekBar bar;
    private final TextView number;

    /** False on other devices, on older AYN firmware, or without the helper app. */
    static boolean available(Context c) {
        return Settings.System.getInt(c.getContentResolver(), BOTTOM_LEVEL, -1) >= 0
                && c.getPackageManager().resolveContentProvider("local.thor.screenvolume", 0) != null;
    }

    VolumeSlider(Context c, String label, boolean bottom, final Runnable onChange) {
        super(c);
        this.bottom = bottom;
        audio = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        float d = getResources().getDisplayMetrics().density;
        setGravity(Gravity.CENTER_VERTICAL);
        final TextView name = new TextView(c);
        name.setText(label);
        name.setTextColor(Color.WHITE);
        name.setTextSize(16);
        addView(name, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        name.setMinWidth((int) (110 * d));
        bar = new SeekBar(c);
        bar.setMax(bottom ? 15 : audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        bar.setKeyProgressIncrement(1);
        bar.setContentDescription(label + " volume");
        bar.setProgressTintList(ColorStateList.valueOf(0xFF7FB8DE));
        bar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF8A97A3));
        bar.setPadding((int) (18 * d), (int) (9 * d), (int) (18 * d), (int) (9 * d));
        addView(bar, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1));
        number = new TextView(c);
        number.setTextColor(Color.WHITE);
        number.setTextSize(16);
        number.setGravity(Gravity.END);
        number.setMinWidth((int) (26 * d));
        addView(number, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        refresh();
        bar.setOnFocusChangeListener(new OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean focused) {
                name.setTextColor(focused ? 0xFF7FB8DE : Color.WHITE);
                bar.setThumbTintList(ColorStateList.valueOf(focused ? 0xFF7FB8DE : Color.WHITE));
            }
        });
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar s, int level, boolean fromUser) {
                number.setText(String.valueOf(level));
                if (!fromUser) return;
                set(level);
                if (onChange != null) onChange.run();
            }

            @Override
            public void onStartTrackingTouch(SeekBar s) {
                if (onChange != null) onChange.run();
            }

            @Override
            public void onStopTrackingTouch(SeekBar s) {
                if (onChange != null) onChange.run();
            }
        });
    }

    /** Shows the level as it is now; it may have been changed with the volume keys. */
    void refresh() {
        int level = bottom ? Settings.System.getInt(getContext().getContentResolver(), BOTTOM_LEVEL, 0)
                : audio.getStreamVolume(AudioManager.STREAM_MUSIC);
        bar.setProgress(level);
        number.setText(String.valueOf(level));
    }

    private void set(int level) {
        try {
            if (bottom) getContext().getContentResolver().call(HELPER, "set", String.valueOf(level), null);
            else audio.setStreamVolume(AudioManager.STREAM_MUSIC, level, 0);
        } catch (RuntimeException e) {
            Log.e(TAG, "could not set the " + (bottom ? "bottom" : "top") + " volume", e);
        }
    }
}
