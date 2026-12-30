# Melo Music

Melo Music 是一款围绕网易云音乐账号设计的 Android 原生音乐播放器：在应用内扫码连接账号，使用首页推荐、榜单、歌单、搜索、在线播放、同步歌词和红心收藏。它是在线优先的第三方客户端，不扫描本机曲库，也不会在登录时预先同步全部歌单——内容只在你打开页面或主动刷新时实时读取。

> **非官方项目**：Melo Music 与网易云音乐官方无隶属或代理关系。应用使用第三方客户端接口，未获得网易云音乐开放平台应用审批；可用性取决于服务端状态、网络和账号权限，请遵守所在地法律、平台规则及版权要求。

- 版本 **1.0.0**（versionCode `1`），应用 ID 为 `com.melo.music`
- 支持 Android 9 及以上（最低 API 28，目标 API 37）
- 项目主页：<https://github.com/Mobirainy/MeloMusic>
- 作者主页：<https://github.com/Mobirainy>
- 软件说明：[SOFTWARE_DESCRIPTION.md](SOFTWARE_DESCRIPTION.md)
- 构建与验证：[BUILD_REPORT.md](BUILD_REPORT.md)

## 功能

- **网易云账号**：App 内二维码登录、账号资料与会员信息、重新验证账号、退出登录；登录凭据通过 Android Keystore 加密保存在本机。
- **按需实时读取**：首页推荐和每日推荐、我喜欢的音乐、我的歌单、最近播放、榜单、歌手、专辑、歌单及歌曲资料；进入页面或刷新时才发起请求。
- **搜索**：搜索歌曲、歌手、专辑和歌单；保留本机最近搜索，可单条移除或清空历史。
- **播放**：Media3／ExoPlayer + 系统媒体会话，前台媒体播放服务和通知控制；播放／暂停、上一首、下一首、拖动进度、播放模式、倍速、定时关闭、音频输出设备及可拖动排序的播放队列。
- **喜欢与资料**：列表或播放页心形可写入／移除网易云红心，写入失败会回滚；歌曲菜单提供下一首播放、加入队列、歌曲详情、歌手／专辑、歌词和分享等入口。
- **歌词**：在线同步歌词、逐词点亮、翻译、字号、模糊强度与时间偏移；歌词行使用非线性和错峰跟随动效。无版权或权限受限的歌曲只展示可用资料和受限提示，不绕过平台限制。
- **界面**：首页／榜单／我的三个主页；浅色、深色和跟随系统；可调主题色、毛玻璃、玻璃不透明度、流光效果、封面尺寸与动效、动画速度、触感反馈与减少动态效果。
- **数据管理**：清除封面缓存、搜索历史和播放队列；退出账号会清除登录凭据、账号缓存和播放队列。

完整的产品说明、使用步骤、权限和限制见 [软件说明](SOFTWARE_DESCRIPTION.md)。

## 返回手势（1.0.0）

1.0.0 从设置中移除了「预测式返回动画」开关。在系统支持预测性返回的设备上，二级页面默认使用系统预测返回预览，只有开启「减少动态效果」才退回普通返回：

- 页面路由使用系统 `NavigationEventDispatcher` → Miuix `NavDisplay`，转场随系统返回进度移动，可回拉取消、松手提交或回弹。应用不拦截窗口原始触摸，不自行计算页面位移。
- 播放器、歌词、主页面搜索和筛选属于页面内步骤：按住期间画面保持不动，松手后才执行普通的页内返回或播放器收起弹簧。播放器收起沿用共享封面／迷你栏过渡，不随返回手势缩放。
- 旧版本可能留下的 `edgeBack=false` 设置值不再影响行为；此项不再显示或读取为开关。系统不提供预测预览时普通返回仍然可用；不同厂商的具体表现由系统实现决定。

## 数据与兼容性

应用直接通过 HTTPS 请求网易云音乐服务，不包含内置歌曲、账号或应用内广告／统计推送 SDK，也没有自建中转服务器。登录后只读取账号资料，打开或刷新具体页面时才请求对应内容，不会全量扫描账号歌单。封面缓存、搜索历史和队列保存在应用私有目录；清单设置 `allowBackup=false`、`usesCleartextTraffic=false`，只申请联网、网络状态、媒体播放前台服务和唤醒锁权限。

自动化测试使用隔离的假账号、合成接口响应、临时编号曲目和假时钟，不访问真实网易云账号，也不写入真实用户数据。真实服务下的全部账号类型、付费内容及厂商设备兼容性未逐一验证。

## 工程结构

- `app`：Kotlin、Jetpack Compose 页面与动效。`CloudLibrary`／`NeteaseClient` 处理账号和按需读取，`Playback` 管理统一播放状态，`PlayerLayer`／`PlayerSheet`／`Lyrics` 负责播放页与歌词，`Settings` 保存设置，`MeloIcons` 集中管理应用图标。
- `kit`：基于 [COUI-Kit](https://github.com/ItosEO/COUI-Kit) 的精简界面组件与兼容控件，自有代码按 MPL-2.0 提供。
- `app/src/test`：JVM 单元测试；`app/src/androidTest`：Android 设备测试，覆盖账号、按需读取、播放、歌词、预测返回和打包规则。
- [licenses](licenses/)：GNU AGPL 3.0、MPL-2.0、Apache-2.0、Skia BSD 等许可文本，以及第三方依赖和素材来源声明。`licenses/` 也作为应用内置的许可页面来源一起打包。

## 构建

需要 JDK 21、Android SDK 37.2、Build Tools 37 和兼容 AGP 9.5.3 的 Android Studio；依赖来自 Google Maven 与 Maven Central。设置 `ANDROID_HOME`，或在本地创建不纳入版本库的 `local.properties` 写 `sdk.dir`。

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug
```

Windows 使用 `gradlew.bat`。调试 APK 输出在 `app/build/outputs/apk/debug/app-debug.apk`，仪器测试 APK 输出在 `app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk`。安装后用以下命令运行设备测试（测试会临时写入合成账号状态，建议只在没有真实账号的模拟器上运行）：

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r com.melo.music.test/com.melo.music.SmokeRunner
```

可选参数 `-e capture true` 会把测试过程中的屏幕截图保存到应用 cache 目录；正常安装的应用不会截图。测试凭据库、合成曲目和假接口只存在于测试构建，不打包进主 APK。

## 许可与发布说明

本程序按 [GNU Affero General Public License v3.0](LICENSE) 提供，不附带担保。上游组件、修改记录、图标与动画素材来源及各自许可详见 [licenses](licenses/)：其中 `kit` 的自有代码适用 MPL-2.0，AndroidX／Material Icons／ZXing 等适用 Apache-2.0，部分上游素材适用 MPL-2.0。原作品权利与署名继续保留，完整对应源码在本仓库提供。

公开 GitHub 仓库的构建验证记录见 [BUILD_REPORT.md](BUILD_REPORT.md)。随仓库发布或本地构建的调试 APK 使用 Android 调试签名，只适合测试／验收；若用于正式分发，请自行使用受保护的发布签名构建，不要提交签名密钥、个人配置或账号凭据。
