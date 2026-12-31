# TrailWatch 2.0 for Wear OS

> 为圆形智能手表重写的户外轨迹与等高线地图 App —— 等高线可用、定位不断、按钮不挡图、滑动不误退出。

[![Version](https://img.shields.io/badge/version-2.0.0-blue)](https://github.com/miclyz/TrailWatch-WearOS/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Wear%20OS%20%7C%20Android%208.0%2B-teal)](https://github.com/miclyz/TrailWatch-WearOS/releases/latest)
[![License](https://img.shields.io/badge/license-MIT-green)](LICENSE)

---

## 下载安装

**推荐从 Releases 下载最新版（带 Latest 标记与更新说明）：**

### [⬇ 下载 TrailWatch-2.0.0.apk（54 KB）· GitHub Releases](https://github.com/miclyz/TrailWatch-WearOS/releases/download/v2.0.0/TrailWatch-2.0.0.apk)

> 仓库内镜像：[releases/TrailWatch-2.0.0.apk](releases/TrailWatch-2.0.0.apk) ｜ 发行页：[Releases / v2.0.0](https://github.com/miclyz/TrailWatch-WearOS/releases/tag/v2.0.0)

| 项目 | 内容 |
| --- | --- |
| 版本 | 2.0.0（versionCode 20） |
| 包名 | `com.muse.trailwatch`（可直接覆盖安装原版 TrailWatch 1.0.6） |
| 适用 | Wear OS / Android 8.0+（minSdk 25，targetSdk 28），圆形表优先 |
| 已验证设备 | 华为 Watch 2（LEO-DLXX，390×390 @ 320dpi，Android 8.0） |
| 权限 | 精确定位、前台定位服务、网络、存储（Android 9 及以下） |
| 签名 | 调试密钥签名，可自行用 `build.sh` 重签 |

**安装方式：**

- **手表直接装**：把 APK 传到手表，在手表文件管理器中打开安装（需开启「允许安装未知来源应用」）。
- **电脑 ADB 安装**：

```bash
adb install -r TrailWatch-2.0.0.apk
```

覆盖安装会保留 `/sdcard/TrailWatch/` 下已导入的 GPX 轨迹。

---

## 界面与功能图文介绍

### 1. 等高线地图 + 轨迹叠加

![等高线地图与西湖轨迹](docs/screenshots/01-contour-track.png)

等高线不是调用外部地图站点，而是根据 AWS Terrarium 高程瓦片在手表本地生成等高线与山体阴影，再叠加到高德底图上。上图为导入的杭州西湖 14.11 km 测试轨迹，轨迹与道路、山体对齐。

- 支持 **标准地图（高德）/ 等高线地图 / 卫星影像** 三种图层随时切换
- 显示 WGS-84 GPX 轨迹，展示时自动纠偏到 GCJ-02
- 顶部细状态条显示海拔、精度或轨迹总长，不遮挡地图主体

### 2. 记录轨迹与跟随定位

![记录中界面](docs/screenshots/02-recording.png)

点中间红色圆键开始记录，顶部显示「海拔 · 距离 · 计时」；蓝色定位键亮起表示正在跟随当前位置。停止记录后自动保存标准 GPX 到 `/sdcard/TrailWatch/export/`。

- 前台定位服务 + 1 Hz GPS + 网络辅助 + 部分唤醒锁，息屏、切后台仍持续定位
- 记录时自动过滤漂移过大与重复定位点（精度 > 80 m、间距 < 2 m 等）
- 三个小圆悬浮按钮取代原版的大按钮，屏幕绝大部分留给地图

### 3. 结束记录总结画面

![结束记录总结](docs/screenshots/06-summary.png)

停止记录后自动弹出仿 Garmin 风格的总结页：绿色徒步图标、轨迹缩略图、总距离（km）、运动时间、累计爬升（已做 GPS 海拔去噪）与均速。底部有醒目的 **「关闭」** 按钮，点按或按手表返回键即可关闭回到地图（关闭后地图上会显示刚记录的轨迹全貌）。

### 4. 地图图层切换

![地图图层切换](docs/screenshots/03-map-chooser.png)

菜单 →「切换地图」可在高德标准图、等高线地图、卫星影像之间切换，选择会记住，下次打开沿用。

### 5. GPX 轨迹列表与导入

![轨迹列表](docs/screenshots/04-track-list.png)

菜单 →「轨迹列表」集中显示已记录轨迹和导入轨迹（导入项带 `导入 ·` 前缀）。选中后自动缩放到轨迹全貌，方便出发前研究路线或事后复盘。

### 6. 圆形表适配的操作说明

![表盘内操作说明](docs/screenshots/05-help.png)

菜单 →「操作说明」打开专为圆形表盘设计的紧凑说明页，点按任意处关闭；不再使用会溢出表盘的系统对话框。

---

## 操作说明

| 操作 | 效果 |
| --- | --- |
| 单指拖动 | 平移地图，并暂停跟随 |
| 单指双击 | 放大一级 |
| 双指双击 | 缩小一级 |
| 双指捏合 / 张开 | 缩小 / 放大 |
| 左下定位键 | 回到当前位置并恢复跟随（蓝色为跟随中） |
| 中间圆键 | 开始 / 停止记录，停止后自动存 GPX 并弹出总结页 |
| 右下菜单键 | 打开菜单，上下滑动查看全部项目 |
| 菜单 → 切换地图 | 标准地图（高德）/ 等高线地图 / 卫星影像 |
| 菜单 → 轨迹全貌 | 缩放至当前轨迹完整可见 |
| 菜单 → 轨迹列表 | 选择已记录或导入的 GPX |
| 菜单 → 导出轨迹 | 另存当前轨迹为 GPX |
| 菜单 → 清除轨迹 | 清除当前显示的轨迹 |
| 菜单 → 操作说明 | 表盘内查看简版说明 |
| 菜单 → 退出 | 退出 App（会先保存正在进行的记录） |
| 总结页 → 关闭 | 关闭结束总结画面（按返回键也可），回到地图 |

**上下左右任意滑动都不会退出 App**（已关闭 Wear OS 的 `windowSwipeToDismiss`），退出请走 `菜单 → 退出`。

## GPX 导入 / 导出

- **导入**：把 `.gpx` 文件放到手表 `/sdcard/TrailWatch/import/`，然后在 App 中 `菜单 → 轨迹列表`，选择 `导入 · 文件名` 加载并自动缩放到全貌。
- **导出**：记录停止后自动写入 `/sdcard/TrailWatch/export/`；也可在菜单中手动「导出轨迹」。
- 轨迹文件均为标准 WGS-84 GPX 1.1，可与 Garmin、Strava、两步路等工具互通。

通过 ADB 推送示例：

```bash
adb push your-track.gpx /sdcard/TrailWatch/import/your-track.gpx
```

## 技术亮点

| 模块 | 实现 |
| --- | --- |
| 地图渲染 | 自研全屏 `MapView`，不依赖 `osmdroid`，避免原版 `R$drawable` 资源崩溃 |
| 等高线 | AWS Terrarium DEM → 高程网格 → Marching Squares 提取首曲线/计曲线 + 山体阴影，本地生成并缓存 |
| 坐标纠偏 | `Geo.wgs2gcj` / `gcj2wgs`，Web Mercator 基准 zoom 15，GPX 与 GPS 保持 WGS-84，显示统一转 GCJ-02 |
| 瓦片缓存 | 内存 LRU + 私有目录磁盘缓存，4 线程异步加载，不阻塞 UI |
| 后台定位 | `TrackService` 前台服务 + `START_STICKY` + `PARTIAL_WAKE_LOCK`，1 Hz GPS |
| 结束总结 | `SummaryOverlay` 仿 Garmin 风格展示轨迹缩略图、距离、时间、爬升与均速，带关闭按钮；累计爬升采用基准阈值去噪，避免 GPS 海拔抖动虚高 |
| 手势 | 单指拖动、单指双击放大、双指双击缩小、自研双指捏合/张开连续缩放（不用 `ScaleGestureDetector`） |
| 圆形表 UI | 矢量小圆按钮、可滚动圆形菜单、圆内自适配帮助页，全部控件避让表盘边缘 |

## 源码结构

```text
AndroidManifest.xml             清单与权限
build.sh                        无 Gradle 构建脚本（aapt2 + javac + d8 + apksigner）
releases/TrailWatch-2.0.0.apk   成品安装包
docs/screenshots/               手表实机截图
java/com/muse/trailwatch/
  MainActivity.java             主界面、菜单、按钮、GPX 加载与导出
  MapView.java                  全屏地图渲染、手势、动画缩放与跟随
  ContourEngine.java            Terrarium DEM 下载、等高线提取与山体阴影
  TileSource.java               地图图层定义与瓦片 URL
  TileCache.java                内存 LRU + 磁盘瓦片缓存（异步加载）
  Geo.java                      WGS-84 / GCJ-02 转换与 Web Mercator 投影（基准 zoom 15）
  Track.java / TrackPoint.java / GpxUtils.java / Repo.java   轨迹模型、GPX 解析/写入、文件目录
  TrackService.java             前台定位服务、记录、GPX 自动保存
  AppState.java                 进程内共享状态
  CircleButton.java / MenuOverlay.java / HelpOverlay.java   圆形表 UI 组件
res/values/styles.xml           主题（含 windowSwipeToDismiss=false）
res/drawable/*.xml              矢量图标
```

## 从源码构建

无需 Gradle / Android Studio，只需 JDK 17、Android build-tools r34 与 android.jar（platform 33）。

```bash
# 若工具链已在别处，直接指定目录
TOOLS_DIR=/path/to/tools ./build.sh

# 输出：./TrailWatch.apk
```

`build.sh` 依次执行 `aapt2 compile` → `aapt2 link` → `javac` → `d8` → `zipalign` → `apksigner`，缺少工具链时会打印下载地址。默认使用 `~/.android/debug.keystore` 签名（不存在则自动生成）。

## 地图数据与许可

- 底图与卫星瓦片：高德地图公开瓦片服务（GCJ-02）。
- 高程数据：AWS Terrarium elevation tiles（SRTM/Copernicus 等公开 DEM），用于本地生成等高线与山体阴影，缓存于应用私有目录。
- 这些在线服务各有使用条款，请勿用于超出其许可范围的高并发或商业分发。本项目代码采用 MIT 许可，详见 [LICENSE](LICENSE)。
