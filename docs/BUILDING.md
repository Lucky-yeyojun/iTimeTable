# 构建 iTimeTable

## 环境

- JDK 17
- Android SDK Platform 35
- Android Build Tools 36.0.0
- Gradle 8.9（由官方 Wrapper 下载）

在 Android Studio 中打开项目，安装相应 SDK。设置 `ANDROID_HOME`，或在未纳入版本控制的 `local.properties` 中填写 `sdk.dir`。

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Windows 使用 `gradlew.bat`。输出：`app/build/outputs/apk/debug/app-debug.apk`。

## 发布签名

仓库不包含任何签名私钥。没有维护者本地签名文件时，`assembleRelease` 输出未签名 APK。调试构建使用 Android 默认调试签名。

正式发布请在你自己的本地环境配置签名，使用 Android Studio 的 Generate Signed Bundle / APK 或自己的 Gradle signing config。不要把 keystore、密码或凭据提交到仓库。自行签名的 APK 不能直接覆盖不同签名的安装包，安装前先导出课表备份。

源码保留既有安装标识、组件名称与兼容备份扩展名，以维持覆盖更新、桌面小组件及文件兼容；应用显示名称是 iTimeTable。

## 设备测试

连接自己的 Android 测试设备后运行 `./gradlew connectedDebugAndroidTest`。测试会创建合成课表并在结束时删除；请在测试设备上执行，先备份需要保留的数据。宣传截图由 MarketingCaptureTest 产生，使用合成课程。

2.0 的 `IntelligenceDeviceTest` 使用本机 HTTP 协议样例，`SmartStorageTest` 验证缺失字段、迁移、备份与撤销。`DeepSeekLiveTest` 是显式选择的付费网络联调套件：须先在应用内配置自己的 Key，使用 `am instrument -e class com.itimetable.lab.DeepSeekLiveTest -e allowLiveDeepSeek true` 单独执行。它只发送合成文字、生成图片与内存课表，不读取真实课程，也不向数据库写入日程。不带显式参数时该套件跳过，不产生 API 调用。

## 目录

`app/src/main` 为应用；`app/src/test` 为 JVM 测试；`app/src/androidTest` 为设备测试；`tests/fixtures` 为合成兼容样本；`docs/screenshots` 与 `docs/previews` 为公开素材。公开源码仅包含应用、合成测试样本和文档；不包含本机工具、构建缓存或签名私钥。

## 界面实现

悬浮导航使用 Jetpack Compose（BOM 2024.12.01），Compose 编译器与 Kotlin 同为 2.0.21。其余页面通过 ComposeView 与已有 View 界面共存。背景由独立 RenderNode 记录，不包含导航自身；Android 13+ 的 AGSL 透镜只改变背景像素，文字与图标单独绘制。

导航位置由单个 `Animatable` 管理，以 Tab 宽度归一化。拖动直接写入累计手指位移；点击、松手和取消时才启动弹簧吸附。图标、文字、无障碍选中标记与刻度震动均读取透镜的实际位置。Tab 关闭默认按压指示器，底座保持固定尺寸。

`NavigationInteractionTest` 覆盖按压像素与尺寸、拖动精度、反向跨栏高亮、取消和原位吸附、中途接管点击动画，以及减少动态效果模式。测试只临时调整玻璃和动画偏好，结束后恢复，不创建或修改课程。

节数及时间选择共用原生 View 滚轮。触摸、惯性、吸附各自独占位置控制；触摸期间锁定所属 BottomSheet 的拖动，并在抬手、取消或视图移除时恢复。滚轮弹窗关闭整卡按压缩放，跨数值刻度反馈至少间隔 60ms，程序联动和静止重绘不产生震动。具体时间使用 24 小时与分钟双列滚轮，保存时才提交。

导航点击立即反馈一次，拖动跨栏提供轻刻度反馈；点击后的滑行动画不叠加反馈。所有触感使用系统 View 反馈接口，遵循设备的触感开关。`WheelInteractionTest` 验证停手稳定、惯性接管、联动边界、BottomSheet 位置及时间选择的保存/取消。

## 1.3.3 外观与刷新

推荐卡片参数为高度 63dp、圆角 6dp、不透明度 75%、非本周课程不透明比 50%、字号 13sp，水平与垂直居中，卡片内不显示时间。升级仅调整这些参数，背景、配色、其他显示选项、学期和课程内容保持原值。迁移只执行一次，在修改数据库前保留卡片参数备份；外观页可撤销，同时保留用户后来选择的背景。新课表默认日期使用当前周的周一。

“使用纯色背景”默认开启，新建课表和恢复默认外观时使用纯白背景；关闭该开关且未选择自定义图片时显示浅蓝至浅紫渐变。内置的空课表日历插画已移除，即使旧设置仍开启空视图图片，也不会再回退到该插画；只有用户主动选择自定义图片时才显示图片。已有课表的背景选择保持不变。

设置分为当前课表、外观与显示、提醒与工具、本地数据、应用与帮助。卡片尺寸和文字放入课表外观；日期列、课程信息和可见性放入课程显示。原无实际更新逻辑的自动更新开关改为 GitHub Releases 入口。

设置写入串行处理，外观变更在事务中读取最新记录，避免快速操作覆盖其他字段。系统刷新复用已读取的快照：界面选项不刷新提醒，外观只刷新小组件；课程及提醒配置仍执行完整刷新。初始化合并并发请求，玻璃高光渐变按状态缓存。壁纸在 IO 线程解码，限制尺寸及缓存预算，并防止过期请求覆盖新背景。

`AppearanceDefaultsTest` 和 `ReleaseAcceptanceTest` 验证推荐参数、隔离数据库中的升级保留与一次性迁移、撤销、连续修改、壁纸尺寸及复用，以及设置分类和页面入口。

本次验证包含 51 项 JVM 测试与 44 项 Android 功能检查（MuMu / Android 15）。背景调整后重跑了其中 15 项，覆盖旧图片开关、异步壁纸、玻璃折射及课程显示。同一滚动脚本的单轮样本各有 119 帧，P95 从 5.15ms 变为 4.76ms，均未出现超过 16.67ms 的帧。这是模拟器上的有限样本，不代表真机帧率保证；学校登录账户、厂商后台策略与实际震感仍需对应设备验证。
