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
import android.widget.TextView;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Keeps the controller on the top screen while a game is played there.
 *
 * Android moves the controller to whichever screen was last touched, but only when the touched
 * window can take keyboard focus. While a game or emulator is in front on the top screen (and the
 * bottom screen shows ES-DE Companion, a launcher or another non-game), this lays an invisible,
 * never-focusable layer over the bottom screen, so a stray touch there cannot steal the controller.
 * Holding the bottom screen for 2 seconds lifts the layer until the next game. Emulators that use the
 * bottom screen themselves (DS, 3DS, Wii U) never get the layer. Turn the service off in
 * Settings > Accessibility to stop it.
 *
 * (Driving AYN's own Focus Mode setting from here was tried first: switching it on around a game's
 * launch left RetroArch deaf to the controller, so this does not touch that setting.)
 */
public class FocusGuardService extends AccessibilityService {
    private static final String TAG = "ThorFocusGuard";
    private static final long HOLD_TO_UNLOCK_MS = 2000;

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

    /** Things that pop up over an app without replacing it. */
    private static final Set<String> OVERLAYS = new HashSet<>(Arrays.asList(
            "com.android.systemui", "com.odin.gameassistant", "com.odin.dualscreen.assistant",
            "android", "local.thor.focusguard"));

    private final Handler handler = new Handler(Looper.getMainLooper());
    private String topPkg;
    private String bottomPkg;
    private String unlockedFor; // game the shield was lifted for by a long hold
    private View shield;
    private WindowManager shieldWm;

    @Override
    protected void onServiceConnected() {
        Log.i(TAG, "connected");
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
                if (!pkg.equals(unlockedFor)) unlockedFor = null;
            }
        } else if (!pkg.equals(bottomPkg)) {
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
        hideShield();
        super.onDestroy();
    }

    private void refresh() {
        boolean want = topPkg != null && isGame(topPkg)
                && !USES_BOTTOM_SCREEN.contains(topPkg)
                && (bottomPkg == null || !isGame(bottomPkg))
                && !topPkg.equals(unlockedFor);
        if (want) showShield(); else hideShield();
    }

    private Display bottomDisplay() {
        DisplayManager dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        for (Display d : dm.getDisplays()) {
            if (d.getDisplayId() != Display.DEFAULT_DISPLAY) return d;
        }
        return null;
    }

    private void showShield() {
        if (shield != null) return;
        Display d = bottomDisplay();
        if (d == null) return;
        try {
            Context ctx = createDisplayContext(d)
                    .createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null);
            shieldWm = ctx.getSystemService(WindowManager.class);
            FrameLayout root = new FrameLayout(ctx);
            final TextView hint = new TextView(ctx);
            hint.setText("Controller locked to the top screen while you play.\nHold here for 2 seconds to use this screen.");
            hint.setTextColor(Color.WHITE);
            hint.setTextSize(16);
            hint.setGravity(Gravity.CENTER);
            hint.setBackgroundColor(0xAA000000);
            hint.setPadding(40, 30, 40, 30);
            hint.setVisibility(View.GONE);
            root.addView(hint, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            final Runnable unlock = new Runnable() {
                @Override
                public void run() {
                    Log.i(TAG, "bottom screen unlocked by a long hold for " + topPkg);
                    unlockedFor = topPkg;
                    hideShield();
                }
            };
            final Runnable hideHint = new Runnable() {
                @Override
                public void run() {
                    hint.setVisibility(View.GONE);
                }
            };
            root.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            hint.setVisibility(View.VISIBLE);
                            handler.removeCallbacks(hideHint);
                            handler.postDelayed(unlock, HOLD_TO_UNLOCK_MS);
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            handler.removeCallbacks(unlock);
                            handler.postDelayed(hideHint, 2500);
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
            Log.i(TAG, "bottom screen covered while " + topPkg + " plays");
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
        Log.i(TAG, "bottom screen uncovered");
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
