package local.thor.focusguard;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** Settings > Accessibility > Thor Focus Guard > Settings: turns the optional burn-in sweep on or off. */
public class SettingsActivity extends Activity {
    static final String PREFS = "settings";
    static final String SWEEP_ENABLED = "sweep_enabled";
    static final String SWEEP_MINUTES = "sweep_minutes";
    static final int DEFAULT_MINUTES = 5;
    private static final int[] MINUTES = {2, 5, 10, 15};

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Thor Focus Guard");
        title.setTextSize(22);
        col.addView(title);

        final Switch sweep = new Switch(this);
        sweep.setText("Bottom-screen burn-in sweep");
        sweep.setTextSize(18);
        sweep.setChecked(p.getBoolean(SWEEP_ENABLED, false));
        sweep.setPadding(0, pad, 0, pad / 2);
        col.addView(sweep);

        TextView about = new TextView(this);
        about.setText("Optional. Every few minutes a band of white noise runs down the bottom screen, so a dock or "
                + "menu bar that never moves does not burn into the OLED. It is skipped while a DS, 3DS or Wii U game "
                + "uses the bottom screen, and while the bottom screen is off. Off by default.");
        col.addView(about);

        TextView every = new TextView(this);
        every.setText("Run it every:");
        every.setPadding(0, pad, 0, 0);
        col.addView(every);

        final RadioGroup group = new RadioGroup(this);
        int current = p.getInt(SWEEP_MINUTES, DEFAULT_MINUTES);
        for (int m : MINUTES) {
            RadioButton r = new RadioButton(this);
            r.setId(m);
            r.setText(m + " minutes");
            group.addView(r);
            if (m == current) r.setChecked(true);
        }
        group.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup g, int id) {
                p.edit().putInt(SWEEP_MINUTES, id).apply();
            }
        });
        group.setEnabled(sweep.isChecked());
        for (int i = 0; i < group.getChildCount(); i++) group.getChildAt(i).setEnabled(sweep.isChecked());
        sweep.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton c, boolean on) {
                p.edit().putBoolean(SWEEP_ENABLED, on).apply();
                for (int i = 0; i < group.getChildCount(); i++) group.getChildAt(i).setEnabled(on);
            }
        });
        col.addView(group);

        ScrollView sv = new ScrollView(this);
        sv.addView(col, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        setContentView(sv);
    }
}
