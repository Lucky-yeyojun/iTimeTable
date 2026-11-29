# 依赖与素材来源

| 项目 | 版本 | 许可 / 上游 |
| --- | --- | --- |
| Kotlin | 2.0.21 | Apache-2.0 · https://github.com/JetBrains/kotlin |
| Android Gradle Plugin | 8.7.3 | Apache-2.0 · https://android.googlesource.com/platform/tools/base/ |
| Gradle Wrapper | 8.9 | Apache-2.0 · https://github.com/gradle/gradle |
| AndroidX / Room / DataStore | 见 Gradle 配置 | Apache-2.0 · https://android.googlesource.com/platform/frameworks/support/ |
| Material Components | 1.12.0 | Apache-2.0 · https://github.com/material-components/material-components-android |
| Gson | 2.11.0 | Apache-2.0 · https://github.com/google/gson |
| Jsoup | 1.18.3 | MIT · https://github.com/jhy/jsoup |
| JExcelAPI | 2.6.12 | LGPL-2.1 · https://sourceforge.net/projects/jexcelapi/ |
| Lucide calendar-days | 获取于 2026-11-29 | ISC · https://github.com/lucide-icons/lucide；[许可](LUCIDE_LICENSE.txt) |
| JUnit | 4.13.2 | EPL-1.0 · https://github.com/junit-team/junit4 |

JExcelAPI 未修改。对应源码可通过 Maven Central 的 `net.sourceforge.jexcelapi:jxl:2.6.12` sources artifact 或上游项目获取，依赖继续保留其自身许可。

除课表切换使用的 Lucide calendar-days 外，本公开版本的线条图标、背景与页面由本工程独立绘制，启动图标为本项目生成的独立图稿；默认提醒音为苹果原版三全音，仅将原始 PCM 封装为 WAV；音频不适用本项目代码许可证，来源及校验见 [音频说明](APPLE_AUDIO.txt)。

学校名称和公开网址作为导航元数据保存在本地，不包含账号和密码。语言文件只包含当前界面使用的短标签。兼容性测试使用合成课表及合成课程的旧格式导出样本。

介绍页结构参考 LocalSend，预览图的标题与设备排版参考应用商店风格；没有使用这些产品的商标或视频、图片内容。

Lucide 的 ISC 完整通知也打包在 APK 的 assets/licenses/lucide.txt 中。
