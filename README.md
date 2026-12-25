<div align="center">

<img src="docs/branding/banner.svg" width="100%" alt="LyricsFlow — Let the words flow." />

**让歌词，随音乐流动。**

为 Spotify 等本机音乐 App 带来同步歌词、中文翻译与音乐评论。

[![Release](https://img.shields.io/github/v/release/2351548518/LyricsFlow?style=flat-square&color=3273f4&cacheSeconds=300&v=1.1.2)](https://github.com/2351548518/LyricsFlow/releases/latest)
![Android](https://img.shields.io/badge/Android-7.0%2B-3273f4?style=flat-square)
![UI](https://img.shields.io/badge/UI-Jetpack_Compose-607d8b?style=flat-square)
[![Downloads](https://img.shields.io/github/downloads/2351548518/LyricsFlow/total?style=flat-square&color=3273f4&cacheSeconds=300&v=1.1.2)](https://github.com/2351548518/LyricsFlow/releases)

[下载正式版](https://github.com/2351548518/LyricsFlow/releases/latest) · [快速开始](#快速开始) · [界面预览](#界面预览) · [反馈问题](https://github.com/2351548518/LyricsFlow/issues)

</div>

## 它能做什么

LyricsFlow 读取本机播放器的曲目与进度，把歌词放在你正在听的音乐旁边。它提供歌词与评论阅读，不播放或下载音乐，也不要求登录 Spotify。

| 功能 | 体验 |
| --- | --- |
| **四种歌词来源** | QQ 音乐 → 网易云 → AMLL → LRCLIB 自动匹配；可手动搜索、绑定具体记录，记住每首歌的选择 |
| **繁简中文匹配** | 播放器显示「偏愛 張芸京」时，搜索框自动填入「偏爱 张芸京」。手动输入繁体后，点搜索也会显示实际查询词。播放页保留原歌名 |
| **双语与逐字歌词** | 罗马音位于原文上方，支持原文／注音／中文词组对应及三种独立字号；首页“译 / 罗”独立开关，当前行突出显示，支持已有真实时间戳的逐字高亮与时间校准 |
| **全屏歌词** | 轻点歌词展开阅读，只保留歌名、歌手和歌词；原背景与同步状态保持，支持展开/返回动画、再次轻点或系统返回退出 |
| **AI 模型与功能** | 在「我的」配置一套 OpenAI 兼容服务、API Key 和模型，供歌词翻译、罗马音补全和歌曲专属歌词动效使用。动效按歌曲设计配色、字体比例和句内样式。翻译一次提交整首歌的缺失译文，应用内每日不限量。译文与罗马音支持备份和 GitHub 同步，服务费用由提供者收取 |
| **音乐评论** | 阅读 QQ 音乐、网易云的热门与最新评论；评论与歌词可独立匹配，不支持发布或点赞 |
| **随封面变换的主题** | 封面取色、动态网状渐变、中心与边缘柔化过渡；支持调节模糊程度、字号、配色和声明式主题文件 |
| **桌面悬浮歌词** | 原文与译文同色；自定义字体颜色、字号、0%–100% 背景不透明度，支持拖动、调整宽度和锁定穿透 |
| **本地与 GitHub 数据** | 收藏歌词、导入导出、本地备份；可选 GitHub 登录，将主题、配置、歌词、逐曲选择和独立评论绑定手动同步到专用私有仓库 |
| **应用内更新** | 在“我的 → 检查更新”检查 GitHub 正式版，有更新时自动下载、校验并打开系统安装界面 |

AMLL、LRCLIB 的收录范围和译文情况取决于社区记录；没有真实逐字时间戳时按行同步。

## 界面预览

<table>
  <tr>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222517452.jpg" alt="LyricsFlow 功能预览 1" width="260" /></td>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222601540.jpg" alt="LyricsFlow 功能预览 2" width="260" /></td>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222524041.jpg" alt="LyricsFlow 功能预览 3" width="260" /></td>
  </tr>
</table>

<details>
<summary>查看更多功能与个性化界面</summary>

<table>
  <tr>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222541320.png" alt="LyricsFlow 功能预览 4" width="260" /></td>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222549857.jpg" alt="LyricsFlow 功能预览 5" width="260" /></td>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222618436.jpg" alt="LyricsFlow 功能预览 6" width="260" /></td>
  </tr>
  <tr>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222629785.jpg" alt="LyricsFlow 个性化预览 1" width="260" /></td>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222639463.jpg" alt="LyricsFlow 个性化预览 2" width="260" /></td>
    <td><img src="https://raw.githubusercontent.com/2351548518/images/main/20260908/20261028222649347.jpg" alt="LyricsFlow 个性化预览 3" width="260" /></td>
  </tr>
</table>

截图中的歌词与封面来自对应音乐平台，仅用于展示阅读界面。

</details>

## 快速开始

1. 从 [GitHub Releases](https://github.com/2351548518/LyricsFlow/releases/latest) 下载最新的 `LyricsFlow-v<版本号>.apk` 并安装，支持 **Android 7.0 / API 24 及以上**。
2. 在“我的 → 播放与悬浮窗”授予**通知使用权**，然后在 Spotify 等支持的音乐 App 中播放歌曲。
3. 返回首页查看歌词。若版本或歌曲不符，点击来源按钮或“歌曲匹配”，搜索并确认记录；选择会随歌曲保存。
4. 需要悬浮歌词时，授予“显示在其他应用上层”权限并主动开启；翻译与 GitHub 同步均可按需配置。
5. 在“我的 → 检查更新”获取后续正式版。无需登录 GitHub；下载完成后按系统提示允许 LyricsFlow 安装应用，再确认更新。支持取消、失败重试与重新打开安装界面。

**从开发调试版迁移：** 正式版使用独立签名，不能直接覆盖旧调试版。请先在旧版导出本地备份，或完成 GitHub 同步，再卸载旧版、安装正式版并恢复。API Key、GitHub 登录凭证和系统权限需要重新配置。后续正式版保留同一签名，可覆盖升级。

**大备份兼容性**　从 v1.1.1 起，超过 3,000 条记录的备份使用格式 1.1，较小的备份仍用 1.0。v1.1.0 及更早的应用只能读取格式 1.0。请先更新参与同步的设备，并保留原始备份。详见[备份兼容性](docs/GitHub-Sync.md)。

## 数据与隐私

- **本地优先。** 不登录也能使用歌词阅读、评论、本地收藏与个性化。
- **只读取播放信息。** 通知使用权用于访问音乐 MediaSession 的曲目和进度；封面缺失时可读取同一播放器、会话和歌名匹配的音乐通知封面，不读取聊天通知正文。
- **AI 服务由你选择。** 授权后，翻译与罗马音补全会发送待处理的歌词和行 ID。启用歌曲动效后，首批请求会发送整首歌的非空歌词、歌名及可用的歌手、专辑、曲风和歌曲背景，包括你补充的资料。三项功能共用服务和模型，API Key 通过 Android Keystore 加密保存。更换服务地址后需重新填入 Key 并授权。
- **可分别清理缓存。** 在“我的 → 导入、导出与备份”查看并清理网络响应、封面或 AI 动效。清理网络缓存不会删除已生成的动效；清理动效后重新生成可能产生服务费用。
- **同步由你操作。** GitHub Device Flow 登录后，连接或创建专用私有仓库，再预览并上传或下载快照；不会自动后台上传。恢复时同 ID 采用云端版本，并保留恢复前备份。
- **凭证不随备份导出。** API Key、GitHub Token、系统权限和悬浮窗位置均不包含在应用备份中。

## 常见问题

**为什么偶尔没有歌词或提示 HTTP 503？**

来源的收录、网络和接口可用性会变化。可以重试、切换来源，或在歌曲匹配中手动指定记录；已有歌词缓存可继续阅读。QQ／网易云适配使用非官方公开接口。

**刷新和重新自动匹配有什么不同？**

刷新重新获取当前来源的当前记录。重新自动匹配按 QQ → 网易云 → AMLL → LRCLIB 查找，成功后解除本曲的固定选择。

**歌词进度不准，或换了音乐 App 后没有跟随？**

在“播放与悬浮窗”检查权限、优先播放器和连接状态；也可对当前歌曲、当前来源进行时间校准。未校准时默认为 0 ms。校准随完整备份迁移，单曲歌词包不改变其他设备的校准。同步精度取决于播放器提供的进度；远程 Spotify 设备播放不在本机连接支持范围内。

**GitHub 同步一定要注册自己的 OAuth App 吗？**

发行版已配置公开 Client ID，可直接发起设备登录。自行部署时可使用自己的 OAuth App，并启用 Device Flow，见 [注册与使用说明](docs/GitHub-Sync.md)。

## 构建与开发

原生 **Kotlin + Jetpack Compose**，使用 Gradle Wrapper、JDK 21、Android SDK 37。先配置 Android SDK 路径与 [Android CLI](https://developer.android.com/tools/android-cli)。

```powershell
# 构建调试版
android build :app:assembleDebug -- --console=plain

# 构建、单元测试与静态检查
android build :app:assembleDebug -- :app:assembleDebugAndroidTest :app:testDebugUnitTest :app:lintDebug --console=plain

# 独立模拟器上的默认回归
./scripts/Run-AndroidQa.ps1 -Device emulator-5554 -SkipBuild
```

正式签名、Release 构建、校验和与升级验证见 [发行维护说明](docs/Release.md)。默认回归会在指定设备上安装测试 APK，请使用独立测试设备。

| 资料 | 内容 |
| --- | --- |
| [实现说明](docs/Android-Implementation.md) | 工程分层、运行方式与支持边界 |
| [验收记录](docs/android-qa/README.md) | 真机、模拟器、来源与数据验证证据 |
| [主题 Schema](docs/lyricsflow.style.schema.json) | 声明式主题格式 |
| [歌词动效格式](docs/Song-Motion-Format.md) | 整曲分析、样式继承与入场动作的组合规则 |
| [v1.1.0 发行说明](docs/releases/v1.1.0.md) | 歌曲专属歌词动效、彩色歌词可读性与统一 AI 模型配置 |
| [品牌资源](docs/branding/README.md) | SVG Logo、PNG 与 Android 图标 |
| [v1.1.2 发行说明](docs/releases/v1.1.2.md) | 渲染、缓存、网络取消与代码结构优化 |
| [v1.1.1 发行说明](docs/releases/v1.1.1.md) | 繁体歌名检索、横屏阅读、缓存管理和大备份兼容性 |
| [v1.0.9 发行说明](docs/releases/v1.0.9.md) | 首页工具栏同排、设置布局统一、歌曲匹配与评论交互修复 |
| [v1.0.8 发行说明](docs/releases/v1.0.8.md) | 紧凑悬浮歌词、设置界面精简与「我的」页面排序 |
| [v1.0.7 发行说明](docs/releases/v1.0.7.md) | 词组对应、独立字号、模型容错与备份同步优化 |
| [v1.0.6 发行说明](docs/releases/v1.0.6.md) | 罗马音补全与标注同步，评论按钮统一样式 |
| [v1.0.5 发行说明](docs/releases/v1.0.5.md) | 请求取消、缓存与内存优化，候选时长显示为分秒 |
| [v1.0.4 发行说明](docs/releases/v1.0.4.md) | 封面多来源恢复、灰图过滤与自动重试 |
| [v1.0.3 发行说明](docs/releases/v1.0.3.md) | 减少空闲开销、内存优化与导出修复 |
| [v1.0.2 发行说明](docs/releases/v1.0.2.md) | 全屏歌词、应用内更新、设置布局与整首翻译 |
| [v1.0.1 发行说明](docs/releases/v1.0.1.md) | 图标配色与覆盖升级说明 |
| [v1.0.0 发行说明](docs/releases/v1.0.0.md) | 首版功能与安装说明 |

## 致谢与参考

- [Pear-Wall](https://github.com/Nevodev/Pear-Wall)：随封面变化的动态网状渐变设计参考。
- [AMLL TTML DB](https://github.com/amll-dev/amll-ttml-db)：社区 TTML 歌词来源。
- [LRCLIB](https://lrclib.net/)：社区歌词检索与同步歌词。
- [Jetpack Compose](https://developer.android.com/compose)：Android 原生界面与图形能力。
- QQ 音乐、网易云音乐及参与歌词制作、翻译和维护的贡献者。

LyricsFlow 与上述音乐平台无隶属关系；第三方歌词、封面、评论及数据遵循各自权利与条款。
