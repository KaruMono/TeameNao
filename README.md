# 茶杯屋

[![最近提交](https://img.shields.io/github/last-commit/KaruMono/TeameNao?style=flat)](https://github.com/KaruMono/TeameNao/commits/main/)
[![GitHub Stars](https://img.shields.io/github/stars/KaruMono/TeameNao?style=flat)](https://github.com/KaruMono/TeameNao/stargazers)
[![GPL-3.0 许可证](https://img.shields.io/github/license/KaruMono/TeameNao?style=flat)](LICENSE)
[![Telegram 群组 SharottoChat](https://img.shields.io/badge/Telegram-SharottoChat-26A5E4?logo=telegram&logoColor=white&style=flat)](https://t.me/SharottoChat)

茶杯屋是一款 Android Galgame 播放器，支持 KR2（Kirikiroid2）、ONS 和 TYR。游戏下载完成后，茶杯屋会解压资源、识别启动文件并加入游戏库。APK 由 Android 系统安装。

## 播放器

### 启动文件识别

同一个游戏目录里可能同时有 `data.xp3`、`patch.xp3` 和 `点我.xp3`。[Entries.kt](player/src/main/java/org/teamenao/player/Entries.kt) 会读取 XP3 索引，检查包内是否存在启动脚本，再结合文件名给候选项排序。带启动脚本的汉化补丁优先，纯素材补丁排在主包之后。玩家也可以长按游戏封面手动指定入口。

### 游戏菜单

KR2、ONS 和 TYR 共用一套悬浮菜单。[GameControls](player/src/main/kotlin/org/teamenao/player/GameControls.kt) 处理拖动、返回手势和 Ctrl 按键，菜单界面由 [ControlSurface](player/src/main/kotlin/org/teamenao/player/ControlSurface.kt) 绘制。按住 Ctrl 可以快进剧情，松开或滑出按钮就停止。开启防误触后，系统返回手势会先打开菜单。

### 画质增强

[FrameFilter](player/src/main/java/org/tvp/wgpu/FrameFilter.kt) 通过 `SurfaceTexture` 接收引擎输出，在独立渲染线程上执行 Anime4K 着色器。视觉小说经常停在同一句对白上，切换滤镜强度时，播放器会直接重绘当前帧，方便对比效果。

### 游玩记录

[PlayClock](player/src/main/kotlin/org/teamenao/player/PlayClock.kt) 按安装目录分别累计前台游玩时长，每两秒写入一次，暂停时补记最后一段。退出游戏时，[ExitPreview](player/src/main/java/org/teamenao/player/ExitPreview.kt) 通过 PixelCopy 截取画面，生成「继续游玩」的预览图。存档仍由游戏管理。

## 技术栈

| 用途 | 技术 |
| --- | --- |
| Android 界面 | Kotlin、Jetpack Compose、[Miuix](https://compose-miuix-ui.github.io/miuix/zh_CN/) |
| 游戏库与数据访问 | Room、Kotlin Coroutines、Flow |
| 引擎适配 | Kotlin、Java、JNI、C/C++ |
| 画面处理 | EGL、OpenGL ES 3.0、GLSL |
| 构建与测试 | Gradle Kotlin DSL、JUnit 4 |

## 开发环境

茶杯屋面向 Android 10（API 29）及以上的 ARM64 设备。用 Android Studio 打开仓库根目录，选择 JDK 17，安装 Android SDK 36。依赖版本见 [libs.versions.toml](gradle/libs.versions.toml)。

[开发笔记](docs/source-guide.md) 里有启动文件排序示例、ONS 触控坐标换算和渲染细节。

## 来源与许可

茶杯屋采用 [GNU 通用公共许可证第 3 版（GPL-3.0）](LICENSE)。

游戏库和引擎适配代码来自 [Tyranor](https://github.com/SIRENA-Core/Tyranor-Next/tree/301ee11b0beb39bb93c3c9316950e238ec3b8bbc)，遵循 [GPL-3.0-or-later](licenses/tyranor-next/LICENSE)。画质增强着色器改编自 [Anime4K Restore CNN S](https://github.com/bloc97/Anime4K/blob/master/glsl/Restore/Anime4K_Restore_CNN_S.glsl)，采用 [MIT 许可](player/src/main/assets/anime4k/LICENSE.txt)。另见[第三方声明](licenses/tyranor-next/THIRD_PARTY_NOTICES.md)。
