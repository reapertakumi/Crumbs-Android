package io.github.reapertakumi.crumbs;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.ArrayAdapter;
import android.widget.Spinner;

import java.util.List;

/** Small UI helpers shared by the screens. */
final class Ui {
    private Ui() {}

    static String version(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    static boolean night(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Draw behind the status and navigation bars, then pad `top` by the status
     * bar and `bottom` by the navigation bar or the keyboard, whichever is taller.
     */
    @SuppressWarnings("deprecation")
    static void edgeToEdge(Activity a, View root, View top, View bottom) {
        Window w = a.getWindow();
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            View d = w.getDecorView();
            d.setSystemUiVisibility(d.getSystemUiVisibility()
                    | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
        final int t0 = top.getPaddingTop(), b0 = bottom.getPaddingBottom();
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            int t, b, l, r;
            if (Build.VERSION.SDK_INT >= 30) {
                Insets s = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                Insets ime = ins.getInsets(WindowInsets.Type.ime());
                t = s.top; l = s.left; r = s.right; b = Math.max(s.bottom, ime.bottom);
            } else {
                t = ins.getSystemWindowInsetTop(); l = ins.getSystemWindowInsetLeft();
                r = ins.getSystemWindowInsetRight(); b = ins.getSystemWindowInsetBottom();
            }
            top.setPadding(top.getPaddingLeft(), t0 + t, top.getPaddingRight(), top.getPaddingBottom());
            bottom.setPadding(bottom.getPaddingLeft(), bottom.getPaddingTop(), bottom.getPaddingRight(), b0 + b);
            root.setPadding(l, root.getPaddingTop(), r, root.getPaddingBottom());
            return Build.VERSION.SDK_INT >= 30 ? WindowInsets.CONSUMED : ins.consumeSystemWindowInsets();
        });
        bars(a, !night(a));
    }

    /** Dark status/navigation bar icons on light backgrounds and the other way round. */
    @SuppressWarnings("deprecation")
    static void bars(Activity a, boolean lightBackground) {
        Window w = a.getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = w.getInsetsController();
            if (c == null) return;
            int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            c.setSystemBarsAppearance(lightBackground ? mask : 0, mask);
        } else {
            View d = w.getDecorView();
            int f = d.getSystemUiVisibility();
            int mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            d.setSystemUiVisibility(lightBackground ? (f | mask) : (f & ~mask));
        }
    }

    static void fill(Spinner s, List<String> labels) {
        ArrayAdapter<String> ad = new ArrayAdapter<>(s.getContext(), R.layout.spinner_item, labels);
        ad.setDropDownViewResource(R.layout.spinner_drop);
        s.setAdapter(ad);
    }

    static String plural(int n, String one, String many) {
        return n + " " + (n == 1 ? one : many);
    }
}
