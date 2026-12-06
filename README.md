# 逐日学习 · Android

一个离线学习计划应用，适用于 Android 13 及以上。按日或按周查看任务，记录完成状态与笔记，可按计划、模块、阶段查看进度。用 Excel 导入和导出，不需要登录，不同步到云端。界面使用 [Miuix](https://github.com/compose-miuix-ui/miuix) 的 Glass 组件。

## 使用

1. 在 [Releases](../../releases) 下载已签名的 APK 并安装，首次打开可查看虚构示例。
2. 下载 [Excel 示例模板](Excel-template.xlsx)，对照[导入导出规范](Excel-format.md)，把示例任务替换为自己的计划。
3. 在 App 右上角的「工作簿」中导入。打卡、笔记与场次结果都保存在设备上；导出可得到包含这些记录的新 Excel，不覆盖原件。

公开版使用独立的 Android 应用 ID，不会覆盖旧安装，也不会自动读取旧安装的数据。若要迁移，请在原应用里先导出 Excel，再手动导入公开版。

## 从源码构建

下载并解压 [源码 ZIP](daily-study-android-source.zip)，然后准备 JDK 21、Android SDK 平台 37.2 与 Build Tools 37.0.0，通过 `ANDROID_HOME` 或本地 `local.properties` 指定 SDK。运行：

```sh
./gradlew :app:assembleDebug
```

在 Windows 上改用 `gradlew.bat`。示例模板可用 `scripts/rebuild_template.sh` 重新生成（需要 Python 3 和 openpyxl）。源码不含签名密钥、个人工作簿或本地备份。

Miuix 采用 Apache 2.0 许可，许可全文随源码 ZIP 提供。该许可适用于相应第三方组件。
