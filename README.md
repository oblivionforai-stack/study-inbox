# 学习日程 · Study Inbox

一个 Android App，把微信、QQ 和学习通里的文字通知或截图整理成考试、作业和补课日程。文字解析、中文截图识别和日程存储都在设备本地完成。

## 安装与使用

从 [Releases](../../releases) 下载测试 APK。支持 Android 13 及以上的 ARM64 和 x86_64 设备。

1. **添加通知**。复制群消息后点「粘贴导入」。也可以先把「剪贴板加日程」放到控制中心，从聊天界面直接下拉导入。
2. **合并内容**。在确认页追加剪贴板文字或多张截图。相册有系统分享入口时，可以直接选择「添加到学习日程」。
3. **确认并保存**。检查识别出的日期、时间和地点。通知写「第 16 周周三」时，先按学校校历设置「第 1 周周一」。
4. **开启提醒**。在首页启用「日程提醒」，允许发送通知。需要尽量准时送达时，再授予系统的「闹钟和提醒」权限。提醒默认在事项开始或作业截止前 30 分钟发出。

例如，可以把下列两条消息一并导入：

> 第 16 周周三下午三点补高数。
>
> 地点改成教三 305，请带习题册。

确认页会把它们合成一条补课日程。聊天里的相对日期、改期通知和只截了部分内容的表格，需要核对原文和识别结果。

## 当前进度

这是首个测试版本。已在 Redmi K80（HyperOS 3.0.4.0）验证安装与启动。锁屏后的定时提醒、不同系统的控制中心入口以及复杂表格识别还需要更多实测。反馈问题时可以附上手机型号、系统版本和脱敏示例。

## 从源码构建

需要 JDK 17 和 Android SDK Platform 35。可用 Android Studio 打开项目并构建，也可在已配置 Android SDK 的终端运行：

```sh
./gradlew :app:assembleDebug
```

Windows PowerShell 使用 `./gradlew.bat :app:assembleDebug`。APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。本地构建会使用自己的调试签名。

中文截图识别使用 [ML Kit Text Recognition](https://developers.google.com/ml-kit/vision/text-recognition/v2/android) 的打包模型。
