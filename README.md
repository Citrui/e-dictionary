# 日词 Android MVP

一个本地优先的英语单词本：在 App 内查词，按手机本地日期归档，并通过到期队列复习。

## 功能

- 使用 Free Dictionary API 查询英文释义、音标和例句
- 把查过的词条缓存在设备本地
- 按日期记录加入单词本的时间，同一天重复加入不会重复计数
- 复习反馈：没记住 10 分钟后重试，模糊 1 天后，记得 3 天后，熟练 7 天后
- 查看待复习数、累计学习词数和复习次数
- 使用 Android 系统语音合成播放单词

数据保存在应用私有的 Room SQLite 数据库中，不需要账号。在线查找新词需要网络；已经查过的释义可从本地缓存再次查看。

## 打开和构建

使用 Android Studio 打开本目录，等待 Gradle 同步完成后运行 `app` 配置。需要 JDK 17 和 Android SDK Platform 35。命令行构建：

```sh
gradle assembleDebug
```

首次构建需要网络下载 Gradle 插件和 Android 依赖。当前目录未包含 Gradle Wrapper。

## GitHub Actions 云端构建

仓库包含 `.github/workflows/android-apk.yml`。推送到 `main` 或 `master` 后会自动编译；也可以在 GitHub 仓库的 **Actions → Android APK → Run workflow** 手动启动。成功后打开对应运行记录，在 **Artifacts** 下载 `dayword-debug-apk`，解压后安装 `app-debug.apk`。

## 词典数据

查询由 `https://api.dictionaryapi.dev/` 提供。词典覆盖和服务可用性取决于该第三方服务；项目没有包含或再分发第三方词典文件。
