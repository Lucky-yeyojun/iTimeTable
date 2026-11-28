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

源码保留既有应用标识 `com.wakeup.lab` 和兼容备份扩展名，以维持已有安装及文件兼容；应用显示名称是 iTimeTable。

## 设备测试

连接自己的 Android 测试设备后运行 `./gradlew connectedDebugAndroidTest`。测试会创建合成课表并在结束时删除；请在测试设备上执行，先备份需要保留的数据。宣传截图由 MarketingCaptureTest 产生，使用合成课程。

## 目录

`app/src/main` 为应用；`app/src/test` 为 JVM 测试；`app/src/androidTest` 为设备测试；`tests/fixtures` 为合成兼容样本；`docs/screenshots` 与 `docs/previews` 为公开素材。仓库没有反编译工具、分析目录、原 APK、构建缓存或私钥。

## 界面实现

悬浮导航使用 Jetpack Compose（BOM 2024.12.01），Compose 编译器与 Kotlin 同为 2.0.21。其余页面通过 ComposeView 与已有 View 界面共存。背景由独立 RenderNode 记录，不包含导航自身；Android 13+ 的 AGSL 透镜只改变背景像素，文字与图标单独绘制。

导航位置由单个 `Animatable` 管理，以 Tab 宽度归一化。拖动直接写入累计手指位移；点击、松手和取消时才启动弹簧吸附。图标、文字、无障碍选中标记与刻度震动均读取透镜的实际位置。Tab 关闭默认按压指示器，底座保持固定尺寸。

`NavigationInteractionTest` 覆盖按压像素与尺寸、拖动精度、反向跨栏高亮、取消和原位吸附、中途接管点击动画，以及减少动态效果模式。测试只临时调整玻璃和动画偏好，结束后恢复，不创建或修改课程。

节数及时间选择共用原生 View 滚轮。触摸、惯性、吸附各自独占位置控制；触摸期间锁定所属 BottomSheet 的拖动，并在抬手、取消或视图移除时恢复。滚轮弹窗关闭整卡按压缩放，跨数值刻度反馈至少间隔 60ms，程序联动和静止重绘不产生震动。具体时间使用 24 小时与分钟双列滚轮，保存时才提交。

导航点击立即反馈一次，拖动跨栏提供轻刻度反馈；点击后的滑行动画不叠加反馈。所有触感使用系统 View 反馈接口，遵循设备的触感开关。`WheelInteractionTest` 验证停手稳定、惯性接管、联动边界、BottomSheet 位置及时间选择的保存/取消。
