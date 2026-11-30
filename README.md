<p align="center"><img src="docs/icon.png" width="112" alt="iTimeTable 图标"></p>
<h1 align="center">iTimeTable</h1>
<p align="center"><strong>轻一点的界面，清楚一点的每一天。</strong></p>
<p align="center">无广告 · 无需注册 · 本地存储 · 核心功能离线可用</p>
<p align="center">
<a href="https://github.com/Lucky-yeyojun/iTimeTable/releases/latest"><img alt="下载" src="https://img.shields.io/github/v/release/Lucky-yeyojun/iTimeTable?style=flat-square&label=下载"></a>
<img alt="Android 6.0+" src="https://img.shields.io/badge/Android-6.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white">
<img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square&logo=kotlin&logoColor=white">
<a href="LICENSE"><img alt="Apache 2.0" src="https://img.shields.io/badge/License-Apache%202.0-blue?style=flat-square"></a>
</p>
<p align="center"><a href="#预览">预览</a> · <a href="#下载">下载</a> · <a href="#功能">功能</a> · <a href="#本地优先">隐私</a> · <a href="#构建">构建</a> · <a href="CONTRIBUTING.md">参与贡献</a></p>
<p align="center">简体中文 · <a href="README.en.md">English</a></p>

---

iTimeTable 是一款开源 Android 课表应用。课程安排、周数、教室、教师与备注，放在一张清楚的周课表里。没有广告位，也不需要注册 iTimeTable 账号；日常查看、编辑、提醒和本地文件导入均可离线运行。

## 预览

<table><tr>
<td><img src="docs/previews/01-week.png" alt="清楚掌握一周课程"></td>
<td><img src="docs/previews/02-create.png" alt="轻松创建和编辑课程"></td>
<td><img src="docs/previews/03-weeks.png" alt="灵活安排上课周次"></td>
</tr><tr>
<td><img src="docs/previews/04-style.png" alt="设置课表外观"></td>
<td><img src="docs/previews/05-theme.png" alt="浅色与深色主题"></td>
<td><img src="docs/previews/06-local.png" alt="课表默认保存在本机"></td>
</tr></table>

预览使用合成示例课程和应用真实截图；宣传排版可通过 `scripts/render-previews.py` 重新生成。[查看原始界面](docs/screenshots/)。当前提供 Android 版本。

1.6.3 支持午休、下午休息和大小课间配置，实时预览全天时间；周课表预览与真实组件共用绘制逻辑，并完善组件添加和日期刷新。日程支持完成分区与保留期限。课程导入完整恢复 1.4.0-rc4，浏览器支持桌面/手机切换；横竖屏切换保留当前登录页面。[本轮更新说明](docs/UPDATE-1.6.3.txt)。

当前分支开发 **2.0.0 智能体验**：可选 DeepSeek 智能导入、课表问答、空闲查询与日程草稿。用户自行配置 API Key；原有导入和本地功能继续可用。缺失信息保留并提示完善，先导入再确认首周周一。[功能与隐私边界](docs/INTELLIGENCE.txt)。稳定下载仍以 Releases 最新正式版为准。

<details>
<summary>2.0 智能体验预览</summary>

<table><tr>
<td><img src="docs/intelligence/import-light.png" alt="智能导入"></td>
<td><img src="docs/intelligence/review-light.png" alt="可编辑课表预览与首周提示"></td>
<td><img src="docs/intelligence/assistant-draft.png" alt="日程草稿确认"></td>
</tr><tr>
<td><img src="docs/intelligence/assistant-dark.png" alt="深色课表助手"></td>
<td><img src="docs/intelligence/review-dark.png" alt="深色课表预览"></td>
</tr></table>

真实应用截图，内容均为合成样例；没有包含 API Key 或个人课表。[验证记录](docs/VALIDATION-2.0.0.md)。

</details>

## 下载

**[前往 GitHub Releases 下载 APK](https://github.com/Lucky-yeyojun/iTimeTable/releases/latest)**

| 平台 | 支持情况 |
| --- | --- |
| Android 6.0 及以上 | 支持 |
| Android 13 及以上 | 支持 AGSL 玻璃背景折射 |
| 较早 Android 版本 | 使用半透明材质回退 |
| iOS / 桌面端 | 当前未提供 |

APK 由维护者签名，可用于后续版本覆盖更新。自行构建的调试包签名不同，详见 [构建说明](docs/BUILDING.md)。

## 功能

- **一周课程，一眼看清**：左右翻周、点击日期查看当天课程，自由选择非本周课程是否显示。
- **轻点，再拖动**：点空白格创建课程，拖动手柄调整节次，松手进入已预填的添加页面。
- **灵活排课**：多时间段、单双周、不连续周次、三列节次滚轮、自定义上课时间。
- **按你的习惯显示**：背景与颜色、文字、网格、周末列、浅色与深色主题、系统主题跟随。
- **开箱即可用的课表外观**：课程高度 63、圆角 6、不透明度 75%、字号 13；升级同步推荐参数并保留背景及其他选项，可在外观页撤销。
- **干净的默认背景**：默认开启纯色背景，关闭后可使用浅蓝到浅紫的渐变；空课表不再显示内置日历插画，也可选择自己的背景。
- **导入和备份**：教务网页、CSV、HTML、Excel 与兼容备份文件；浏览器支持桌面/手机模式；支持备份、CSV 和 ICS 导出。
- **走出应用也能看课**：今日与本周课表、今日与本周日程四类桌面小组件，以及课程提醒。
- **轻盈的原生界面**：Kotlin / Jetpack Compose 与 Android Views，玻璃悬浮栏、分组卡片和柔和的交互动画。

**日程**：支持全天、多日、重复、自定义颜色标签与备注，独立开启强提醒和通知倒计时；完成后可置灰保留或在 10 秒后自动删除。[提醒与权限说明](docs/AGENDA.txt)。学校入口列表不等于全部学校均已完成适配，真实教务导入请以预览结果为准。

<details>
<summary>日程与日期选择</summary>

<table><tr>
<td><img src="docs/agenda/agenda.png" alt="本地日程卡片"></td>
<td><img src="docs/agenda/calendar.png" alt="悬浮日期选择"></td>
<td><img src="docs/agenda/compact-dark.png" alt="小屏与大字体深色月历"></td>
</tr></table>

</details>

## 本地优先

课程保存在设备上的 Room / SQLite 数据库，外观与偏好保存在 DataStore。应用没有广告 SDK，也没有内置行为统计或自有账号系统。

| 操作 | 是否需要网络 |
| --- | --- |
| 查看、编辑、翻周、外观设置 | 不需要 |
| 本地文件导入、备份和导出 | 不需要 |
| 本地课程提醒、小组件 | 不需要 |
| 打开学校教务网页、登录学校系统 | 需要，由用户主动打开 |
| 旧格式在线分享口令 | 需要，用户确认后连接第三方服务 |
| 智能导入与课表助手（2.0） | 需要，主动发送所选内容至 DeepSeek，使用自己的 API Key |

因此，“离线可用”指核心功能不依赖云端服务，并不意味着应用永远不联网。导出和系统分享由你选择目标；Android 系统数据备份受设备设置控制。在线分享会上传所选课表，使用前有单独确认。[完整隐私说明](docs/PRIVACY.md)。

## 如何工作

```mermaid
flowchart LR
  A[手动排课 / 文件 / 教务页面] --> B[本地解析与导入预览]
  B --> C[(设备内 Room 数据库)]
  C --> D[周课表与日期查看]
  C --> E[桌面小组件与本地提醒]
  C --> F[用户主动导出 / 系统分享]
```

教务网页在内置 WebView 中打开；用户点击导入后，应用解析当前课表页面并展示导入预览。自动后台上传不是查看或编辑课表的前提。

## 构建

准备 JDK 17、Android SDK Platform 35 与 Build Tools 36.0.0，然后执行：

```bash
git clone https://github.com/Lucky-yeyojun/iTimeTable.git
cd iTimeTable
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Windows 使用 `gradlew.bat`。源码不携带签名私钥；调试构建使用 Android 默认调试签名，发布签名需维护者自行配置。[详细构建说明](docs/BUILDING.md)。

## 参与贡献

欢迎提交 Bug、学校解析兼容性修正、翻译与界面改进。请先阅读 [贡献指南](CONTRIBUTING.md)，使用合成示例复现问题，不在 Issue 中上传账号、验证码或真实个人课表。

## 许可与致谢

本项目独立编写的代码和资源以 **[Apache License 2.0](LICENSE)** 发布。苹果原版提醒音频的权利归 Apple Inc.，不适用源代码许可证，来源见 [音频说明](docs/APPLE_AUDIO.txt)。依赖各自遵循上游许可，见 [第三方清单](docs/THIRD_PARTY.md) 和 [NOTICE](NOTICE)。

项目介绍页的信息组织参考 [LocalSend](https://github.com/localsend/localsend)，宣传图排版参考应用商店常见的标题与设备展示方式；没有使用 LocalSend、YouTube 的商标或内容素材。

发布前请按 [Release 发布步骤](docs/RELEASING.md) 检查对应提交、APK 与校验文件。
