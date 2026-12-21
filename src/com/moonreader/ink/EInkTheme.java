package com.moonreader.ink;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Window;
import android.view.WindowManager;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Checkable;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * 「墨水屏主题」：消掉彩色，落到「大部分背景纯白、主要按钮 / 书名黑字、边缘纯黑」，
 * 参考开源阅读标准版 com.legado.app.release 的 E-Ink 主题（不用 max 分支的灰度滤镜）。
 *
 * 踩过的坑（勿再犯）：
 * ① 白底上漏染一个白图标就「看不见」：所有非封面 ImageView、TextView compound
 *    drawables、动态 setImageDrawable / setImageResource 都要补染黑。
 * ② 蓝底白字徽标（EPUB 默认封面）必须**原地改像素**，绝不 setResult 换 Bitmap：
 *    Fresco 用 inBitmap 复用，替换对象会让整块图标不显示。
 * ③ 悬浮按钮不是 FloatingActionButton：是 fabLay / fabBottom / fabIcon 三个 id。
 *    圆和图标必须画在**同一个 Drawable** 里（fabIcon 的 144x144 bounds），
 *    否则两个 View 尺寸不同，圆圈和前景永远对不上。
 * ④ Dialog 是独立 Window，Activity 的 decor 遍历不到：必须 hook Dialog.show()，
 *    否则筛选弹窗里的 RadioButton / MaterialButton 一个都改不到。
 * ⑤ 状态栏改白后必须持续补 SYSTEM_UI_FLAG_LIGHT_STATUS_BAR，否则白色图标看不见。
 */
public final class EInkTheme {

    private static final String TAG = "MoonReaderInk/Theme";
    private static final int WHITE = 0xFFFFFFFF;
    private static final int BLACK = 0xFF000000;

    // 原版与共存版（Apktool M 只改 manifest 包名 / 名称）的资源 id 已静态核对一致。
    // 仍按资源名解析一次作为兜底：以后若用完整反编译重打包导致 id 重排也能自动适配；
    // 解析失败则保留下面的默认值。
    private static volatile int FAB_LAY = 0x7f09023c;
    private static volatile int FAB_BOTTOM = 0x7f090239;
    private static volatile int FAB_ICON = 0x7f09023b;
    // 面包屑小三角：R.drawable.arrow2 -> ActivityMain.dFolderArrow
    private static volatile int ARROW2 = 0x7f08009b;
    // 文件夹列表橙底白文件夹图标与系统复选框资源：只解析一次 id，避免每次
    // getDrawable 都做 getResourceEntryName 查询。
    private static volatile int FOLDER_ICON = 0x7f0801cb;
    private static volatile int CB_CHECK_ANIM = 0x7f080031;
    private static volatile int CB_CHECK = 0x7f080030;
    // 多选（ActionMode）顶栏：原生是黑底白图标，主题把图标染黑后会「全黑看不见」。
    // 10.8 = 0x7f090660，10.9 = 0x7f09066c，按资源名动态解析。
    private static volatile int TOPBAR = 0x7f090660;
    // 文件列表「行」容器 id/fileLayout：10.8 = 0x7f09024c，10.9 = 0x7f09024d。
    // 原生自带浅灰圆角边框 + 选中态高亮；主题不能碰它的 background，
    // 否则通用加框会变成粗黑框、clearStroke 又会把选中高亮一起抹掉。
    private static volatile int FILE_ROW_LAYOUT = 0x7f09024c;
    // 文件列表行右侧的三点按钮 id/overflow1：10.8 = 0x7f09040c，10.9 = 0x7f090413。
    // file_row.xml 里它是 fileLayout 的直接子 ImageView，背景 ?selectableItemBackground-
    // Borderless 原生无框。列表项 inflate 时 setBackground 早于 attach，父链拿不到
    // mlocalList 容器，只能按 id 即时清描边（与阅读工具栏同样的时序兜底）。
    private static volatile int FILE_OVERFLOW = 0x7f090413;
    // 多选栏：mSelectBar（复制/移动/全选）与 mPasteBar（粘贴/新建/取消）。
    // 原生是一个整体圆角条，主题给容器和每个按钮都描了黑边 -> 多层方框 + 残缺。
    private static volatile int MSELECT_BAR = 0x7f090358;
    private static volatile int MPASTE_BAR = 0x7f090356;
    // id/horizontalScrollView1：面包屑所在的固定容器，分割线只画在它底部
    private static volatile int FOLDERS_SCROLL = 0x7f0902c6;
    // id/drawerBottom：侧边抽屉底部那排按钮（设置选项 / 软件说明 / 晚上模式 / 退出）
    private static volatile int DRAWER_BOTTOM = 0x7f09020e;
    // 这排按钮的文字用 ColorStateList 上色，App 会把扫描时改的黑字覆盖回灰色，
    // 所以还要在 setTextColor 的 hook 里按 id 强制黑色。
    private static volatile int DRAWER_OPT_TV = 0x7f090402;
    private static volatile int DRAWER_ABOUT_TV = 0x7f090038;
    private static volatile int DRAWER_DAY_TV = 0x7f0901cd;
    private static volatile int DRAWER_EXIT_TV = 0x7f090232;
    // id/fileName：书架网格与文件列表里的书名。App 默认 #424242 深灰，
    // 在墨水屏上偏淡，统一压到纯黑（fileDate 的 #9e9e9e 日期保持不动）。
    private static volatile int BOOK_NAME_TV = 0x7f09024d;
    // id/myBookName：书架网格（全部书籍）里的书名，App 默认 #616161 中灰
    private static volatile int SHELF_NAME_TV = 0x7f0903bd;
    // id/languageLay + id/pmLanguage：选项页底部「界面语言」下拉，原样式是 64dp 高、
    // match_parent 宽的 holo 大框，比其它按钮明显大一截，扫描时单独收窄。
    private static volatile int LANGUAGE_LAY = 0x7f090328;
    private static volatile int PM_LANGUAGE = 0x7f09046b;
    // 可视选项「透明度」「字体粗细」：原生是 160dp 宽的大按钮，被通用逻辑套大框；
    // 参照片 languageLay 做法缩成贴合文字的小胶囊（白底细黑边），不是完全去框。
    private static volatile int VIS_TRANSPARENCY = 0x7f090676; // id/transparency
    private static volatile int VIS_FONT_WEIGHT = 0x7f09071a;  // id/weightTv
    // 阅读设置页里原生 ?selectableItemBackground(Borderless) 的按钮/跳转项：
    // PrefMiscFillButton 系列、重置小按钮、「显示小型阅读状态栏」提示、硬件键码 +
    // 这些不该有框，被通用逻辑套了药丸框。id 取自 10.9 public.xml。
    private static final int[] PREF_NO_OUTLINE_IDS = {
            // 注：transparency / weightTv 不走去框，改走 shrinkVisualPill 缩成小胶囊。
            0x7f090389, 0x7f090388, 0x7f09038a, 0x7f0903e0, // misc_statusbar_tip / misc_fling_tip / misc_vscroll_tip / nineGrid
            0x7f090325, 0x7f090326, // keycodeB / keycodeB2(+)
            0x7f0900a2, 0x7f090247, 0x7f0903c8, 0x7f090344, // autoScrollB/fb2Tv/nameReplace/linkTv
            0x7f0903ea, 0x7f0901d2, 0x7f0901eb, 0x7f0900e2, 0x7f0902e2, // noteTv/debugTv/dictTv/bottomBarTv/imageTv
            0x7f0902a3, 0x7f090419, // gdriveTip / pageTip(显示页码而非阅读百分比)
            0x7f0904e4, 0x7f0904eb, // pvLoadFromTheme / pvSaveToTheme
            0x7f090438, 0x7f09049e, // pcReset / pmSpeakMore
            0x7f0904e6, 0x7f0904e7, 0x7f0904e8, 0x7f0904e9, 0x7f0904ea  // pvReset*
    };
    // 阅读工具栏：上一章 / 进度条 / 百分比 / 下一章
    private static volatile int PRIOR_B2 = 0x7f0904b7;
    private static volatile int NEXT_B2 = 0x7f0903d3;
    private static volatile int TXT_SEEK = 0x7f09069a;
    private static volatile int TXT_PERCENT = 0x7f09069f;
    // 书架封面右下角的圆形进度（ProgressGaugeTV，id/gauge）：原生画深灰半透明圆底 +
    // 白字百分比，叠在真实封面上。白字必须保留——改黑会和深灰底糊在一起看不清。
    // 约定不动真实封面，这个圆圈也保持原生配色即可。
    private static volatile int GAUGE = 0x7f09029f;
    // 主页「阅读统计」三张卡片共用 id/card1（RecyclerView 复用），原生深灰底深字
    private static volatile int STAT_CARD = 0x7f090144;
    // 主页分区行（main_dash_item）：more2=右侧箭头、iv=齿轮、more/calendar=文字按钮，
    // 原生 background 是 @null / 透明 selector，不该有框；模块通用描边给它们套了圈。
    // id/iv 是通用名不能直接用，改用「含 more2 子项的容器」做结构识别。
    private static volatile int DASH_MORE2 = 0x7f0903a0;
    // 最近阅读列表（大图模式）作者/文件类型标签：原生 ?selectableItemBackground 无框
    private static volatile int MY_BOOK_AUTHOR = 0x7f0903c1;
    // 10.9 阅读页顶/底工具栏按钮与抽屉上部菜单。
    // 这些按钮 background 是系统 selector，bgDrawable 会给它套一圈黑框；
    // 10.8 没命中这些 id 所以无框，10.9 id 重排后被扫到才冒出「多余方框」。
    // 只对这些专用 id 清描边，保留白底与图标，其它页面按钮样式不动。
    // 注意 id/sv 是通用 id（30+ 布局复用），绝不能用它做容器判断，否则误伤设置页。
    private static volatile int READ_BTN_ROW = 0x7f090124;     // id/buttonsLay：底部六按钮行（专用）
    private static volatile int DRAWER_BTN_LAY = 0x7f09011d;   // id/buttonLay：抽屉上部五个菜单项容器
    private static volatile int DRAWER_BTN0 = 0x7f090117;      // id/button0~button4
    private static volatile int DRAWER_BTN4 = 0x7f09011b;
    // 顶部工具栏：返回 / 标题 / 笔 / 切换 / 更多；底部进度条行另含 nav_return
    private static final int[] TOOL_NO_OUTLINE_IDS = {
            0x7f09069f, 0x7f0906ad, 0x7f09044c, 0x7f090178, 0x7f090382, // txtBackLay/txtTitle/pdfPen/chromeSwitch/menuB
            0x7f0904be, 0x7f0903da, 0x7f0906a6, 0x7f0906ab, 0x7f0903cc, // priorB2/nextB2/txtSeekBar01/txtTextViewPercent/nav_return
            0x7f090393, 0x7f09038c  // mmMenu / mmB1：本地文件页顶部「更多 / 漏斗」按钮
    };
    // 10.9「本地文件」页无框容器：这些容器里的卡片 / 搜索 / 面包屑 / 星标按钮
    // 原生背景是透明或 selectableItemBackground，本不该有边框；bgDrawable 的通用
    // 加框逻辑会给它们套圈。按容器统一去框，比逐个 id 打补丁更能覆盖 10.9 新增控件。
    // 用容器级而非控件级，避免新按钮加进来又冒出新框（用户要求「避免类似情况」）。
    private static final int[] FILE_NO_OUTLINE_CONTAINERS = {
            0x7f09038b, // id/mlocalList：本地文件列表（书籍行 / 文件夹行 / 收藏星标）
            0x7f09025a, // id/filterLay：顶部搜索 + 漏斗 + 更多
            0x7f0902cb  // id/horizontalScrollView1：路径面包屑横条
    };
    // 文件列表日期 / 大小 / 类型（同一行 TextView，默认 #9e9e9e）
    private static volatile int FILE_DATE_TV = 0x7f090249;
    // 阅读页「目录」弹窗底部工具条：原生白底黑描边圆角大框，包住左侧筛选、
    // 章节名、搜索、右侧设置四个图标，和上面的目录行重叠。整体去掉背景。
    private static volatile int CATALOG_BOTTOM_TOOLBAR = 0x7f0900e6; // id/bottomToolbar
    // 阅读页长按文字弹出的标注条（HighlightLay）：App 自绘深灰底 + 白字/白图标，
    // 主题把文字/图标压黑后成了黑底黑字。按用户要求改成白底黑描边，文字纯黑；
    // 色块继续走 isColorSwatch 豁免，两个 DotImageView 选择柄保持原生纯黑。
    private static volatile int HIGHLIGHT_BAR = 0x7f090017;   // id/HighlightBar
    private static volatile int HIGHLIGHT_BAR2 = 0x7f090018;  // id/HighlightBar2
    private static volatile int HIGHLIGHT_HB0 = 0x7f0902b4;   // id/hb0
    private static volatile int HIGHLIGHT_HB1 = 0x7f0902b5;   // id/hb1
    private static volatile int HIGHLIGHT_HB2 = 0x7f0902b6;   // id/hb2
    private static volatile int HIGHLIGHT_HB3 = 0x7f0902b7;   // id/hb3
    private static volatile int HIGHLIGHT_SHARE = 0x7f0905a2; // id/shareTv
    // 阅读页选中文字范围的两个角标：原生 src 是 text_select_handle_middle 蓝色水滴，
    // 主题现在把它染成实心黑；按用户要求改成空心（仅黑色描边）。
    private static volatile int SELECT_HANDLE1 = 0x7f0901f8; // id/dot1
    private static volatile int SELECT_HANDLE2 = 0x7f0901f9; // id/dot2
    // PDF 设置选项「视图」卡片顶部三个预览框（pref_pdf.xml）：示意图 ImageView 没有 id，
    // 旁边的点击/选中层是 id/flip0~flip2。预览框所在 FrameLayout 必然包含其一，
    // 以此识别整组示意图（含 flip 自身），不做通用 SRC_IN 染色。
    private static volatile int FLIP0 = 0x7f09026d;
    private static volatile int FLIP1 = 0x7f09026e;
    private static volatile int FLIP2 = 0x7f09026f;
    // 标注条顶部样式图标所在的 ColorTemplate：图标位图与灰色线条要压成纯黑，
    // 但选中态的淡灰/淡蓝底色必须保留。
    private static volatile int sColorTemplateDrawDepth = 0;
    private static final java.util.WeakHashMap<android.graphics.Bitmap, Boolean>
            sTintedStyleIcons = new java.util.WeakHashMap<android.graphics.Bitmap, Boolean>();
    private static final Paint sIconBlackPaint = new Paint(
            Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    static {
        sIconBlackPaint.setColorFilter(new android.graphics.PorterDuffColorFilter(
                BLACK, android.graphics.PorterDuff.Mode.SRC_IN));
    }
    // 颜色选择器：预制色块与预览，必须保留原色（FFFFFF 不能被改成黑色）
    private static final int[] COLOR_SWATCH_IDS = {
            0x7f09012d, 0x7f090131, 0x7f090133,
            0x7f090134, 0x7f090135, 0x7f090136,
            0x7f090137, 0x7f090138, 0x7f090139,
            0x7f0904b1, 0x7f09018c, 0x7f0904d7,
            0x7f0904ce, 0x7f0904cf, 0x7f0906d1
    };
    // 高亮设置弹窗（highlight_pop.xml）里的功能色块：App 用 setBackgroundColor 动态设
    // 当前高亮色（彩色）。按用户要求还原原生：保留这些彩色、不加黑白框。
    // color1~color4 = 0x7f09018d~190（四个样式预览框），View2~View4 = 0x7f090030~032。
    private static final int[] HL_PRESET_IDS = {
            0x7f09018d, 0x7f09018e, 0x7f09018f, 0x7f090190,
            0x7f090030, 0x7f090031, 0x7f090032
    };
    // 抽屉底部四个按钮外面已经有整排的方框，按钮自身不要再描边。
    // 用负数当 SparseArray key，避免和 App 自己用资源 id 当 key 的 tag 冲突。
    private static final int TAG_KEY_NO_OUTLINE = -0x4d52524b;
    private static final int TAG_KEY_LANG_SHRUNK = -0x4d52524c;
    private static final int TAG_KEY_VIS_PILL = -0x4d52524e;
    private static final int TAG_KEY_CAT_TOOLBAR = -0x4d52524f;
    // 「文件夹快速访问列表」弹窗底部两个按钮：纯白底标记，防通用加框/染色逻辑覆盖。
    // 这版 App 的 AlertDialog 按钮没有用 android.R.id.button1/3，按文本 [+]/确定 识别。
    private static final int TAG_KEY_WHITE_BTN = -0x4d52524d;

    private static volatile long sLastScan = 0L;
    private static volatile String sTargetPkg = "com.flyersoft.moonreaderp";
    private static volatile boolean sIdsResolved = false;
    private static volatile boolean sDrawerLogged = false;

    private EInkTheme() {}

    static void install(ClassLoader cl, String targetPkg) {
        install(cl, targetPkg, false);
    }

    static void install(ClassLoader cl, String targetPkg, boolean titleBlack) {
        // 模块代码按进程加载：每个目标 App 进程各有自己的一份静态字段。
        sTargetPkg = targetPkg;
        sIdsResolved = false;
        // Android 12+ AppCompat 会给 ImageView 补 setTintBlendMode；我们的自绘 Drawable
        // 必须拒收，否则白底黑描边徽标被整块染色。setTintBlendMode 是 API 29 方法，
        // 不能在 Drawable 子类里直接 override（BlendMode 类型在 Android 8 不存在会崩）。
        // 这里动态 hook：反射取 BlendMode.class（API<29 取不到就跳过），命中我们自己的
        // Drawable 时吞掉调用；API 26/28 上 Drawable 没这个方法，hook 找不到会自动跳过。
        hookTintBlendMode(cl);
        // 「按年统计」弹窗柱状图红#FF0000 在墨水屏上偏灰，压成纯黑（仅该弹窗存活期间）。
        hookYearStatsChart(cl);
        // 阅读页章节标题强制纯黑（独立开关）：书籍内置 CSS 彩色标题在墨水屏上偏灰。
        if (titleBlack) hookChapterTitle(cl);
        // ---- 1. 资源取色
        XC_MethodHook colorHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    int c = (Integer) p.getResult();
                    if (isChromatic(c)) p.setResult(WHITE);
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.content.res.Resources", "getColor", int.class, colorHook);
        tryHook(cl, "android.content.res.Resources", "getColor",
                int.class, Resources.Theme.class, colorHook);

        XC_MethodHook cslHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    ColorStateList l = (ColorStateList) p.getResult();
                    if (l != null && isChromatic(l.getDefaultColor())) {
                        p.setResult(ColorStateList.valueOf(WHITE));
                    }
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.content.res.Resources", "getColorStateList", int.class, cslHook);
        tryHook(cl, "android.content.res.Resources", "getColorStateList",
                int.class, Resources.Theme.class, cslHook);

        XC_MethodHook drawableHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (p.thisObject instanceof Resources) resolveIds((Resources) p.thisObject);
                    // 面包屑淡灰小三角 = R.drawable.arrow2（作为 TextView 右 compound
                    // drawable 被缓存复用），colorFilter / tint 都盖不住它。
                    // 直接在资源返回处换成自绘的纯黑 chevron。
                    if (p.args != null && p.args.length > 0
                            && p.args[0] instanceof Integer
                            && (Integer) p.args[0] == ARROW2) {
                        p.setResult(new ChevronDrawable());
                        return;
                    }
                    // 文件夹列表的橙色圆底白文件夹：Fresco 缓存 drawable，
                    // View 层 tint / colorFilter 都盖不住，和 arrow2 一样从资源返回处替换。
                    if (p.thisObject instanceof Resources && p.args != null
                            && p.args.length > 0 && p.args[0] instanceof Integer
                            && isFolderIconRes((Resources) p.thisObject,
                                    (Integer) p.args[0])) {
                        p.setResult(new FolderIconDrawable());
                        return;
                    }
                    // 系统复选框资源：换成按状态切换的黑白方框 drawable，
                    // 覆盖 ImageView / 自定义 View 那种不走 CompoundButton 的情况。
                    if (p.thisObject instanceof Resources && p.args != null
                            && p.args.length > 0 && p.args[0] instanceof Integer
                            && isCheckBoxRes((Resources) p.thisObject,
                                    (Integer) p.args[0])) {
                        p.setResult(checkBoxStates());
                        return;
                    }
                    Object r = p.getResult();
                    if (r instanceof ColorDrawable) {
                        int c = ((ColorDrawable) r).getColor();
                        if (isChromatic(c)) p.setResult(new ColorDrawable(WHITE));
                    } else if (r instanceof BitmapDrawable) {
                        Bitmap b = ((BitmapDrawable) r).getBitmap();
                        if (b != null && looksLikeBlueBadge(b)) recolorInPlace(b);
                    }
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.content.res.Resources", "getDrawable", int.class, drawableHook);
        tryHook(cl, "android.content.res.Resources", "getDrawable",
                int.class, Resources.Theme.class, drawableHook);

        XC_MethodHook bitmapHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Bitmap b = (Bitmap) p.getResult();
                    if (b == null) return;
                    // 橙底白文件夹：Fresco 用 inBitmap 复用，绝不替换 Bitmap 对象，
                    // 只把像素原地重绘成「白底黑矩形边框 + 空心文件夹」。
                    if (looksLikeOrangeFolder(b)) { redrawFolderInPlace(b); return; }
                    if (looksLikeBlueBadge(b)) recolorInPlace(b);
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.graphics.BitmapFactory", "decodeStream",
                InputStream.class, bitmapHook);
        hook(cl, "android.graphics.BitmapFactory", "decodeStream",
                InputStream.class, Rect.class, BitmapFactory.Options.class, bitmapHook);

        // ---- 2. View / TextView / ImageView setter
        XC_MethodHook bgColorHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View v = (View) p.thisObject;
                if (isColorSwatch(v) || isHlPreset(v.getId())) return;
                // 多选（ActionMode）顶栏：App 用 getSelectedBarColor() 设深色底 + 白图标，
                // 主题把图标统一染黑后就变成「全黑看不见」。强制白底让黑图标可见，
                // 与整体白底黑字的墨水屏风格一致（普通态本来就是白底，不受影响）。
                if (v.getId() == TOPBAR) { p.args[0] = WHITE; return; }
                p.args[0] = bgColor((Integer) p.args[0]);
            }
        };
        hook(cl, "android.view.View", "setBackgroundColor", int.class, bgColorHook);

        XC_MethodHook bgHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                View v = (View) p.thisObject;
                if (isColorSwatch(v) || isHlPreset(v.getId())) return;
                p.args[0] = bgDrawable((Drawable) p.args[0], v);
            }
        };
        hook(cl, "android.view.View", "setBackground", Drawable.class, bgHook);
        hook(cl, "android.view.View", "setBackgroundDrawable", Drawable.class, bgHook);

        XC_MethodHook bgTintHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (isColorSwatch((View) p.thisObject)
                        || isHlPreset(((View) p.thisObject).getId())) return;
                try {
                    ColorStateList l = (ColorStateList) p.args[0];
                    if (l != null && isChromatic(l.getDefaultColor())) {
                        p.args[0] = ColorStateList.valueOf(WHITE);
                    }
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.view.View", "setBackgroundTintList",
                ColorStateList.class, bgTintHook);

        XC_MethodHook textHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (p.thisObject instanceof TextView) {
                        TextView t = (TextView) p.thisObject;
                        // 封面右下角圆形进度的白字必须保留：深灰圆底 + 白字是原生
                        // 清晰样式，改黑会糊在圆底上看不清（且约定不动真实封面）。
                        if (t.getId() == GAUGE) return;
                        if (isForceBlackLabel(t.getId())
                                || isForcedBlackText(t.getText())) {
                            p.args[0] = BLACK;
                            return;
                        }
                        if (isForcedBlackText((CharSequence) p.args[0])) {
                            p.args[0] = blackText((CharSequence) p.args[0]);
                            return;
                        }
                    }
                } catch (Throwable ignored) {}
                p.args[0] = textColor((Integer) p.args[0]);
            }
        };
        hook(cl, "android.widget.TextView", "setTextColor", int.class, textHook);

        XC_MethodHook textCslHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (p.thisObject instanceof TextView) {
                        TextView t = (TextView) p.thisObject;
                        if (t.getId() == GAUGE) return; // 封面圆形进度：保留原生白字
                        if (isForceBlackLabel(t.getId())
                                || isForcedBlackText(t.getText())) {
                            p.args[0] = ColorStateList.valueOf(BLACK);
                            return;
                        }
                    }
                    ColorStateList l = (ColorStateList) p.args[0];
                    if (l != null && isChromatic(l.getDefaultColor())) {
                        p.args[0] = ColorStateList.valueOf(BLACK);
                    }
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.widget.TextView", "setTextColor", ColorStateList.class, textCslHook);

        // 抽屉底部四个文字由 XML / ColorStateList 上色，扫描时改黑可能被 App 覆盖回去；
        // 在每次绘制之前直接把画笔设成纯黑。id 与文字内容双重判断，
        // 兼容资源 id 重排或不同语言之外的自定义控件。
        hook(cl, "android.widget.TextView", "onDraw", Canvas.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    TextView t = (TextView) p.thisObject;
                    if (isForceBlackLabel(t.getId()) || isDrawerBottomText(t.getText())
                            || isForcedBlackText(t.getText())) {
                        t.getPaint().setColor(BLACK);
                        // 绝不能在 onDraw 里 setText：会触发重新 measure/draw 并重入，
                        // Span 每帧累积，最终卡死主线程（ANR）。文本只在 setText/scan 阶段改。
                        if (!sDrawerLogged) {
                            sDrawerLogged = true;
                            XposedBridge.log(TAG + ": drawer label black: "
                                    + t.getText() + " / " + Integer.toHexString(t.getId()));
                        }
                    }
                } catch (Throwable ignored) {}
            }
        });

        XC_MethodHook iconTintHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (p.thisObject instanceof View) {
                        View v = (View) p.thisObject;
                        if (isFab(v) || isColorSwatch(v) || isPdfViewPreview(v)) return;
                        if (v.getId() == PRIOR_B2 || v.getId() == NEXT_B2) {
                            p.args[0] = ColorStateList.valueOf(BLACK);
                            return;
                        }
                    }
                    ColorStateList l = (ColorStateList) p.args[0];
                    if (l != null) {
                        int c = l.getDefaultColor();
                        if (isChromatic(c) || lum(c) > 190) {
                            p.args[0] = ColorStateList.valueOf(BLACK);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.widget.ImageView", "setImageTintList",
                ColorStateList.class, iconTintHook);
        tryHook(cl, "android.widget.TextView", "setCompoundDrawableTintList",
                ColorStateList.class, iconTintHook);

        XC_MethodHook tintHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (p.thisObject instanceof View) {
                        View v = (View) p.thisObject;
                        if (isFab(v) || isColorSwatch(v) || isPdfViewPreview(v)) return;
                        if (v.getId() == PRIOR_B2 || v.getId() == NEXT_B2) {
                            p.args[0] = BLACK;
                            return;
                        }
                    }
                    Object a = p.args[0];
                    if (a instanceof Integer && isChromatic((Integer) a)) p.args[0] = BLACK;
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.widget.ImageView", "setColorFilter", int.class, tintHook);
        tryHook(cl, "android.widget.ImageView", "setColorFilter",
                int.class, PorterDuff.Mode.class, tintHook);

        final XC_MethodHook lateHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    if (p.thisObject instanceof ImageView) {
                        ImageView iv = (ImageView) p.thisObject;
                        if (iv.getId() == FAB_ICON || iv.getId() == PRIOR_B2
                                || iv.getId() == NEXT_B2 || isColorSwatch(iv)) return;
                        if (isPdfViewPreview(iv)) return;
                        fixImageView(iv);
                    } else if (p.thisObject instanceof TextView) {
                        for (Object a : p.args) {
                            if (a instanceof Drawable) tintBlack((Drawable) a);
                        }
                    }
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.widget.ImageView", "setImageDrawable", Drawable.class, lateHook);
        hook(cl, "android.widget.ImageView", "setImageResource", int.class, lateHook);
        hook(cl, "android.widget.TextView", "setCompoundDrawables",
                Drawable.class, Drawable.class, Drawable.class, Drawable.class, lateHook);
        tryHook(cl, "android.widget.TextView", "setCompoundDrawablesRelative",
                Drawable.class, Drawable.class, Drawable.class, Drawable.class, lateHook);

        // Switch / SwitchCompat 的 track / thumb tint：App 每次上色都强制换成黑白，
        // 否则开启态蓝色资源被改白后会变成「白轨道 + 白滑块」而整个消失。
        final XC_MethodHook swTintHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    boolean isTrack = p.method.getName().contains("Track");
                    p.args[0] = isTrack ? switchTrackCsl() : switchThumbCsl();
                } catch (Throwable ignored) {}
            }
        };
        for (String cls : new String[]{"android.widget.Switch",
                "androidx.appcompat.widget.SwitchCompat"}) {
            tryHook(cl, cls, "setTrackTintList", ColorStateList.class, swTintHook);
            tryHook(cl, cls, "setThumbTintList", ColorStateList.class, swTintHook);
        }
        // 10.9 的 MySwitch 用 trackDecoration（vector 描边，颜色取 ?colorOutline）
        // 画开关外框，光改 trackTintList 只会把填充改白，外框仍是浅灰。
        // 这里把装饰层 tint 钉成纯黑，OFF = 白底黑边 + 黑滑块。
        tryHook(cl, "com.google.android.material.materialswitch.MaterialSwitch",
                "setTrackDecorationTintList", ColorStateList.class,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        p.args[0] = ColorStateList.valueOf(BLACK);
                    }
                });

        // CheckBox / CheckedTextView：App 每次改状态或上色都强制刷成黑白 drawable，
        // 否则系统默认灰框与彩色/白色勾在墨水屏上几乎看不见。
        final XC_MethodHook checkedHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    View v = (View) p.thisObject;
                    if (v instanceof CompoundButton) fixCheckBox((CompoundButton) v);
                    else fixCheckedTextView(v);
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.widget.CompoundButton", "setChecked", boolean.class, checkedHook);
        tryHook(cl, "android.widget.CheckedTextView", "setChecked", boolean.class, checkedHook);
        tryHook(cl, "android.widget.CompoundButton", "setButtonTintList",
                ColorStateList.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            CompoundButton b = (CompoundButton) p.thisObject;
                            if (b.getClass().getName().contains("CheckBox")) p.args[0] = null;
                        } catch (Throwable ignored) {}
                    }
                });

        // ---- 3. 状态栏
        hook(cl, "android.view.View", "setSystemUiVisibility", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0] = ((Integer) p.args[0]) | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            }
        });
        tryHook(cl, "android.view.Window", "setStatusBarColor", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                p.args[0] = bgColor((Integer) p.args[0]);
            }
        });

        // NumberPicker 每次绘制前强制黑色分隔线 / 画笔（App 会重设 drawable）。
        tryHook(cl, "com.example2014.components.NumberPicker", "onDraw",
                Canvas.class, new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            fixNumberPicker((View) p.thisObject);
                        } catch (Throwable ignored) {}
                    }
                });

        // ---- 3.4 书架 / 列表阅读进度条 ----
        // 反编译 com.flyersoft.views.ProgressViews.ProgressLineView.onDraw：
        // App 先用 progressLineBackgroundColor(日间 #E0E0E0) 画整条轨道，再用
        // progressLineColor(#1976D2 蓝) 从左画已读段。原来的主题漂白把蓝色段变白、
        // 灰轨道被压成黑，视觉上变成「黑的越多=没读的越多」，正好相反。
        // 这里完全接管网格 ProgressLineView 的绘制：浅灰整条轨道 + 黑色已读段，
        // 方向与百分比一致。只碰这个自绘 View，不碰任何 ImageView / 书籍封面。
        XC_MethodHook shelfProgressHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    View v = (View) p.thisObject;
                    Canvas c = (Canvas) p.args[0];
                    int w = v.getWidth(), h = v.getHeight();
                    if (w <= 0 || h <= 0) return;
                    // View 实际高度只有 4px，画描边圆角矩形会被上下裁掉，
                    // 所以直接画「浅灰整条轨道 + 黑色已读段」两个 FILL 圆角矩形。
                    float cy = h / 2f;
                    float half = Math.max(1f, cy - 0.5f);
                    RectF full = new RectF(0f, cy - half, w, cy + half);

                    Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
                    track.setColor(0xFFCFCFCF);
                    track.setStyle(Paint.Style.FILL);
                    c.drawRoundRect(full, half, half, track);

                    // 10.8 字段叫 progress；10.9 混淆成 i（实测设备就是 10.9）。
                    int progress = 0;
                    for (String name : new String[]{"progress", "i"}) {
                        try {
                            progress = XposedHelpers.getIntField(v, name);
                            break;
                        } catch (Throwable ignored) {}
                    }
                    if (progress > 0) {
                        float right = w * Math.min(100, progress) / 100f;
                        RectF done = new RectF(0f, cy - half, right, cy + half);
                        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
                        fill.setColor(BLACK);
                        fill.setStyle(Paint.Style.FILL);
                        c.drawRoundRect(done, half, half, fill);
                    }
                    p.setResult(null); // 不再执行 App 原绘制（含旧的白/黑反色）
                } catch (Throwable ignored) {}
            }
        };
        tryHook(cl, "com.flyersoft.views.ProgressViews.ProgressLineView", "onDraw",
                Canvas.class, shelfProgressHook);

        // 列表模式的 ProgressNumberView 自带百分比文字，不能整段替换；
        // 只在原绘制前把「已读黑 / 未读白」两个字段钉死。
        XC_MethodHook listProgressHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    Object v = p.thisObject;
                    setField(v, "progressLineColor", Integer.valueOf(BLACK));
                    setField(v, "k", Integer.valueOf(BLACK));
                    setField(v, "progressLineBackgroundColor", Integer.valueOf(WHITE));
                    setField(v, "l", Integer.valueOf(WHITE));
                } catch (Throwable ignored) {}
            }
        };
        tryHook(cl, "com.flyersoft.views.ProgressViews.ProgressNumberView", "onDraw",
                Canvas.class, listProgressHook);

        // ---- 3.5 主界面汉堡抽屉开关动画：强制 animate=false，瞬时开合。
        // 只改 boolean 参数，不动 View / Drawable（手势拖动走 ViewDragHelper，不受影响）。
        final XC_MethodHook drawerAnimHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    if (p.args.length > 1 && p.args[1] instanceof Boolean) {
                        p.args[1] = false;
                    }
                } catch (Throwable ignored) {}
            }
        };
        for (String m : new String[]{"openDrawer", "closeDrawer"}) {
            tryHook(cl, "androidx.drawerlayout.widget.DrawerLayout", m,
                    View.class, boolean.class, drawerAnimHook);
            tryHook(cl, "androidx.drawerlayout.widget.DrawerLayout", m,
                    int.class, boolean.class, drawerAnimHook);
        }

        // ---- 4. Activity 与 Dialog 都要扫 decor view
        hook(cl, "android.app.Activity", "onResume", new XC_MethodHook() {
            @Override protected void afterHookedMethod(final MethodHookParam p) {
                try {
                    final Activity act = (Activity) p.thisObject;
                    final View decor = act.getWindow().getDecorView();
                    // 有些页面（文件夹快速访问列表等）是「对话框式 Activity」：窗口不到
                    // 状态栏，状态栏位置显示的是被 FLAG_DIM_BEHIND 压暗的背景，加上黑色
                    // 状态栏图标就成了「一层透明黑」。这里去掉压暗、并让窗口自己把状态栏
                    // 画成纯白，图标才看得清。
                    try {
                        final Window win = act.getWindow();
                        WindowManager.LayoutParams lp = win.getAttributes();
                        if ((lp.flags & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) {
                            win.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                        }
                        win.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
                        win.setStatusBarColor(WHITE);
                    } catch (Throwable ignored) {}
                    decor.post(new Runnable() {
                        @Override public void run() { scan(decor); }
                    });
                    // 主页卡片等 RecyclerView 项是异步 inflate，首次扫描时可能还没建好，
                    // 延迟补扫几次覆盖（scan/applyTo 都是幂等的黑白化处理）。
                    for (int di = 1; di <= 3; di++) {
                        final long delay = di * 600L;
                        decor.postDelayed(new Runnable() {
                            @Override public void run() { scan(decor); }
                        }, delay);
                    }
                } catch (Throwable ignored) {}
            }
        });
        hook(cl, "android.app.Dialog", "show", new XC_MethodHook() {
            @Override protected void afterHookedMethod(final MethodHookParam p) {
                try {
                    final Dialog dlg = (Dialog) p.thisObject;
                    final View decor = dlg.getWindow().getDecorView();
                    // 全屏对话框（文件夹快速访问列表 / 文件夹选择页）的窗口不到状态栏，
                    // 后面那层 FLAG_DIM_BEHIND 压暗会把状态栏也涂成半透明黑，和黑色
                    // 状态栏图标叠在一起看不清。直接去掉压暗：对话框本身已有白底黑框。
                    try {
                        final Window dw = dlg.getWindow();
                        if ((dw.getAttributes().flags
                                & WindowManager.LayoutParams.FLAG_DIM_BEHIND) != 0) {
                            dw.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                        }
                        dw.setDimAmount(0f);
                    } catch (Throwable ignored) {}
                    decor.post(new Runnable() {
                        @Override public void run() { scan(decor); }
                    });
                    // 快速访问列表的四个云盘项是 ListView 异步 inflate，首帧扫描时
                    // 还没有渲染出来；延迟补扫两次，确保底部两按钮的描边能被应用。
                    for (int di = 1; di <= 2; di++) {
                        final long delay = di * 250L;
                        decor.postDelayed(new Runnable() {
                            @Override public void run() { scan(decor); }
                        }, delay);
                    }
                } catch (Throwable ignored) {}
            }
        });
        // 顶部「本地文件」下拉是 PopupWindow，不是 Dialog，Dialog.show 的扫描够不到它。
        final XC_MethodHook popupHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(final MethodHookParam p) {
                try {
                    final View cv = ((android.widget.PopupWindow) p.thisObject).getContentView();
                    if (cv == null) return;
                    cv.postDelayed(new Runnable() {
                        @Override public void run() {
                            scan(cv.getRootView());
                        }
                    }, 120);
                } catch (Throwable ignored) {}
            }
        };
        tryHook(cl, "android.widget.PopupWindow", "showAtLocation",
                View.class, int.class, int.class, int.class, popupHook);
        tryHook(cl, "android.widget.PopupWindow", "showAsDropDown", View.class, popupHook);
        tryHook(cl, "android.widget.PopupWindow", "showAsDropDown",
                View.class, int.class, int.class, popupHook);
        tryHook(cl, "android.widget.PopupWindow", "showAsDropDown",
                View.class, int.class, int.class, int.class, popupHook);

        // 标注条顶部的五个文字样式图标：ColorTemplate 用位图 + 灰线绘制。
        // 只在它的 onDraw 期间把图标位图染纯黑、灰色线条压黑；选中态底色由
        // getHighlightColor() 绘制，不匹配下面两个颜色，保持现在的淡灰/淡蓝。
        tryHook(cl, "com.flyersoft.views.ColorTemplate", "onDraw", Canvas.class,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam p) {
                        sColorTemplateDrawDepth++;
                        try {
                            Object v = p.thisObject;
                            // 10.9 混淆为 n / o；10.8 仍叫 fontBm / tipBm。
                            tintStyleIconField(v, "n");
                            tintStyleIconField(v, "o");
                            tintStyleIconField(v, "fontBm");
                            tintStyleIconField(v, "tipBm");
                        } catch (Throwable ignored) {}
                    }
                    @Override protected void afterHookedMethod(MethodHookParam p) {
                        if (sColorTemplateDrawDepth > 0) sColorTemplateDrawDepth--;
                    }
                });
        hook(cl, "android.graphics.Paint", "setColor", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (sColorTemplateDrawDepth <= 0) return;
                int c = (Integer) p.args[0];
                // 日间图标/下划线/删除线/波浪线 = 0xEE757575；夜间 = 0x88FFFFFF。
                // 选中底色的淡灰 0x33AAAAAA / 0x44CCCCCC 与高亮色都不在此列。
                if (c == 0xEE757575 || c == 0x88FFFFFF) p.args[0] = BLACK;
            }
        });
        XC_MethodHook styleIconBitmapHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (sColorTemplateDrawDepth <= 0) return;
                int last = p.args.length - 1;
                if (last >= 0 && p.args[last] == null) p.args[last] = sIconBlackPaint;
            }
        };
        hook(cl, "android.graphics.Canvas", "drawBitmap",
                android.graphics.Bitmap.class, android.graphics.Rect.class,
                android.graphics.Rect.class, Paint.class, styleIconBitmapHook);
        hook(cl, "android.graphics.Canvas", "drawBitmap",
                android.graphics.Bitmap.class, android.graphics.Rect.class,
                android.graphics.RectF.class, Paint.class, styleIconBitmapHook);
        hook(cl, "android.graphics.Canvas", "drawBitmap",
                android.graphics.Bitmap.class, float.class, float.class,
                Paint.class, styleIconBitmapHook);
        // 图标位图在 ColorTemplate.onDraw 内部按需重新 decode，字段染色会被覆盖；
        // 直接在解码源头把这四个图标资源压黑（decodeStream 钩子已验证可挂）。
        int[] ids = new int[] { 0x7f08017e, 0x7f08017f, 0x7f0802e2, 0x7f0802e3 };
        try {
            Class<?> s4 = Class.forName("w2.S4", false, cl);
            ids = new int[] {
                    s4.getField("font_t").getInt(null),
                    s4.getField("font_t2").getInt(null),
                    s4.getField("tip_share").getInt(null),
                    s4.getField("tip_share2").getInt(null) };
        } catch (Throwable ignored) {}
        final int[] styleIconResIds = ids;
        XC_MethodHook styleIconDecodeHook = new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                try {
                    int id = (Integer) p.args[1];
                    boolean hit = false;
                    for (int r : styleIconResIds) if (r != 0 && r == id) { hit = true; break; }
                    if (!hit) return;
                    Bitmap bmp = (Bitmap) p.getResult();
                    if (bmp == null || bmp.isRecycled() || bmp.getWidth() <= 0) return;
                    p.setResult(tintBitmapBlack(bmp));
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, "android.graphics.BitmapFactory", "decodeResource",
                Resources.class, int.class, styleIconDecodeHook);
        hook(cl, "android.graphics.BitmapFactory", "decodeResource",
                Resources.class, int.class, BitmapFactory.Options.class, styleIconDecodeHook);

        // 设置页是 ActivityMain 内部视图切换（不触发 onResume），
        // 靠 View 附着到窗口时补一次扫描；250ms 节流避免反复遍历。
        hook(cl, "android.view.View", "onAttachedToWindow", new XC_MethodHook() {
            @Override protected void afterHookedMethod(final MethodHookParam p) {
                try {
                    long now = System.currentTimeMillis();
                    if (now - sLastScan < 250) return;
                    sLastScan = now;
                    final View v = (View) p.thisObject;
                    v.post(new Runnable() {
                        @Override public void run() { scan(v.getRootView()); }
                    });
                } catch (Throwable ignored) {}
            }
        });

        XposedBridge.log(TAG + ": installed");
    }

    /**
     * 按资源名解析硬编码 id（每个目标进程只做一次）。
     * 原版与 Apktool M 共存版的 id 完全一致；这层兜底用于防止以后重打包导致 id 重排。
     */
    private static void resolveIds(Resources res) {
        if (sIdsResolved || res == null) return;
        synchronized (EInkTheme.class) {
            if (sIdsResolved) return;
            try {
                FAB_LAY = lookup(res, "fabLay", "id", FAB_LAY);
                FAB_BOTTOM = lookup(res, "fabBottom", "id", FAB_BOTTOM);
                FAB_ICON = lookup(res, "fabIcon", "id", FAB_ICON);
                TOPBAR = lookup(res, "topbar", "id", TOPBAR);
                FILE_ROW_LAYOUT = lookup(res, "fileLayout", "id", FILE_ROW_LAYOUT);
                FILE_OVERFLOW = lookup(res, "overflow1", "id", FILE_OVERFLOW);
                MSELECT_BAR = lookup(res, "mSelectBar", "id", MSELECT_BAR);
                MPASTE_BAR = lookup(res, "mPasteBar", "id", MPASTE_BAR);
                ARROW2 = lookup(res, "arrow2", "drawable", ARROW2);
                FOLDERS_SCROLL = lookup(res, "horizontalScrollView1", "id",
                        FOLDERS_SCROLL);
                DRAWER_BOTTOM = lookup(res, "drawerBottom", "id", DRAWER_BOTTOM);
                LANGUAGE_LAY = lookup(res, "languageLay", "id", LANGUAGE_LAY);
                PM_LANGUAGE = lookup(res, "pmLanguage", "id", PM_LANGUAGE);
                VIS_TRANSPARENCY = lookup(res, "transparency", "id", VIS_TRANSPARENCY);
                VIS_FONT_WEIGHT = lookup(res, "weightTv", "id", VIS_FONT_WEIGHT);
                CATALOG_BOTTOM_TOOLBAR = lookup(res, "bottomToolbar", "id",
                        CATALOG_BOTTOM_TOOLBAR);
                HIGHLIGHT_BAR = lookup(res, "HighlightBar", "id", HIGHLIGHT_BAR);
                HIGHLIGHT_BAR2 = lookup(res, "HighlightBar2", "id", HIGHLIGHT_BAR2);
                HIGHLIGHT_HB0 = lookup(res, "hb0", "id", HIGHLIGHT_HB0);
                HIGHLIGHT_HB1 = lookup(res, "hb1", "id", HIGHLIGHT_HB1);
                HIGHLIGHT_HB2 = lookup(res, "hb2", "id", HIGHLIGHT_HB2);
                HIGHLIGHT_HB3 = lookup(res, "hb3", "id", HIGHLIGHT_HB3);
                HIGHLIGHT_SHARE = lookup(res, "shareTv", "id", HIGHLIGHT_SHARE);
                SELECT_HANDLE1 = lookup(res, "dot1", "id", SELECT_HANDLE1);
                SELECT_HANDLE2 = lookup(res, "dot2", "id", SELECT_HANDLE2);
                FLIP0 = lookup(res, "flip0", "id", FLIP0);
                FLIP1 = lookup(res, "flip1", "id", FLIP1);
                FLIP2 = lookup(res, "flip2", "id", FLIP2);
                DRAWER_OPT_TV = lookup(res, "optionsTv", "id", DRAWER_OPT_TV);
                DRAWER_ABOUT_TV = lookup(res, "aboutTv", "id", DRAWER_ABOUT_TV);
                DRAWER_DAY_TV = lookup(res, "dayTv", "id", DRAWER_DAY_TV);
                DRAWER_EXIT_TV = lookup(res, "exitTv", "id", DRAWER_EXIT_TV);
                BOOK_NAME_TV = lookup(res, "fileName", "id", BOOK_NAME_TV);
                SHELF_NAME_TV = lookup(res, "myBookName", "id", SHELF_NAME_TV);
                PRIOR_B2 = lookup(res, "priorB2", "id", PRIOR_B2);
                NEXT_B2 = lookup(res, "nextB2", "id", NEXT_B2);
                TXT_SEEK = lookup(res, "txtSeekBar01", "id", TXT_SEEK);
                TXT_PERCENT = lookup(res, "txtTextViewPercent", "id", TXT_PERCENT);
                GAUGE = lookup(res, "gauge", "id", GAUGE);
                STAT_CARD = lookup(res, "card1", "id", STAT_CARD);
                DASH_MORE2 = lookup(res, "more2", "id", DASH_MORE2);
                MY_BOOK_AUTHOR = lookup(res, "myBookAuthor", "id", MY_BOOK_AUTHOR);
                READ_BTN_ROW = lookup(res, "buttonsLay", "id", READ_BTN_ROW);
                DRAWER_BTN_LAY = lookup(res, "buttonLay", "id", DRAWER_BTN_LAY);
                DRAWER_BTN0 = lookup(res, "button0", "id", DRAWER_BTN0);
                DRAWER_BTN4 = lookup(res, "button4", "id", DRAWER_BTN4);
                FILE_DATE_TV = lookup(res, "fileDate", "id", FILE_DATE_TV);
                FOLDER_ICON = lookup(res, "iconfolder", "drawable", FOLDER_ICON);
                CB_CHECK_ANIM = lookup(res, "abc_btn_check_material_anim",
                        "drawable", CB_CHECK_ANIM);
                CB_CHECK = lookup(res, "abc_btn_check_material",
                        "drawable", CB_CHECK);
                XposedBridge.log(TAG + ": ids resolved for " + sTargetPkg);
            } catch (Throwable t) {
                XposedBridge.log(TAG + ": 资源 id 解析失败，保留默认值: " + t);
            }
            sIdsResolved = true;
        }
    }

    private static int lookup(Resources res, String name, String type, int fallback) {
        int id = res.getIdentifier(name, type, sTargetPkg);
        return id != 0 ? id : fallback;
    }

    /** 自绘进度条的字段读写：模块桩类没有 setIntField，直接用反射。 */
    private static void setField(Object target, String name, Object value) {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                f.set(target, value);
                return;
            } catch (NoSuchFieldException e) {
                c = c.getSuperclass();
            } catch (Throwable ignored) {
                return;
            }
        }
    }

    private static void scan(View decor) {
        try {
            decor.setSystemUiVisibility(
                    decor.getSystemUiVisibility() | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            // 「文件夹快速访问列表」弹窗底部两按钮（[+] / 确定）：去灰底，设纯白背景。
            // 必须在 applyTo 之前打标，否则通用 bgDrawable 会先给它们套灰底。
            if (decor instanceof ViewGroup) fixQuickAccessButtons((ViewGroup) decor);
            applyTo(decor);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": scan failed: " + t);
        }
    }

    /**
     * 「文件夹快速访问列表」弹窗（fav_folders.xml）里四个云盘复选项的文本是硬编码的
     * [Dropbox]/[Gdrive]/[WebDav]/[FTP]，以此识别该弹窗，避免误伤其它 AlertDialog。
     * 命中后把底部的 positive(确定)/neutral([+]) 按钮改成纯白背景（去掉原生灰底）。
     */
    private static void fixQuickAccessButtons(ViewGroup root) {
        if (!isQuickAccessDialog(root)) return;
        // 这个 App 的 AlertDialog 按钮没有用 android.R.id.button1/3，findViewById 拿不到。
        // 改为遍历整棵子树，按文本识别两个按钮：[+]（neutral）与「确定」（positive）。
        markQuickButtonByText(root);
    }

    private static void markQuickButtonByText(View v) {
        if (v instanceof android.widget.Button && v.getTag(TAG_KEY_WHITE_BTN) == null) {
            CharSequence txt = ((android.widget.Button) v).getText();
            if (txt != null) {
                String s = txt.toString().trim();
                // [+] 与 确定：只认这两个，避免误伤弹窗里其它按钮。
                if (s.equals("[+]") || s.equals("[+] ") || s.equals("确定")) {
                    try {
                        Resources res = v.getResources();
                        GradientDrawable g = new GradientDrawable();
                        g.setShape(GradientDrawable.RECTANGLE);
                        g.setCornerRadius(dp(res, 4));
                        g.setColor(WHITE);
                        v.setTag(TAG_KEY_WHITE_BTN, Boolean.TRUE);
                        v.setBackground(g);
                        XposedBridge.log(TAG + ": quick-access button whitened: " + s);
                    } catch (Throwable ignored) {}
                }
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                markQuickButtonByText(g.getChildAt(i));
            }
        }
    }

    /** 是否「文件夹快速访问列表」弹窗：整棵子树里含四个云盘复选项。 */
    private static boolean isQuickAccessDialog(ViewGroup root) {
        boolean[] found = new boolean[4]; // Dropbox / Gdrive / WebDav / FTP
        collectQuickAccessMarks(root, found);
        return found[0] && found[1] && found[2] && found[3];
    }

    /**
     * 递归收集整个弹窗里的云盘复选项文本。四个 CheckBox 在 fav_folders.xml 里
     * 各属一个独立 LinearLayout，不能要求它们是同一容器的直接子项。
     */
    private static void collectQuickAccessMarks(View v, boolean[] found) {
        if (v instanceof android.widget.CheckBox) {
            CharSequence t = ((android.widget.CheckBox) v).getText();
            if (t != null) {
                String s = t.toString();
                if (s.contains("Dropbox")) found[0] = true;
                else if (s.contains("Gdrive")) found[1] = true;
                else if (s.contains("WebDav")) found[2] = true;
                else if (s.contains("FTP")) found[3] = true;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                collectQuickAccessMarks(g.getChildAt(i), found);
            }
        }
    }

    /**
     * 主页「阅读统计」三张卡片（CardView，共用 id/card1）：原生深灰圆角 + 深色字，
     * 墨水屏上偏灰看不清。改成白底黑描边圆角，文字沿用模块统一黑字。
     * CardView 背景是它自己的 drawable（非 GradientDrawable），直接 setBackground。
     */
    private static void fixStatCard(View v) {
        try {
            float radius = 14f * v.getResources().getDisplayMetrics().density;
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(radius);
            g.setColor(WHITE);
            g.setStroke(2, BLACK);
            v.setBackground(g);
        } catch (Throwable ignored) {}
    }

    /** 递归处理 View 树；幂等。 */
    private static void applyTo(View v) {
        if (v == null) return;
        resolveIds(v.getResources());
        final int id = v.getId();
        // 封面右下角圆形进度（深灰半透明圆底 + 白字）：叠在真实封面上，
        // 保持原生配色，不参与白底黑字化，否则白字改黑会看不清（约定不动真实封面）。
        if (id == GAUGE) return;
        if (id == STAT_CARD) { fixStatCard(v); return; }
        if (id == FAB_BOTTOM) {
            v.setBackground(new ColorDrawable(0)); // 圆改画在 fabIcon 里，避免两个 View 尺寸不一致
            return;
        }
        if (id == FAB_ICON) { fixFabIcon(v); return; }
        // 高亮设置弹窗的功能色块：App 动态设原生彩色，跳过通用加框/染色。
        if (isHlPreset(id)) return;
        if (isColorSwatch(v)) {
            // 调色板色块：真实颜色由 App 用 setImageDrawable(new ColorDrawable) 画在
            // ImageDrawable 上。inflate 时 background(@drawable/my_list_selector) 先于 id
            // 设置，已被通用 bgDrawable 污染成黑底椭圆框、盖住真实色块。这里（id 已就绪）
            // 直接清掉 background 和 tint，让真实颜色透出来。不能用 setBackgroundColor ——
            // AppCompatImageView(l.w) 的 setBackgroundDrawable 会重新套 backgroundTint 染黑。
            if (v instanceof ImageView) {
                ImageView iv = (ImageView) v;
                iv.setBackground(null);
                iv.setColorFilter(null);
                try {
                    iv.setBackgroundTintList(null);
                    iv.setImageTintList(null);
                } catch (Throwable ignored) {}
            }
            return;
        }
        if (id == PRIOR_B2 || id == NEXT_B2) { fixReaderArrow(v); return; }
        if (id == TXT_SEEK) { fixReaderSeekBar(v); return; }
        if (id == TXT_PERCENT && v instanceof TextView) {
            ((TextView) v).setTextColor(BLACK);
        }
        // 「目录」弹窗底部工具条的大圆角方框：整条去背景（子图标继续正常黑白化）。
        if (id == CATALOG_BOTTOM_TOOLBAR) stripCatalogToolbar(v);
        if (isNumberPickerClass(v)) fixNumberPicker(v);
        // 可视选项里的卡片容器（包含 NumberPicker / 颜色预览）强制纯白底 + 黑边。
        if (v instanceof ViewGroup && containsNumberPicker((ViewGroup) v)) {
            Drawable bg = v.getBackground();
            if (bg instanceof GradientDrawable) {
                ((GradientDrawable) bg).setColor(WHITE);
                ((GradientDrawable) bg).setStroke(2, BLACK);
            }
        }
        try {
            if (id == DRAWER_BOTTOM) {
                blackenDrawerLabels(v);
                stripDrawerButtonOutlines(v);
            }
            // 10.9 工具栏/抽屉上部菜单的「多余黑框」：这些按钮本来没有边框，
            // bgDrawable 给系统 selector 背景套了 stroke。只处理专用 id，避免误伤其它页。
            if (isToolNoOutline(id) || isDrawerMenuButton(id)) {
                markNoOutline(v);
            }
            // 阅读设置页（控制 / 其它 / 可视选项）的齿轮按钮与提示项：
            // 原生 ?selectableItemBackground 无框，通用加框给它们套了药丸框，去掉。
            if (isPrefNoOutline(v)) markNoOutline(v);
            // 可视选项「透明度」「字体粗细」：缩成贴合文字的小胶囊（不是去框）。
            if (id == VIS_TRANSPARENCY || id == VIS_FONT_WEIGHT) shrinkVisualPill(v);
            // 主页分区行：箭头 / 齿轮 / 文字按钮原生无框，整棵子树去框。
            if (v instanceof ViewGroup && isDashItemRoot((ViewGroup) v)) {
                markNoOutlineTree((ViewGroup) v);
            }
            // 最近阅读列表（大图模式）作者 / 文件类型标签：原生是透明 selector，不该有框。
            if (id == MY_BOOK_AUTHOR) markNoOutline(v);
            if (v instanceof ViewGroup && (id == READ_BTN_ROW || id == DRAWER_BTN_LAY)) {
                stripToolOutlines((ViewGroup) v);
            }
            // 10.9 本地文件页：列表 / 顶部工具栏 / 面包屑整棵子树统一去框。
            if (v instanceof ViewGroup && isFileNoOutlineContainer(id)) {
                markNoOutlineTree((ViewGroup) v);
            }
            // LSPatch 下进度条行容器（id/sv）自身也被描了边，包住左右箭头和百分比
            // 形成大圆角框。sv 是通用 id 不能直接匹配，改用结构特征：同时含
            // priorB2 与 nextB2 两个子项的就是阅读进度条行，清掉容器自身的框。
            if (v instanceof ViewGroup && isReaderSeekRow((ViewGroup) v)) {
                markNoOutline(v);
            }
            if (id == LANGUAGE_LAY && v instanceof ViewGroup) shrinkLanguageRow((ViewGroup) v);
            if (id == PM_LANGUAGE) shrinkLanguageSpinner(v);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": entry/drawer skipped: " + t);
        }

        try {
            Drawable bg = v.getBackground();
            Drawable fixed = bgDrawable(bg, v);
            if (fixed != null && fixed != bg) v.setBackground(fixed);

            if (v instanceof TextView) {
                TextView t = (TextView) v;
                int c = t.getCurrentTextColor();
                int n = textColor(c);
                if (n != c) t.setTextColor(n);
                if (isForceBlackLabel(id) || isForcedBlackText(t.getText())) {
                    t.setTextColor(BLACK);
                    blackenForegroundSpans(t);
                }
                for (Drawable d : t.getCompoundDrawables()) tintBlack(d);
                for (Drawable d : t.getCompoundDrawablesRelative()) tintBlack(d);
                // 面包屑里的小三角 / 箭头（短文本、浅灰）改成纯黑
                CharSequence cs = t.getText();
                if (cs != null && cs.length() <= 3) {
                    int tc = t.getCurrentTextColor();
                    int l = lum(tc);
                    if (!isChromatic(tc) && l > 100 && l < 215) {
                        t.setTextColor(BLACK);
                    }
                }
            }
            if (v instanceof CompoundButton) {
                fixSwitch((CompoundButton) v);
                fixRadio((CompoundButton) v);
                fixCheckBox((CompoundButton) v);
            }
            fixCheckedTextView(v);
            fixMaterialButton(v);
            if (v instanceof ImageView) fixImageView((ImageView) v);
            maybeDivider(v);
            blackenSmallTopView(v);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": view skipped: " + t);
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) applyTo(g.getChildAt(i));
        }
    }

    /**
     * 圆形徽标 → 「白底 + 黑描边 + 黑图标」的新 Bitmap；不是圆形徽标就返回 null。
     *
     * 判定用 36 条射线量轮廓半径：齿轮 / 星星 / 方块这类带齿或非圆的图标半径波动大，
     * 一律跳过，避免把本来就正常的线框图标改成圆圈。另外要求四角透明，
     * 圆底不能是纯黑（黑底黑字的图标保持原样）。
     * 圆底内与底色亮度不同的像素、以及圆底里镂空的像素都算图标本体，画成黑色。
     */
    /**
     * 把逐像素二值的徽标重绘成平滑清晰版：
     * 原实现直接在 128/168 位图上用 dist 判定画描边（二值、无抗锯齿），
     * 而控件显示尺寸约 192 屏幕像素——小图放大导致描边发糊、有像素阶梯。
     * 这里用 3x 超采样画布 + Canvas 抗锯齿重画白色圆底与黑色描边环，
     * 图案遮罩双线性放大；输出高分辨率位图，显示时下采样，边缘自然平顺。
     */
    private static Bitmap renderBadgeSmooth(int w, int h, int[] src,
                                            float cx, float cy, float R, float ring) {
        try {
            int ss = 4;
            int ow = w * ss, oh = h * ss;
            // src 数组已含带灰度过渡的图案（见 badgeOutline / squareBadgeOutline）：
            // 图案核心纯黑、抗锯齿边缘灰色、圆内背景白色、圆外透明、描边环纯黑。
            // 直接放大绘制，FILTER_BITMAP_FLAG 插值让图案斜边更平滑。
            Bitmap mb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            mb.setPixels(src, 0, w, 0, 0, w, h);

            Bitmap hi = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(hi);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            cv.drawBitmap(mb, null, new RectF(0f, 0f, ow, oh), p);
            // 描边环用 Canvas 抗锯齿重画一遍覆盖源二值描边，圆框更顺滑
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(2f, ring * 0.9f) * ss);
            p.setColor(BLACK);
            cv.drawCircle(cx * ss, cy * ss, (R - ring / 2f) * ss, p);
            mb.recycle();
            return hi;
        } catch (Throwable t) {
            Bitmap fb = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            fb.setPixels(src, 0, w, 0, 0, w, h);
            return fb;
        }
    }

    /**
     * 主页「网上书库」古腾堡 / More books：源码是方形位图（168x168、四角不透明），
     * 由 ShapeableImageView 自己裁剪成圆形显示。badgeOutline 因四角不透明拒绝处理，
     * 最后落到通用 setColorFilter(BLACK, SRC_IN) 把整块染成黑圆饼（图案也丢）。
     * 这里不依赖四角透明：按「圆底平均色 + 与底色相差明显的图案」重绘成
     * 白底 + 黑描边圆 + 黑图案，圆外透明（交给 ShapeableImageView 裁剪）。
     */
    private static Bitmap squareBadgeOutline(Bitmap src) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w < 64 || h < 64 || w > 360 || h > 360) return null;
            if (Math.abs(w - h) > Math.min(w, h) / 8) return null;
            int[] px = new int[w * h];
            src.getPixels(px, 0, w, 0, 0, w, h);
            // 四角必须不透明且接近同色：确认是「纯色底 + 图标」的方形位图，
            // 真实封面四角是有画面的、不会四角同色，借此排除误伤。
            int c0 = px[2 * w + 2], c1 = px[2 * w + w - 3],
                    c2 = px[(h - 3) * w + 2], c3 = px[(h - 3) * w + w - 3];
            if (Color.alpha(c0) < 200 || Color.alpha(c1) < 200
                    || Color.alpha(c2) < 200 || Color.alpha(c3) < 200) return null;
            int sr = Color.red(c0) + Color.red(c1) + Color.red(c2) + Color.red(c3);
            int sg = Color.green(c0) + Color.green(c1) + Color.green(c2) + Color.green(c3);
            int sb = Color.blue(c0) + Color.blue(c1) + Color.blue(c2) + Color.blue(c3);
            int ground = Color.argb(255, sr / 4, sg / 4, sb / 4);
            int gl = lum(ground);
            int maxDiff = Math.max(Math.max(Math.abs(Color.red(c0) - Color.red(c3)),
                    Math.abs(Color.green(c0) - Color.green(c3))),
                    Math.abs(Color.blue(c0) - Color.blue(c3)));
            if (maxDiff > 40) return null;   // 四角差异过大，不是纯色底

            float cx = w / 2f, cy = h / 2f;
            float R = Math.min(w, h) / 2f - 2f;
            float ring = Math.max(3f, R * 0.08f);
            int[] out = new int[w * h];
            int glyph = 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    float dx = x + 0.5f - cx, dy = y + 0.5f - cy;
                    float dist = (float) Math.sqrt(dx * dx + dy * dy);
                    if (dist > R) { out[i] = 0; continue; }
                    if (dist > R - ring) { out[i] = BLACK; continue; }
                    int c = px[i];
                    int l = lum(c);
                    int diff = Math.abs(l - gl);
                    // 与底色差异明显的像素 = 图案（古腾堡白菱 / More books 白书本）
                    // 用亮度差做灰度渐变，边缘保留中间灰，避免二值硬边毛刺。
                    if (Color.alpha(c) > 60 && diff > 26) {
                        // More books 书本是「浅灰底 ffd3d3d3(lum211) + 更浅灰图案 fff4f4f4(lum244)」，
                        // diff 只有 33：旧公式 (diff-12)*255/30 只到中灰 #4d4d4d，墨水屏上发灰发虚。
                        // 高对比要求图案核心必须是纯黑，只在贴近底色的 1~2px 边缘保留灰过渡抗锯齿：
                        // diff>=33 直接纯黑，diff 26~33 做过渡（边缘 1~2px 抗锯齿）。
                        int t = Math.min(255, Math.max(0, (diff - 22) * 255 / 11));
                        int shade = 255 - t;
                        out[i] = Color.rgb(shade, shade, shade);
                        glyph++;
                    } else {
                        out[i] = WHITE;
                    }
                }
            }
            if (glyph * 50 < (int) (Math.PI * R * R)) return null;
            Bitmap nb = renderBadgeSmooth(w, h, out, cx, cy, R, ring);
            logOnce("sqbadge", w + "x" + h + " ground=" + Integer.toHexString(ground)
                    + " glyph=" + (glyph * 100 / (int) (Math.PI * R * R)) + "%");
            return nb;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap badgeOutline(Bitmap src) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            if (w < 32 || h < 32 || w > 640 || h > 640) return null;
            if (Math.abs(w - h) > Math.min(w, h) / 8) return null;
            int[] px = new int[w * h];
            src.getPixels(px, 0, w, 0, 0, w, h);
            // 四角必须透明：矩形图标 / 书籍封面直接排除
            if (Color.alpha(px[2 * w + 2]) > 40 || Color.alpha(px[2 * w + w - 3]) > 40
                    || Color.alpha(px[(h - 3) * w + 2]) > 40
                    || Color.alpha(px[(h - 3) * w + w - 3]) > 40) return null;

            int cx = w / 2, cy = h / 2;
            float limit = Math.min(w, h) / 2f - 1f;
            float rMin = limit, rMax = 0f;
            for (int i = 0; i < 36; i++) {
                double ang = Math.PI * 2 * i / 36;
                float found = 0f;
                for (float t = limit; t > limit * 0.35f; t -= 1f) {
                    int x = Math.round(cx + (float) Math.cos(ang) * t);
                    int y = Math.round(cy + (float) Math.sin(ang) * t);
                    if (x < 0 || y < 0 || x >= w || y >= h) continue;
                    if (Color.alpha(px[y * w + x]) > 60) { found = t; break; }
                }
                if (found <= 0f) return null;
                rMin = Math.min(rMin, found);
                rMax = Math.max(rMax, found);
            }
            if (rMax - rMin > rMax * 0.10f) return null;   // 不是圆
            float R = (rMin + rMax) / 2f;

            // 圆底主色：0.68R 环带上的 72 点平均
            int sr = 0, sg = 0, sb = 0, cnt = 0;
            for (int i = 0; i < 72; i++) {
                double ang = Math.PI * 2 * i / 72;
                int x = Math.round(cx + (float) Math.cos(ang) * R * 0.68f);
                int y = Math.round(cy + (float) Math.sin(ang) * R * 0.68f);
                if (x < 0 || y < 0 || x >= w || y >= h) continue;
                int c = px[y * w + x];
                if (Color.alpha(c) < 100) continue;
                sr += Color.red(c);
                sg += Color.green(c);
                sb += Color.blue(c);
                cnt++;
            }
            if (cnt < 12) return null;
            int ground = Color.argb(255, sr / cnt, sg / cnt, sb / cnt);
            int gl = lum(ground);
            // 只处理彩色圆底或浅色圆底；纯深色圆底（本来就在墨水屏上可见）不动
            if (!isChromatic(ground) && gl < 60) return null;

            int[] out = new int[w * h];
            float ring = Math.max(2f, R * 0.10f);
            int glyph = 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int i = y * w + x;
                    float dx = x + 0.5f - cx, dy = y + 0.5f - cy;
                    float dist = (float) Math.sqrt(dx * dx + dy * dy);
                    if (dist > R) { out[i] = 0; continue; }
                    if (dist > R - ring) { out[i] = BLACK; continue; }
                    int c = px[i];
                    int a = Color.alpha(c);
                    int l = lum(c);
                    // 图标本体三种来源都算：
                    // ① 圆底上的浅色图标（彩色圆底 + 白色图标）
                    // ② 圆底上的深色图标（浅色圆底 + 深色线条图标）
                    // ③ 圆底里抠空的图标（白色圆底 + 透明镂空字形，App 再整体上色）
                    // 按与底色的亮度差做灰度渐变：差越大越黑，边缘保留中间灰，
                    // 不再硬判二值——这是小图标（Dropbox/Gdrive）斜边毛边的根源。
                    int diff = Math.abs(l - gl);
                    if (a < 90 || diff > 28) {
                        // 与 squareBadgeOutline 同步：低对比浅灰图标（More books 书本 diff≈33）
                        // 旧公式只到中灰，墨水屏发虚。diff>=33 压纯黑，28~33 过渡保留抗锯齿。
                        int t = Math.min(255, Math.max(0, (diff - 22) * 255 / 11));
                        int shade = a < 90 ? 0 : 255 - t;   // 差越大越黑
                        out[i] = Color.rgb(shade, shade, shade);
                        glyph++;
                    } else {
                        out[i] = WHITE;
                    }
                }
            }
            // 图标本体至少要占圆底的 2%，否则说明抠不出图标（会变成空圆圈），保持原样
            if (glyph * 50 < (int) (Math.PI * R * R)) return null;
            Bitmap nb = renderBadgeSmooth(w, h, out, cx, cy, R, ring);
            logOnce("badge", w + "x" + h + " ground=" + Integer.toHexString(ground)
                    + " glyph=" + (glyph * 100 / (int) (Math.PI * R * R)) + "%");
            return nb;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 圆形徽标的替换 drawable：保留原位图的自适应尺寸，只换绘制内容。 */
    private static class BadgeOutlineDrawable extends BitmapDrawable {
        private final int w, h;

        BadgeOutlineDrawable(Resources res, Bitmap b, int w, int h) {
            super(res, b);
            this.w = w;
            this.h = h;
        }

        @Override public int getIntrinsicWidth() { return w; }
        @Override public int getIntrinsicHeight() { return h; }

        // LSPatch / Android 12+ 会在 setImageDrawable 之后再由 AppCompat 补一次
        // 主题 tint（setImageTintList / setTintList / setColorFilter 任意一条），
        // 把「白底黑描边 + 黑图标」整块染成实心圆饼（真机 Sony 10.8 上是紫色实心点）。
        // 和 FabBookDrawable / ReaderArrowDrawable 一样拒收后续着色，锁死黑白描边；
        // 位图本身已是黑白，拒收 tint 不影响海信 LSPosed 路径。
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public void setColorFilter(int color, PorterDuff.Mode mode) {}
        @Override public void setTint(int tint) {}
        @Override public void setTintList(ColorStateList tint) {}
        @Override public void setTintMode(PorterDuff.Mode mode) {}
        // setTintBlendMode(BlendMode) 是 API 29 才有的方法，参数类型 android.graphics.BlendMode
        // 在 Android 8 (API 26) 不存在——若在此 override，ART 验证类时会因找不到类型而崩溃。
        // Android 12+ 的 blend tint 拒收改由 install() 里的 hookTintBlendMode() 动态处理。
    }

    /** 复制文本并把灰色 ForegroundColorSpan 改成黑色（span 会覆盖 setTextColor）。 */
    private static CharSequence blackText(CharSequence cs) {
        try {
            if (!(cs instanceof android.text.Spanned)) return cs;
            android.text.Spanned sp = (android.text.Spanned) cs;
            android.text.style.ForegroundColorSpan[] grays = sp.getSpans(
                    0, cs.length(), android.text.style.ForegroundColorSpan.class);
            // 没有 ForegroundColorSpan 就不复制、不 setText，避免无谓的对象分配，
            // 更重要的是避免对「上一次已改黑」的文本反复 setText 造成重入。
            boolean need = false;
            for (android.text.style.ForegroundColorSpan f : grays) {
                if (f.getForegroundColor() != BLACK) { need = true; break; }
            }
            if (!need) return cs;
            android.text.SpannableString out = new android.text.SpannableString(cs);
            Object[] spans = sp.getSpans(0, cs.length(), Object.class);
            for (Object s : spans) {
                int start = sp.getSpanStart(s), end = sp.getSpanEnd(s);
                int flags = sp.getSpanFlags(s);
                if (s instanceof android.text.style.ForegroundColorSpan
                        && ((android.text.style.ForegroundColorSpan) s).getForegroundColor() != BLACK) {
                    out.setSpan(new android.text.style.ForegroundColorSpan(BLACK),
                            start, end, flags);
                } else {
                    out.setSpan(s, start, end, flags);
                }
            }
            return out;
        } catch (Throwable ignored) {
            return cs;
        }
    }

    /** 把已有 TextView 的 Span 改成黑色（用于扫描到的存量文本）。 */
    private static final int TAG_BLACKENED = 0x7f0000a1; // 仅作 View.setTag 的 key

    private static void blackenForegroundSpans(TextView t) {
        try {
            CharSequence cs = t.getText();
            if (cs == null) return;
            CharSequence fixed = blackText(cs);
            if (fixed == cs) return;
            // 同一段文本已改过就不再 setText：setTag 随 View 回收，不会跨列表项残留。
            if (fixed.equals(t.getTag(TAG_BLACKENED))) return;
            t.setTag(TAG_BLACKENED, fixed.toString());
            t.setText(fixed);
        } catch (Throwable ignored) {}
    }

    private static boolean isNumberPickerClass(View v) {
        return v != null && v.getClass().getName().contains("NumberPicker");
    }

    private static boolean containsNumberPicker(ViewGroup g) {
        try {
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (isNumberPickerClass(c)) return true;
                if (c instanceof ViewGroup && containsNumberPicker((ViewGroup) c)) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** 可视选项的 NumberPicker：蓝色（青色）分隔线与数字文字改纯黑。 */
    private static void fixNumberPicker(View v) {
        try {
            Class<?> c = v.getClass();
            while (c != null) {
                for (java.lang.reflect.Field f : c.getDeclaredFields()) {
                    String name = f.getName().toLowerCase();
                    if (Drawable.class.isAssignableFrom(f.getType())) {
                        // 10.9 把分隔线混淆成单字母字段；实测青色线来自 W（D 是选中分隔条）。
                        // 只染/替换 D 与 W 两个 Drawable，不动其它字段（避免误伤数字背景）。
                        if (name.contains("divider") || f.getName().equals("D")
                                || f.getName().equals("W")) {
                            f.setAccessible(true);
                            Drawable d = (Drawable) f.get(v);
                            if (d != null && "W".equals(f.getName())) {
                                // 10.9 实测 W 是 ColorDrawable（bounds 高 4px）＝青色分隔线；
                                // D 是 StateListDrawable（未用）。直接替换成纯黑并保留 bounds。
                                ColorDrawable black = new ColorDrawable(BLACK);
                                black.setBounds(d.getBounds());
                                f.set(v, black);
                            }
                        }
                    } else if (android.graphics.Paint.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        android.graphics.Paint p = (android.graphics.Paint) f.get(v);
                        if (p != null) p.setColor(BLACK);
                    }
                }
                c = c.getSuperclass();
            }
        } catch (Throwable ignored) {}
        if (v instanceof TextView) ((TextView) v).setTextColor(BLACK);
    }

    /** 阅读工具栏上一章 / 下一章：自绘纯黑箭头（App 的 tint 会一直覆盖 colorFilter）。 */
    private static void fixReaderArrow(View v) {
        if (!(v instanceof ImageView)) return;
        ImageView iv = (ImageView) v;
        // 10.9 上 priorB2/nextB2 的 selector 背景被 bgDrawable 描了边，
        // 变成箭头外一圈多余圆角框；自绘箭头不需要它，先清掉（幂等）。
        markNoOutline(iv);
        if (iv.getDrawable() instanceof ReaderArrowDrawable) return;
        int p = dp(iv.getResources(), 3);
        iv.setPadding(p, p, p, p);
        ViewGroup.LayoutParams lp = iv.getLayoutParams();
        if (lp != null) {
            lp.width = dp(iv.getResources(), 42);
            lp.height = dp(iv.getResources(), 42);
            iv.setLayoutParams(lp);
        }
        iv.setColorFilter(null);
        iv.setImageTintList(null);
        iv.setImageDrawable(new ReaderArrowDrawable(v.getId() == NEXT_B2));
    }

    /** 纯黑粗 chevron，bounds 由 ImageView 提供。 */
    private static final class ReaderArrowDrawable extends Drawable {
        private final boolean right;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ReaderArrowDrawable(boolean right) {
            this.right = right;
            paint.setColor(BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            float w = r.width(), h = r.height();
            paint.setStrokeWidth(Math.max(4f, w * 0.11f));
            android.graphics.Path path = new android.graphics.Path();
            if (right) {
                path.moveTo(r.left + w * 0.35f, r.top + h * 0.22f);
                path.lineTo(r.left + w * 0.68f, r.centerY());
                path.lineTo(r.left + w * 0.35f, r.bottom - h * 0.22f);
            } else {
                path.moveTo(r.left + w * 0.65f, r.top + h * 0.22f);
                path.lineTo(r.left + w * 0.32f, r.centerY());
                path.lineTo(r.left + w * 0.65f, r.bottom - h * 0.22f);
            }
            c.drawPath(path, paint);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** 阅读进度条：轨道球改白底空心圆 + 黑色描边。 */
    private static void fixReaderSeekBar(View v) {
        if (!(v instanceof android.widget.SeekBar)) return;
        android.widget.SeekBar sb = (android.widget.SeekBar) v;
        if (sb.getThumb() instanceof EinkThumb) return;
        try {
            int size = dp(v.getResources(), 18);
            EinkThumb g = new EinkThumb();
            g.setSize(size, size);
            sb.setThumb(g);
        } catch (Throwable ignored) {}
    }

    private static final class EinkThumb extends GradientDrawable {
        EinkThumb() {
            setShape(GradientDrawable.OVAL);
            setColor(WHITE);
            setStroke(2, BLACK);
        }
    }

    private static void fixFabIcon(View v) {
        if (!(v instanceof ImageView)) return;
        ImageView iv = (ImageView) v;
        if (iv.getDrawable() instanceof FabBookDrawable) return;
        iv.setColorFilter(null);
        iv.setImageTintList(null);
        iv.setImageDrawable(new FabBookDrawable());
    }

    private static void fixImageView(ImageView iv) {
        fixImageView(iv, false);
    }

    private static void fixImageView(ImageView iv, boolean afterLayout) {
        if (isFab(iv)) return;
        // PDF 视图预览框（三个示意图 + flip0/1/2 选中层）：插图不是图标，不能被
        // SRC_IN 压成纯黑。此前在 inflate / 首次扫描时 getWidth() 仍为 0，
        // 绕过了下面「>110px 跳过」的大图判断 → 整块变黑且后续扫描不再清除。
        if (isPdfViewPreview(iv)) return;
        Drawable d = iv.getDrawable();
        if (d == null) return;
        // 选中文字范围的两个角标：不要走通用 SRC_IN 实心染色，改成空心黑描边。
        if (isSelectionHandle(iv)) {
            if (d instanceof HollowHandleDrawable) {
                iv.setColorFilter(null);
                iv.setImageTintList(null);
                return;
            }
            int w = d.getIntrinsicWidth() > 0 ? d.getIntrinsicWidth()
                    : dp(iv.getResources(), 24);
            int h = d.getIntrinsicHeight() > 0 ? d.getIntrinsicHeight()
                    : dp(iv.getResources(), 29);
            iv.setColorFilter(null);
            iv.setImageTintList(null);
            iv.setImageDrawable(new HollowHandleDrawable(
                    w, h, iv.getId() == SELECT_HANDLE1));
            return;
        }
        if (d instanceof BadgeOutlineDrawable) {
            iv.setColorFilter(null);
            return;
        }
        if (d instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) d).getBitmap();
            // 圆形徽标（「本地文件」下拉里的 电脑 / FTP、快速访问列表里的
            // Dropbox / Gdrive / WebDav / FTP、文件夹选择页顶部那三个圆按钮）
            // 原来是「彩色或浅色圆底 + 白色图标」，SRC_IN 染黑后整块糊成黑圆饼。
            // 统一改画成「白底 + 黑描边 + 黑图标」，只换 ImageView 上的 drawable 对象，
            // 不改位图本身（资源位图是共享且 immutable 的）。
            boolean smallBadgeBm = b != null && b.getWidth() <= 300 && b.getHeight() <= 300;
            // 主页书源占位圆球（ShelfImageView）：位图四角透明、圆形，<=300 覆盖 128/256。
            // 真实封面四角不透明，badgeOutline 会拒绝，绝不误伤。
            if (smallBadgeBm && isCoverClass(iv)
                    && (iv.getWidth() > 0 ? true : d.getIntrinsicWidth() <= 300)) {
                Bitmap outline = badgeOutline(b);
                if (outline != null) {
                    iv.setColorFilter(null);
                    iv.setImageTintList(null);
                    iv.setImageDrawable(new BadgeOutlineDrawable(iv.getResources(), outline,
                            d.getIntrinsicWidth(), d.getIntrinsicHeight()));
                    return;
                }
            }
            // 网上书库（古腾堡 / More books）：ShapeableImageView 方形位图、四角不透明，
            // 上面圆形徽标分支拒绝；这里按「纯色底 + 对比图案」重绘成白底黑描边圆。
            // 只处理明确的小尺寸方形徽标，真实封面（大图、四角有画面）被 squareBadgeOutline 排除。
            if (smallBadgeBm && !isCoverClass(iv)
                    && (iv.getWidth() <= 0 || iv.getWidth() <= 130)
                    && (iv.getHeight() <= 0 || iv.getHeight() <= 130)) {
                Bitmap square = squareBadgeOutline(b);
                if (square != null) {
                    iv.setColorFilter(null);
                    iv.setImageTintList(null);
                    iv.setImageDrawable(new BadgeOutlineDrawable(iv.getResources(), square,
                            d.getIntrinsicWidth(), d.getIntrinsicHeight()));
                    return;
                }
            }
            // 普通小图标圆形徽标（本地文件下拉 / 抽屉圆按钮），非封面类
            if (smallBadgeBm && !isCoverClass(iv)
                    && iv.getWidth() <= 130 && iv.getHeight() <= 130) {
                Bitmap outline = badgeOutline(b);
                if (outline != null) {
                    iv.setColorFilter(null);
                    iv.setImageTintList(null);
                    iv.setImageDrawable(new BadgeOutlineDrawable(iv.getResources(), outline,
                            d.getIntrinsicWidth(), d.getIntrinsicHeight()));
                    return;
                }
            }
            // 大图 / 封面路径：仍按像素原地改色（Fresco 复用 inBitmap，绝不换对象）。
            // immutable 位图不能原地改，直接跳过，别把异常抛到扫描日志里。
            if (b != null && b.isMutable() && looksLikeBlueBadge(b)) {
                recolorInPlace(b);
                iv.setColorFilter(null);
                return;
            }
        }
        // 未完成布局时 getWidth()/getHeight() 还是 0，会绕过上面「>110px 跳过」的
        // 大图判断并把整张图压成 SRC_IN 纯黑剪影（PDF 视图预览 146x192 / 240x192
        // 就是在 inflate 的 setImageDrawable 阶段（parent 还是 null）被染黑的）。
        // 不能直接丢弃：阅读工具栏底部六图标是代码动态 new ImageView + setImageResource
        // （无 id、宽度约 114px），丢弃会漏染（v2.6 首发就因此让工具栏图标发灰）。
        // 处理：未布局先挂一次布局完成回调；布局后补染且不再套 110px 阈值——
        // 还原 v2.6 之前「未布局调用即染黑」的行为，PDF 预览届时已被 isPdfViewPreview
        // 豁免、真实封面仍被 isCoverView 排除。
        if (iv.getWidth() <= 0 || iv.getHeight() <= 0) {
            scheduleFixAfterLayout(iv);
            return;
        }
        if (isCoverView(iv)) return;
        if (!afterLayout && (iv.getWidth() > 110 || iv.getHeight() > 110)) return;
        iv.setColorFilter(BLACK, PorterDuff.Mode.SRC_IN);
    }

    private static final java.util.WeakHashMap<ImageView, Boolean> sPendingLayoutFix =
            new java.util.WeakHashMap<ImageView, Boolean>();

    private static void scheduleFixAfterLayout(final ImageView iv) {
        if (sPendingLayoutFix.containsKey(iv)) return;
        sPendingLayoutFix.put(iv, Boolean.TRUE);
        iv.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                 int ol, int ot, int or, int ob) {
                try {
                    if (v.getWidth() > 0 && v.getHeight() > 0) {
                        v.removeOnLayoutChangeListener(this);
                        sPendingLayoutFix.remove(iv);
                        fixImageView(iv, true);
                    }
                } catch (Throwable ignored) {}
            }
        });
    }

    /**
     * MaterialButtonToggleGroup 里的布局切换按钮：选中 = 黑底白图标，
     * 未选中 = 白底黑边黑图标。MaterialShapeDrawable 不归 bgDrawable 管，
     * 所以直接换背景。
     */
    private static void fixMaterialButton(View v) {
        if (!(v instanceof android.widget.Button)) return; // 含 MaterialButton / AppCompatButton
        // 快速访问弹窗底部按钮已设纯白底：下面的 backgroundTintList(SRC_IN)
        // 会把白底染色，必须跳过。
        if (Boolean.TRUE.equals(v.getTag(TAG_KEY_WHITE_BTN))) return;
        try {
            // MaterialShapeDrawable 不读 colorFilter 但认 tintList，用按状态的
            // backgroundTintList 上色：选中黑底、未选中白底；绝不替换 background
            // 对象（App 内部会强转回 MaterialShapeDrawable，换对象会崩）。
            ColorStateList bg = new ColorStateList(
                    new int[][]{
                            new int[]{android.R.attr.state_checked},
                            new int[]{android.R.attr.state_selected},
                            new int[]{}
                    },
                    new int[]{BLACK, BLACK, WHITE});
            v.setBackgroundTintList(bg);
            v.setBackgroundTintMode(PorterDuff.Mode.SRC_IN);
            if (v instanceof TextView) {
                ColorStateList icon = new ColorStateList(
                        new int[][]{
                                new int[]{android.R.attr.state_checked},
                                new int[]{android.R.attr.state_selected},
                                new int[]{}
                        },
                        new int[]{WHITE, WHITE, BLACK});
                ((TextView) v).setCompoundDrawableTintList(icon);
            }
            // MaterialButton 的图标是独立 icon drawable，不走 compound drawables：
            // 选中态染白（黑底上才看得见），未选中染黑
            boolean on = v.isSelected()
                    || (v instanceof Checkable && ((Checkable) v).isChecked());
            try {
                Method m = v.getClass().getMethod("getIcon");
                Drawable ic = (Drawable) m.invoke(v);
                if (ic != null) tint(ic, on ? WHITE : BLACK);
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    private static ColorStateList switchTrackCsl() {
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{BLACK, WHITE});
    }

    private static ColorStateList switchThumbCsl() {
        return new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_checked},
                        new int[]{}
                },
                new int[]{WHITE, BLACK});
    }

    /** Switch / SwitchCompat：OFF 白底黑边 + 黑滑块；ON 黑轨道 + 白滑块。 */
    private static void fixSwitch(CompoundButton b) {
        if (!b.getClass().getName().contains("Switch")) return;
        try {
            Method mt = b.getClass().getMethod("setTrackTintList", ColorStateList.class);
            Method mh = b.getClass().getMethod("setThumbTintList", ColorStateList.class);
            mt.invoke(b, switchTrackCsl());
            mh.invoke(b, switchThumbCsl());
            try {
                Method gt = b.getClass().getMethod("getTrackDrawable");
                Drawable track = (Drawable) gt.invoke(b);
                if (track instanceof GradientDrawable) {
                    ((GradientDrawable) track).setStroke(2, BLACK);
                }
            } catch (Throwable ignored) {}
            // 装饰层（外框）单独上色：App 从 ?colorOutline 取到浅灰，
            // 扫描时再主动刷一次纯黑，确保 OFF 态边框不是灰的。
            try {
                Method md = b.getClass().getMethod("setTrackDecorationTintList",
                        ColorStateList.class);
                md.invoke(b, ColorStateList.valueOf(BLACK));
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
    }

    /** RadioButton：灰色待选框直接原地染成纯黑，保留圆环形状。 */
    private static void fixRadio(CompoundButton b) {
        if (!b.getClass().getName().contains("Radio")) return;
        try {
            Drawable bd = b.getButtonDrawable();
            if (bd != null) {
                bd.mutate().setColorFilter(BLACK, PorterDuff.Mode.SRC_IN);
            }
        } catch (Throwable ignored) {}
    }

    /**
     * CheckBox（自定义阅读器工具栏等）：默认灰框 + 彩色/白色勾，墨水屏上糊成一片。
     * 换成自绘黑白 drawable：未选中白底纯黑边空心框，选中黑框内铺一个黑色小方块。
     * 不用 StateListDrawable：实测自定义 track/thumb 的状态分发不可靠，
     * 状态变化由 setChecked hook 主动重设最稳。
     */
    private static void fixCheckBox(CompoundButton b) {
        if (!b.getClass().getName().contains("CheckBox")) return;
        try {
            b.setButtonTintList(null);
            Drawable old = b.getButtonDrawable();
            if (!(old instanceof CheckBoxDrawable)
                    || ((CheckBoxDrawable) old).checked != b.isChecked()) {
                b.setButtonDrawable(new CheckBoxDrawable(b.isChecked()));
            }
            logOnce("checkbox", b.getClass().getName());
        } catch (Throwable ignored) {}
    }

    /** 多选列表里用 CheckedTextView 的情况：checkMark 同样换成黑白方框。 */
    private static void fixCheckedTextView(View v) {
        if (!(v instanceof android.widget.CheckedTextView)) return;
        try {
            android.widget.CheckedTextView t = (android.widget.CheckedTextView) v;
            // AlertDialog 多选列表：AppCompat 在 checkMark 之外又给 TextView 设了
            // 左侧 compound drawable（系统 checkbox 旧框，带灰影），而新样式已由
            // checkMark 绘制。清掉左图标，避免同一行出现两个复选框。
            Drawable chk = t.getCheckMarkDrawable();
            if (chk != null) {
                Drawable[] cd = t.getCompoundDrawables();
                if (cd[0] != null) t.setCompoundDrawables(null, cd[1], cd[2], cd[3]);
                Drawable[] cr = t.getCompoundDrawablesRelative();
                if (cr[0] != null) t.setCompoundDrawablesRelative(null, cr[1], cr[2], cr[3]);
            }
            Drawable old = chk;
            if (!(old instanceof CheckBoxDrawable)
                    || ((CheckBoxDrawable) old).checked != t.isChecked()) {
                t.setCheckMarkDrawable(new CheckBoxDrawable(t.isChecked()));
            }
            logOnce("checkedTextView", v.getClass().getName());
        } catch (Throwable ignored) {}
    }

    private static volatile boolean sLoggedCheckbox = false;
    private static volatile boolean sLoggedFolder = false;
    private static volatile boolean sLoggedBadge = false;

    private static void logOnce(String kind, String detail) {
        if ("folder".equals(kind)) {
            if (sLoggedFolder) return;
            sLoggedFolder = true;
        } else if ("badge".equals(kind)) {
            if (sLoggedBadge) return;
            sLoggedBadge = true;
        } else {
            if (sLoggedCheckbox) return;
            sLoggedCheckbox = true;
        }
        XposedBridge.log(TAG + ": " + kind + " fixed -> " + detail);
    }

    /** 带标记：用于识别「资源返回处替换」出来的复选框，清掉重复的 compound drawable。 */
    private static final class CheckBoxStatesDrawable extends StateListDrawable {}

    private static Drawable checkBoxStates() {
        CheckBoxStatesDrawable s = new CheckBoxStatesDrawable();
        s.addState(new int[]{android.R.attr.state_checked}, new CheckBoxDrawable(true));
        s.addState(new int[]{}, new CheckBoxDrawable(false));
        return s;
    }

    // drawableHook 开头已解析过 id，这里不再调用 resolveIds，避免重入。
    private static boolean isCheckBoxRes(Resources res, int id) {
        return id == CB_CHECK_ANIM || id == CB_CHECK;
    }

    /** 面包屑区域（屏幕上方、矮条状）：淡灰 -> 纯黑，白底仍白、黑字仍黑。
     *  用高对比 ColorMatrix 而不是 SRC_IN，避免把白底整块染黑。 */
    private static void blackenSmallTopView(View v) {
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0 || h > 80 || w > 700) return;
        int[] loc = new int[2];
        v.getLocationOnScreen(loc);
        if (loc[1] > 260) return;
        try {
            ColorMatrix cm = new ColorMatrix(new float[]{
                    8, 0, 0, 0, -1700,
                    0, 8, 0, 0, -1700,
                    0, 0, 8, 0, -1700,
                    0, 0, 0, 1, 0
            });
            Paint p = new Paint();
            p.setColorFilter(new ColorMatrixColorFilter(cm));
            v.setLayerType(View.LAYER_TYPE_SOFTWARE, p);
        } catch (Throwable ignored) {}
    }

    /**
     * 顶部栏：白底 + 明显黑色分割线，只画在面包屑容器 id/horizontalScrollView1 底部。
     * 绝不能用 getLocationOnScreen 猜「屏幕上方」：列表滚动后书籍条目 ViewGroup 会
     * 滚到顶部区域被误判，每扫一次就多一条黑线（用户实测拖动几次后满屏横线）。
     * 顺带把旧版本误加在列表项上的 DividerDrawable 关掉黑线，保留白底、不破坏背景对象。
     */
    private static void maybeDivider(View v) {
        if (!(v instanceof ViewGroup)) return;
        Drawable bg = v.getBackground();
        if (v.getId() == FOLDERS_SCROLL) {
            if (bg instanceof DividerDrawable) {
                ((DividerDrawable) bg).setShowLine(true);
                v.invalidate();
            } else {
                v.setBackground(new DividerDrawable());
            }
            return;
        }
        if (bg instanceof DividerDrawable) {
            ((DividerDrawable) bg).setShowLine(false);
            v.invalidate();
        }
    }

    /** 一律强制纯黑的文字：抽屉底部四个标签 + 书架/文件列表的书名 + 标注条文字。 */
    private static boolean isForceBlackLabel(int id) {
        return isDrawerBottomLabel(id) || id == BOOK_NAME_TV || id == SHELF_NAME_TV
                || id == FILE_DATE_TV || id == TXT_PERCENT || isHighlightLabel(id);
    }

    /** 标注条上的 T / 下划线 / 删除线 / 波浪线 / 分享等文字或图标标签。 */
    private static boolean isHighlightLabel(int id) {
        return id == HIGHLIGHT_HB0 || id == HIGHLIGHT_HB1 || id == HIGHLIGHT_HB2
                || id == HIGHLIGHT_HB3 || id == HIGHLIGHT_SHARE;
    }

    private static boolean isPdfViewPreview(View v) {
        if (!(v instanceof ImageView)) return false;
        android.view.ViewParent p = v.getParent();
        if (!(p instanceof ViewGroup)) return false;
        ViewGroup g = (ViewGroup) p;
        for (int i = 0; i < g.getChildCount(); i++) {
            int cid = g.getChildAt(i).getId();
            if (cid == FLIP0 || cid == FLIP1 || cid == FLIP2) return true;
        }
        return false;
    }

    /** 选中文字范围两端的系统水滴角标（dot1 / dot2）。 */
    private static boolean isSelectionHandle(View v) {
        if (v == null) return false;
        int id = v.getId();
        return id == SELECT_HANDLE1 || id == SELECT_HANDLE2;
    }

    /**
     * 把 ColorTemplate 的图标位图压成「高对比纯黑」：颜色置黑，并把 alpha 归一化，
     * 让最不透明处达到 255。分享图标 tip_share2 原生最大 alpha 只有 172，
     * 若只保留 alpha 会因半透明而显灰；其余图标最大 alpha 224 同理。
     * 选中底色是另外用 drawRoundRect 画的，不受这里影响。
     */
    private static android.graphics.Bitmap tintBitmapBlack(android.graphics.Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        android.graphics.Bitmap out = android.graphics.Bitmap.createBitmap(
                w, h, android.graphics.Bitmap.Config.ARGB_8888);
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int maxA = 0;
        for (int i = 0; i < px.length; i++) {
            int a = (px[i] >>> 24) & 0xFF;
            if (a > maxA) maxA = a;
        }
        float scale = maxA > 0 ? 255f / maxA : 1f;
        if (scale > 3f) scale = 3f;
        for (int i = 0; i < px.length; i++) {
            int a = (px[i] >>> 24) & 0xFF;
            px[i] = a == 0 ? 0 : (Math.min(255, Math.round(a * scale)) << 24);
        }
        out.setPixels(px, 0, w, 0, 0, w, h);
        return out;
    }

    private static void tintStyleIconField(Object view, String fieldName) {
        try {
            java.lang.reflect.Field f = view.getClass().getField(fieldName);
            android.graphics.Bitmap b = (android.graphics.Bitmap) f.get(view);
            if (b == null || b.isRecycled() || b.getWidth() <= 0 || b.getHeight() <= 0) return;
            if (sTintedStyleIcons.containsKey(b)) return;
            android.graphics.Bitmap out = tintBitmapBlack(b);
            f.set(view, out);
            sTintedStyleIcons.put(b, Boolean.TRUE);
            sTintedStyleIcons.put(out, Boolean.TRUE);
        } catch (Throwable ignored) {}
    }

    /** 颜色选择器里的色块必须保留原色，否则 FFFFFF 会被改成黑、调色板全黑。 */
    private static boolean isColorSwatchId(int id) {
        for (int i = 0; i < COLOR_SWATCH_IDS.length; i++) {
            if (id == COLOR_SWATCH_IDS[i]) return true;
        }
        return false;
    }

    /** 高亮设置弹窗里的功能色块：保留 App 设的原生彩色，不加黑白框。 */
    private static boolean isHlPreset(int id) {
        for (int i = 0; i < HL_PRESET_IDS.length; i++) {
            if (id == HL_PRESET_IDS[i]) return true;
        }
        return false;
    }

    private static boolean isColorSwatch(View v) {
        if (v == null) return false;
        if (isColorSwatchId(v.getId())) return true;
        String n = v.getClass().getName();
        return n.contains("ColorPickerView") || n.contains("ColorTemplate");
    }

    private static boolean isDrawerBottomLabel(int id) {
        return id == DRAWER_OPT_TV || id == DRAWER_ABOUT_TV
                || id == DRAWER_DAY_TV || id == DRAWER_EXIT_TV;
    }

    private static boolean isDrawerBottomText(CharSequence cs) {
        if (cs == null) return false;
        String s = cs.toString().trim();
        return s.equals("设置选项") || s.equals("软件说明")
                || s.equals("晚上模式") || s.equals("退出");
    }

    /**
     * 文件列表路径下拉里的辅助文字：App 用 #9e9e9e 灰色，墨水屏上太淡。
     * 「(剩余: ... 全部: ...)」「+(选项)」与快速访问列表里的绝对路径都要压黑。
     */
    private static boolean isForcedBlackText(CharSequence cs) {
        if (cs == null) return false;
        String s = cs.toString().trim();
        if (s.startsWith("/storage/") || s.startsWith("/sdcard/")) return true;
        // App 用 Html.fromHtml("Ext-SdCard<font color=#9e9e9e> (path)</font>") 生成这行：
        // 整串以带连字符的 "Ext-SdCard" 开头（不是 ExtSdCard），括号里的绝对路径是
        // 灰色 ForegroundColorSpan，必须命中后交给 blackenForegroundSpans 压成纯黑。
        if (s.startsWith("ExtSdCard") || s.startsWith("Ext-SdCard")) return true;
        // 高亮设置弹窗里的三个复选项（用户要求纯黑，避免 App 重设成灰白）：
        // 使用最后标注类型来高亮文字(&TS) / 允许长按+拖动操作直接标注文本 /
        // 高亮显示本书所有的 …
        if (s.startsWith("使用最后标注类型来高亮文字")
                || s.startsWith("允许长按+拖动操作直接标注文本")
                || s.startsWith("高亮显示本书所有的")) return true;
        return s.contains("剩余") || s.contains("全部:") || s.contains("全部：")
                || (s.startsWith("+") && s.contains("选项"))
                || s.equals("(选项)") || s.equals("选项");
    }

    /** 抽屉底部「设置选项 / 软件说明 / 晚上模式 / 退出」等文字改成纯黑。 */
    private static void blackenDrawerLabels(View v) {
        try {
            if (!(v instanceof ViewGroup)) return;
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c instanceof TextView) {
                    ((TextView) c).setTextColor(BLACK);
                } else if (c instanceof ViewGroup) {
                    blackenDrawerLabels(c);
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 抽屉底部四个按钮（含「最近阅读」那一格）外面已经有整排圆角方框，
     * 按钮自己再描一遍边就成了「方框里套小方框」。只去掉这几个直接子项的描边，
     * 抽屉里其它按钮（最近阅读 / 我的书架等）保持原来的包裹不变。
     */
    private static void stripDrawerButtonOutlines(View v) {
        if (!(v instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            c.setTag(TAG_KEY_NO_OUTLINE, Boolean.TRUE);
            Drawable bg = c.getBackground();
            if (bg != null) c.setBackground(clearStroke(bg));
        }
    }

    /** id/button0~button4：抽屉上部「最近阅读 / 我的书架 / 我的文件 / 网上书店 / 书签」。 */
    private static boolean isDrawerMenuButton(int id) {
        return id >= DRAWER_BTN0 && id <= DRAWER_BTN4;
    }

    /** 结构判断：同时含 priorB2 / nextB2 的容器 = 阅读进度条行（id/sv 是通用名不能直接用）。 */
    private static boolean isReaderSeekRow(ViewGroup g) {
        boolean hasPrior = false, hasNext = false;
        for (int i = 0; i < g.getChildCount(); i++) {
            int cid = g.getChildAt(i).getId();
            if (cid == PRIOR_B2) hasPrior = true;
            if (cid == NEXT_B2) hasNext = true;
        }
        return hasPrior && hasNext;
    }

    /**
     * 主页分区行（最近阅读 / 我的珍藏 / 我的文件 / 网上书库）的根节点：
     * main_dash_item.xml 是 ConstraintLayout，含 id/more2（右侧箭头）子项。
     * 这些行的箭头 / 齿轮 / 文字按钮原生无框，模块通用描边给它们套了圈。
     * id/iv、id/more、id/calendar 都是通用名，不能按 id 判断，改用结构特征。
     */
    private static boolean isDashItemRoot(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) {
            if (g.getChildAt(i).getId() == DASH_MORE2) return true;
        }
        return false;
    }

    /** 沿父链向上找：v 是否位于主页分区行内（应对 setBackground 早于扫描）。 */
    private static boolean isInsideDashItem(View v) {
        View p = v;
        for (int depth = 0; depth < 6 && p != null; depth++) {
            if (p instanceof ViewGroup && isDashItemRoot((ViewGroup) p)) return true;
            android.view.ViewParent parent = p.getParent();
            p = (parent instanceof View) ? (View) parent : null;
        }
        return false;
    }

    /** 10.9 本地文件页 / 多选栏的「无框容器」：命中后整棵子树都不该有描边。 */
    private static boolean isFileNoOutlineContainer(int id) {
        for (int i = 0; i < FILE_NO_OUTLINE_CONTAINERS.length; i++) {
            if (id == FILE_NO_OUTLINE_CONTAINERS[i]) return true;
        }
        // 多选栏：原生是一整条圆角白底 + 无框文字按钮，主题给按钮和容器都描了黑边，
        // 出现「按钮各自方框 + 右侧整体外框 + 显示不全」。按容器去框恢复原生。
        if (id == MSELECT_BAR || id == MPASTE_BAR) return true;
        return false;
    }

    /** 沿父链向上找：v 是否位于某个无框容器内（应对 setBackground 早于扫描）。 */
    private static boolean isInsideFileNoOutline(View v) {
        View p = v;
        for (int depth = 0; depth < 8 && p != null; depth++) {
            if (isFileNoOutlineContainer(p.getId())) return true;
            android.view.ViewParent parent = p.getParent();
            p = (parent instanceof View) ? (View) parent : null;
        }
        return false;
    }

    /** 阅读页顶/底工具栏的专用按钮 id：这些按钮不该有黑框。 */
    private static boolean isToolNoOutline(int id) {
        for (int i = 0; i < TOOL_NO_OUTLINE_IDS.length; i++) {
            if (id == TOOL_NO_OUTLINE_IDS[i]) return true;
        }
        return false;
    }

    /**
     * 阅读设置页（控制 / 其它 / 可视选项）里原生无框、不该被通用逻辑套药丸框的控件：
     *  ① 齿轮设置按钮：ImageButton + style SwitchImageButton（android:tag="force"，
     *     background = ?selectableItemBackgroundBorderless），共 30+ 处分布四个 pref_* 布局；
     *  ② 可视选项里的「透明度」/「字体粗细」两个 TextView（?selectableItemBackground）。
     * 用 tag + id 双重识别，不依赖脆弱的固定 id 列表；只清 stroke、保留白底与图标。
     */
    private static boolean isPrefNoOutline(View v) {
        if (v == null) return false;
        int id = v.getId();
        for (int i = 0; i < PREF_NO_OUTLINE_IDS.length; i++) {
            if (id == PREF_NO_OUTLINE_IDS[i]) return true;
        }
        // 齿轮：ImageButton 且资源 style 打的 tag="force"（模块用 setTag(int,...) 存自己的
        // 标记，不占这个字符串 tag，读它安全）。
        if (v instanceof android.widget.ImageButton
                && "force".equals(v.getTag())) return true;
        return false;
    }

    /**
     * 去掉工具栏整行 / 抽屉上部菜单里每个按钮自身的多余黑框。
     * 10.9 的这些按钮用系统 selector 做 background，被 bgDrawable 统一描了边，
     * 而原生 10.8 与关闭主题时都没有框；这里只清它们的 stroke，白底填充和
     * 黑白图标都保留。对容器本身及其直接子项都打 NO_OUTLINE，保证
     * setBackground hook 之后再补描边时也被 clearStroke 拦下。
     */
    private static void stripToolOutlines(ViewGroup g) {
        markNoOutline(g);
        for (int i = 0; i < g.getChildCount(); i++) {
            markNoOutline(g.getChildAt(i));
        }
    }

    private static void markNoOutline(View v) {
        if (v == null || Boolean.TRUE.equals(v.getTag(TAG_KEY_NO_OUTLINE))) return;
        // 文件行必须保留原生 background：它的浅灰描边是原生样式，选中时 App 换成
        // 高亮色。给行打 NO_OUTLINE 会清掉高亮（长按不显选中），所以整行跳过。
        if (v.getId() == FILE_ROW_LAYOUT) return;
        v.setTag(TAG_KEY_NO_OUTLINE, Boolean.TRUE);
        Drawable bg = v.getBackground();
        if (bg != null) {
            // 阅读设置页的提示文字（tag=ignore + TextView）：原生 ?selectableItemBackground
            // 被通用逻辑描边后，只清 stroke 会在左侧留弧线残影；直接全透明最干净。
            if (isPrefNoOutline(v) && "ignore".equals(v.getTag())) {
                v.setBackground(new ColorDrawable(Color.TRANSPARENT));
            } else {
                v.setBackground(clearStroke(bg));
            }
        }
    }

    /**
     * 「目录」弹窗底部工具条（id/bottomToolbar）原生被主题套了一个白色黑描边
     * 圆角大框，包住筛选 / 章节名 / 搜索 / 设置四个图标，还压住上面最后一行目录。
     * 原生无框，这里把整条背景设为全透明；打标后 bgDrawable 透传，防止 App
     * 后续 setBackground 又被通用逻辑描边。
     */
    private static void stripCatalogToolbar(View v) {
        if (v == null || Boolean.TRUE.equals(v.getTag(TAG_KEY_CAT_TOOLBAR))) return;
        v.setTag(TAG_KEY_CAT_TOOLBAR, Boolean.TRUE);
        v.setBackground(new ColorDrawable(Color.TRANSPARENT));
    }

    /** 递归给整棵子树打无框标记（本地文件页容器用；避免逐个控件漏掉）。 */
    private static void markNoOutlineTree(ViewGroup g) {
        markNoOutline(g);
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            markNoOutline(c);
            if (c instanceof ViewGroup) markNoOutlineTree((ViewGroup) c);
        }
    }

    /**
     * 抽屉上部菜单项的选中背景：App H3() 给选中项 setBackground 一个纯黑实心
     * GradientDrawable（圆角胶囊），未选中则 setBackground 透明。主题把文字 /
     * 图标改黑后，黑底黑字完全看不见。这里把黑色实心填充翻成白底黑描边，
     * 保留选中态的视觉区分；非黑色的情况退回 clearStroke（去框保留填充）。
     */
    private static Drawable fixDrawerSelectedBg(Drawable d, boolean activated) {
        if (d instanceof GradientDrawable) {
            GradientDrawable g = (GradientDrawable) d.mutate();
            if (activated) {
                // 选中：白底黑描边胶囊，替代 App 的纯黑实心背景（黑底黑字看不见）。
                g.setColor(WHITE);
                g.setStroke(2, BLACK);
            } else {
                // 未选中：透明底、无描边（App 本来就是透明，显式清一遍防残留）。
                g.setColor(Color.TRANSPARENT);
                g.setStroke(0, Color.TRANSPARENT);
            }
            return g;
        }
        if (d instanceof StateListDrawable) {
            StateListDrawable s = (StateListDrawable) d.mutate();
            for (int i = 0; i < s.getStateCount(); i++) {
                Drawable child = s.getStateDrawable(i);
                if (child instanceof GradientDrawable) {
                    GradientDrawable g = (GradientDrawable) child;
                    g.setColor(activated ? WHITE : Color.TRANSPARENT);
                    g.setStroke(activated ? 2 : 0, activated ? BLACK : Color.TRANSPARENT);
                }
            }
            return s;
        }
        return d;
    }

    /** 把 drawable 的描边去掉，保留白色填充；StateListDrawable 逐个 child 处理。 */
    private static Drawable clearStroke(Drawable d) {
        if (d instanceof GradientDrawable) {
            GradientDrawable g = (GradientDrawable) d.mutate();
            g.setStroke(0, Color.TRANSPARENT);
            return g;
        }
        if (d instanceof StateListDrawable) {
            StateListDrawable s = (StateListDrawable) d.mutate();
            for (int i = 0; i < s.getStateCount(); i++) {
                Drawable child = s.getStateDrawable(i);
                if (child instanceof GradientDrawable) {
                    ((GradientDrawable) child).setStroke(0, Color.TRANSPARENT);
                }
            }
            return s;
        }
        return d;
    }

    /** 「界面语言」整行原来是 64dp 高，压到 52dp 与相邻开关行协调。 */
    private static void shrinkLanguageRow(ViewGroup row) {
        try {
            if (Boolean.TRUE.equals(row.getTag(TAG_KEY_LANG_SHRUNK))) return;
            ViewGroup.LayoutParams lp = row.getLayoutParams();
            if (lp == null) return;
            int target = dp(row.getResources(), 52);
            if (lp.height > target) lp.height = target;
            row.setLayoutParams(lp);
        } catch (Throwable ignored) {}
    }

    /**
     * 「界面语言 System」下拉原样式 match_parent 宽 + 64dp 高的 holo 大框，
     * 比下面的备份/恢复按钮大一圈。改为内容宽 + 40dp 高 + 细黑边白底胶囊。
     */
    private static void shrinkLanguageSpinner(View v) {
        try {
            if (Boolean.TRUE.equals(v.getTag(TAG_KEY_LANG_SHRUNK))) return;
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp == null) return;
            Resources res = v.getResources();
            // PrefControlSpinner 样式带 layout_weight=8：只要 weight 还在，
            // LinearLayout 就会把整行剩余宽度都塞给它，WRAP_CONTENT 根本不生效。
            lp.width = dp(res, 160);
            lp.height = dp(res, 40);
            if (lp instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) lp;
                llp.weight = 0f;
                llp.setMargins(dp(res, 8), 0, dp(res, 12), 0);
            }
            v.setLayoutParams(lp);
            v.setMinimumWidth(0);
            v.setPadding(dp(res, 14), 0, dp(res, 14), 0);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(res, 14));
            g.setColor(WHITE);
            g.setStroke(2, BLACK);
            v.setBackground(g);
            v.setTag(TAG_KEY_LANG_SHRUNK, Boolean.TRUE);
        } catch (Throwable ignored) {}
    }

    /**
     * 可视选项「透明度」「字体粗细」：原生 160dp 宽大按钮 + 通用大框，遮住下方内容。
     * 按 img/pmLanguage 同款做法缩成贴合文字的小胶囊（约 60dp×24dp 白底细黑边），
     * 不是完全去框——保留可点按的视觉提示，也不再遮挡下面一行。
     * 底部留 8dp 间距，避免胶囊下沿被卡片底边横线截断。
     */
    private static void shrinkVisualPill(View v) {
        try {
            if (Boolean.TRUE.equals(v.getTag(TAG_KEY_VIS_PILL))) return;
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp == null) return;
            Resources res = v.getResources();
            lp.width = dp(res, 60);
            lp.height = dp(res, 24);
            if (lp instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams llp = (LinearLayout.LayoutParams) lp;
                llp.weight = 0f;
            }
            if (lp instanceof ViewGroup.MarginLayoutParams) {
                ((ViewGroup.MarginLayoutParams) lp).bottomMargin = dp(res, 8);
            }
            v.setLayoutParams(lp);
            v.setMinimumWidth(0);
            v.setPadding(dp(res, 3), 0, dp(res, 3), 0);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(res, 8));
            g.setColor(WHITE);
            g.setStroke(2, BLACK);
            v.setBackground(g);
            v.setTag(TAG_KEY_VIS_PILL, Boolean.TRUE);
        } catch (Throwable ignored) {}
    }

    private static GradientDrawable pill(int w, int h, int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(h / 2f);
        g.setSize(w, h);
        g.setColor(fill);
        if (stroke != 0) g.setStroke(2, stroke);
        return g;
    }

    private static GradientDrawable disc(int size, int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setSize(size, size);
        g.setColor(fill);
        return g;
    }

    private static int dp(Resources res, int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, res.getDisplayMetrics());
    }

    private static void tint(Drawable d, int color) {
        if (d == null) return;
        try {
            d.mutate().setColorFilter(color, PorterDuff.Mode.SRC_IN);
        } catch (Throwable ignored) {}
    }

    private static void tintBlack(Drawable d) {
        tint(d, BLACK);
    }

    private static boolean isFab(View v) {
        int id = v.getId();
        return id == FAB_LAY || id == FAB_BOTTOM || id == FAB_ICON
                || v.getClass().getName().contains("FloatingActionButton");
    }

    private static boolean isCoverView(View v) {
        if (isCoverClass(v)) return true;
        Drawable d = ((ImageView) v).getDrawable();
        return d != null && (d.getIntrinsicWidth() > 400 || d.getIntrinsicHeight() > 400);
    }

    /** 只看 View 类型：Shelf / Drawee 这类才是真封面；徽标图标虽然位图 512x512，
     *  但显示尺寸只有 64~108，不能按 intrinsic 判封面，否则会被漏掉。 */
    private static boolean isCoverClass(View v) {
        String n = v.getClass().getName();
        return n.contains("Shelf") || n.contains("Cover") || n.contains("BookImage")
                || n.contains("Drawee") || n.contains("Photo");
    }

    private static boolean looksLikeBlueBadge(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0 || w > 200 || h > 200) return false;
        if (Math.abs(w - h) > Math.min(w, h) / 6) return false;
        // 真实书籍封面四角不透明，默认 EPUB 徽标是圆形、四角透明；
        // 这一条能避免「带图的封面被反色 / 白底黑字化」。
        int corner = 2;
        if (Color.alpha(b.getPixel(corner, corner)) > 40
                || Color.alpha(b.getPixel(w - 1 - corner, corner)) > 40
                || Color.alpha(b.getPixel(corner, h - 1 - corner)) > 40
                || Color.alpha(b.getPixel(w - 1 - corner, h - 1 - corner)) > 40) return false;
        int step = Math.max(1, Math.min(w, h) / 20);
        int blue = 0, light = 0, total = 0;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int c = b.getPixel(x, y);
                if (Color.alpha(c) < 8) continue;
                total++;
                if (isChromatic(c) && Color.blue(c) > Color.red(c) + 30) blue++;
                else if (lum(c) > 190) light++;
            }
        }
        return total > 0 && blue * 100 / total > 25 && light * 100 / total > 3;
    }

    private static void recolorInPlace(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = Color.alpha(c);
            if (a < 8) { px[i] = 0; continue; }
            if (isChromatic(c) && Color.blue(c) > Color.red(c) + 30) {
                // 蓝/青色圆底（ai* 格式图标的圆底）→ 白
                px[i] = Color.argb(a, 255, 255, 255);
            } else if (lum(c) > 235) {
                // 纯白（文档轮廓 / 格式标签上的白字）→ 黑。
                // 阈值原为 190，但 aitxt / aiunknow 的标签底是浅灰 lum≈197、
                // 标签字是纯白 255——两者都 >190 被一起染黑，TXT 字和问号看不见，
                // 整块糊成黑饼。提到 235：浅灰底归白、纯白字归黑，对比清晰。
                // 对 aiepub 等蓝底白字图标无影响（底走彩色分支，字仍是纯白）。
                px[i] = Color.argb(a, 0, 0, 0);
            } else {
                int g = lum(c);
                px[i] = Color.argb(a, g, g, g);
            }
        }
        b.setPixels(px, 0, w, 0, 0, w, h);
    }

    // 同上：id 已由 drawableHook 开头的 resolveIds 解析。
    private static boolean isFolderIconRes(Resources res, int id) {
        return id == FOLDER_ICON;
    }

    /** 橙底白文件夹：高橙占比 + 明显白色区域 + 近方形小图，避免误伤书籍真实封面。 */
    private static boolean looksLikeOrangeFolder(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        if (w <= 0 || h <= 0 || w > 200 || h > 200) return false;
        if (Math.abs(w - h) > Math.min(w, h) / 3) return false;
        int step = Math.max(1, Math.min(w, h) / 20);
        int orange = 0, light = 0, total = 0;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int c = b.getPixel(x, y);
                if (Color.alpha(c) < 8) continue;
                total++;
                int r = Color.red(c), g = Color.green(c), bl = Color.blue(c);
                if (r > 190 && g > 90 && g < 210 && bl < 120 && r - g > 40) orange++;
                else if (lum(c) > 215) light++;
            }
        }
        return total > 0 && orange * 100 / total > 40 && light * 100 / total > 6;
    }

    /** 原地重绘位图：对象不变（Fresco inBitmap 复用安全），只换像素内容。 */
    private static void redrawFolderInPlace(Bitmap b) {
        try {
            Canvas c = new Canvas(b);
            b.eraseColor(WHITE);
            drawFolderIcon(c, new Rect(0, 0, b.getWidth(), b.getHeight()));
            logOnce("folder", "Bitmap " + b.getWidth() + "x" + b.getHeight());
        } catch (Throwable ignored) {}
    }

    /** 白底 + 纯黑矩形描边 + 黑色空心（仅描边）文件夹轮廓。 */
    private static void drawFolderIcon(Canvas c, Rect r) {
        float w = r.width(), h = r.height();
        float sw = Math.max(2f, Math.min(w, h) * 0.055f);
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(WHITE);
        fill.setStyle(Paint.Style.FILL);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setColor(BLACK);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(sw);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        float ins = sw;
        c.drawRect(r.left + ins, r.top + ins, r.right - ins, r.bottom - ins, fill);
        c.drawRect(r.left + ins, r.top + ins, r.right - ins, r.bottom - ins, stroke);
        float l = r.left + w * 0.24f, rr = r.right - w * 0.24f;
        float t = r.top + h * 0.32f, bot = r.bottom - h * 0.32f;
        float tabW = w * 0.28f, tabH = h * 0.11f;
        android.graphics.Path p = new android.graphics.Path();
        p.moveTo(l, t + tabH);
        p.lineTo(l, bot);
        p.lineTo(rr, bot);
        p.lineTo(rr, t + tabH);
        p.lineTo(l + tabW, t + tabH);
        p.lineTo(l + tabW, t);
        p.lineTo(l, t);
        p.close();
        c.drawPath(p, stroke);
    }

    private static boolean isChromatic(int c) {
        if (Color.alpha(c) < 8) return false;
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) > 24;
    }

    private static int lum(int c) {
        return (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000;
    }

    private static int bgColor(int c) {
        if (Color.alpha(c) == 0) return c;
        if (isChromatic(c)) return WHITE;
        return lum(c) <= 2 ? c : WHITE;
    }

    private static int textColor(int c) {
        if (Color.alpha(c) == 0) return c;
        if (isChromatic(c) || lum(c) > 190) return BLACK;
        return c;
    }

    private static Drawable bgDrawable(Drawable d) {
        return bgDrawable(d, null);
    }

    private static Drawable bgDrawable(Drawable d, View v) {
        if (d == null) return null;
        // 「目录」弹窗底部工具条：App 后续 setBackground 时也保持全透明，不被通用加框。
        if (v != null && (v.getId() == CATALOG_BOTTOM_TOOLBAR
                || Boolean.TRUE.equals(v.getTag(TAG_KEY_CAT_TOOLBAR)))) {
            return new ColorDrawable(Color.TRANSPARENT);
        }
        // 阅读页长按文字的标注条：原生 background 是 @drawable/hbar 深灰 9-patch，
        // 主题把白字/白图标压黑后黑底黑字不可读。按用户要求换成白底黑描边圆角框；
        // 色块由 isColorSwatch 豁免，两个 DotImageView 保持原生纯黑。
        if (v != null && v.getId() == HIGHLIGHT_BAR) {
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(v.getResources(), 6));
            g.setColor(WHITE);
            g.setStroke(Math.max(2, dp(v.getResources(), 1)), BLACK);
            try {
                android.graphics.Rect pad = new android.graphics.Rect();
                if (d.getPadding(pad)) {
                    g.setPadding(pad.left, pad.top, pad.right, pad.bottom);
                }
            } catch (Throwable ignored) {}
            return g;
        }
        // 多选顶栏背景：无论 App 设成什么深色，都压成纯白底（无描边）。
        // 否则主题把白图标染黑后会黑底黑字看不见。
        // 「文件夹快速访问列表」底部按钮：已设纯白底，原样透传，别被通用加框/去灰底覆盖。
        if (v != null && Boolean.TRUE.equals(v.getTag(TAG_KEY_WHITE_BTN))) return d;
        // 可视选项「透明度」「字体粗细」：已缩成小胶囊，透传防通用加框覆盖。
        if (v != null && Boolean.TRUE.equals(v.getTag(TAG_KEY_VIS_PILL))) return d;
        if (v != null && v.getId() == TOPBAR) return new ColorDrawable(WHITE);
        // 文件列表「行」：原生 background 就是浅灰圆角框，长按选中时 App 换成
        // 高亮色（灰底/深色描边）。这个背景必须原样透传——通用逻辑给它描黑边就成
        // 「多余方框」，clearStroke 又把选中高亮一起抹掉（长按不高亮）。
        // 行内文字 / 图标的黑白化在 applyTo 里单独处理，不依赖背景 drawable。
        if (v != null && v.getId() == FILE_ROW_LAYOUT) return d;
        // 抽屉底部那排按钮外面已经有整排方框，自身不能再描边。
        if (v != null && Boolean.TRUE.equals(v.getTag(TAG_KEY_NO_OUTLINE))) {
            // 抽屉上部菜单（button0~4）选中态：App 的 H3() 用 setBackground 设一个
            // 纯黑实心 GradientDrawable（黑底白字）。主题把文字改黑后就成了黑底黑字，
            // 看不见。这里把黑色实心填充改成白底黑描边，保住「选中」的可辨识度。
            if (isDrawerMenuButton(v.getId())) return fixDrawerSelectedBg(d, v.isActivated());
            return clearStroke(d);
        }
        // LSPatch 下 setBackground 可能早于 applyTo 打 tag：按 id 直接兜底。
        if (v != null && isDrawerMenuButton(v.getId())) {
            return fixDrawerSelectedBg(d, v.isActivated());
        }
        // 10.9 阅读工具栏按钮原生无边框，LSPatch 下扫描可能晚于 setBackground，
        // 单靠 tag 拦不住；这里按 id 再兜一层，命中就直接清描边。
        // 注意：这里不能加 isDrawerMenuButton(v.getId()) 兜底——「我的书架」(button1)
        // 的 selector 被二次 clearStroke 会把选中态染成黑色实心胶囊。抽屉去框只靠
        // applyTo 里对 button0~button4 打 tag 那一次即可（debug 版已验证正常）。
        if (v != null && isToolNoOutline(v.getId())) {
            return clearStroke(d);
        }
        // 阅读设置页齿轮 / 透明度 / 字体粗细：setBackground 可能早于 applyTo 打 tag，
        // 这里按 id + tag 即时清框（和阅读工具栏同一套兜底）。
        // 注意：提示文字（ShelfTipTitle）的原生背景是 ?selectableItemBackground，
        // clearStroke 只清 stroke、保留圆角填充，会在文字左侧留一截弧线残影；
        // 这类提示按钮直接换成全透明，让文字完整显示。
        if (isPrefNoOutline(v)) {
            if (v instanceof android.widget.TextView && v.getTag() != null
                    && "ignore".equals(v.getTag())) return new ColorDrawable(Color.TRANSPARENT);
            return clearStroke(d);
        }
        // 本地文件行右侧三点按钮（overflow1）：列表项 inflate 时 setBackground 早于
        // attach 到 mlocalList，下面的 isInsideFileNoOutline 父链此时为空、拦不住，
        // 通用逻辑就给它画的黑框；滑动时新行复用再画一遍——就是「进入页面时下面几行
        // 有框、滑动才一点点去掉」。按 id 即时清描边，和阅读工具栏同一套兜底。
        if (v != null && v.getId() == FILE_OVERFLOW) {
            return clearStroke(d);
        }
        // 10.9 本地文件页：位于无框容器内的 View 一律清描边（祖先后代判断，
        // 覆盖列表卡片 / 星标 / 三点按钮 / 搜索 / 面包屑，含异步 inflate 的情况）。
        if (v != null && isInsideFileNoOutline(v)) {
            return clearStroke(d);
        }
        // 主页分区行（箭头 / 齿轮 / 文字按钮）与最近阅读作者 / 文件类型标签：
        // 原生是 @null / 透明 selector，无框；按结构 / id 即时清描边。
        if (v != null && (isInsideDashItem(v) || v.getId() == MY_BOOK_AUTHOR)) {
            return clearStroke(d);
        }
        // 底部六按钮 / 抽屉菜单项自身无 id，改看父容器：属于这些专用容器的子项一律清框，
        // 不依赖扫描时序（LSPatch 下 ViewStub inflate 可能晚于 scan）。
        if (v != null && v.getParent() instanceof View) {
            int pid = ((View) v.getParent()).getId();
            // 只认这两个专用容器；千万别加 isDrawerMenuButton(pid)——
            // 那会命中「我的书架」展开列表里的子项，把它们清成黑色实心胶囊。
            if (pid == READ_BTN_ROW || pid == DRAWER_BTN_LAY) {
                return clearStroke(d);
            }
        }
        // 进度条行容器（id/sv，通用名）在 LSPatch 下自身被描边形成大圆角框；
        // 用结构特征识别（同时含上一章/下一章子项），清掉它的描边。
        if (v instanceof ViewGroup && isReaderSeekRow((ViewGroup) v)) {
            return clearStroke(d);
        }
        if (d instanceof ColorDrawable) {
            int c = ((ColorDrawable) d).getColor();
            int n = bgColor(c);
            return n == c ? d : new ColorDrawable(n);
        }
        if (d instanceof StateListDrawable) {
            StateListDrawable s = (StateListDrawable) d;
            for (int i = 0; i < s.getStateCount(); i++) {
                Drawable child = s.getStateDrawable(i);
                if (!(child instanceof GradientDrawable)) continue;
                GradientDrawable g = (GradientDrawable) child;
                try {
                    int[] colors = g.getColors();
                    boolean on = colors != null && colors.length > 0 && isChromatic(colors[0]);
                    if (on) g.setColor(BLACK);
                    else {
                        int c0 = (colors != null && colors.length > 0) ? colors[0] : 0;
                        // 透明 selector（?selectableItemBackground / Borderless 的 ripple）
                        // 原生无边框：主页分区箭头 / 齿轮、最近阅读作者 / 文件类型标签
                        // 全靠它。给它描边会冒出一堆多余方框，因此保持透明、只清旧 stroke。
                        if (Color.alpha(c0) < 8 || lum(c0) <= 2) {
                            g.setStroke(0, Color.TRANSPARENT);
                        } else {
                            g.setColor(WHITE); g.setStroke(2, BLACK);
                        }
                    }
                } catch (Throwable ignored) {}
            }
            return d;
        }
        if (d instanceof GradientDrawable) {
            try {
                GradientDrawable g = (GradientDrawable) d;
                int[] colors = g.getColors();
                boolean keep = colors != null && colors.length > 0
                        && (Color.alpha(colors[0]) < 8 || lum(colors[0]) <= 2);
                if (!keep) {
                    g.setColor(WHITE);
                    g.setStroke(2, BLACK);
                }
            } catch (Throwable ignored) {}
            return d;
        }
        // 小尺寸灰色图标（面包屑小三角、下拉箭头等）：原地染成纯黑。
        // 只针对位图 / 矢量类，避免误伤 MaterialShapeDrawable 等自定义形状。
        String n = d.getClass().getName();
        if (n.contains("BitmapDrawable") || n.contains("VectorDrawable")
                || n.contains("NinePatchDrawable")) {
            int w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight();
            if (w > 0 && h > 0 && w <= 96 && h <= 96) {
                try {
                    d.mutate().setColorFilter(BLACK, PorterDuff.Mode.SRC_IN);
                } catch (Throwable ignored) {}
            }
        }
        return d;
    }

    private static void hook(ClassLoader cl, String cls, String method, Object... args) {
        try {
            XposedHelpers.findAndHookMethod(cls, cl, method, args);
        } catch (Throwable t) {
            XposedBridge.log(TAG + ": hook " + cls + "." + method + " failed: " + t);
        }
    }

    private static void tryHook(ClassLoader cl, String cls, String method, Object... args) {
        try {
            XposedHelpers.findAndHookMethod(cls, cl, method, args);
        } catch (Throwable ignored) {}
    }

    /**
     * 「按年统计」弹窗（10.9 = w2/R4）里的 MPAndroidChart 柱状图/折线/图例用 #FF0000，
     * 纯红在灰度墨水屏上渲染成中灰、偏淡。仅在 R4 存活期间把红色 Paint 压成纯黑，
     * 避免影响阅读页搜索高亮等合法红色。类名探测：找不到就跳过，不影响其它功能。
     */
    private static volatile int sYearStatsDepth = 0;
    private static void hookYearStatsChart(ClassLoader cl) {
        final String[] dlgCls = {"w2.R4"};
        String found = null;
        for (String c : dlgCls) {
            try { Class.forName(c, false, cl); found = c; break; } catch (Throwable ignored) {}
        }
        if (found == null) return;
        final String cls = found;
        hook(cl, cls, "onCreate", android.os.Bundle.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                sYearStatsDepth++;
            }
        });
        hook(cl, cls, "dismiss", new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (sYearStatsDepth > 0) sYearStatsDepth--;
            }
        });
        // Paint.setColor：图表柱子 / 折线 / 图例方块都走这里。
        hook(cl, "android.graphics.Paint", "setColor", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (sYearStatsDepth <= 0) return;
                int c = (Integer) p.args[0];
                if (isChartRed(c)) p.args[0] = BLACK;
            }
        });
        // Color.parseColor("#FF0000")：DataSet 颜色可能走这里解析。
        hook(cl, "android.graphics.Color", "parseColor", String.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (sYearStatsDepth <= 0) return;
                try {
                    Object r = p.getResult();
                    if (r instanceof Integer && isChartRed((Integer) r)) p.setResult(BLACK);
                } catch (Throwable ignored) {}
            }
        });
    }

    /** 图表红：高 R、低 G/B（含 #FF0000 及相近的亮红），不含橙色/粉色。 */
    private static boolean isChartRed(int c) {
        if (Color.alpha(c) < 200) return false;
        int r = Color.red(c), g = Color.green(c), b = Color.blue(c);
        return r >= 200 && g <= 90 && b <= 90;
    }

    /**
     * 阅读页章节标题强制纯黑（独立开关 title_black）。
     * 静读天下 10.9 正文由 com.flyersoft.staticlayout.MRTextView 自绘，章节标题的
     * 颜色来自书籍内置 CSS（如蓝色 #4xx），不走 TextView.setTextColor，模块通用文本
     * 黑白化够不到。这里在 MRTextView.onDraw 期间拦截：
     *  ① before：把该 View 的 TextPaint（公开字段 N）当前色压黑；
     *  ② Paint.setColor 只压「字段 N 这个 TextPaint」的颜色，覆盖布局按 Span 逐段设色。
     * 关键：不能把 onDraw 期间所有 Paint 都压黑——高亮 / 下划线等由独立新建 Paint 用
     * NoteInfo.highlightColor 设色，旧实现会把用户选的高亮色连带压成纯黑。
     * 用栈保存嵌套 onDraw 的 TextPaint，避免多层 View 绘制时互相串色。
     */
    private static volatile int sTitleDrawDepth = 0;
    private static final java.util.ArrayList<android.graphics.Paint> sTitlePaints =
            new java.util.ArrayList<android.graphics.Paint>();
    private static void hookChapterTitle(ClassLoader cl) {
        sTitlePaints.clear();
        String mrt = null;
        try {
            Class<?> c = Class.forName("com.flyersoft.staticlayout.MRTextView", false, cl);
            if (c != null) mrt = c.getName();
        } catch (Throwable ignored) {}
        if (mrt == null) {
            XposedBridge.log(TAG + ": title-black 跳过：MRTextView 不存在");
            return;
        }
        final String cls = mrt;
        XC_MethodHook drawHook = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                sTitleDrawDepth++;
                android.graphics.Paint tp = null;
                try {
                    Object v = p.thisObject;
                    java.lang.reflect.Field f = v.getClass().getField("N");
                    Object o = f.get(v);
                    if (o instanceof android.graphics.Paint) {
                        tp = (android.graphics.Paint) o;
                        tp.setColor(BLACK);
                    }
                } catch (Throwable ignored) {}
                sTitlePaints.add(tp);
            }
            @Override protected void afterHookedMethod(MethodHookParam p) {
                if (sTitleDrawDepth > 0) sTitleDrawDepth--;
                try {
                    if (!sTitlePaints.isEmpty()) {
                        sTitlePaints.remove(sTitlePaints.size() - 1);
                    }
                } catch (Throwable ignored) {}
            }
        };
        hook(cl, cls, "onDraw", android.graphics.Canvas.class, drawHook);
        hook(cl, "android.graphics.Paint", "setColor", int.class, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (sTitleDrawDepth <= 0 || sTitlePaints.isEmpty()) return;
                android.graphics.Paint cur = sTitlePaints.get(sTitlePaints.size() - 1);
                // 只动正文 TextPaint；高亮 / 下划线等独立 Paint 必须保留用户选的颜色。
                if (cur == null || p.thisObject != cur) return;
                int c = (Integer) p.args[0];
                // 只压彩色（含纯白：防止白字在白底看不见）；黑/灰保持。
                if (isChromatic(c) || lum(c) > 200) p.args[0] = BLACK;
            }
        });
        XposedBridge.log(TAG + ": title-black hook installed (" + cls + ")");
    }

    /**
     * Android 12+ 拒收 blend tint：hook Drawable.setTintBlendMode(BlendMode)，
     * 对模块自绘的 Drawable 吞掉调用（否则黑白描边被 AppCompat 整块染色）。
     * 用反射取 BlendMode.class 而不是直接 import——Android 8 (API 26) 无此类，
     * 直接引用会让 Drawable 子类在类验证时崩溃；这里取不到就整体跳过（API<29 本就没这方法）。
     */
    private static void hookTintBlendMode(ClassLoader cl) {
        try {
            final Class<?> blend = Class.forName("android.graphics.BlendMode");
            XposedHelpers.findAndHookMethod(
                    "android.graphics.drawable.Drawable", cl, "setTintBlendMode",
                    blend, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam p) {
                            try {
                                Object self = p.thisObject;
                                if (self != null && self.getClass().getName()
                                        .startsWith("com.moonreader.ink.")) {
                                    p.setResult(null); // 拒收，不执行原染色逻辑
                                }
                            } catch (Throwable ignored) {}
                        }
                    });
        } catch (Throwable ignored) {
            // API<29：Drawable 没有 setTintBlendMode / 无 BlendMode 类，跳过即可。
        }
    }

    /** 面包屑小三角：替换 R.drawable.arrow2 的纯黑 chevron（bounds 由 App 调用 setBounds 设置）。 */
    private static class ChevronDrawable extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        ChevronDrawable() {
            paint.setColor(BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            if (r.width() <= 0 || r.height() <= 0) return;
            paint.setStrokeWidth(Math.max(2f, r.height() * 0.09f));
            android.graphics.Path path = new android.graphics.Path();
            float x1 = r.left + r.width() * 0.32f;
            float x2 = r.left + r.width() * 0.68f;
            float y1 = r.top + r.height() * 0.22f;
            float ym = r.centerY();
            float y2 = r.bottom - r.height() * 0.22f;
            path.moveTo(x1, y1);
            path.lineTo(x2, ym);
            path.lineTo(x1, y2);
            c.drawPath(path, paint);
        }

        @Override public int getIntrinsicWidth() { return 24; }
        @Override public int getIntrinsicHeight() { return 48; }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** CheckBox：未选中白底纯黑边空心方框；选中黑框内基本铺满黑色小方块。 */
    private static class CheckBoxDrawable extends Drawable {
        final boolean checked;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);

        CheckBoxDrawable(boolean checked) {
            this.checked = checked;
            fill.setColor(WHITE);
            fill.setStyle(Paint.Style.FILL);
            stroke.setColor(BLACK);
            stroke.setStyle(Paint.Style.STROKE);
            dot.setColor(BLACK);
            dot.setStyle(Paint.Style.FILL);
        }

        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            float w = r.width(), h = r.height();
            float sw = Math.max(2f, Math.min(w, h) * 0.09f);
            stroke.setStrokeWidth(sw);
            float ins = Math.max(sw, Math.min(w, h) * 0.12f);
            // 列表末项的 drawable 底部会被父容器裁剪：把方框收进 Canvas 实际
            // 可见区域内，保证四条边都完整；其它行 clip 足够大，外观不变。
            float l = r.left + ins, t = r.top + ins;
            float rr = r.right - ins, b = r.bottom - ins;
            Rect clip = c.getClipBounds();
            if (clip != null) {
                l = Math.max(l, clip.left + ins);
                t = Math.max(t, clip.top + ins);
                rr = Math.min(rr, clip.right - ins);
                b = Math.min(b, clip.bottom - ins);
            }
            if (rr <= l || b <= t) return;
            float size = Math.min(rr - l, b - t);
            rr = l + size;
            b = t + size;
            c.drawRect(l, t, rr, b, fill);
            c.drawRect(l, t, rr, b, stroke);
            if (checked) {
                float p = size * 0.22f;
                c.drawRect(l + p, t + p, rr - p, b - p, dot);
            }
        }

        @Override public int getIntrinsicWidth() { return 60; }
        @Override public int getIntrinsicHeight() { return 48; }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /**
     * 选中文字范围的两个角标：透明填充 + 纯黑描边水滴（原生是实心蓝水滴，
     * 主题原来又把它染成实心黑）。保留原生 96x116 比例，只画外轮廓。
     */
    private static class HollowHandleDrawable extends Drawable {
        private final int intrinsicW;
        private final int intrinsicH;
        private final boolean alignLeft;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

        HollowHandleDrawable(int w, int h, boolean alignLeft) {
            intrinsicW = w > 0 ? w : 48;
            intrinsicH = h > 0 ? h : 58;
            this.alignLeft = alignLeft;
            stroke.setColor(BLACK);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(Math.max(2f, intrinsicW * 0.03f));
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            float sw = stroke.getStrokeWidth();
            float l = r.left + sw / 2f, t = r.top + sw / 2f;
            float rr = r.right - sw / 2f, b = r.bottom - sw / 2f;
            float w = rr - l, h = b - t;
            if (w <= 0 || h <= 0) return;
            // 原生 ImageView bounds 是 96×116；缩小到 50% 宽 / 62% 高，
            // 并整体上移贴住文字，避免角标过大、离文字太远。
            float bw = w * 0.50f;
            float bh = h * 0.62f;
            float cx = alignLeft ? l + bw * 0.5f : rr - bw * 0.5f;
            float bl = cx - bw * 0.5f;
            float br = cx + bw * 0.5f;
            float bt = t + h * 0.06f;
            float bb = bt + bh;
            float shoulder = bt + bh * 0.24f;
            float rad = Math.min(bw * 0.28f, (bb - shoulder) * 0.45f);
            android.graphics.Path p = new android.graphics.Path();
            p.moveTo(cx, bt);
            p.lineTo(bl + bw * 0.82f, shoulder);
            p.lineTo(br - rad, shoulder);
            p.quadTo(br, shoulder, br, shoulder + rad);
            p.lineTo(br, bb - rad);
            p.quadTo(br, bb, br - rad, bb);
            p.lineTo(bl + rad, bb);
            p.quadTo(bl, bb, bl, bb - rad);
            p.lineTo(bl, shoulder + rad);
            p.quadTo(bl, shoulder, bl + rad, shoulder);
            p.lineTo(bl + bw * 0.18f, shoulder);
            p.close();
            c.drawPath(p, stroke);
        }

        @Override public int getIntrinsicWidth() { return intrinsicW; }
        @Override public int getIntrinsicHeight() { return intrinsicH; }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSPARENT; }
    }

    /** 文件夹图标：白底 + 纯黑矩形描边 + 空心文件夹（bounds 由 App setBounds 提供）。 */
    private static class FolderIconDrawable extends Drawable {
        @Override public void draw(Canvas c) {
            drawFolderIcon(c, getBounds());
            logOnce("folder", "FolderIconDrawable");
        }
        @Override public int getIntrinsicWidth() { return 96; }
        @Override public int getIntrinsicHeight() { return 96; }
        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /** 顶部栏白底 + 底部黑线；showLine=false 时只留白底（用于清理误加的分割线）。 */
    private static class DividerDrawable extends Drawable {
        private final Paint p = new Paint();
        private boolean showLine = true;

        DividerDrawable() { p.setColor(BLACK); }

        void setShowLine(boolean show) {
            showLine = show;
            invalidateSelf();
        }

        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            c.drawColor(WHITE);
            if (showLine) c.drawRect(r.left, r.bottom - 3, r.right, r.bottom, p);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    /**
     * 悬浮按钮：大白圆 + 与 F7Book 线条一致的纯黑描边，圆内居中画 F7Book.png，
     * 两者同框同比例，尺寸恢复接近原按钮。
     */
    private static class FabBookDrawable extends Drawable {
        private final Bitmap book;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(
                Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        FabBookDrawable() {
            Bitmap b = null;
            try {
                byte[] png = android.util.Base64.decode(
                        BookIconData.PNG, android.util.Base64.DEFAULT);
                b = BitmapFactory.decodeByteArray(png, 0, png.length);
            } catch (Throwable ignored) {}
            book = b;
            fill.setColor(WHITE);
            fill.setStyle(Paint.Style.FILL);
            stroke.setColor(BLACK);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(6);
        }

        @Override public void draw(Canvas c) {
            Rect r = getBounds();
            float cx = r.centerX(), cy = r.centerY();
            float rad = Math.min(r.width(), r.height()) * 0.42f;
            c.drawCircle(cx, cy, rad, fill);
            c.drawCircle(cx, cy, rad, stroke);
            if (book == null) return;
            float half = rad * 0.72f;
            Rect dst = new Rect((int) (cx - half), (int) (cy - half),
                    (int) (cx + half), (int) (cy + half));
            c.drawBitmap(book, null, dst, bmpPaint);
        }

        @Override public void setAlpha(int a) {}
        @Override public void setColorFilter(ColorFilter cf) {}
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
