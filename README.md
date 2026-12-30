# TrailWatch 2.0 (Wear OS)

为圆形智能手表（华为 Watch 2 / Wear OS，Android 8.0+）重写的户外轨迹与等高线地图 App，沿用原包名 `com.muse.trailwatch`，可直接覆盖安装。

## 为什么重写

原版 TrailWatch 1.0.6 存在几个影响户外使用的问题：依赖 `osmdroid` 资源导致崩溃、等高线图层（OpenTopoMap）无法打开、底部按钮过大遮挡地图、定位更新在息屏/后台后停止、Wear OS 右滑手势误退出。本版本从零实现地图渲染与定位服务，逐项解决。

## 功能

- **等高线地图**：本地由 AWS Terrarium 高程瓦片生成等高线与山体阴影，叠加在高德底图上；不依赖 OpenTopoMap/OSM 等常不可达的瓦片服务。
- **坐标纠偏**：底图为 GCJ-02，GPX 轨迹与 GPS 定位按 WGS-84 保存/读取，显示时统一转换到 GCJ-02，轨迹与道路对齐。
- **前台定位服务**：1 Hz GPS + 网络辅助定位 + 部分唤醒锁，息屏、切后台仍持续定位与记录；停止记录自动保存 GPX。
- **圆形表适配**：三个小圆悬浮按钮 + 顶部细状态条 + 可滚动圆形菜单 + 表盘内精简帮助页。
- **滑动不退出**：关闭 Wear OS `windowSwipeToDismiss`，上下左右任意滑动只作用于地图/菜单；退出通过 `菜单 → 退出`。
- **手势缩放**：单指双击放大、双指双击缩小、双指捏合/张开连续缩放。

## 操作说明

| 操作 | 效果 |
| --- | --- |
| 单指拖动 | 平移地图，并暂停跟随 |
| 单指双击 | 放大一级 |
| 双指双击 | 缩小一级 |
| 双指捏合 / 张开 | 缩小 / 放大 |
| 左下定位键 | 回到当前位置并恢复跟随（蓝色为跟随中） |
| 中间圆键 | 开始 / 停止记录，停止后自动存 GPX |
| 右下菜单键 | 打开菜单，上下滑动查看全部项目 |
| 菜单 → 切换地图 | 标准地图（高德）/ 等高线地图 / 卫星影像 |
| 菜单 → 轨迹全貌 | 缩放至当前轨迹完整可见 |
| 菜单 → 轨迹列表 | 选择已记录或导入的 GPX |
| 菜单 → 导出轨迹 | 另存当前轨迹为 GPX |
| 菜单 → 清除轨迹 | 清除当前显示的轨迹 |
| 菜单 → 操作说明 | 表盘内查看简版说明 |
| 菜单 → 退出 | 退出 App（会先保存正在进行的记录） |

## GPX 导入 / 导出

- 导入：把 `.gpx` 文件放到手表 `/sdcard/TrailWatch/import/`，然后在 App 中 `菜单 → 轨迹列表`，选择 `导入 · 文件名` 加载并自动缩放到全貌。
- 导出：记录停止后自动写入 `/sdcard/TrailWatch/export/`；也可在菜单中手动「导出轨迹」。
- 轨迹文件均为标准 WGS-84 GPX 1.1。

通过 ADB 推送示例：

```bash
adb push your-track.gpx /sdcard/TrailWatch/import/your-track.gpx
```

## 源码结构

```text
AndroidManifest.xml          清单与权限
build.sh                     无 Gradle 构建脚本（aapt2 + javac + d8 + apksigner）
java/com/muse/trailwatch/
  MainActivity.java          主界面、菜单、按钮、GPX 加载与导出
  MapView.java               全屏地图渲染、手势、动画缩放与跟随
  ContourEngine.java         Terrarium DEM 下载、等高线提取（marching squares）与山体阴影
  TileSource.java            地图图层定义与瓦片 URL
  TileCache.java             内存 LRU + 磁盘瓦片缓存（异步加载）
  Geo.java                   WGS-84 / GCJ-02 转换与 Web Mercator 投影（基准 zoom 15）
  Track.java / TrackPoint.java / GpxUtils.java / Repo.java   轨迹模型、GPX 解析/写入、文件目录
  TrackService.java          前台定位服务、记录、GPX 自动保存
  AppState.java              进程内共享状态
  CircleButton.java / MenuOverlay.java / HelpOverlay.java   圆形表 UI 组件
res/values/styles.xml        主题（含 windowSwipeToDismiss=false）
res/drawable/*.xml           矢量图标
```

## 构建

无需 Gradle / Android Studio，只需 JDK 17、Android build-tools r34 与 android.jar（platform 33）。

```bash
# 若工具链已在别处，直接指定目录
TOOLS_DIR=/path/to/tools ./build.sh

# 输出：./TrailWatch.apk
```

`build.sh` 会依次执行 `aapt2 compile` → `aapt2 link` → `javac` → `d8` → `zipalign` → `apksigner`，缺少工具链时会打印下载地址。默认使用 `~/.android/debug.keystore` 签名（不存在则自动生成）。

安装到手表：

```bash
adb install -r TrailWatch.apk
```

## 地图数据与许可

- 底图瓦片：高德地图公开瓦片服务（GCJ-02）；卫星影像：高德。
- 高程数据：AWS Terrarium elevation tiles（SRTM/Copernicus 等公开 DEM），用于本地生成等高线与山体阴影，并缓存到应用私有目录。
- 这些在线服务各有使用条款，请勿用于超出其许可范围的高并发或商业分发。本项目代码采用 MIT 许可，详见 [LICENSE](LICENSE)。
