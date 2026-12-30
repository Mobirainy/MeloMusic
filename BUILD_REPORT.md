# Melo Music 1.0.0 构建与验证报告

- **日期**：2026-12-31
- **版本**：1.0.0（versionCode `1`）
- **应用 ID**：`com.melo.music`
- **项目地址**：<https://github.com/Mobirainy/MeloMusic>
- **许可**：GNU AGPL v3.0；上游来源、修改记录、第三方依赖和素材许可见 [licenses](licenses/)。

## 公开发布内容

Melo Music 是一个以网易云音乐账号为中心、按需实时读取的 Android 原生音乐播放器。本次公开发布包含：

- 在应用内使用网易云音乐二维码登录，凭据由 Android Keystore 加密保存；登录后只读取账号资料，歌单、推荐、搜索、歌词和播放地址在打开页面或主动刷新时获取。
- 首页、榜单、我的音乐、搜索、歌单与歌手／专辑页面；播放队列、红心收藏、在线播放、歌词与歌词行跟随动效。
- Material 风格应用图标和统一的 `MeloIcons` 图标入口；仓库不再包含厂商图标、本地曲库扫描或独立图标库模块。
- 系统预测式返回：页面转场由系统导航事件驱动；播放器、歌词、搜索和筛选在松手后执行页内返回。1.0.0 的设置界面不再提供「预测式返回动画」开关。
- 关于页的「项目地址」直接打开本仓库主页；「作者主页」打开作者 GitHub 主页。
- 面向公开仓库重写的 [README](README.md)、[软件说明](SOFTWARE_DESCRIPTION.md) 和 [许可说明](licenses/NOTICE.txt)。历史署名和许可证要求保留的说明仅放在 `licenses/`。

## 构建环境与结果

| 项目 | 值 |
| --- | --- |
| JDK | 21.0.10 |
| Android SDK | API 37（Android 17 平台） |
| Build Tools | 37.0.0（本机另有 35.0.0、36.0.0） |
| Gradle / Android Gradle Plugin | 9.9.3 / 9.5.3 |
| 构建命令 | `gradlew.bat --offline :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :app:lintDebug --console=plain` |
| 构建结果 | **BUILD SUCCESSFUL**（约 3 分 34 秒） |

`androidTest` 测试构建与 `testDebugUnitTest` 一并参与上述构建。

## 自动化验证

### JVM 单元测试

共 **37** 个测试，**37 通过 / 0 失败 / 0 错误 / 0 跳过**。

| 测试套件 | 数量 | 结果 |
| --- | ---: | --- |
| `LyricMotionTest` | 6 | 通过 |
| `ModelTest` | 16 | 通过 |
| `PlaybackStateTest` | 3 | 通过 |
| `PresentationTest` | 2 | 通过 |
| `RealtimePlaylistTest` | 4 | 通过 |
| `SettingsTest` | 2 | 通过 |
| `SwipeBackTest` | 4 | 通过 |

### Android 设备测试

在 Android 15（API 35）的 `sdk_gphone64_x86_64` 模拟器上，安装最终 APK 与测试 APK 后运行：

```sh
adb shell am instrument -w -r com.melo.music.test/com.melo.music.SmokeRunner
```

**13 项全部 PASS，0 失败**，覆盖以下行为：

- 冷启动与系统返回会话接入。
- 封面单次加载、离线状态和网易云凭据按需读取。
- Miuix 路由预测返回的提交、取消和嵌套路由。
- 播放器按住时不提前缩起、松手后收起；歌词、搜索、筛选松手后返回。
- 开启「减少动态效果」时退回普通返回。

设备测试只使用隔离的合成账号和接口响应，不修改真实网易云账号。真机与不同厂商系统的手势表现未逐一验证。

### 界面与链接检查

- 最终安装的包信息为 `versionName=1.0.0`、`versionCode=1`、`minSdk=28`、`targetSdk=37`。
- 模拟器使用真实 `adb shell input swipe` 从屏幕边缘滑动时，设置相关页面在按住阶段随系统返回进度移动；松手完成返回。
- 「界面交互」页面已没有「预测式返回动画」开关；仍保留触觉反馈、动画速度、减少动态效果，并说明系统预测返回与松手后页内返回的边界。
- 首页、设置、关于页实际打开检查通过；新图标、版本号、作者主页和项目地址生效。
- 在关于页点击「项目地址」后，Chrome 打开 `https://github.com/Mobirainy/MeloMusic`。

### Lint

`lintDebug` 完成：**0 errors / 32 warnings**。警告包括可使用 KTX 扩展、版本目录写法、旧 SDK 兼容分支、自定义 View 构造器提示等，不阻塞构建。完整报告位于构建产物的 `app/build/reports/lint-results-debug.html`（未纳入源码版本库）。

## 发布 APK

| 项目 | 值 |
| --- | --- |
| 文件 | `MeloMusic-v1.0.0.apk`（GitHub Release 附件；与本地构建的 `app-debug.apk` 字节相同） |
| 大小 | 41,699,867 字节 |
| SHA-256 | `53CDA421FF42D90F26544EEB58DBCF8AB7C667DA37B356BCDA62C14C2FBFECDC` |

可用以下命令校验：

```powershell
Get-FileHash -Algorithm SHA256 .\MeloMusic-v1.0.0.apk
```

APK 使用 Android 调试签名，适合测试、验收与侧载体验。若要分发给更广泛的最终用户，建议维护者使用受保护的发布密钥重新构建并签名；签名密钥和个人配置不应提交到仓库。

## 已知边界

- 预测式返回依赖系统与当前页面的返回状态；播放器、歌词、搜索和筛选属于页内步骤，按住时不缩成迷你栏，松手后才执行收起或返回。
- 网易云音乐使用第三方客户端接口，非官方授权项目；内容可用性取决于服务端状态、账号权限和版权。
- 部分付费内容、受版权限制的内容及厂商设备差异未做穷尽验证。
- 源码仓库不包含 APK 构建产物、`local.properties`、签名密钥、登录凭据或真实账号数据。
