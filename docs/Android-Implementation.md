# Android 实现与运行说明

2026-12-14 更新。当前版本见 [v1.1.1 发行说明](./releases/v1.1.1.md)。工程包名为 `com.example.lyricsflow`，最低 API 24，编译和目标 API 37。签名、打包及发布流程见 [发行维护说明](./Release.md)。

## 运行

在工程根目录使用 Android CLI：

```powershell
android emulator list
android emulator start Medium_Phone_API_37.0
android emulator start Medium_Tablet
android build :app:assembleDebug -- --console=plain
android run --device=emulator-5554 --apks=app/build/outputs/apk/debug/app-debug.apk
android run --device=emulator-5556 --apks=app/build/outputs/apk/debug/app-debug.apk
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，使用调试签名。应用内没有音乐下载或音频播放器。

首次启动有两条路径：授权通知使用权后，在支持的音乐 App 中播放；或主动进入原创内容预览。也可直接搜索歌曲、填写网易云数字 ID／QQ songmid，浏览真实歌词与评论。手动浏览与预览都有明确标记。

## 已实现

2026-10-28 代码审查修订：搜索状态随歌曲隔离；评论匹配使用独立记录并进入备份/同步；修复收藏恢复及异步切歌回写；翻译同时校验歌曲、来源与原文 hash；进入预览清理前一首歌状态。验证结果见 [代码审查与真机回归](./android-qa/Code-Audit.md)。

| 模块 | 实际行为 |
| --- | --- |
| 原生界面 | Jetpack Compose。手机竖屏单栏，低高度横屏把控制区放到歌词右侧，平板使用双栏。预览曲播放结束后可从头重播 |
| 控件与阅读 | 完整封面色系控件角色；单选实色底＋勾选，开关显示开／关；我的／设置／评论分层卡片，匹配弹窗同色系；平板阅读列最大 840 dp |
| 播放监听 | 用户授权 NotificationListenerService 后访问 MediaSession；允许列表过滤；优先正在播放的 Spotify，可固定 QQ／网易云等；前台每 15 秒校准 |
| 时间轴 | 基于单调时钟重建进度；暂停、seek、倍速；缺进度时不选中同步行；逐曲／逐来源偏移，正值表示延后 |
| QQ 直连 | 完整关键词搜索、每页 30 条及后续页，失败时降级 Desktop／Smartbox 并提示；区分 MID／数字 ID；GetPlayLyricInfo 原文＋译文，旧逐行接口降级；新版热评及最新评论 |
| 搜索与匹配 | QQ 音乐、网易云音乐、AMLL 和 LRCLIB 四个歌词来源；译名／合作歌手别名、近似候选排序、分页去重；最多 3 种查询／300 首展示；优先来源可自动回退其余源；同录音多发行按专辑／时长选择，保留主唱、时长、版本保护和具体失败原因 |
| 网易云直连 | 搜索、详情、原文、译文、来源罗马音、热门／最新评论；可选 Enhanced 协议 HTTPS 网关 |
| 补充来源 | AMLL 搜索仓库索引并按需读取 TTML，LRCLIB 提供搜索与歌词。两个来源均不提供评论 |
| 歌词格式 | LRC、多时间戳、offset、增强 LRC、YRC、基础 TTML、明文 QRC；不生成虚假逐字时间戳；拒绝 DTD、实体及过深 XML |
| 评论 | 只读双来源；进入时固定歌曲；独立匹配、来源偏好、热门／最新；按 ID 去重；QQ 用 PageNum＋末条 SeqNo 续页，游标不前进时停止 |
| 渲染 | 经典滚动、手动滚动后的跟随恢复、有限分区自由排版、CJK 竖排、来源词时间高亮；支持减少动态效果 |
| 个性化 | 四种固定配色＋跟随封面 RGB 均色、亮／暗／系统、字号、译文与注音开关、清晰封面／私有背景图及反色歌词；取色后台计算并缓存；主题预览后应用；首页与悬浮窗独立目标覆盖 |
| 声明式主题 | 以 [JSON Schema](./lyricsflow.style.schema.json) 校验；打包同一文件为资产；字体、字重、颜色、布局、透明度及白名单关键帧；没有脚本执行器 |
| 悬浮窗 | 系统 Overlay Window＋specialUse 前台服务；拖动、宽度缩放、锁定穿透；通知及应用内解锁／关闭；熄屏／锁屏隐藏；暂停 5 分钟隐藏，恢复后显示 |
| AI 模型 | 翻译、罗马音和[歌词动效](./Song-Motion-Format.md)共用用户授权的 HTTPS 服务。密钥绑定主机、端口和路径，切换服务需重新填写并授权。翻译一次提交全曲缺失译文，保留已有译文，跳过中文。罗马音优先使用来源注音 |
| 数据 | SQLite 事务存储、SharedPreferences 和 Keystore。网络响应和动效分别计量，封面单独存放。歌词库按需加载，点开后读取整首歌词。系统文件选择器分别处理歌词、主题、图片和备份 |
| 文件安全 | 文件字节上限、JSON 深度上限、主题字段校验、ZIP 路径白名单、重复条目拒绝；背景图压缩为私有副本并原子替换；凭证排除系统和手工备份 |

## 工程分层

- `core/`：共享状态、规范歌词／曲目、时钟、解析器、主题时间轴、悬浮窗显示策略。
- `playback/`：音乐会话访问、回调与仲裁。不读取聊天通知正文。
- `data/`：HTTPS 提供者、缓存、SQLite、加密凭证、Schema 校验、文件传输。
- `overlay/`：原生 TextView 悬浮窗与前台通知；与首页共用播放快照和歌词。
- `ui/`：Compose 页面、响应式布局、歌词渲染与本地插画。
- `src/test/`、`src/androidTest/`：时间轴、安全边界、真实提供者、受控系统 MediaSession 和 Compose 使用流程。

独立 Web 原型仍保留在 `prototype/lyricsflow-web/`；Android 没有嵌入 WebView。

## 与 PRD 的差异和发布前事项

1. 当前持久化使用 Android 自带 SQLiteOpenHelper／SharedPreferences，实现事务和凭证隔离；尚未切换到建议的 Room／DataStore。数据库升级采用显式迁移策略，不能删库重建。
2. TTML 仅实现时钟／秒／毫秒及基础父级时间语义，不声称覆盖 TTML 全部规范。QQ 加密 QRC 未实现解密，网络歌词使用同曲的可用逐行接口。
3. QQ 直连接入已验证；QQ 的 Sansenjian／jsososo 两种可选网关尚未接入设置页。网易云网关路由已实现，但没有用户服务端地址，未完成服务端联调。
4. 翻译服务由用户配置，应用不内置共享 Key，也不设每日翻译额度。服务端可能收取费用、限流或截断响应。旧版真实调用记录见 [DeepSeek 专项验证](./android-qa/DeepSeek-Translation.md)，其他服务及超长歌词仍需单独验证。
5. 自由布局采用有限分区避免互相覆盖，长文本可省略；高级主题在极端字号／复杂 XML 下仍需扩大样本验证。主题导入先显示静态预览，再在原生页面实际运行时间轴。
6. 备份归档读取及解压后总量上限为 20 MB，数据库记录的正文合计上限为 16 MB。总计不超过 3,000 条时写入格式 1.0，更多条目使用 1.1，每类最多 3,000 条。单曲包只迁移歌词，时间校准由完整备份保存。详见[同步格式与兼容性](./GitHub-Sync.md)。
7. 已在用户提供的 HONOR 真机完成 Spotify／QQ／网易云真实本机播放器联调，初次修复见 [真机记录](./android-qa/Real-Device-Playback.md)。后续补齐完整搜索和 QQ 来源译文，之前未匹配的 QQ 日语歌已匹配成功；最终 QQ 时间歌词及 Spotify 连接回归通过，见 [QQ 专项记录](./android-qa/QQ-Lyrics-Search.md)。十首真歌、厂商后台策略和 60 分钟压力验收仍未完成。
8. 已有 API 35 平板模拟器、API 37 手机模拟器和 HONOR 真机的部分验证记录。各轮覆盖范围不同，详见[验收记录](./android-qa/README.md)。
9. GitHub 支持可选登录和私有仓库手动快照，详见[同步说明](./GitHub-Sync.md)、[协议验收](./android-qa/GitHub-Sync.md)与[真机验证](./android-qa/Real-Device-GitHub.md)。尚不支持自动双向合并或远程 Spotify 播放设备。

下列命令用于回归测试。真机联调、第三方服务和长时间运行的结果需分别记录。

## 繁简中文检索

播放器给出「偏愛 張芸京」时，搜索框预填「偏爱 张芸京」。手动输入期间保留用户的写法，点击搜索后显示实际查询词。如果首选词未命中，输入框会显示第一个返回候选的查询词，翻页时保持不变。原词单独保留以便回退。播放页的歌名、`Track.key`、手动绑定、时间校准、歌词正文及导出内容不受影响。已固定的记录仍优先使用，需改选时可重新自动匹配。

- QQ 音乐、网易云先查简体，未匹配时可查原写法。简体和原写法共用最多三个关键词变体的预算，翻页使用各自的查询词和游标。关闭别名扩展依然支持繁简检索。
- AMLL 在本地统一索引和查询的字形。LRCLIB 先用简体歌名和主歌手查询，必要时用原写法做第二次宽松检索。
- 比对歌名、歌手和专辑时统一字形，仍核对合作歌手、录音版本及已知时长。含日文假名或韩文音节的文本保留原写法。纯汉字标题可能存在语言或读音歧义，可手动选定版本。

转换在设备本地完成，使用 [OpenCC 1.1.9 字典](https://github.com/BYVoid/OpenCC/tree/556ed22496d650bd0b13b6c163be9814637970ae/data/dictionary)的 `TSPhrases.txt` 和 `TSCharacters.txt`，先匹配最长词组，再按单字取首选写法。字典、[来源说明](../app/src/main/resources/opencc/NOTICE.txt)和[许可证](../app/src/main/resources/opencc/LICENSE)随 APK 分发。无需新增网络服务、AI 授权或系统权限。

## 重复验证

```powershell
# 默认执行本地单元测试、Lint、构建和离线设备测试。
.\scripts\Run-AndroidQa.ps1 -Device emulator-5554
# 加入第三方歌词来源、分页、自动匹配、更新检查等联网测试。
.\scripts\Run-AndroidQa.ps1 -Device emulator-5556 -IncludeNetwork
```

脚本会为所选 QA 设备授予本应用通知使用权，以运行受控媒体会话测试。测试类通过构造参数允许测试会话，生产允许列表不包含测试包。默认离线模式应通过 162 项，仅跳过需要联网下载发布包的用例。加上 `-IncludeNetwork` 后应通过全部 180 项。脚本核对每项状态，日志保存在 Git 忽略的 `dist/android-qa/` 目录。公开接口受网络、地区和平台变更影响，失败时应检查日志。

自动匹配与 LRCLIB 入口的后续修复、样本及限制见 [匹配专项](./android-qa/Automatic-Matching.md)。

后续修正等待函数与校准设置同名的问题：校准默认保持 0 ms，首次升级清理误写的 300 ms，见 [校准修复记录](./android-qa/Calibration-Zero.md)。

2026-10-27 UI 后续修订：跟随封面使用完整均色色调；歌词背景直角、手机左右铺满，文字继续与标题对齐；稳定取色状态及短暂元数据缺失，避免刷新／切歌时闪回默认主题。实现、耗时、回归与已知原图分辨率限制见 [UI 专项记录](./android-qa/Flow-UI.md)。

按钮选中状态与设置／评论／匹配界面进一步统一，颜色边界、场景与截图见 [控件可读性专项](./android-qa/Control-Readability.md)。

最新阅读与账户修订：匹配页候选按钮与列表、来源说明与入口、网关输入与保存按钮统一留白 16 dp；我的页显示真实 GitHub 头像和上次同步时间；当前歌词原文放大约 18%、译文约 10%；悬浮原文/译文同色，背景支持 0%–100% 并兼容备份恢复。真机截图与回归见 [阅读细节专项](./android-qa/Reader-Polish.md)。

悬浮文字颜色现可通过设置选预设、RGB 滑块或十六进制值，手动颜色优先于主题，同步作用于原文和译文；本地/云端备份携带新字段 overlayColor。测试与图片见 [悬浮颜色专项](./android-qa/Overlay-Text-Color.md)。

2026-10-28 网状渐变/AMLL：参考 Pear-Wall 的分层及低分辨率渲染策略，实现封面多色取色、AGSL/旧版原生渐变、25% 离屏绘制与暂停省电，保留歌词清晰度和既有封面选择。AMLL 使用公开元数据索引和按需 TTML，优先最新平台稿件，独立处理绝对时间/译文/罗马音/背景人声；自动顺序固定 QQ → 网易云 → AMLL → LRCLIB，手动选源单独查询。源代码分析、兼容边界及性能证据见 [专项报告](./android-qa/Pear-Mesh-AMLL.md)。

2026-10-28 封面融合：歌词图片中心沿用模糊设置，向周围混合更强模糊并以平滑遮罩融入同一页面背景；去掉独立均色底层，保持文字清晰。网状渐变改为按封面四区域取色、宽权重混色和小幅位移。参数、截图及 47 项回归见 [封面过渡专项](./android-qa/Artwork-Blend.md)。

2026-10-28 LRCLIB 原文：统一可靠版本缩写，带限定标题用基本歌名发现后按完整录音验收，拉丁字母精确结果继续有限查找日文稿；LRCLIB revision=3 触发旧缓存重选并保护译文边界。以 Sparkle 的实际罗马音绑定与日文 Movie Version 记录验证，见 [原文选择专项](./android-qa/LRCLIB-Original.md)。

2026-10-28 逐曲选择：`SongLyrics` 统一来源查找/缓存规则，`SongSelection` 保存来源/具体记录及自动模式，`AppGraph` 在成功后事务确认，刷新固定当前记录，重新自动匹配单独执行。`Transfer`/GitHub 快照携带选择并恢复运行时行为，旧来源偏好按有效绑定迁移。详见 [切源、选择与同步专项](./android-qa/Song-Selection.md)。

2026-10-28 来源界面：`FlowProviderRow` 保持四来源单行，网易云使用短名称；`FlowMatchActions` 统一本页底部两个描边操作。搜索列表只保留一个分页入口，区分首查失败和翻页重试。64 项回归与真机图见 [来源布局专项](./android-qa/Source-Layout.md)。

2026-10-28：LRCLIB 使用可取消客户端，增加结构化检索、复用搜索歌词、有限重试/退避、缓存回退；身份检查后优先日文同步记录，升级旧拉丁字母缓存。歌词描边复用文字布局，当前行采用图层缩放，时钟/高亮分离并按固定目标滚动。JVM 29 项、模拟器 38 项通过；真机样本 P95 从 21 ms 降至 8–9 ms。证据及真机测试 APK 升级限制见 [LRCLIB 与渲染专项](./android-qa/LRCLIB-Rendering.md)。

2026-10-27 GitHub 增量：`GitHubApi` 负责固定官方端点、私有仓库检查和完整 Git 提交；`GitHubSync` 负责设备授权、刷新、预览、基线与恢复副本；`BackupRestore` 统一本地与云端恢复，`GitHubSettings` 接入我的页面。Token 与翻译 Key 使用独立加密槽，GitHub 状态排除系统备份。详见 [GitHub 同步说明](./GitHub-Sync.md)。
