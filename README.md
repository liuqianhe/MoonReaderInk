# 静读天下墨水屏模式（MoonReaderInk）

一个基于 **LSPosed / Xposed** 的 UI 适配模块：把「静读天下」阅读器里偏蓝、偏灰的界面改成适合电子墨水屏的**白底黑字**，并把 EPUB 注释弹窗里的链接文字改黑、去掉下划线。

> 个人学习与技术练习项目 · 非官方 · 非商业 · 不含目标应用任何代码或资源

---

## ⚠️ 版权与免责声明（请先阅读）

- 本项目是作者为学习 **Android View 体系、资源机制与 Xposed Hook 技术** 而编写的实验性模块，
  **仅供个人学习、研究与技术交流使用，不得用于商业用途**。
- 本项目**不是**静读天下（Moon+ Reader，包名 `com.flyersoft.moonreaderp` 等）的官方产品，
  与该应用的开发者、发行方及版权方**没有任何关联、授权或背书**。
- 本仓库**不包含**目标应用的 APK、DEX、源代码、布局文件、图片资源、字体，也不包含任何书籍内容；
  **不提供目标应用的下载、不修改、不重打包、不分发**目标应用，也不提供任何破解、去广告、
  绕过授权或版权保护的功能。
- 模块只在用户**已合法安装**目标应用的设备上通过运行时 Hook 调整界面配色与链接文字的表现，
  不改动应用本体的任何文件，也不读取或上传用户数据、书籍内容或账号信息。
- 代码中出现的包名、类名、资源名与资源 id，仅是在已安装应用上定位控件所需的兼容性信息，
  来源于运行时的公开可观察信息；相关名称、商标、代码与资源的权利**归各自权利人所有**。
  提及它们只为说明兼容范围，不构成任何授权或关联。
- 模块内嵌的书本图标（`BookIconData.java` 中的 Base64 PNG）来自开源图标站
  [Yesicon](https://yesicon.app/)。Yesicon 聚合了 200 多个开源图标集，**各图标集许可不同**
  （MIT、Apache-2.0、CC BY 4.0、ISC、Open Font License 等），权利归各自作者所有。
  **本仓库的 MIT 许可证不覆盖该图标**；使用前请在 Yesicon 上核对具体图标集及其许可与
  署名要求。该图标不含目标应用的任何素材。
- 使用第三方 Xposed / LSPosed 框架由使用者自行决定，本项目不分发该框架。
  `stubs/` 目录只是编译期的最小占位声明，运行时由框架提供真实实现，**不是官方 Xposed 库**。
- 使用本模块**可能违反目标应用的使用条款**，也可能因应用更新而失效；由此产生的设备、数据、
  账号或兼容性问题，由使用者自行承担，作者不承担任何责任。
- 本仓库**原创代码与构建脚本**采用 [MIT License](LICENSE)。该许可**仅覆盖原创部分**，
  不覆盖上述第三方图标素材、目标应用的名称 / 包名 / 资源信息，也不授予对目标应用的任何
  权利。请勿将本项目或其中涉及第三方应用的信息用于商业目的。若权利人认为仓库内容不妥，
  请通过 GitHub Issue 联系，将及时删除或调整。
- 以上声明不构成法律意见；如需公开分发或用于任何非个人学习场景，请自行确认适用法律与授权。

## 二次修改与风险说明

- 本项目**原创代码**采用 [MIT License](LICENSE)，允许在许可范围内使用、修改与再分发；
  该许可只覆盖原创代码，**不覆盖** Yesicon 图标素材，也不覆盖目标应用的名称、包名、
  资源信息或任何第三方权利。本节是**免责说明**，不是对 MIT 条款的补充限制。
- 若你基于本项目做**二次修改、重新打包、二次分发或商业化使用**（包括但不限于售卖、
  内置到收费工具箱 / ROM、挂载广告、冒充官方版本、改名后当作自有作品发布），
  **由此产生的一切后果由你自行承担，与原作者无关**，包括但不限于：
  - 与静读天下（Moon+ Reader）等第三方权利人的版权、商标、使用条款纠纷；
  - 使用者设备异常、应用无法启动、书架 / 阅读进度 / 书签 / 账号等数据丢失；
  - Hook 兼容性导致的界面错乱、功能失效、账号异常；
  - 任何索赔、行政处罚、法律责任或经济损失。
- 原作者不对任何二改版本提供担保、维护、更新或技术支持，也不认可其内容与宣传。
- 二次分发时须保留 `LICENSE` 与本仓库的版权声明，**明确标注「非官方 / 已修改」**，
  不得暗示官方背书，不得移除模块「关于」页及本免责说明。
- 本模块不提供破解、去广告、绕过授权或版权保护的能力；把它改造成此类用途的行为
  与原作者无关，且可能违反适用法律与目标应用条款。
- 以学习、研究为目的在本地修改自用不受影响；涉及公开分发或商业使用前，
  请自行确认适用法律、第三方授权与免责范围。本说明不构成法律意见。

---

## 功能

> 当前版本 **2.0（versionCode 10）**。已适配静读天下 **10.9**（原版）与 **10.8**（共存版），
> 两条加载路径均已真机验证：LSPosed 外挂模块、LSPatch 内置（integrated）模块。
> v2.0 主要修复：10.9 阅读页 / 抽屉多余黑框、抽屉选中项黑底黑字、Android 16 / LSPatch 下
> 徽标被补着色成实心块；10.9 链接 Hook 与字体屏蔽的类名混淆适配。

| 功能         | 说明                                                                                                                                        |
| ------------ | ------------------------------------------------------------------------------------------------------------------------------------------- |
| 链接 Hook    | 把 EPUB 注释弹窗里 `Html.fromHtml()` 生成的原生 `URLSpan` 换成自定义 Span，跟随 App 自身的「链接颜色」并去掉下划线，保留点击            |
| 墨水屏主题   | 彩色 / 灰阶背景转纯白、文字与图标转黑，状态栏改白底黑图标，顶部加黑色分割线，开关 / 单选 / 分段按钮换成黑白样式，蓝色默认封面与悬浮按钮重绘 |
| 屏蔽系统字体 | 全局功能：字体列表只留用户目录里的 ttf/otf，隐藏 sans-serif / Calluna 等系统内置字体；不受目标包名 / 主题限制 |
| 总开关       | 一键停用上面所有功能；关闭后模块一个 hook 都不注册                                                                                          |
| 模块设置入口 | 在目标 App「设置选项」页最底部加入口；无 Root / LSPatch 场景模块未单独安装时，直接在目标 App 内弹出设置面板                                 |

四个功能各有独立开关，默认全部开启。屏蔽系统字体是全局功能，其它三个作用于两个目标包。开关读取优先级：
**系统属性 > 目标 App 内嵌面板 > 模块设置页 > 默认开启**。默认作用域（推荐列表）包含原版
`com.flyersoft.moonreaderp` 与改包名的共存版 `com.flyersoft.moonreaderps`，两者互不干扰。

## 环境要求与构建

| 依赖        | 说明                                                                                                           |
| ----------- | -------------------------------------------------------------------------------------------------------------- |
| Python      | 3.9+，仅标准库                                                                                                 |
| JDK         | 17（需要 `java` / `javac` / `keytool`）                                                                  |
| Android SDK | 任一 `platforms/android-33`（或更高）的 `android.jar`、`build-tools` 35.0.0（或含 `aapt2` 的其它版本） |

工具链按顺序自动查找，可用环境变量覆盖：

| 变量                                                          | 用途                                 |
| ------------------------------------------------------------- | ------------------------------------ |
| `JAVA_HOME` / `MRI_JDK_BIN`                               | JDK 根目录 / 直接指向 `bin`        |
| `ANDROID_HOME` / `ANDROID_SDK_ROOT` / `MRI_ANDROID_SDK` | Android SDK 根目录                   |
| `MRI_BUILD_TOOLS`                                           | 指定 build-tools 版本，如 `35.0.0` |

仓库本身不含任何个人路径或凭据。

```bash
python build.py              # 调试版 -> out/MoonReaderInk-debug.apk
python build.py --release    # 正式版 -> out/MoonReaderInk-release.apk
```

链路：`javac` → `d8` → `aapt2` → `zipalign` → `apksigner`，最后校验签名与
`assets/xposed_init`。

**签名说明**

- 正式版需要自备 `keys/release.properties`（**不入库**）：

  ```properties
  storeFile=release.keystore
  keyAlias=your-alias
  storePassword=your-store-password
  keyPassword=your-key-password
  ```
- `keys/`、`*.keystore`、`*.jks`、`release.properties` 与 `local.properties`
  均已被 `.gitignore` 排除。**不要把任何私钥、密码或本机配置提交到仓库**；
  正式版密钥一旦丢失，已安装用户将无法升级。

## 安装与使用（有 Root）

1. 设备装有 LSPosed（或兼容的 Xposed 实现）；本项目在 Android 10 上验证。无 Root 设备见下一节。
2. 安装构建出的 APK，在框架管理器里启用模块，并**手动勾选作用域**——推荐列表
   （`res/values/arrays.xml`）只是建议值，不会自动写进已保存的作用域。
3. 强制停止并重新打开目标阅读器。
4. 在模块设置页切换三个开关：可从框架管理器的「模块设置」进入，也可从目标 App
   「设置选项」页**最底部**的「墨水屏模式 · 模块设置」进入；改动需重启目标 App 生效。
   设置页本身就是白底黑字的墨水屏样式，不需要额外配置；「关于」对话框里有可点击的
   项目主页链接（https://github.com/liuqianhe/MoonReaderInk）。

设置页里的提示是通用的 `adb shell setprop` 命令，仓库内不依赖任何外围脚本。
有 Root 时可用系统属性强制覆盖（优先级高于两个设置面板）：

```bash
adb shell setprop persist.moonreader.ink.master 0       # 总开关，0 关 / 1 开
adb shell setprop persist.moonreader.ink.link_hook 0    # 链接 Hook
adb shell setprop persist.moonreader.ink.theme 0        # 墨水屏主题
adb shell setprop persist.moonreader.ink.block_font 0    # 屏蔽系统字体（全局）
adb shell setprop persist.moonreader.ink.master ""      # 清空，交还设置页
```

## 无 Root 设备：LSPatch 等修补工具

没有 Root 的设备可以用 [LSPatch](https://github.com/LSPosed/LSPatch) 之类的工具，把本模块
**嵌入目标 App 的 APK** 后在无 Root 环境加载（便携模式），或依赖 LSPatch 管理器运行
（本地模式）。大致流程：安装 LSPatch 管理器 → 选择目标应用与修补输出目录 → 嵌入本模块
APK → 开始修补 → 安装修补后的 APK。

> **⚠️ 签名与数据丢失风险（务必先读，别直接当"升级"装）**

- 修补后的 APK 由修补工具**重新签名**，与原版应用签名不同；即使版本号一样，也**无法覆盖
  安装**，通常必须**先卸载原版、再安装修补版**。
- 即便模块内容一个字没改，**重新修补**（换修补工具版本、换管理器、重装修补器、增删模块、
  换了签名密钥 / 换了设备）也可能生成**不同的签名**。于是下次想"像升级版本那样"覆盖安装时，
  可能会因为签名不一致而失败，只能再次卸载重装。
- 卸载会清掉该应用的**本地数据**：书架、阅读进度、书签 / 笔记、账号登录状态、字体与自定义
  设置等。修补前请务必用应用自带的「备份 / 恢复」或系统 / 第三方备份工具完整备份，
  并确认备份文件**不在被卸载应用的私有目录里**；有条件先导出一份确认可恢复。
- **本项目不对任何数据丢失、账号异常、应用无法启动、签名检测导致的第三方跳转失败或设备
  问题负责**，由此产生的一切后果由使用者自行承担。不确定时请先在备用设备、共存版或无关
  紧要的账号上试。
- 修补版属于非官方修改包，部分应用会检测签名完整性；本项目不提供绕过检测的能力。

无 Root 场景下模块 APK 通常**不会作为独立应用安装**，框架管理器里也就没有「模块设置」
入口。为此本项目在目标 App「设置选项」页最底部加了 **「墨水屏模式 · 模块设置」** 条目：
点击会先尝试打开模块自身的设置页；若模块未单独安装，则直接在目标 App 进程内弹出设置面板。
内嵌面板把开关写进目标 App 自己的 SharedPreferences，Hook 用 `XSharedPreferences`
直接读取，因此**不依赖模块 APK 是否安装**。

## 目录结构

```
AndroidManifest.xml        模块声明（包名 com.moonreader.ink、Xposed 元数据、推荐作用域）
assets/xposed_init         Xposed 入口：com.moonreader.ink.Hook
src/com/moonreader/ink/
  Hook.java                入口、总开关、链接 Hook，先注册全局功能
  GlobalFonts.java         全局功能：屏蔽系统字体（不受目标包名限制）
  EInkTheme.java           墨水屏主题的全部 Hook 与自绘 Drawable
  SettingsActivity.java    模块 APK 的设置页（MODULE_SETTINGS 入口，白底黑字墨水屏样式）
  SettingsUi.java          设置页与无 Root 内嵌面板共用的纯代码黑白 UI（开关 / 关于对话框）
  BookIconData.java        内嵌书本图标（Base64 PNG，来自 Yesicon）
res/values/                应用名、模块描述、推荐作用域数组
stubs/                    Xposed API 的编译期占位声明（非官方库）
build.py                  手工构建脚本
LICENSE                    原创代码的 MIT 许可（不覆盖第三方图标）
README.md / .gitignore / .gitattributes
```

## 实现要点与已知限制

- 主题覆盖 `Resources` 取色 / `getDrawable`、View 与 TextView / ImageView 的 setter、
  状态栏，并在 `Activity.onResume`、`Dialog.show`、`View.onAttachedToWindow` 时扫描控件树。
- 蓝底白字的徽标**原地改像素**而不是替换 Bitmap 对象（Fresco 会复用 `inBitmap`）；
  MaterialButton 只做 tint 不替换 background（App 内部会强转具体类型）。
- 顶部分割线**只按资源 id** 定位面包屑容器，不用屏幕坐标判断——列表滚动后条目会滚到
  屏幕上方，按坐标猜会不断给条目误加黑线。
- 模块代码运行在目标进程里读不到自身 `res/`，因此图标以 Base64 内嵌、资源 id 同时按
  资源名解析兜底。
- 已针对静读天下 **10.8 / 10.9** 真机验证，仍属版本相关的实验性 Hook；目标应用更新后
  可能因类名 / 资源 id 变化而失效或样式错位，请优先在备用设备 / 共存版上试用。
- 书籍真实封面、书内图片与正文内容都不会被改动；模块不写入目标应用的任何文件。
- 分割线固定在面包屑容器底部；没有该容器的页面不会自动加线。
- 「选项」页的模块设置入口只按 `id/pvTopLine` 精确挂载、带 tag 判重，不会重复添加；
  抽屉底部「设置选项 / 软件说明 / 晚上模式 / 退出」四个文字按 id 与文本内容双重判断，
  在 `onDraw` 之前强制纯黑（App 用 XML / ColorStateList 上色会覆盖扫描结果）。
- 模块设置页与无 Root 内嵌面板共用 `SettingsUi.build()`，全部控件纯代码自绘黑白；
  `SettingsActivity` 用 `Theme.Material.Light.NoActionBar` + 白底黑图标状态栏，
  标题栏与分割线由 UI 自绘，避免系统 ActionBar 的浅灰背景和重复标题。
- Switch 的自定义 track / thumb 用 `StateListDrawable` **不会**随 checked 状态可靠刷新，
  改为在 `OnCheckedChangeListener` 里按状态直接换 drawable；对话框黑框要画在内容 View
  上（设在 Window 背景上的描边会被内容盖住），并用 `setDimAmount(0f)` 去掉深灰遮罩。
- 复选框（`CheckBox` / `CheckedTextView` 与系统 checkbox 资源）统一换成自绘黑白方框：
  未选中白底纯黑边空心框，选中黑框内黑色实心方块；状态变化由 `setChecked` hook 主动重设，
  不用 `StateListDrawable`（状态分发不可靠）。
- 文件夹列表的橙色圆底白文件夹按资源 id 与像素特征双路径识别，改成白底纯黑矩形描边 +
  黑色空心文件夹轮廓；位图**原地重绘像素**，绝不替换 Bitmap 对象（Fresco `inBitmap` 复用）。
- 圆形徽标（「本地文件」下拉里的电脑 / FTP、快速访问列表里的 Dropbox / Gdrive / WebDav / FTP、
  文件夹选择页顶部三个圆按钮、抽屉底部四个圆按钮）原来是彩色或灰色圆底 + 白色图标，
  直接 `SRC_IN` 染黑会糊成黑圆饼；改为按位图重新生成「白底 + 黑描边 + 黑图标」的图：
  用 36 条射线量轮廓半径判圆（齿轮 / 星星这类非圆图标跳过），圆底内与底色亮度不同或镂空的
  像素就是图标本体，抠不出来就保持原样，避免变成空圆圈。替换时只换 ImageView 上的
  drawable 对象，不改共享的 immutable 资源位图。
- 书名统一压到纯黑：书架网格用 `id/myBookName`（默认 #616161），文件列表用 `id/fileName`
  （默认 #424242），两者都按 id 在 `setTextColor` / `setTextColor(ColorStateList)` /
  `TextView.onDraw` 三处强制黑色（日期等副标题的灰阶保持不动）。
- 全屏对话框（「文件夹快速访问列表」「文件夹选择页」）的窗口不到状态栏，后面那层
  `FLAG_DIM_BEHIND` 压暗会把状态栏涂成半透明黑，和黑色状态栏图标叠在一起两个都看不清：
  在 `Dialog.show` 后清掉 `FLAG_DIM_BEHIND` 并 `setDimAmount(0f)`，同时让 Activity 窗口
  自己把状态栏画成纯白，弹窗之外不再有灰罩。
- 内嵌设置面板与模块设置页写入的是**不同**的 prefs 文件；同时用过时以系统属性优先、
  内嵌面板次之，详见上面的开关优先级。

## 反馈

欢迎通过 Issue 交流技术细节。请勿在 Issue 中提交目标应用的 APK、反编译产物、
受版权保护的书籍内容或任何私钥。
