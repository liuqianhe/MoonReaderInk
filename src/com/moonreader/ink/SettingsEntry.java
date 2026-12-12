package com.moonreader.ink;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Resources;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * 「模块设置」入口按钮：在目标 App 的「选项」页底部常驻一个按钮，点开模块设置面板。
 *
 * 关键：这个入口**不受任何功能开关控制**（总开关 / 主题 / 链接 / 字体都不管），
 * 由 Hook.handleLoadPackage 在总开关判断之前安装。否则会出现「自杀式开关」——
 * LSPatch 内置版没有独立模块 APK、也没有框架管理器的模块设置入口，这个按钮是
 * 唯一的入口；一旦关掉主题或总开关，EInkTheme 不再 install / handleLoadPackage
 * 直接 return，按钮消失，用户就再也进不去把开关开回来了。
 *
 * 按钮固定画成白底黑字黑描边（与主题态一致），即使墨水屏主题关闭时也保持可见可点。
 */
public final class SettingsEntry {

    private static final String TAG = "MoonReaderInk";
    private static final String ENTRY_TAG = "moonreaderink_settings_entry";
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BLACK = 0xFF000000;

    // id/pvTopLine：选项页内容容器，入口挂在它末尾。按资源名动态解析，兼容 10.8 / 10.9。
    private static volatile int sSettingsRoot = 0x7f0904e7;
    private static volatile boolean sIdsResolved = false;
    private static volatile long sLastScan = 0;

    private SettingsEntry() {}

    /**
     * 无条件安装（在总开关判断之前调用）。只做两件事：解析 id、hook View 附着扫描。
     */
    public static void install(final XC_LoadPackage.LoadPackageParam lpparam, final String pkg) {
        final ClassLoader cl = lpparam.classLoader;
        try {
            XposedHelpers.findAndHookMethod("android.view.View", cl,
                    "onAttachedToWindow", new XC_MethodHook() {
                        @Override protected void afterHookedMethod(final MethodHookParam p) {
                            try {
                                long now = System.currentTimeMillis();
                                if (now - sLastScan < 250) return;
                                final View v = (View) p.thisObject;
                                final Resources res = v.getResources();
                                if (res == null) return;
                                if (!sIdsResolved) {
                                    int id = res.getIdentifier("pvTopLine", "id", pkg);
                                    if (id != 0) sSettingsRoot = id;
                                    sIdsResolved = true;
                                }
                                boolean isRoot = v.getId() == sSettingsRoot
                                        && v instanceof ViewGroup;
                                if (!isRoot) return;
                                sLastScan = now;
                                v.post(new Runnable() {
                                    @Override public void run() {
                                        addEntry((ViewGroup) v);
                                    }
                                });
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + ": entry scan skipped: " + t);
                            }
                        }
                    });
            XposedBridge.log(TAG + ": settings entry installed (" + pkg + ")");
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": settings entry install failed: " + t);
        }
    }

    private static boolean hasEntry(ViewGroup root) {
        for (int i = 0; i < root.getChildCount(); i++) {
            if (ENTRY_TAG.equals(root.getChildAt(i).getTag())) return true;
        }
        return false;
    }

    private static void addEntry(final ViewGroup root) {
        if (hasEntry(root)) return;
        root.post(new Runnable() {
            @Override public void run() {
                try {
                    if (hasEntry(root)) return;
                    Resources res = root.getResources();
                    TextView entry = new TextView(root.getContext());
                    entry.setTag(ENTRY_TAG);
                    entry.setText("墨水屏模式 · 模块设置");
                    entry.setTextColor(BLACK);
                    entry.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                    entry.setGravity(Gravity.CENTER);
                    int pad = dp(res, 16);
                    entry.setPadding(pad, dp(res, 18), pad, dp(res, 18));
                    GradientDrawable g = new GradientDrawable();
                    g.setCornerRadius(dp(res, 22));
                    g.setColor(WHITE);
                    g.setStroke(2, BLACK);
                    entry.setBackground(g);
                    entry.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            openSettings(v.getContext());
                        }
                    });
                    ViewGroup.LayoutParams lp;
                    if (root instanceof LinearLayout) {
                        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                        int m = dp(res, 22);
                        llp.setMargins(m, dp(res, 12), m, dp(res, 32));
                        lp = llp;
                    } else {
                        lp = new ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT);
                    }
                    root.addView(entry, lp);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + ": 设置入口添加失败: " + t);
                }
            }
        });
    }

    /**
     * 一律弹内嵌面板，不再拉起独立模块 APK 的 SettingsActivity。
     *
     * 原因：LSPatch 内置版即使设备上也装了独立模块 APK，那个 APK 往往并未在框架里
     * 启用；点入口若拉起它，开关写进的是「独立模块」的 prefs，而内置 Hook 读的是
     * 目标 App 自己的 prefs（IN_APP_PREFS），两边的设置传导不过来，只能靠卸载独立
     * 模块规避。内嵌面板直接写目标 App prefs，Hook 必定读得到，内置 / 外挂都通用。
     */
    private static void openSettings(Context ctx) {
        try {
            SharedPreferences prefs = ctx.getSharedPreferences(
                    SettingsUi.IN_APP_PREFS, Context.MODE_PRIVATE);
            View panel = SettingsUi.build(ctx, prefs, true);
            GradientDrawable frame = new GradientDrawable();
            frame.setColor(WHITE);
            frame.setStroke(3, BLACK);
            panel.setBackground(frame);
            AlertDialog d = new AlertDialog.Builder(ctx)
                    .setView(panel)
                    .setPositiveButton("关闭", null)
                    .create();
            if (d.getWindow() != null) {
                d.getWindow().setBackgroundDrawable(new ColorDrawable(WHITE));
                d.getWindow().setDimAmount(0f);
            }
            d.show();
            try {
                TextView btn = d.getButton(AlertDialog.BUTTON_POSITIVE);
                if (btn != null) btn.setTextColor(BLACK);
            } catch (Throwable ignored) {}
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": 内嵌设置面板失败: " + t);
            try {
                Toast.makeText(ctx, "模块设置不可用：请安装模块 APK 或用框架管理器进入",
                        Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {}
        }
    }

    private static int dp(Resources res, float sp) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
                sp, res.getDisplayMetrics()));
    }
}
