# TrailWatch 2.1 for Wear OS + 手机伴侣

> 为圆形智能手表重写的户外轨迹与等高线地图 App —— 等高线可用、定位不断、按钮不挡图、滑动不误退出；配 Android 手机伴侣，可裁剪地图、导入 GPX、同 Wi-Fi 一键推送到手表。

[![Version](https://img.shields.io/badge/version-2.1.2-blue)](https://github.com/miclyz/TrailWatch-WearOS/releases/latest)
[![Companion](https://img.shields.io/badge/companion-1.0.1-orange)](https://github.com/miclyz/TrailWatch-WearOS/releases/latest)
[![Platform](https://img.shields.io/badge/platform-Wear%20OS%20%7C%20Android%208.0%2B-teal)](https://github.com/miclyz/TrailWatch-WearOS/releases/latest)
[![License](https://img.shields.io/badge/license-MIT-green)](LICENSE)

---

## 下载安装

**推荐从 Releases 下载最新版（带 Latest 标记与更新说明）：**

| 成品 | 下载 |
| --- | --- |
| 手表端 TrailWatch 2.1.2 | [⬇ TrailWatch-2.1.2.apk（61 KB）](https://github.com/miclyz/TrailWatch-WearOS/releases/download/v2.1.2/TrailWatch-2.1.2.apk) ｜ [仓库镜像](releases/TrailWatch-2.1.2.apk) |
| 手机伴侣 1.0.1 | [⬇ TrailWatchCompanion-1.0.1.apk（49 KB）](https://github.com/miclyz/TrailWatch-WearOS/releases/download/v2.1.1/TrailWatchCompanion-1.0.1.apk) ｜ [仓库镜像](releases/TrailWatchCompanion-1.0.1.apk) |

发行页：[Releases / v2.1.2](https://github.com/miclyz/TrailWatch-WearOS/releases/tag/v2.1.2)

| 项目 | 手表端 | 手机伴侣 |
| --- | --- | --- |
| 包名 | `com.muse.trailwatch`（可覆盖原版 1.0.6 与 2.0.0） | `com.muse.trailwatch.companion` |
| 适用 | Wear OS / Android 8.0+（minSdk 25，targetSdk 28），圆形表优先 | Android 8.0+ 手机 |
| 已验证设备 | 华为 Watch 2（LEO-DLXX，390×390 @ 320dpi，Android 8.0） | — |
| 权限 | 精确定位、前台定位服务、网络、存储（Android 9 及以下） | 仅网络（选 GPX 用系统文件选择器，无需存储权限） |
| 签名 | 调试密钥签名，可自行用 `build.sh` 重签 | 同左 |

**安装方式：**

```bash
adb install -r TrailWatch-2.1.2.apk                 # 手表
adb install -r TrailWatchCompanion-1.0.1.apk        # 手机
```

覆盖安装会保留手表 `/sdcard/TrailWatch/` 下已导入的 GPX 和离线地图包。

---

## 手机伴侣：裁剪地图 + 导入 GPX + 管理手表

![手表离线等高线地图](docs/screenshots/07-offline-map.png)

手机伴侣负责「选图 → 裁剪 → 打包 → 上传到手表」，手表端负责记录和显示，两端通过**同一 Wi-Fi** 直连，不需要电脑或 ADB。

### 连接步骤

1. 手机和手表连到**同一个 Wi-Fi**（不要连访客网络/AP 隔离网络）。
2. 手表打开 TrailWatch → 菜单 →「手机管理」，记下显示的局域网地址，例如 `192.168.50.166:8765`：

   ![手表端手机管理地址](docs/screenshots/08-phone-link.png)

3. 手机打开「TrailWatch 伴侣」，把该 IP 填入「手表 IP」→ 点「连接/管理」。连接成功后可查看手表上的离线地图与 GPX 列表，并逐项删除。

### 等高线与地图图源（含 VPN / 免费 key 方案）

**为什么会出现 "Map data not yet available"？** 那是 Esri 的占位瓦片：Esri `World_Topo_Map` / `World_Shaded_Relief` 在国内很多地区只提供到 z13，放大到 z14 以上就返回灰底提示，**开 VPN 也没用**。手机伴侣已加入占位瓦片识别与 `maxNativeZoom` 限制：超出图源真实级别的瓦片自动用上一级别放大，不再显示该提示。

「图层」菜单提供以下等高线图源：

| 图层 | 等高线 | 条件 | 说明 |
| --- | --- | --- | --- |
| **OpenTopoMap** | 真实等高线 + 阴影 | 需 VPN，免 key | 经典地形图，全球覆盖，z≤17，CC-BY-SA |
| **谷歌地形 `lyrs=p` + 本地等高线** | 地形阴影 + 本地等高线 | 需 VPN，免 key | 叠加 Terrarium 等高线，保证有等高线 |
| **Thunderforest Outdoors** | 真实等高线 + 徒步路线 | 免费 API key（15 万瓦片/月） | `api.thunderforest.com/outdoors/...`，z≤22，商用友好 |
| **MapTiler Outdoor** | 真实等高线 + 徒步路线 | 免费 API key（10 万请求/月） | `api.maptiler.com/maps/outdoor/...`，z≤22 |
| **Esri 卫星 + 本地等高线**（默认） | 本地 Terrarium 等高线 | 免 VPN、免 key | 卫星到 z18，等高线到 z15 后自动放大，开箱即用 |
| **高德标准 / 卫星 + 本地等高线** | 本地 Terrarium 等高线 | 免 VPN、免 key | 国内道路最全，z≤16 |
| **谷歌卫星 `lyrs=s` / 混合 `lyrs=y` / 自定义代理地址** | 可叠加等高线开关 | 需 VPN 或代理 | 支持 `{x}` `{y}` `{z}` `{s}` 模板与代理前缀 |

> 点击带 key 的图层会弹出输入框，填写自己免费注册的 key（仅存本机）。等高线叠加开关可对任意图层开启/关闭，底层等高线来自 AWS Terrarium 30 m DEM，本地生成首曲线、计曲线与山体阴影。

### 裁剪地图并导入手表

1. 在手机上选好图层和缩放级别，点「裁剪地图」进入裁剪模式。
2. 拖动地图、点「＋/－」调整范围，或在地图上**点两角**精确设定矩形；下方状态栏实时显示经纬度范围和预计瓦片数（上限 900 张）。
3. 点「下载打包」，填写地图名与最小/最大缩放级别（建议 10~15），开始下载并把底图 + 等高线 + 山体阴影烘焙成 256×256 瓦片，写入 `.twmap` 离线包。
4. 点「传地图到手表」→ 手表「菜单 → 切换地图 → 离线 · 地图名」即可全离线查看，自动居中并适配到包内最佳缩放级别。

### 导入 GPX 到手表

1. 手机点「选 GPX」，从任意目录选取 `.gpx`，手机上即刻预览轨迹与总长/时长。
2. 点「传 GPX 到手表」，成功后在手表「菜单 → 轨迹列表」选择 `导入 · 文件名` 加载。
3. 也可在「连接/管理」里查看和删除手表上的 GPX 与离线地图包。

> 仍可沿用旧办法：ADB 推送 GPX 到 `/sdcard/TrailWatch/import/`，或把 `.twmap` 解压后放进 `/sdcard/TrailWatch/maps/<地图名>/`。

---

## 手表端界面与功能图文介绍

### 1. 等高线地图 + 轨迹叠加

![等高线地图与西湖轨迹](docs/screenshots/01-contour-track.png)

等高线不是调用外部地图站点，而是根据 AWS Terrarium 高程瓦片在手表本地生成等高线与山体阴影，再叠加到高德底图上。上图为导入的杭州西湖 14.11 km 测试轨迹，轨迹与道路、山体对齐。

- 菜单 →「切换地图」支持 **标准地图 / 等高线地图 / 卫星影像 / 离线地图**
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

有离线地图包时，「切换地图」会自动增加「离线 · 地图名」一项，选中后自动居中并采用包内最佳瓦片级别。

### 5. GPX 轨迹列表与导入

![轨迹列表](docs/screenshots/04-track-list.png)

菜单 →「轨迹列表」集中显示已记录轨迹和导入轨迹（导入项带 `导入 ·` 前缀）。选中后自动缩放到轨迹全貌，方便出发前研究路线或事后复盘。

### 6. 圆形表适配的操作说明

![表盘内操作说明](docs/screenshots/05-help.png)

菜单 →「操作说明」打开专为圆形表盘设计的紧凑说明页，点按任意处关闭；不再使用会溢出表盘的系统对话框。

---

## 手表端操作说明

| 操作 | 效果 |
| --- | --- |
| 单指拖动 | 平移地图，并暂停跟随 |
| 单指双击 | 放大一级 |
| 双指双击 | 缩小一级 |
| 双指捏合 / 张开 | 缩小 / 放大 |
| 左下定位键 | 回到当前位置并恢复跟随（蓝色为跟随中） |
| 中间圆键 | 开始 / 停止记录，停止后自动存 GPX 并弹出总结页 |
| 右下菜单键 | 打开菜单，上下滑动查看全部项目 |
| 菜单 → 切换地图 | 标准 / 等高线 / 卫星 / 离线地图（有离线包时） |
| 菜单 → 轨迹全貌 | 缩放至当前轨迹完整可见 |
| 菜单 → 轨迹列表 | 选择已记录或导入的 GPX |
| 菜单 → 导出轨迹 | 另存当前轨迹为 GPX |
| 菜单 → 清除轨迹 | 清除当前显示的轨迹 |
| 菜单 → 操作说明 | 表盘内查看简版说明 |
| 菜单 → 手机管理 | 显示手机伴侣连接地址与已导入离线地图数 |
| 菜单 → 退出 | 退出 App（会先保存正在进行的记录） |
| 总结页 → 关闭 | 关闭结束总结画面（按返回键也可），回到地图 |

**上下左右任意滑动都不会退出 App**（已关闭 Wear OS 的 `windowSwipeToDismiss`），退出请走 `菜单 → 退出`。

## GPX 导入 / 导出

- **手机伴侣（推荐）**：选 GPX →「传 GPX 到手表」，同 Wi-Fi 一键导入。
- **文件目录**：把 `.gpx` 放到手表 `/sdcard/TrailWatch/import/`，然后在 App 中 `菜单 → 轨迹列表` 加载。
- **导出**：记录停止后自动写入 `/sdcard/TrailWatch/export/`；也可在菜单中手动「导出轨迹」。
- 轨迹文件均为标准 WGS-84 GPX 1.1，可与 Garmin、Strava、两步路等工具互通。

## 技术亮点

| 模块 | 实现 |
| --- | --- |
| 地图渲染 | 自研全屏 `MapView`，不依赖 `osmdroid`，避免原版 `R$drawable` 资源崩溃 |
| 等高线 | AWS Terrarium DEM → 高程网格 → Marching Squares 提取首曲线/计曲线 + 山体阴影，本地生成并缓存 |
| 坐标纠偏 | `Geo.wgs2gcj` / `gcj2wgs`，Web Mercator 基准 zoom 15，GPX 与 GPS 保持 WGS-84，显示统一转 GCJ-02 |
| 瓦片缓存 | 内存 LRU + 私有目录磁盘缓存，4~6 线程异步加载，不阻塞 UI |
| 离线地图包 | `.twmap`（ZIP + manifest.json + `tiles/<z>/<x>/<y>.png`），手机端烘焙底图/等高线/阴影，手表端 `OfflineMap` 读取并自动匹配最佳级别 |
| 局域网同步 | `TrackService` 内置 `WatchHttpServer`（端口 8765）：`GET /status`、`POST /upload`、`DELETE /file`；手机伴侣 `WatchClient` 上传 GPX 与地图包 |
| 后台定位 | `TrackService` 前台服务 + `START_STICKY` + `PARTIAL_WAKE_LOCK`，1 Hz GPS |
| 结束总结 | `SummaryOverlay` 仿 Garmin 风格展示轨迹缩略图、距离、时间、爬升与均速，带关闭按钮；累计爬升采用基准阈值去噪，避免 GPS 海拔抖动虚高 |
| 手势 | 手表：单指拖动、单指双击放大、双指双击缩小、自研双指捏合/张开；手机：标准缩放手势 + 双指捏合 |
| 圆形表 UI | 矢量小圆按钮、可滚动圆形菜单、圆内自适配帮助页，全部控件避让表盘边缘 |

## 源码结构

```text
AndroidManifest.xml             手表端清单与权限
build.sh                        手表端无 Gradle 构建脚本
java/com/muse/trailwatch/
  MainActivity.java             主界面、菜单、按钮、GPX 加载与导出
  MapView.java                  全屏地图渲染、手势、动画缩放与跟随
  ContourEngine.java            Terrarium DEM 下载、等高线提取与山体阴影
  TileSource.java               地图图层定义与瓦片 URL
  TileCache.java                内存 LRU + 磁盘瓦片缓存（异步加载）
  OfflineMap.java               离线 .twmap 地图包扫描与瓦片读取
  WatchHttpServer.java          局域网 HTTP 接收服务（GPX / 地图包管理）
  Geo.java                      WGS-84 / GCJ-02 转换与 Web Mercator 投影（基准 zoom 15）
  Track.java / TrackPoint.java / GpxUtils.java / Repo.java   轨迹模型、GPX 解析/写入、文件目录
  TrackService.java             前台定位服务、记录、GPX 自动保存、HTTP 服务宿主
  AppState.java                 进程内共享状态
  CircleButton.java / MenuOverlay.java / HelpOverlay.java / SummaryOverlay.java   圆形表 UI 组件
res/values/styles.xml           主题（含 windowSwipeToDismiss=false）
res/drawable/*.xml              矢量图标

companion/                      Android 手机伴侣客户端（独立包 com.muse.trailwatch.companion）
  AndroidManifest.xml / build.sh
  java/com/muse/trailwatch/companion/
    MainActivity.java           图层切换、GPX 选择、裁剪打包、手表管理
    PhoneMapView.java           手机地图、轨迹预览、框选裁剪
    TileCache.java              图层定义（Esri / 高德 / 谷歌模板）与瓦片缓存
    ContourEngine.java          等高线生成（手表端同源）
    TileBaker.java              底图 + 等高线烘焙为 256×256 离线瓦片
    PackageBuilder.java         裁剪区域多线程下载与 .twmap 打包
    WatchClient.java            手表局域网 HTTP 客户端
    Geo.java / Track.java / TrackPoint.java / GpxUtils.java
  res/                          手机端主题与矢量图标

releases/                       成品 APK（手表端与手机伴侣）
docs/screenshots/               手表实机截图
```

## 从源码构建

无需 Gradle / Android Studio，只需 JDK 17、Android build-tools r34 与 android.jar（platform 33）。手表端和手机伴侣各自带独立 `build.sh`：

```bash
# 手表端 -> ./TrailWatch.apk
TOOLS_DIR=/path/to/tools ./build.sh

# 手机伴侣 -> ./TrailWatchCompanion.apk
TOOLS_DIR=/path/to/tools ./companion/build.sh
```

注意：手机伴侣 `build.sh` 使用 `-classpath android.jar`（而非 `-bootclasspath`），以便 javac 支持 Java 8 lambda 并由 d8 自动 desugar。

## 地图数据与许可

- 手表在线底图与卫星瓦片：高德地图公开瓦片服务（GCJ-02）。
- 手机伴侣底图：OpenTopoMap（CC-BY-SA，需署名）、Thunderforest Outdoors / MapTiler Outdoor（需自行申请免费 key）、Esri World Imagery（WGS-84）、高德（GCJ-02），以及用户自行配置的谷歌瓦片地址（需自行遵守当地网络规定与谷歌服务条款）。
- 高程数据：AWS Terrarium elevation tiles（SRTM/Copernicus 等公开 DEM），用于生成等高线与山体阴影。
- 这些在线服务各有使用条款，请勿用于超出其许可范围的高并发或商业分发。本项目代码采用 MIT 许可，详见 [LICENSE](LICENSE)。
