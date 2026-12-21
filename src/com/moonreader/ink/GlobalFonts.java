package com.moonreader.ink;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 全局功能：屏蔽系统字体（移植自 JDRead1 6.5 的「忽略系统字体」）。
 *
 * 与「链接 Hook / 墨水屏主题」不同，这个功能不属于某个 App 的主题：
 * 只要进程里存在 com.flyersoft.tools.A#getLocalFontfaces，就直接注册 hook，
 * 不受目标包名限制（静读天下原版 / 共存版 / 其它改包名版本都生效）。
 *
 * 字体来源（反编译 A.getLocalFontfaces 确认）：
 *   ① Resources.getTextArray(R.array.font_faces)  —— 内置字体名
 *   ② A.getAssetFonts()                          —— assets 里的字体
 *   ③ A.outerFontsFolder                         —— 用户指定字体目录（保留）
 *   ④ A.SYSTEM_FONT_PATH (/system/fonts)         —— 系统字体
 * 开关打开后：10.9 在 Y1() 结束后直接按用户目录重建静态字体列表 L（只留 ③，
 * 真实存在的 .ttf/.otf/.ttc）；10.8 旧类仍走「①② 返回空、④ 从结果剔除」。
 * 开关读取仍走「系统属性 > 内嵌面板 prefs > 模块设置页 prefs > 默认开启」。
 */
public final class GlobalFonts {

    private static final String TAG = "MoonReaderInk/Fonts";
    private static final String MODULE = "com.moonreader.ink";
    private static final String PROP = "persist.moonreader.ink.block_font";
    // 未混淆的 com.flyersoft.tools.A（早期 10.8）；两个目标包都先按类存在性探测。
    private static final String FONT_CLASS = "com.flyersoft.tools.A";
    // 10.9 把整个工具类混淆成 z2.l，字体来源方法也改名：
    //   Y1(String) 构建字体缓存（含 /system/fonts），Y2() 返回列表。
    // 不按包名预设版本：原版 / 共存版都走「先 A 后 z2.l」的探测，谁存在用谁。
    // 类名按实测样本写死；未来版本再变就静默跳过本功能，不影响主题。
    private static final String FONT_CLASS_109 = "z2.l";
    private static volatile boolean sInstalled = false;

    private GlobalFonts() {}

    /** 对所有包调用；内部自行判断类是否存在与开关状态。 */
    static void tryInstall(ClassLoader cl, String pkg) {
        if (cl == null || !enabled(pkg)) return;
        try {
            Class<?> fontClass = Class.forName(FONT_CLASS, false, cl);
            FontHooks.install(cl, fontClass);
            if (!sInstalled) {
                sInstalled = true;
                XposedBridge.log(TAG + ": installed for " + pkg + " (10.8)");
            }
            return;
        } catch (ClassNotFoundException ignored) {
            // 10.9 混淆后类名变了，试新名字
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": install failed for " + pkg + ": " + t);
            return;
        }
        try {
            Class<?> fontClass = Class.forName(FONT_CLASS_109, false, cl);
            FontHooks109.install(cl, fontClass);
            if (!sInstalled) {
                sInstalled = true;
                XposedBridge.log(TAG + ": installed for " + pkg + " (10.9)");
            }
        } catch (ClassNotFoundException ignored) {
            // 绝大多数 App 没有这些类，正常跳过
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": install 10.9 failed for " + pkg + ": " + t);
        }
    }

    private static boolean enabled(String pkg) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            String v = (String) sp.getMethod("get", String.class, String.class)
                    .invoke(null, PROP, "");
            if ("0".equals(v)) return false;
            if ("1".equals(v)) return true;
        } catch (Throwable ignored) {}
        try {
            XSharedPreferences inApp = new XSharedPreferences(
                    pkg, SettingsUi.IN_APP_PREFS);
            inApp.reload();
            if (inApp.getBoolean(SettingsUi.KEY_INIT, false)) {
                return inApp.getBoolean(SettingsUi.KEY_BLOCK_FONT, true);
            }
        } catch (Throwable ignored) {}
        try {
            XSharedPreferences prefs = new XSharedPreferences(MODULE, SettingsUi.PREFS);
            prefs.reload();
            return prefs.getBoolean(SettingsUi.KEY_BLOCK_FONT, true);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": prefs 不可读，按默认开启: " + t);
            return true;
        }
    }

    /**
     * 10.9（z2.l）字体列表构建路径：
     *   Y1(String) → 依次塞入 ① getTextArray(array/font_faces) ② assets/fonts
     *               ③ /system/fonts ④ 用户指定目录，结果放在静态字段 L。
     * 注意：App 的 Y1 只有 pb=true 才会把用户目录加进 L；pb=false 时 L 全是
     * 内置/assets/系统字体。所以不能从 L 里筛用户字体（交集会是空），
     * 正确做法是 Y1 之后清空 L，只装入入参目录里真实存在的字体文件名（排序）。
     * getTextArray 仍返回空数组（隐藏内置字体名，兜底其它读取 font_faces 的地方）。
     */
    private static final class FontHooks109 {
        static void install(ClassLoader cl, Class<?> fontClass) {
            final int fontFacesId = fontFacesIdByResources(cl);
            if (fontFacesId != 0) {
                XposedHelpers.findAndHookMethod("android.content.res.Resources", cl,
                        "getTextArray", int.class, new XC_MethodHook() {
                            @Override protected void afterHookedMethod(MethodHookParam p) {
                                try {
                                    if (p.args[0] instanceof Integer
                                            && (Integer) p.args[0] == fontFacesId) {
                                        p.setResult(new CharSequence[0]);
                                    }
                                } catch (Throwable ignored) {}
                            }
                        });
            }
            XposedHelpers.findAndHookMethod(FONT_CLASS_109, cl, "Y1", String.class,
                    new XC_MethodHook() {
                        @SuppressWarnings("unchecked")
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                java.lang.reflect.Field f = fontClass.getField("L");
                                f.setAccessible(true);
                                Object raw = f.get(null);
                                if (!(raw instanceof List)) return;
                                List<String> list = (List<String>) raw;
                                // 字体选择页的数据源就是静态字段 L，Y1 负责重建它。
                                // 需求：屏蔽系统字体 + App 自带字体，只保留用户指定目录里的字体。
                                // 关键点：pb=false 时 App 的 Y1 压根不把用户目录字体加进 L，
                                // 所以「从 L 里筛用户字体」会得到空列表。正确做法是重建 L：
                                // 直接清空，只装入用户目录里真实存在的字体文件名（排序后）。
                                // 这样无论内置字体名数组 / assets 字体 / /system/fonts 是否被 App
                                // 加进 L，最终都只剩用户目录字体。
                                // 就地改同一个 ArrayList（App 的 ArrayAdapter 可能持有该引用），
                                // 先在外部分配/排序完再替换内容，缩短空列表窗口。
                                List<String> sorted = new ArrayList<String>(
                                        userFontNames(p.args[0]));
                                Collections.sort(sorted);
                                int before = list.size();
                                list.clear();
                                list.addAll(sorted);
                                XposedBridge.log(TAG + ": rebuilt L=" + list.size()
                                        + " fonts (was " + before + ", only user dir "
                                        + String.valueOf(p.args[0]) + ")");
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + ": Y1 filter failed: " + t);
                            }
                        }
                    });
        }

        private static int fontFacesIdByResources(ClassLoader cl) {
            try {
                Class<?> res = Class.forName("android.content.res.Resources", false, cl);
                Object app = res.getMethod("getSystem").invoke(null);
                Object id = app.getClass().getMethod("getIdentifier",
                        String.class, String.class, String.class)
                        .invoke(app, "font_faces", "array", "com.flyersoft.moonreaderp");
                return id instanceof Integer ? (Integer) id : 0;
            } catch (Throwable t) {
                return 0x7f03000f; // 实测 10.9 的资源 id
            }
        }

        /** 用户指定字体目录里真实存在的字体文件名（唯一保留的来源）。 */
        private static Set<String> userFontNames(Object dirArg) {
            Set<String> names = new HashSet<String>();
            String dir = dirArg instanceof String ? (String) dirArg : null;
            if (dir == null || dir.length() == 0) return names;
            try {
                File[] files = new File(dir).listFiles();
                if (files != null) {
                    for (File file : files) {
                        if (!file.isFile()) continue;
                        String n = file.getName().toLowerCase();
                        if (n.endsWith(".ttf") || n.endsWith(".otf") || n.endsWith(".ttc")) {
                            names.add(file.getName());
                        }
                    }
                }
            } catch (Throwable ignored) {}
            return names;
        }
    }

    private static final class FontHooks {
        static void install(final ClassLoader cl, Class<?> fontClass) {
            // ① 内置字体名数组返回空
            final int fontFacesId = fontFacesArrayId(cl);
            if (fontFacesId != 0) {
                XposedHelpers.findAndHookMethod("android.content.res.Resources", cl,
                        "getTextArray", int.class, new XC_MethodHook() {
                            @Override protected void afterHookedMethod(MethodHookParam p) {
                                try {
                                    if (p.args[0] instanceof Integer
                                            && (Integer) p.args[0] == fontFacesId) {
                                        p.setResult(new CharSequence[0]);
                                    }
                                } catch (Throwable ignored) {}
                            }
                        });
            }
            // ② assets 字体返回空
            try {
                XposedHelpers.findAndHookMethod(FONT_CLASS, cl, "getAssetFonts",
                        new XC_MethodHook() {
                            @Override protected void beforeHookedMethod(MethodHookParam p) {
                                p.setResult(new ArrayList<String>());
                            }
                        });
            } catch (Throwable ignored) {}

            // ④ 最终结果里剔除 /system/fonts 的文件名
            XposedHelpers.findAndHookMethod(FONT_CLASS, cl, "getLocalFontfaces",
                    String.class, new XC_MethodHook() {
                        @Override protected void afterHookedMethod(MethodHookParam p) {
                            try {
                                Object r = p.getResult();
                                if (!(r instanceof List)) return;
                                List<?> list = (List<?>) r;
                                Set<String> system = systemFontNames(fontClass);
                                list.removeAll(system);
                                XposedBridge.log(TAG + ": filtered " + list.size()
                                        + " fonts (removed " + system.size() + " system fonts)");
                            } catch (Throwable ignored) {}
                        }
                    });
        }

        private static int fontFacesArrayId(ClassLoader cl) {
            try {
                Class<?> r = Class.forName("com.flyersoft.moonreaderp.R$array", false, cl);
                Object v = r.getField("font_faces").get(null);
                return v instanceof Integer ? (Integer) v : 0;
            } catch (Throwable ignored) {
                return 0;
            }
        }

        private static Set<String> systemFontNames(Class<?> fontClass) {
            Set<String> names = new HashSet<String>();
            try {
                java.lang.reflect.Field f = fontClass.getField("SYSTEM_FONT_PATH");
                f.setAccessible(true);
                String path = (String) f.get(null);
                File dir = new File(path == null ? "/system/fonts" : path);
                File[] files = dir.listFiles();
                if (files != null) {
                    for (File file : files) {
                        if (file.isFile()) names.add(file.getName());
                    }
                }
            } catch (Throwable ignored) {}
            return names;
        }
    }
}
