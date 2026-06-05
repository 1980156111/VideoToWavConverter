# 音频提取器 (Audio Extractor)

一款高性能的 Android 视频转音频应用，支持多种输出格式和智能音频处理。

## 功能特性

### 核心功能

- **极速抽取 (Copy 模式)**：不改变原有音频流编码，直接剥离视频轨，秒级完成，完全无损
- **格式转码 (Encode 模式)**：将提取出的音频重新编码为 MP3、WAV、AAC、FLAC 等目标格式
- **自定义参数**：支持选择采样率（44.1kHz/48kHz）和比特率（128kbps/320kbps）

### 智能音频处理

- **淡入淡出**：一键开启开头、结尾各 2 秒的淡入淡出，防止声音突兀
- **音量增益**：支持原视频声音过小时，一键放大音量（最高可放大 200%）
- **波形裁剪**：提取后进入可视化波形图界面，用户可通过左右滑块精确裁剪所需片段

### 用户交互流

1. 点击"导入视频"选择视频
2. 弹性抽屉弹出设置：选择格式 / 选择音质
3. 点击"开始提取" -> 进度条动态打点 (100% 伴随震动反馈)
4. 完成页：试听 / 设为铃声 / 微信分享 / 去裁剪

### 核心亮点

- **后台提取技术**：支持切换至后台队列提取，并发送系统通知提示
- **极简分享生态**：支持直接调用系统"分享"面板（Share Sheet），免开应用直接完成提取
- **本地隐私安全**：所有转码完全在手机本地运行，绝不上传用户视频到云端服务器

## 技术栈

- **语言**：Kotlin
- **最低 SDK**：26 (Android 8.0)
- **目标 SDK**：34 (Android 14)
- **UI 框架**：Material Design 3
- **音频处理**：FFmpeg Kit (基于 FFmpeg)

## 项目结构

```
app/src/main/java/com/example/videotowavconverter/
├── MainActivity.kt              # 主界面
├── ShareReceiverActivity.kt     # 分享接收
├── VideoAdapter.kt              # 视频列表适配器
├── VideoItem.kt                 # 视频数据模型
├── FFmpegKitExtractor.kt        # FFmpeg 音频提取器
├── model/
│   └── AudioConfig.kt           # 音频配置模型
├── service/
│   └── AudioExtractionService.kt # 后台提取服务
└── ui/
    ├── AudioSettingsBottomSheet.kt # 音频设置弹窗
    ├── CompletionActivity.kt      # 完成页面
    └── WaveformEditorActivity.kt  # 波形编辑器
```

## 构建和运行

### 前提条件

- Android Studio Hedgehog (2023.1.1) 或更高版本
- JDK 17
- Android SDK 34

### 构建步骤

1. 在 Android Studio 中打开项目
2. 等待 Gradle 同步完成
3. 点击运行按钮或按 Shift+F10

### 命令行构建

```bash
cd VideoToWavConverter
./gradlew assembleDebug
```

## 权限说明

应用需要以下权限：

- `READ_MEDIA_VIDEO` (Android 13+)：读取视频文件
- `READ_MEDIA_AUDIO` (Android 13+)：读取音频文件
- `READ_EXTERNAL_STORAGE` (Android 12 及以下)：读取外部存储
- `WRITE_EXTERNAL_STORAGE` (Android 12 及以下)：写入外部存储
- `FOREGROUND_SERVICE`：后台提取服务
- `POST_NOTIFICATIONS`：显示通知
- `VIBRATE`：震动反馈

## 输出文件

提取后的音频文件保存在：

```
/Music/AudioExtract_<timestamp>.<format>
```

## 注意事项

1. 提取大视频文件可能需要较长时间
2. 确保设备有足够的存储空间
3. 应用使用 FFmpeg Kit，支持的音频格式取决于设备

## 许可证

MIT License