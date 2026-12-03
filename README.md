# 日词 Android MVP

一个本地优先的英语单词本：在 App 内查词，按手机本地日期归档，并通过到期队列复习。

## 功能

- 使用 Free Dictionary API 查询英文释义、音标和例句
- 把查过的词条缓存在设备本地
- 按日期记录加入单词本的时间，同一天重复加入不会重复计数；点单词可查看释义和例句
- 今日任务分为昨天新词背诵、昨天之前连续 5 天的近期复习、以及更早词汇的 5 天日期轮训
- 复习列表隐藏释义；左右划动记为记住，点词查看解释并记为本轮没记住
- 每轮结束后，没记住的词进入下一轮巩固；日期轮训游标和每日任务状态保存在本地
- 查看待复习数、累计学习词数和复习动作
- 使用 Android 系统语音合成播放单词

数据保存在应用私有的 Room SQLite 数据库中，不需要账号。在线查找新词需要网络；已经查过的释义可从本地缓存再次查看。

日期按手机本地时区计算。近期复习是昨天之前的 5 个完整自然日；历史轮训排除今天、昨天及近期 5 天，按不重叠的 5 天窗口前进。没有形成完整历史窗口时会等待日期范围成熟；当历史词量较少时使用已有的完整历史区间。

## 打开和构建

使用 Android Studio 打开本目录，等待 Gradle 同步完成后运行 `app` 配置。需要 JDK 17 和 Android SDK Platform 35。命令行构建：

```sh
gradle assembleDebug
```

首次构建需要网络下载 Gradle 插件和 Android 依赖。当前目录未包含 Gradle Wrapper。

## GitHub Actions 云端构建

仓库包含 `.github/workflows/android-apk.yml`。推送到 `main` 或 `master` 后会自动编译；也可以在 GitHub 仓库的 **Actions → Android APK → Run workflow** 手动启动。成功后打开对应运行记录，在 **Artifacts** 下载 `dayword-debug-apk`，解压后安装 `app-debug.apk`。

云端 APK 使用 GitHub Actions 仓库密钥中的固定签名。不要删除或替换 `ANDROID_KEYSTORE_BASE64` 与 `ANDROID_SIGNING_PASSWORD`，否则后续 APK 将不能覆盖之前用该密钥安装的版本。此前已经安装的 0.1/0.2 APK 使用临时签名，无法用新固定签名覆盖；一次性卸载会清除旧应用本地数据。安装本固定签名版本后，后续版本可以直接更新。

## 词典数据

查询由 `https://api.dictionaryapi.dev/` 提供。词典覆盖和服务可用性取决于该第三方服务；项目没有包含或再分发第三方词典文件。
