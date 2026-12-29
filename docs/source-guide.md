# 播放器开发笔记

## 同一目录有多个 XP3 时，选哪个？

[Entries.kt](../player/src/main/java/org/teamenao/player/Entries.kt) 里的 `scan(dir, expected, script)` 返回按优先级排序的启动文件。扫描只读，跳过空文件和符号链接。对 KR2，`visitXp3Entry` 会读 XP3 索引，检查包内是否有指定脚本。带内嵌 XP3 的 EXE 也走这条路径。

以 `script = "startup.tjs"` 为例，常见文件的排序如下。

| 文件 | 条件 | rank |
| --- | --- | ---: |
| `汉化.xp3` | 包含启动脚本 | -4 |
| `patch.xp3` | 包含启动脚本 | -2 |
| `点我.xp3` | 文件名匹配启动提示 | 0 |
| `data.xp3` | 默认数据包 | 2 |
| `patch.xp3` | 未找到启动脚本 | 10 |

`rank` 越小越优先，同分按相对路径排序。有些 `patch.xp3` 只包含图片或音频，单凭文件名选它会跳过真正的启动包。

目录标注为 TYR 时，先看是否存在有效的 `root.pfs`。如果只有 `data.xp3` 等 KR2 文件，扫描器会改用 KR2 规则。相关用例见 [EntriesTest.kt](../player/src/test/kotlin/org/teamenao/player/EntriesTest.kt)。

## 宽屏上的 ONS 触控

[OnsViewport](../engine/src/main/java/com/core/ons/OnsViewport.java) 让渲染和输入共用同一个显示区域。以 640 × 480 的游戏在 1920 × 1080 的屏幕上居中显示为例，等比缩放后画面宽 1440 像素，左右各有 240 像素留边。

先调用 `contains(x, y)` 排除留边上的触摸，再用 `sourceX` 和 `sourceY` 换算坐标。若先把坐标限制到画面范围内，点击黑边就可能触发最左侧的按钮。

[OnsViewportTest](../engine/src/test/java/com/core/ons/OnsViewportTest.java) 覆盖了这些边界。横坐标 240 在画面内，1680 已落在右侧黑边，屏幕中心 (960, 540) 对应游戏坐标 (320, 240)。

## 画面静止时切换 Anime4K

视觉小说经常停在一句对白上，等玩家点击后才绘制下一帧。只更新着色器参数的话，玩家切换强度后可能要推进剧情才能看到变化。

[FrameFilter.changeStrength](../player/src/main/java/org/tvp/wgpu/FrameFilter.kt) 在渲染线程上更新 `strength`。只要已经收到过画面，就立即调用 `present()` 重绘当前帧。强度为零时直接输出原画，否则依次执行 [restore0 到 restore3](../player/src/main/assets/anime4k) 四个着色器。

## 计时与退出预览

[PlayClock](../player/src/main/kotlin/org/teamenao/player/PlayClock.kt) 使用 `SystemClock.elapsedRealtime()` 计算时间差。每个安装目录都有独立的 `.teacup-playtime` 文件。前台游玩时每两秒写入一次，暂停时再结算最后一段时间。写入先落到同目录的临时文件，再原子替换旧记录。

[ExitPreview](../player/src/main/java/org/teamenao/player/ExitPreview.kt) 用 `PixelCopy` 获取退出时的画面，缩放到最长边不超过 960 像素。渲染器关闭时可能返回纯色帧，写入前会抽样检查，避免覆盖上一次有效预览。预览保存在缓存目录，游戏进度由游戏自身的存档管理。

## 检查 Android 清单

在仓库根目录运行以下命令，分别查看 Gradle 模块和检查三个模块的 Debug 清单。Windows 下将 `./gradlew` 换成 `.\gradlew.bat`。

```sh
./gradlew projects
./gradlew :app:processDebugMainManifest :engine:processDebugManifest :player:processDebugManifest
```
