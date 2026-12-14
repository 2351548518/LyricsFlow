# 歌曲专属歌词动效

`lyricsflow.song-motion` v2 是能叠加到原歌词上的 JSON 文档。歌词来源提供正文和时间轴，`design.styles` 像 CSS 一样定义可复用的属性，`design.motions` 和 `onEnter` 声明入场动作与触发时机。播放器按照契约和下文的行号、范围与继承规则解析文档。[JSON Schema 2020-12](https://json-schema.org/draft/2020-12) · [完整 JSON Schema](../app/src/main/assets/lyricsflow.song-motion.schema.json)

## 生成过程

1. 第一次请求提供歌名、歌手、专辑和全部非空原文行。未带时间戳的行可以帮助理解上下文。参与排版的行另带着应用计算的词组边界。
2. 模型先理解整首歌的主题、叙述视角、情绪转折和反复出现的意象，再从曲风和背景提炼正文色、意象色和情绪转折的强调色。曲风和背景优先使用听众填写的内容，其次使用播放器的曲风和描述字段。缺少资料时，模型可以从歌词提炼视觉方向，曲风与背景事实记为未知。
3. 首批响应给出整曲的创意摘要、段落范围、共享规则和当前批次的行分配。歌词较长时，后续请求沿用同一份整曲设计，只返回对应行的分配。每个分配通过校验后才进入缓存。[实际模型提示词](../app/src/main/java/com/example/lyricsflow/data/SongMotionProtocol.kt)

DeepSeek 官方地址优先使用 Responses API 的 JSON Schema 结构化输出。首批约束 `design` 和 `lines`，续批只约束 `lines`。自定义的 OpenAI 兼容地址使用 Chat Completions，DeepSeek 拒绝结构化请求时也会切到该接口。应用校验段落范围、规则引用与词组偏移，并在保存前写入格式标识和版本号。[DeepSeek Responses API](https://api-docs.deepseek.com/api/create-response/)

模型返回空内容、格式错误或遇到短暂连接故障时，应用会对当前批次自动重试一次。模型输出被截断时，应用会缩小该批次的行数。生成结果中的 `analysis.mood` 会转换为标准字段 `analysis.moodArc`。续批重试仍失败时，已生成的句内样式继续显示，其余歌词继承整曲和段落规则。限流、超时、权限和余额问题在歌词页显示对应提示。

从首页进入其他页面再返回，会复用同一首歌正在生成的任务。切歌、关闭动效、撤销授权或变更模型配置会使原任务失效。只在内存里保留最近一次失败的续批进度；歌曲、歌词、资料和模型相同时，手动重试可从未完成的批次继续。全部完成后才保存到独立的动效缓存。清理普通网络缓存不影响动效，清理动效或缓存淘汰后可能需要重新生成。

用户可在「我的 → AI 模型与功能」配置并授权模型服务。歌词翻译、罗马音和动效共用 API 地址、模型名称及 API Key。动效开关位于「我的 → 个性化 → 歌曲专属歌词动效」。播放某首歌时，可以从「曲风与歌曲背景」编辑这首歌的资料。资料按歌曲保存在本机，清空相应字段会恢复使用播放器资料。已授权的模型服务会收到生成所需的歌词与歌曲资料。修改资料会生成与新资料对应的动效缓存。

## 文档与继承规则

| 字段 | 作用 |
| --- | --- |
| `format`、`version` | 新生成的文档使用 `lyricsflow.song-motion` 和 `2` |
| `design.analysis` | 主题、情绪弧线、意象以及曲风和背景对设计的影响 |
| `design.styles` | 具名排版规则，包括字体族、相对字号、字宽、字重、字距、双色渐变、描边、光晕、错位投影与词组标记 |
| `design.motions` | 具名入场动作，包括渐显、上浮、滑动、缩放、轻摆、横向展开、向上揭示和缩回定格，以及时长、强度和缓动 |
| `design.defaults`、`design.sections` | 全曲默认值和段落规则。段落范围首尾均包含，按行号升序排列且互不重叠 |
| `lines` | 指定行的对齐方式、样式和入场动作。可加 `phrases`，为句内不同词组指定各自的样式和动作 |

- 样式按全曲默认、段落、单行、词组的顺序叠加。同一级内按引用列表的顺序应用规则。后出现的规则只覆盖自己声明的属性。`sizeScale` 在原文字号的 0.72 至 1.6 倍之间，`widthScale` 在 0.82 至 1.22 之间。紧凑和宽体可以改变汉字与假名的排版比例。
- `color` 与 `gradientEnd` 接受 `#RRGGBB`。`color: "auto"` 回到主题文字色，`gradientEnd: "none"` 清除渐变。播放器给整句采用一致的明暗方向，并按实际底色调整颜色。封面上的描边独立于字色，渐变和浅色字也能在照片的亮区勾出清楚的轮廓。旧文档的 `gradient` 布尔值可用于主题色渐变。
- `finish` 支持 `plain`、`glow`、`echo`。`mark` 支持 `none`、`marker`、`capsule`，可与文字效果组合。标记根据词组的可见文字范围绘制，随文字换行。[Compose 文字排版接口](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/TextLayoutResult)
- 入场动作采用同样的继承顺序。不同动作类型可以同时生效，同类型使用最后声明的规则。`onEnter: []` 清除当前层继承的入场动作。省略强度时使用 `0.65`，省略缓动时使用 `ease-out`。两种非线性缓动沿用 CSS 同名曲线。
- `lines[].id` 使用原歌词顺序的零基行号。`phrases[].end` 为原句的排他性 UTF-16 偏移，可以直接用于 Kotlin `substring` 或 JavaScript `slice`。每段接续上一段，最后一个 `end` 等于全文长度。App 生成时边界还须来自它提供的词组编号。省略 `phrases` 时整行采用同一套规则。
- `newRow: true` 可以让首段之后的一段另起一行，每句可使用一次。译文和罗马音继续跟随既有对齐数据。自由排版的横排区在两行空间内应用词组排版，将第一组入场效果用于整句。已有竖排主题沿用原排版。
- 所有动作以该行的校准后播放时间为起点。播放器限制放大、位移与渐显幅度，入场时保留完整字形。暂停、播放位置未知或开启「减少动态效果」时，已生成的排版继续显示。当前实现只在应用内的歌词页应用这份文档，桌面悬浮窗沿用自己的排版。

## 示例

取原文第 0 行 `Night on the river`，第 1 行 `A light leads us home`。第 0 行的 `river` 使用宽体、金粉双色渐变和光晕，并组合向上揭示与缩回定格。第 1 行整行采用克制的深蓝正文。

```json
{
  "format": "lyricsflow.song-motion",
  "version": 2,
  "design": {
    "analysis": {
      "theme": "循着灯光回家",
      "moodArc": "由独行的安静转向找到归途的安心",
      "imagery": ["夜河", "灯光"],
      "genreUse": "木吉他民谣，整体采用克制的缓动",
      "backgroundUse": "使用听众提供的夜间渡河背景，将水面上的灯光作为重复意象",
      "direction": "平缓的正文承托关键词，入场微微向上"
    },
    "styles": [
      {"id": "quiet", "family": "condensed", "sizeScale": 0.86, "weight": 420, "color": "#7695C9"},
      {"id": "focus", "family": "wide", "sizeScale": 1.42, "weight": 760},
      {"id": "light", "color": "#FFBB63", "gradientEnd": "#EE819D", "finish": "glow"}
    ],
    "motions": [
      {"id": "float", "type": "wipe-up", "durationMs": 620, "strength": 0.45},
      {"id": "open", "type": "settle", "durationMs": 750, "easing": "ease-in-out"}
    ],
    "defaults": {"styles": ["quiet"], "alignment": "center"},
    "sections": [
      {"fromLine": 0, "throughLine": 1, "mood": "在夜色中找到方向", "onEnter": ["float"]}
    ]
  },
  "lines": [
    {"id": 0, "phrases": [{"end": 13}, {"end": 18, "styles": ["focus", "light"], "onEnter": ["open"]}]},
    {"id": 1}
  ]
}
```

## 版本演进

同一版本可以组合已有声明写出新的效果。后续版本可以增加触发条件、动画类型或排版属性。变更字段或含义时应更新 Schema 版本，并提供对应解析器。启用动效且模型已授权时，首次播放会为旧版缓存生成 v2 设计，模型暂不可用时可使用原设计。单行分配缺失或校验失败时，该行继承整曲和所在段落的规则。动画由播放器内建的动作实现，文档只保存声明和参数。
