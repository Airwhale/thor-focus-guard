package local.thor.focusguard;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Keeps the controller on the top screen while a game is played there.
 *
 * Android moves the controller to whichever screen was last touched, but only when the touched
 * window can take keyboard focus. While a game or emulator is in front on the top screen (and the
 * bottom screen shows ES-DE Companion, a launcher or a video), this lays an invisible,
 * never-focusable layer over the bottom screen, so a stray touch there cannot steal the controller.
 * Any other app on the bottom screen was opened there to be used (a translator, a map), so it is left alone.
 * Touching a covered video shows volume sliders for the game and the video (with Thor Screen Volume installed).
 * Holding the bottom screen for 2 seconds lifts the layer until the next game. Emulators that use the
 * bottom screen themselves (DS, 3DS, Wii U) never get the layer. Turn the service off in
 * Settings > Accessibility to stop it. An optional burn-in sweep for the bottom screen is in its settings.
 *
 * (Driving AYN's own Focus Mode setting from here was tried first: switching it on around a game's
 * launch left RetroArch deaf to the controller, so this does not touch that setting.)
 */
public class FocusGuardService extends AccessibilityService {
    private static final String TAG = "ThorFocusGuard";
    private static final long HOLD_TO_UNLOCK_MS = 2000;
    private static final long SLIDERS_SHOWN_MS = 5000;

    /** Emulators and ports that do not mark themselves as games. */
    private static final Set<String> GAME_PACKAGES = new HashSet<>(Arrays.asList(
            "com.retroarch.aarch64", "com.github.stenzek.duckstation", "com.flycast.emulator",
            "com.armsx2", "xyz.aethersx2.android", "org.dolphinemu.dolphinemu", "org.azahar_emu.azahar",
            "me.magnum.melonds", "me.magnum.melondualds", "org.ppsspp.ppsspp", "info.cemu.cemu",
            "dev.eden.eden_emulator", "net.rpcsx", "org.vita3k.emulator", "com.winlator", "app.gamenative",
            "com.limelight.noir", "org.scummvm.scummvm", "io.wip.pico8", "com.izzy2lost.x1box",
            "su.xash.engine.test", "com.alexbatalov.falloutce", "com.alexbatalov.fallout2ce",
            "org.rems.rsdkv5", "is.xyz.omw_nightly.debug"));

    /** Emulators whose games use the bottom screen: never cover it for these. */
    private static final Set<String> USES_BOTTOM_SCREEN = new HashSet<>(Arrays.asList(
            "org.azahar_emu.azahar", "me.magnum.melonds", "me.magnum.melondualds", "info.cemu.cemu"));

    /** Front ends and launchers that call themselves games but are menus. */
    private static final Set<String> NOT_GAMES = new HashSet<>(Arrays.asList(
            "org.es_de.frontend", "org.pegasus_frontend.android", "rip.moth.cocoonshell", "com.iisulauncher",
            "jr.brian.home", "com.esde.companion", "com.odin.odinlauncher", "com.android.launcher3",
            "local.thor.androidhome", "com.emulnk", "com.producdevity.emureadylite"));

    /** Video and music apps: shown on one screen while a game is played on the other. */
    private static final Set<String> VIDEO_APPS = new HashSet<>(Arrays.asList(
            "com.google.android.youtube", "com.google.android.youtube.tv", "com.netflix.mediaclient",
            "com.amazon.avod.thirdpartyclient", "com.disney.disneyplus", "com.cbs.app", "com.hulu.plus", "com.wbd.stream",
            "com.hbo.hbonow", "com.plexapp.android", "tv.twitch.android.app", "org.videolan.vlc",
            "com.crunchyroll.crunchyroid", "com.apple.atve.androidtv.appletv", "com.spotify.music", "com.android.chrome"));

    /** Things that pop up over an app without replacing it. */
    private static final Set<String> OVERLAYS = new HashSet<>(Arrays.asList(
            "com.android.systemui", "com.odin.gameassistant", "com.odin.dualscreen.assistant",
            "android", "local.thor.focusguard", "com.google.android.inputmethod.latin"));

    private final Handler handler = new Handler(Looper.getMainLooper());
    // Static: Android can stop and restart this service in the middle of a game while the process lives on.
    private static String topPkg;
    private static String bottomPkg;
    private static String unlockedFor; // game the shield was lifted for by a long hold
    private android.content.BroadcastReceiver receiver;
    private View shield;
    private WindowManager shieldWm;
    private int shieldDisplay = -1;

    @Override
    protected void onServiceConnected() {
        Log.i(TAG, "connected");
        lastSweep = android.os.SystemClock.uptimeMillis();
        handler.removeCallbacks(sweepTick);
        handler.postDelayed(sweepTick, TICK_MS);
        refresh();
        if (receiver != null) return;
        // adb hooks: `am broadcast -a local.thor.focusguard.SWEEP` runs one sweep now;
        // `am broadcast -a local.thor.focusguard.SET_SWEEP --ez enabled true --ei minutes 5` changes the setting.
        android.content.IntentFilter f = new android.content.IntentFilter("local.thor.focusguard.SWEEP");
        f.addAction("local.thor.focusguard.SET_SWEEP");
        android.content.BroadcastReceiver r = new android.content.BroadcastReceiver() {
            @Override
            public void onReceive(Context c, android.content.Intent i) {
                if ("local.thor.focusguard.SET_SWEEP".equals(i.getAction())) {
                    android.content.SharedPreferences.Editor e = prefs().edit();
                    if (i.hasExtra("enabled")) e.putBoolean(SettingsActivity.SWEEP_ENABLED, i.getBooleanExtra("enabled", false));
                    if (i.hasExtra("minutes")) e.putInt(SettingsActivity.SWEEP_MINUTES, Math.max(1, i.getIntExtra("minutes", 5)));
                    e.apply();
                    Log.i(TAG, "sweep setting: enabled=" + sweepEnabled() + " every " + sweepIntervalMs() / 60000 + " min");
                    return;
                }
                Log.i(TAG, "sweep requested");
                startSweep();
            }
        };
        receiver = r;
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(r, f);
    }

    // ---- Optional bottom-screen burn-in sweep (off by default; see SettingsActivity) ----
    // A dock or menu button that never moves (ES-DE Companion's, say) can burn in, and the Thor's own pixel
    // refresher only runs after the whole screen has been still, so a changing picture keeps postponing it.
    // When turned on, every few minutes this runs a band of white noise down the bottom screen, unless a
    // DS/3DS/Wii U game is using that screen.
    private static final long TICK_MS = 30 * 1000;
    private static final long SWEEP_DURATION_MS = 5000;
    private long lastSweep;

    private android.content.SharedPreferences prefs() {
        return getSharedPreferences(SettingsActivity.PREFS, MODE_PRIVATE);
    }

    private boolean sweepEnabled() {
        return prefs().getBoolean(SettingsActivity.SWEEP_ENABLED, false);
    }

    private long sweepIntervalMs() {
        return prefs().getInt(SettingsActivity.SWEEP_MINUTES, SettingsActivity.DEFAULT_MINUTES) * 60L * 1000L;
    }
    private View sweepView;
    private WindowManager sweepWm;

    private final Runnable sweepTick = new Runnable() {
        @Override
        public void run() {
            try {
                long now = android.os.SystemClock.uptimeMillis();
                if (!sweepEnabled()) {
                    lastSweep = now;
                } else if (now - lastSweep >= sweepIntervalMs()) {
                    lastSweep = now;
                    if (shouldSweep()) startSweep();
                }
            } catch (Exception e) {
                Log.e(TAG, "sweep failed", e);
            }
            handler.postDelayed(this, TICK_MS);
        }
    };

    private boolean shouldSweep() {
        Display d = bottomDisplay();
        if (d == null || d.getState() != Display.STATE_ON) return false;
        if (topPkg != null && USES_BOTTOM_SCREEN.contains(topPkg)) return false;
        if (bottomPkg != null && USES_BOTTOM_SCREEN.contains(bottomPkg)) return false;
        return bottomPkg == null || !(isGame(bottomPkg) || VIDEO_APPS.contains(bottomPkg)); // a video moves by itself
    }

    private void startSweep() {
        if (sweepView != null) return;
        Display d = bottomDisplay();
        if (d == null) return;
        Context ctx = createDisplayContext(d)
                .createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null);
        sweepWm = ctx.getSystemService(WindowManager.class);
        final long start = android.os.SystemClock.uptimeMillis();
        final java.util.Random rnd = new java.util.Random();
        final android.graphics.Paint paint = new android.graphics.Paint();
        paint.setFilterBitmap(false);
        View v = new View(ctx) {
            private android.graphics.Bitmap noise;
            private int[] px;
            private int frames;

            @Override
            protected void onDraw(android.graphics.Canvas c) {
                long t = android.os.SystemClock.uptimeMillis() - start;
                if (t >= SWEEP_DURATION_MS) {
                    Log.i(TAG, "sweep drew " + frames + " frames on " + getWidth() + "x" + getHeight());
                    handler.post(new Runnable() {
                        @Override
                        public void run() {
                            stopSweep();
                        }
                    });
                    return;
                }
                int w = getWidth(), h = getHeight(), band = Math.max(1, h / 6);
                int bw = Math.max(1, w / 6), bh = Math.max(1, band / 6);
                if (noise == null) {
                    noise = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888);
                    px = new int[bw * bh];
                }
                for (int i = 0; i < px.length; i++) {
                    int g = rnd.nextInt(256);
                    px[i] = 0xFF000000 | (g << 16) | (g << 8) | g;
                }
                noise.setPixels(px, 0, bw, 0, 0, bw, bh);
                frames++;
                int top = (int) ((h + band) * t / SWEEP_DURATION_MS) - band;
                c.drawBitmap(noise, null, new android.graphics.Rect(0, top, w, top + band), paint);
                postInvalidateOnAnimation();
            }
        };
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        sweepWm.addView(v, lp);
        sweepView = v;
        Log.i(TAG, "burn-in sweep on the bottom screen");
    }

    private void stopSweep() {
        if (sweepView == null) return;
        try {
            sweepWm.removeView(sweepView);
        } catch (Exception ignored) {
        }
        sweepView = null;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence cs = event.getPackageName();
        if (cs == null) return;
        String pkg = cs.toString();
        if (OVERLAYS.contains(pkg)) return;
        // The invisible RetroArch launcher (Android Home) closes ~1.8 s after starting a game; its late
        // window event must not count as "a non-game is in front" (one test run lost the cover that way).
        CharSequence cls = event.getClassName();
        if (cls != null && cls.toString().endsWith("RetroArchLaunch")) return;
        int display = event.getDisplayId();
        if (display == Display.DEFAULT_DISPLAY) {
            if (!pkg.equals(topPkg)) {
                topPkg = pkg;
                Log.i(TAG, "top screen: " + pkg);
                if (!pkg.equals(unlockedFor) && !(bottomPkg != null && bottomPkg.equals(unlockedFor))) unlockedFor = null;
            }
        } else if (!pkg.equals(bottomPkg)) {
            if (bottomPkg != null && bottomPkg.equals(unlockedFor)) unlockedFor = null;
            bottomPkg = pkg;
            Log.i(TAG, "bottom screen: " + pkg);
        }
        refresh();
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(sweepTick);
        if (receiver != null) {
            unregisterReceiver(receiver);
            receiver = null;
        }
        stopSweep();
        hideShield();
        super.onDestroy();
    }

    private void refresh() {
        boolean topGame = topPkg != null && isGame(topPkg);
        boolean bottomGame = bottomPkg != null && isGame(bottomPkg);
        int target = -1;
        if (topGame && !bottomGame && !bottomToolOpen() && !USES_BOTTOM_SCREEN.contains(topPkg) && !topPkg.equals(unlockedFor)) {
            Display d = bottomDisplay();
            if (d != null) target = d.getDisplayId();
        } else if (bottomGame && topPkg != null && VIDEO_APPS.contains(topPkg) && !bottomPkg.equals(unlockedFor)) {
            target = Display.DEFAULT_DISPLAY; // game below, video above: protect the video screen instead
        }
        if (target != shieldDisplay) hideShield();
        if (target != -1) showShield(target);
    }

    /** An app other than a menu, launcher or video is on the bottom screen: someone wants to touch it. */
    private boolean bottomToolOpen() {
        return bottomPkg != null && !NOT_GAMES.contains(bottomPkg) && !VIDEO_APPS.contains(bottomPkg)
                && !bottomPkg.startsWith("xyz.blacksheep.mjolnir");
    }

    private String shieldedGame() {
        return shieldDisplay == Display.DEFAULT_DISPLAY ? bottomPkg : topPkg;
    }

    private Display bottomDisplay() {
        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        for (Display d : dm.getDisplays()) {
            if (d.getDisplayId() != Display.DEFAULT_DISPLAY) return d;
        }
        return null;
    }

    private void showShield(int displayId) {
        if (shield != null) return;
        final boolean top = displayId == Display.DEFAULT_DISPLAY;
        Display d = ((DisplayManager) getSystemService(Context.DISPLAY_SERVICE)).getDisplay(displayId);
        if (d == null) return;
        try {
            Context ctx = createDisplayContext(d)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null);
            shieldWm = ctx.getSystemService(WindowManager.class);
            FrameLayout root = new FrameLayout(ctx);
            final TextView hint = new TextView(ctx);
            hint.setText("Controller locked to the " + (top ? "bottom" : "top")
                    + " screen while you play.\nHold here for 2 seconds to use this screen.");
            hint.setTextColor(Color.WHITE);
            hint.setTextSize(16);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, 0, 0, 10);
            final LinearLayout panel = new LinearLayout(ctx);
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setBackgroundColor(0xCC000000);
            panel.setPadding(40, 30, 40, 30);
            panel.setVisibility(View.GONE);
            // A fixed width: with a flexible one the text was measured before it wrapped, and its last line was cut off.
            LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(
                    (int) (430 * ctx.getResources().getDisplayMetrics().density), LinearLayout.LayoutParams.WRAP_CONTENT);
            panel.addView(hint, wide);
            root.addView(panel, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            final Runnable unlock = new Runnable() {
                @Override
                public void run() {
                    unlockedFor = shieldedGame();
                    Log.i(TAG, "screen unlocked by a long hold for " + unlockedFor);
                    hideShield();
                }
            };
            final Runnable hidePanel = new Runnable() {
                @Override
                public void run() {
                    panel.setVisibility(View.GONE);
                }
            };
            final Runnable keepPanel = new Runnable() {
                @Override
                public void run() {
                    handler.removeCallbacks(hidePanel);
                    handler.postDelayed(hidePanel, SLIDERS_SHOWN_MS);
                }
            };
            final VolumeSlider game = new VolumeSlider(ctx, "Game", top, keepPanel);
            final VolumeSlider video = new VolumeSlider(ctx, "Video", !top, keepPanel);
            panel.addView(game, wide);
            panel.addView(video, wide);
            root.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            // Asked at each touch: a video app can be opened while the layer stays up.
                            String under = top ? topPkg : bottomPkg;
                            boolean volumes = under != null && VIDEO_APPS.contains(under)
                                    && VolumeSlider.available(FocusGuardService.this);
                            for (VolumeSlider s : new VolumeSlider[]{game, video}) {
                                s.setVisibility(volumes ? View.VISIBLE : View.GONE);
                                s.refresh();
                            }
                            panel.setVisibility(View.VISIBLE);
                            handler.removeCallbacks(hidePanel);
                            handler.postDelayed(unlock, HOLD_TO_UNLOCK_MS);
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            handler.removeCallbacks(unlock);
                            handler.postDelayed(hidePanel, game.getVisibility() == View.VISIBLE ? SLIDERS_SHOWN_MS : 2500);
                            break;
                        default:
                            break;
                    }
                    return true;
                }
            });
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT);
            shieldWm.addView(root, lp);
            shield = root;
            shieldDisplay = displayId;
            Log.i(TAG, (top ? "top" : "bottom") + " screen covered while " + shieldedGame() + " plays");
        } catch (Exception e) {
            Log.e(TAG, "could not cover the bottom screen", e);
        }
    }

    private void hideShield() {
        if (shield == null) return;
        try {
            shieldWm.removeView(shield);
        } catch (Exception ignored) {
        }
        shield = null;
        shieldDisplay = -1;
        Log.i(TAG, "screen uncovered");
    }

    private boolean isGame(String pkg) {
        if (GAME_PACKAGES.contains(pkg)) return true;
        if (NOT_GAMES.contains(pkg) || pkg.startsWith("xyz.blacksheep.mjolnir")) return false;
        try {
            ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
            return ai.category == ApplicationInfo.CATEGORY_GAME
                    || (ai.flags & ApplicationInfo.FLAG_IS_GAME) != 0;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }
}
