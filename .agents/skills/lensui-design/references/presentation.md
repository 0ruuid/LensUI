# 自适应界面与交互反馈 · 0.27

[完整示例：远行手记](../assets/journey.json) · [Schema](screen.schema.json)

## 视口与断点

以 480×270 为逻辑画布，优先用锚点、百分比和 Flex/Grid。原版增强渲染随窗口等比缩放，交互留在安全区。**不能假定服务端知道玩家的分辨率或 GUI 缩放**。无尺寸时默认布局必须可用。

```json
"breakpoints": [
  {"id":"compact","maxWidth":480,"overrides":{"body":{"w":200,"maxLines":4}}},
  {"id":"wide","minAspect":2,"overrides":{"body":{"w":300}}}
]
```

- 最多 8 个断点，从上至下第一个匹配生效。可组合 `min/max` + `Width`、`Height`、`GuiScale`、`Aspect`，上下界均包含，多个条件取交集。宽高为帧缓冲尺寸除以有效 GUI 缩放后向上取整；比例用原始宽高。
- 业务方打开时可提供 `options.viewport(1280,720,3)`，或用 `options.layout("compact")` 指定布局。玩家可用 `/lensui open journey --layout=compact`。布局在打开时确定，改变断点需重新打开。当前名称绑定为 `${viewport.layout}`。
- `overrides` 键是展开后的节点 ID。允许位置、尺寸、锚点、轴心、间距、内边距、伸缩、列数、方向、字号、对齐、换行和可见性。不可覆盖动作、脚本、资源和节点 ID。断点不能作为权限判断。

## 文字排版

```json
{"id":"story","type":"text","w":180,"h":42,"wrap":true,"maxLines":3,
 "lineHeight":12,"align":"left","valign":"top","overflow":"ellipsis",
 "runs":[{"text":"距离  ","bold":true},{"text":"${distance} km","color":"#ffca82"}]}
```

- `text` 与 `runs` 二选一。文本允许显式 `\n`，最多 32 段。段内支持 `color`、`bold`，继承节点字体。不要把玩家数据当作标记语言。
- `wrap` 自动换行，优先单词边界，长词按字素切分。`maxLines` 1–24；`lineHeight` 9–40，默认 11；`valign` 为 top、center、bottom；`overflow` 为 ellipsis 或 clip。
- 宽高和行数共同限制显示范围。多行排版不与描边或客户端翻译混用。每行预留一份显示预算；不要让长文本撑开列表行。

## 状态和条件

根级 `state` 声明布尔、数字、字符串默认值。用 `toggle:details` 或 `set:tab:gear` 修改，通过 `${state.details}`、`${state.tab}` 读取。页面间保留状态，浮层拥有独立副本。禁止将客户端显示状态作为发放奖励的凭据。

```json
{"id":"go","type":"button","text":"继续","action":"emit:next",
 "enabledIf":{"all":[{"gte":["${level}",5]},{"eq":["${state.ready}",true]}]},
 "variants":[{"when":{"lt":["${level}",5]},"text":"需要 5 级","color":"#aa6666"}]}
```

`visibleIf`、`enabledIf` 与已有 `visible`、`enabled` 同时成立才生效。支持 all、any、not、eq、ne、gt、gte、lt、lte；比较操作数为完整绑定或常量。相等按标量文本比较，大小按十进制数字比较。条件树最多 6 层、32 个操作。外观规则按顺序取首个匹配项，可改文字、前景和背景。业务脚本仍只用 Kether。

## 组合提示与音效

```json
{"id":"weapon","type":"item","src":"${weapon}","tooltipItem":"${weapon}",
 "hint":{"title":"候选武器","compareItem":"${held}","compareTitle":"当前装备",
         "background":"#181629","border":"#ab8cf0","delay":4,"maxWidth":180,
         "lines":[{"text":"绑定后不可交易","color":"#ffbb77"}]}}
```

优先传入 Bukkit ItemStack，保留原版属性和客户端翻译；仅有材质名时，组合提示按默认物品生成。比较物品缺失则显示单列。`hint` 可独立使用标题和说明行。自定义背景或边框启用自绘面板，否则沿用默认 Shader 样式。翻译文字实际宽度取决于客户端，请实测长 Lore。

根级或节点 `sounds` 支持 hover、click、page、success、failure。值为声音 ID 或 `{"id":"minecraft:ui.button.click","volume":0.4,"pitch":1.1,"cooldown":3}`。音量 0–1、音高 0.5–2，冷却 0–200 Tick。默认静音，节点可覆盖全局设置。异步操作正常完成或异常会触发相应反馈；同步业务确认实际结果后调用 `session.feedback(true/false)`，不要把普通点击等同于交易成功。

## 自动验收

```sh
uv run "$SKILL/scripts/check.py" "$SKILL/assets/journey.json" --project "$LENSUI" --audit
```

对于界面包使用 `--pack --audit`。校验真实布局及每个断点，包含分页模拟状态、可到达浮层与最多 12 个单独的状态切换。检查 `build/previews/*.audit.json` 和同名 HTML。按场景、节点和关联节点修复：

| 代码 | 处理 |
| --- | --- |
| overlap | 分离非父子控件的点击区域 |
| outside / bounds | 把内容移回安全区，避免意外裁剪 |
| truncated | 加宽、换行、减少文字或增加高度 |
| occluded / covered | 检查命中阻挡、层级、滚动条和不透明面板 |

发现问题时命令返回非零。九点命中采样是静态检查，不能替代实机对字体、透明图片、物品、动画和声音的验证。
