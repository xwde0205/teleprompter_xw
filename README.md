# 不羁提词器（teleprompter_xw）

[English](README_EN.md) | 中文

为口播录制打造的 Android 悬浮提词器：开着相机拍视频的同时，让文稿悬浮在屏幕上自动滚动，视线不用离开镜头。

## 更新记录

见 [CHANGELOG.md](CHANGELOG.md)。

## ⚠️ 本 App 自用，未上架应用市场，悬浮窗权限需手动解锁

本应用通过 APK 直接安装（未知来源），Android 13+ 系统默认禁止其开启悬浮窗权限。安装后需手动解锁一次：

1. 打开 设置 → 应用 → **不羁提词器** → 点右上角 **⋮** → 选 **「允许受限设置」**（Allow restricted settings）
2. 回到 设置 → 应用 → 特殊应用权限 → **显示在其他应用上层** → 允许

也可以用 adb 安装，不会被标记受限：`adb install -r app-release.apk`

## 下载

前往 [Releases](https://github.com/xwde0205/teleprompter_xw/releases) 下载最新 APK（约 8.8MB，minSdk 26 / Android 8.0+）。

## 功能

- **悬浮提词窗**：任意 App 之上悬浮显示文稿，配合系统相机/录屏拍摄口播视频
- **一键开拍**：点悬浮窗中央大按钮 → 倒计时（0–15 秒可调）→ 自动滚动，滚到底自动暂停
- **边拍边控**：滚动时隐藏全部控件，单击内容区暂停并呼出工具栏；拖拽工具栏移动窗口
- **拖拽缩放**：拖角标实时调整窗口大小（全程零卡顿），竖向/横向两套尺寸分别记忆，窗口位置和大小关闭后仍记忆
- **悬浮球**：一键收起为悬浮小球，点击随时展开，不挡相机画面
- **窗口旋转**：0°/90°/180°/270° 方向菜单一键切换，也可跟随系统相机方向
- **回到开头**：一键回到文稿起点重新来一遍
- **文稿管理**：本地 Room 数据库保存多条稿件，新建稿件标题留空时自动取正文首行作标题；完整滚动过的稿件自动归档到「已完成」页签
- **精细调节**：字号 / 行距 / 背景不透明度 / 读行标记位置 / 滚动速度（带实时预览）/ 口播语速 / 倒计时，设置即时生效
- **提词架适配**：水平镜像（分光镜提词架）、文本居中对齐、上下边缘渐变聚焦
- **蓝牙遥控 · 跟随相机录像**：悬浮窗叠加在系统相机上时，蓝牙遥控「开始拍摄」的瞬间提词器自动同步开始滚动，停止录像自动暂停（需在悬浮窗设置中开启「蓝牙遥控 · 跟随相机录像」开关）
- **多语言**：界面支持中文和英文，可跟随系统或在应用内切换
- **明暗双主题**：影棚暗色 / 日光亮色，跟随系统切换

## 截图

| 主页 · 稿件列表 | 编辑器 | 悬浮提词窗 |
|:---:|:---:|:---:|
| ![主页](screenshots/home_list.png) | ![编辑器](screenshots/editor.png) | ![悬浮窗](screenshots/overlay.png) |
| **悬浮窗叠加相机（滚动中）** | **悬浮球** | **悬浮窗设置面板** |
| ![叠加相机](screenshots/overlay_on_camera.png) | ![悬浮球](screenshots/floating_bubble.png) | ![设置](screenshots/overlay_settings.png) |

## 技术栈

Kotlin + Jetpack Compose（Material 3）· Room · DataStore · WindowManager 悬浮窗（`SYSTEM_ALERT_WINDOW`）· minSdk 26 / targetSdk 37

## 构建

```bash
git clone https://github.com/xwde0205/teleprompter_xw.git
cd teleprompter_xw
./gradlew assembleDebug     # 调试包
./gradlew assembleRelease   # 发布包（正式签名，密钥由 keystore.properties 配置，不入库）
```

产物位于 `app/build/outputs/apk/`。

## 使用

1. 安装 APK，首次开启悬浮窗权限
2. 新建稿件，粘贴口播文稿（标题留空自动取首行）
3. 点卡片上的「提词」打开悬浮窗
4. 回到相机界面，点悬浮窗中央按钮，倒计时后开滚
5. 拍摄中途可收起为悬浮球腾出画面；开启「蓝牙遥控 · 跟随相机录像」后，遥控器开始/停止拍摄时提词器自动同步开始/暂停
6. 完整滚完一遍的稿件会自动进入主页「已完成」页签

## 开源协议

[MIT License](LICENSE)
