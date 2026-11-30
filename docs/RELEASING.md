# 发布 Release

每轮改动先完成 Git 提交、逻辑检查和 MuMu 验收，再发布对应 APK。
模拟器上的播放状态不能代替真机的扬声器与实际震感验证。

## 当前发布状态

2026-11-30 已按维护者授权补齐历史推送和发布，main 为 `2ff05fa`。
`v1.4.0-rc4`、`v1.4.0-rc5`、`v1.4.0-rc6`、`v1.6.3-build21`、
`v1.6.3-build22`、`v1.6.3` 六个版本均已发布，每版七个附件。
最新稳定版是 `v1.6.3`（构建 23）；不要重复创建或移动这些标签。

2.0 开发分支为 `codex/2.0-intelligence`，应用版本 2.0.0、构建 24。
先按本轮验证记录验收，再推送分支与 PR。候选交付不等于自动替换稳定下载；
正式发布时使用新标签 `v2.0.0`，核对已测提交、签名与附件。

## 1. 把已测试的代码推送到 GitHub

在本项目 Git 目录执行：

```bash
git status --short
git log -1 --oneline
git branch --show-current
git push -u origin codex/2.0-intelligence
```

记录最后一条提交的编号和当前已验收分支名。若使用 GitHub Desktop，打开本项目仓库，
选择当前分支并执行 Publish branch / Push origin。网页登录不等于命令行已登录；
Git 要求认证时使用 GitHub 官方登录流程。

可以先合并到 main，再从 main 发布；也可以直接以已测试分支为 Target。
不要让 Release 标签指向仍是旧代码的分支。

## 2. 创建发布草稿

1. 打开 https://github.com/Lucky-yeyojun/iTimeTable/releases ，选择 Draft a new release。
2. Choose a tag 填写与 APK 一致的新标签，例如 `v2.0.0`。已公开的旧标签不移动。
3. Target 选择上一步已经推送且通过验收的分支，并确认提交编号。
4. 标题填写 `iTimeTable 2.0.0`；正文填写改动、检查结果和未验证的设备范围。
5. 上传交付目录中的 iTimeTable-2.0.0.apk、iTimeTable-2.0.0-source.zip、SHA256SUMS.txt；更新说明、验证记录及 verification.json 一并上传。
6. 经正式验收的 2.0.0 不勾选预发布，可设为 latest；若仍处候选验收阶段，不先发布正式版。
7. 先保存草稿，核对附件版本和校验值，再点 Publish release。

GitHub 自动附带的 Source code ZIP 来自标签对应提交；它不能替代 APK。
不要在同一个标签下用另一套代码重打不同的安装包。已发布后继续修复，递增版本号与
versionCode，使用新标签。不要移动已公开的旧标签。

## 3. 发布后检查

- 从 Release 页面重新下载 APK，并核对 SHA-256 与 SHA256SUMS.txt。
- 检查版本、附件、候选版标记和 Release 对应提交是否一致。
- 保留本地签名密钥供下次覆盖更新；密钥与密码不上传 GitHub。

官方说明：https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository

## 验收方式

普通开发使用 `./gradlew connectedDebugAndroidTest`；验证已签名 Release 时使用
`./gradlew -PtestBuildType=release assembleReleaseAndroidTest` 构建匹配的测试 APK，
并以同一维护者证书签名。测试包属于本机验收工具，不放入公开 Release 附件。

本项目当前构建工具在 Release 测试包内还会附带一份兼容库。安装前先执行：

```bash
python scripts/prepare-device-tests.py app/build/outputs/apk/androidTest/release/app-release-androidTest.apk device-tests-prepared.apk
```

再以维护者证书签名生成的测试包，保留数据安装应用与测试包，执行 `am instrument`。
此步骤只处理测试工具；不会修改待验收的应用 APK。测试脚本会恢复设置并删除自己的临时记录。

智能功能协议测试使用本机 HTTP 合成服务，不代表真实模型联调。真实接口单独选择
`com.itimetable.lab.DeepSeekLiveTest` 并明确传入 `-e allowLiveDeepSeek true`。
先由用户在设备内填写 Key，不从聊天或命令行传入 Key。该套件只发送合成内容，
会产生少量第三方 API 费用；不能把测试密钥或带私人输入的截图打包。

## 版本命名

本轮是用户明确提出的 2.0 大版本，使用 2.0.0（versionCode 24），增加可选智能体验与备份协议。后续兼容修复递增补丁号，成组功能递增次版本。只有明确预发布才使用 beta 或 rc；候选构建不应反复强加 rc 名称。每次公开安装包递增 versionCode。

2.0 交付位于外层工作区 artifacts/releases/2.0.0/，相对本 Git 目录为 ../../artifacts/releases/2.0.0/。先核对 SHA256SUMS.txt 和 verification.json 的提交编号，再上传附件。保留旧版交付；签名密钥、测试 APK 和本机工具不上传。
