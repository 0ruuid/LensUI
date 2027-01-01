# lensui/v1 组件规范

[断点、多行富文本、条件、局部状态、对比提示与事件音效](presentation.md)

```json
{
  "format": "lensui/v1",
  "initial": "home",
  "pages": {
    "home": {
      "id": "root",
      "type": "stack",
      "children": [
        {
          "id": "leave",
          "type": "button",
          "anchor": [
            0.5,
            0.5
          ],
          "pivot": [
            0.5,
            0.5
          ],
          "w": 108,
          "h": 28,
          "text": "返回世界",
          "action": "close"
        }
      ]
    }
  }
}
```

## 几何与命中

- 文件名（不含 `.json`）是 `/lensui open <id>` 的参数，仅 `[a-z0-9_-]+`，没有默认界面或省略 ID 的打开方式。页和节点 ID 以小写字母开头，后续允许小写字母、数字、`_`、`-`，最多 48 个字符；节点在所有页之间唯一。使用 UTF-8 严格 JSON。禁止注释、重复键、尾逗号和 null，整数属性不要写成字符串或小数。
- 顶层可选 `scale` 0.5–1.3，兼容模式 `sensitivity` 1–16（默认 5），增强模式 `localSensitivity` 为 7–16 的整数（默认 10）。数值单位为每转动 1° 的逻辑像素。`pages` 每个值是一个容器根。单文件最多 512 KiB、16 页、512 节点，深度 ≤12，单页 ≤128 节点、4 玩家，九宫格按 9 单位计后 ≤200 单位。装饰也有网络和实体成本。
- 所有节点 `x/y` 是槽位内的有符号偏移，`w/h` 缺省填满槽位。`anchor`、`pivot` 是 [0,1] 的二维比例，默认左上角 `[0,0]`。左上角 = 槽位原点 + 槽位尺寸 × anchor + 偏移 − 自身尺寸 × pivot。居中两者都用 `[0.5,0.5]`。`z` 在同一父级从小到大绘制，相同按声明顺序；子树整体参与排序，反序命中，右/下边不含。装饰不拦截点击，带提示的覆盖层会命中。
- 容器均可用 `padding`（四边相同）、`children`、`background`。`clip: true` 按内容区裁剪，`scroll` 强制裁剪而不写 `clip`。背景及位图按交集裁剪。增强模式下，物品模型、附魔光效和有样式的容器边框沿视口边缘裁剪。兼容模式的物品模型和两种模式的人物模型部分越界时整项隐藏。位图同时裁两轴时有小幅量化误差。文字按整字横向裁剪，垂直空间不足时隐藏。控件露出的底板仍命中，勿把确认按钮设计成仅部分露出。
- `stack` 自由重叠；`panel` 默认有底色；`grid` 用 `columns`、`gap` 等分，自动行数；`flex` 默认 `direction: row`，`scroll` 默认 `column`，两者支持 `gap`。主轴先扣显式尺寸和间距，再按每个孩子的 `grow` 正权重分剩余空间，不自动压缩。动态 `scroll`（同时有 `items` 和 `template`）沿主轴虚拟化：`column` 只接受 `rowHeight`（8–270，默认 20），`row` 只接受 `itemWidth`（8–480，默认 20）；错轴字段会被拒绝。静态 `scroll` 仍按子节点布局。滚轮一次 20 单位，建议尺寸和间距合计 20。`tooltip` 不占槽位。

## 内容和动作

| type | 关键字段及行为 |
|---|---|
| text | `text` 或 `runs` 二选一；支持 `{player}`。`font` 为素材名；`size` 0.5–4；`color` 为引号内 RRGGBB 或 #RRGGBB。默认单行居中。长文可开启 `wrap` 并指定 `maxLines` 和 `valign`。 |
| image / icon | `src: dusk` 或 `src: compass`，按目标矩形拉伸，保持原比例需自己设置宽高。 |
| nine | `src: frame` 取 `frame.8.png`，四边各 8 个单位，角不拉伸。 |
| item / player | `item.src` 支持大写材质或完整 ItemStack 绑定，`surface: "flat"` 隐藏默认悬停底框。`player` 不写 src，支持 `skin`、`model`、`equipment` 与 `inheritEquipment`，见[接入规范](runtime.md)。为模型留足纵深和边距，不跨层叠放。 |
| button | `text`、`action` 必填；支持 `background` 和文字样式。图片、图标、九宫格、物品、玩家也可配置 `action`。 |
| input | `placeholder`、初值 `text`，最多 50 个 UTF-16 单元，支持文字样式、背景。点击进入虚拟铁砧输入；点击边缘提交，Esc 取消。末尾闪烁线是预览，不是系统输入法插入位置。 |
| slider | 整数 `min/max/step/value` 默认 0/100/1/min；步长整除区间且初值落在刻度上。点击定位或滚轮步进，不承诺按住拖动。`color` 设置进度色。 |
| checkbox | `checked` 默认 false；可写 `text`、文字样式和背景。 |
| tooltip | 独立节点 `target` 引用同页节点，`text` 必填，可带文字样式和背景；也可直接在目标上写 `tooltip: '说明'`。停留 5 tick 后在目标上方或下方显示，避让画布边缘，同一目标内移动不会反复跟随指针；不要放关键操作。 |

目标节点的 `tooltipItem` 接受指向运行时 `ItemStack` 的单个绑定，优先显示 Paper 的普通模式物品提示；Spigot 等缺少该 API 的平台仅组合名称、可见附魔及 lore。物品节点自身可绑定 `tooltipItem`，让提示只在悬停物品时出现。文本节点设置 `translate: true` 时，`text` 作为 Minecraft 翻译键交给客户端本地语言渲染。目标节点的 `tooltip` 也可绑定运行时 Adventure `Component`，支持换行和样式，与 `tooltipItem` 并用时追加在物品行之后。动态 `icon.src` 可绑定当前已加载的位图 ID，例如 `pack-name:icon-name`；空值、缺失资源和九宫格资源会隐藏图标。

### scroll 专用字段

所有 `scroll`（静态 `children` 或动态 `items`）都可写 `smoothTicks`（整数 0–12，默认 0）和 `snapToItems`（默认 `false`）；只有动态 scroll 可写 `onEnd`（可选，格式为 `emit:<name>`）。`direction` 省略时为 `column`；横向动态列表必须改为 `direction: "row"` 并用 `itemWidth`，不能混用 `rowHeight`。这两个方向使用同一套可见窗口预算，只有视口附近的行或列进入绘制。

商品、邮件等动态列表建议 `smoothTicks: 3` 和 `snapToItems: true`，一次滚动按行高加间距对齐。连续输入会保留速度，反向时以当前可见位置为准。屏幕根部 `clientInterpolation` 默认为 true，仅对增强模式中连续、未裁剪且身份不变的安全变换启用一刻原生插值；排查时可设为 false。

`scrollbar` 是平铺节点下的对象字段：`width` 为 0–12 的整数，默认 1，写 0 隐藏；`thumb` 默认沿用 `theme.accent`（也可写颜色或 `@token`）；`track` 可选，同样接受颜色或 `@token`；`autoHideTicks` 为 0–200 的整数，默认 0。未指定 `thumb` 不使用固定灰色，保证旧主题的强调色继续生效。

滚动条滑块单击后进入抓取移动状态，再次单击释放；这是有意采用的原版兼容交互，因为纯原版输入没有可靠的左键松开通知。点击轨道执行位置跳转。每个 `scroll` 区域独立维护偏移、平滑动画、抓取状态和自动隐藏计时器，不会串到同页其他列表。

`action` 支持 `close`、`back`、`replace:页名`、`reset:页名`、`retry:源名`、`page:页名`、`emit:意图名`、`select`、`next:网格ID`、`prev:网格ID`、`focus:输入框ID`、`clear:输入框ID`。详见[动态模板](bindings.md)。切页保留各页选择、滚动位置和表单；普通行内 `emit` 选中当前项并在玩家所属线程派发 `LensActionEvent`，含 screenId、pageId、componentId、action（去前缀）及全部表单键值快照（字符串）。`scroll.onEnd` 的 emit 是无行的继续加载意图，不带 `itemId`。不会自动发货、持久化或执行命令。业务方重新检查权限和输入。

### 连续滚动的内容区块

在带固定视口的纵向静态 `scroll` 中，子节点可用 `fitContent: true` 按内容确定高度。纵向 `flex` 汇总可见子节点高度和间距，每个子节点须提供明确高度或继续使用 `fitContent`。`stack` 取最高的可测子节点，适合加一张填满高度的九宫格背景。

动态纵向 `scroll` 设置 `fitContent: true` 后会把数据行展开到父滚动区。行仍按外层视口虚拟化，空列表折叠。拟合节点无需 `h` 或 `grow`，内嵌列表的平滑滚动、滚动条和对齐由外层管理。

按钮可用 `action: "scroll-to:滚动区ID/直接子节点ID"` 定位到可见区块的开头，遇到页面末尾时停在最大可滚动位置。可给外层 `scroll` 设置 `resetOn: "${detailId}"`，数据字段变更后回到顶部。

## 资源与运动

从 0.15.1 起可在屏幕根设置 `"font":"lensui:pixel"` 使用内置 Fusion Pixel 10px 等宽字体。也可填包内字体 ID 或声明依赖的 `包名:字体名`。文字、按钮、图标标题、普通提示默认继承屏幕字体，支持 font 的节点可局部覆盖。原版物品提示保留原样。内置字体按需打包一份；不用复制 TTF 或依赖官方界面。验证名称、技能说明换行、数字、按键和回退字形。键位图标按服务器实际支持的输入绘制，不把网页预览的快捷键带入游戏。

`art/` 是平铺目录，文件名小写 ID。`name.png`、`name.边宽.png` 使用 PNG（普通图每轴 1–960，按 240 自动分片；九宫格每轴 1–240，边宽 1–99 且两倍小于短边，禁止同名图片），`name.ttf` 使用单字体 TTF（`ui:` 前缀保留，缺字回退原版）。每项 ≤16 MiB，总 ≤32 MiB、256 个文件，总像素不超过 16,777,216，无子目录或软链接。`shop.hero.png` 用 `shop:hero` 引用。`-Part=` 指向完整目录，不是增量。原版无包时显示简化替代，不按完整效果验收。

`keyframes` 从页面打开计时；`transition` 放在顶层，对每次进入的整页应用平移。每条轨道 2–32 帧，`tick` 从 0 严格递增至最多 600；省略通道继承前帧，`easing` 写在到达帧，取 `linear/in/out/in-out`。节点可加 `scale` 0.1–2，层级累积上限 4。默认一次停在末帧，编辑时暂停，循环与退出见 [绑定与事件](bindings.md)。

```json
{
  "keyframes": [
    {
      "tick": 0,
      "y": 6,
      "scale": 0.94
    },
    {
      "tick": 8,
      "y": 0,
      "scale": 1,
      "easing": "out"
    }
  ]
}
```

## 主题与视觉字段

标题和控件的文本支持 `align`（`left` / `center` / `right`）与 `bold`。`surface` 可选 `raised`、`inset`、`flat`。`player.chest` 可给空胸甲的展示模型指定 `IRON_CHESTPLATE`、`GOLDEN_CHESTPLATE`、`NETHERITE_CHESTPLATE` 或 `CHAINMAIL_CHESTPLATE`，不修改玩家装备。`next:id`、`prev:id` 也能控制静态滚动列表。`theme.accent` 可用 6 位 RGB 颜色配置内置选中条、滚动条等强调色。详见 [风格与模板](styles.md)。


屏幕根节点的 `requiresPack` 默认为 `false`。布局必须使用增强渲染时设为 `true`。依赖业务实体的 `emit:` 或 `kether:` 按钮可用单个 `actionContext` 绑定详情的稳定 ID。该值必须与已发送画面的一致且非空，点击才会执行。

### 0.12.0 · 操作与选中

静态按钮的 `emit:` 默认不选中自身，避免搜索、刷新等按钮保留选中色。动态行的 `emit:` 默认选中当前行。需要覆盖时设置布尔字段 `selectOnEmit`，只用于 `emit:` 动作。由服务端数据决定选中样式的行可设置 `false`。显式 `select` 仍然选中。

同页 `focus:query` 直接打开输入，检查按钮及输入框的条件和可用性。`${input.query.active}` 表示正在编辑或内容非空，可将它设为输入框的 visible，取反后用于折叠标题和搜索按钮。提交与取消仍触发输入框自身的事件。`clear:query` 清空后触发清除按钮的 `on.clear`，可复用输入框的提交脚本通知后端移除筛选。Esc 恢复编辑前内容。

实时检索在 `input` 上设置 `"onInput":"emit:search","debounceTicks":3`，编辑期间停输 3 tick 后发出最新表单快照（1–40 tick，默认 3），不带行 ID。提交或取消会丢弃尚未触发的输入；将输入框的 `on.submit`、`on.cancel` 和清除按钮的 `on.clear` 绑定到同一个 Kether 检索意图，服务端按查询去重并拒绝迟到结果。`${input.query.editing}` 只在编辑中为真。实时输入只用于只读查询，不绑定领取等写操作。

### 数据变化时重播动画

节点可用 `"replayOn":"${detailId}"` 将 `keyframes` 绑定到会话数据的顶层标量。值发生变化且非空时从头播放一次；初始静止时采用末帧。相同 ID、滚动和其它字段更新不重播。重复模板的可见实例共用时钟。不可与 `loop:true` 并用。切页或进入输入状态时结束，编辑期间不重播这些关键帧，实时结果仍可做布局过渡。页面首次入场用顶层 `transition`，退出用 `exit`。

### 通用动画过渡

0.14.0 起，默认不启用自动动画。使用这些字段的整包声明 `minLensUI: "0.14.0"`。移除 `drawerTicks`，下面的双区示例也可继续增加其它区块。

```json
{
  "id": "content", "type": "flex", "direction": "column", "gap": 6, "clip": true,
  "layoutTransition": {"ticks": 5, "easing": "in-out"},
  "stateTransition": {"ticks": 2},
  "tooltipTransition": {"ticks": 2},
  "children": [
    {"id": "main", "type": "stack", "grow": 1},
    {
      "id": "details", "type": "stack", "h": 42, "visible": "${hasDetails}",
      "enter": {"preset": "slide-up", "ticks": 5, "distance": 48, "easing": "in-out"},
      "leave": {"preset": "slide-down", "ticks": 5, "distance": 48, "easing": "in-out"}
    }
  ]
}
```

- `layoutTransition` 对比同页布局快照，插值位置和边界。普通节点用稳定组件 ID，动态模板用稳定数据行 ID；不要用位置作 ID。布局改变时不会拉伸原有字体，模型保持纵横比。滚轮和拖动只用滚动组件自身的平滑机制。
- `sharedKey` 为固定 ID，适合互斥的标签指示条或单选背景。同一帧、同一页面确保只有一个可见实例且前后类型一致。重复时退回节点身份，不复用点击对象。它只共享几何，不共享权限或动作。
- `enter`、`leave` 在节点出现和移除时带动子树，只在要进出的子树根上声明。退出层不可交互；按可见节点与渲染成本预算保留。移动中的关键操作仍应绑定 `actionContext`。
- `contentTransition` 在文字、模型、图片或外观替换时让新内容过渡；`stateTransition` 插值控件底色；`tooltipTransition` 在原悬停等待结束后淡入，离开时淡出。输入框本身始终直接显示当前值。以上三项和布局过渡可从父级继承，子级可写自己的对象或 `false` 关闭。
- 通用参数：`ticks` 1–40（默认 4）、`easing` 为 `linear/in/out/in-out`（默认 out）。入场、退场和内容额外接受 `preset`：`fade`、`slide-up`、`slide-down`、`slide-left`、`slide-right`、`scale`、`expand`、`collapse`。滑动方向指运动方向，`distance` 0–480，默认 6；做抽屉时设为主轴尺寸加间距。展开/收起用顶部裁剪，不挤压内容。`fromAlpha` 0–1，控制淡入起点或淡出终点，内容默认 0.72，其余默认 0。物品、人物无法逐像素透明，使用轻缩放替代。
- 动画只处理虚拟列表的可见窗口。发生新变更时从当前画面继续，不排队；同一目标的无关补丁不重播。若子树需要在滚动区域外隐藏，必须为对应祖先声明裁剪。跨页用页面 transition/exit。

## 二维画布（0.15.0）

适用于技能树、任务关系图、可拖动看板。包声明 `minLensUI: "0.15.0"`。与 `scroll` 不同，画布不会在内容边界停止。视口中心初始对应世界 (0,0)，缩放 100%。例：

```json
{
  "id": "graph", "type": "canvas", "w": 420, "h": 210,
  "items": "nodes", "capacity": 80, "minZoom": 0.28, "maxZoom": 2.4,
  "focusOn": "${focus}", "focusAnchor": [0.35, 0.5], "onReset": "emit:dismiss",
  "template": {
    "type": "icon", "id": "tile", "src": "${item.src}", "text": "${item.name}",
    "action": "emit:inspect", "actionContext": "${item.id}", "selectOnEmit": false
  }
}
```

- `nodes` 示例行：`{"id":"camp","x":0,"y":0,"w":46,"h":46,"src":"skills:tile-skill-fire-42-learned","name":"营火"}`。动态 src 写包名。坐标是**中心**，±10,000,000 以内，宽高 1–2048；`opacity` 0–1，`tint` 为模板根节点文字色 #RRGGBB。将连线图放在节点之前，`passive:true` 让它及其子树不拦截输入。模板规则同动态网格，不嵌套重复器。
- 只布局与视口相交的行，按源顺序最多 `capacity` 项（默认 64，范围 1–160），容量 × 模板节点数 ≤160。全景需要容纳最小缩放时的可见行和装饰；整页仍受 200 层、360 单位约束。不要用一万个重叠节点测试虚拟化。画布和工具栏分层，工具栏放在画布之后。遮挡区设置 `blockInput:true`，避免穿透。无背景的整块点击用 `stack.action`。
- 顶层 `fullscreen:true` 与 `scale` 互斥，自动要求资源包。480×270 区域等比铺满短边，超宽或较高窗口额外显示两侧或上下内容。全尺寸 canvas 保持中心，保守绘制到 (-240,-135)–(720,405)，屏幕边缘由 GPU 裁切。背景图也要覆盖该范围。原版不回传窗口宽高，指针、固定控件和小地图取景框以中心 480×270 安全区为准；边缘节点可平移进来。局部 canvas 保留自身裁剪。
- 增强渲染按住右键拖动，或按住空格拖动，松开即停。兼容渲染用空格。左键只点击，不再锁定画布。滚轮以鼠标为中心缩放，倍率限制 `minZoom` 0.1–1、`maxZoom` 1–4。滚轮和移动不会改动原始数据。画布后的控件读 `${graph.zoom}`（整数百分数）、`${graph.dragging}`。图标可用 `text`、`size`、`color` 设置下方标题；倍率低于 0.72 或越界时不显示。
- 按钮动作 `canvas-in:graph`、`canvas-out:graph`、`canvas-actual:graph`（恢复 100%）、`canvas-home:graph`（回原点）、`canvas-fit:graph`（适应全图）。后两者可通过画布的 `onReset` 发出无行意图。图片用 `canvas-map:graph`，底图按所有行外接范围每侧外扩 14 单位绘制，叠加实时视口框，点击定位。改变 `focusOn` 绑定的行 ID 平滑定位到 `focusAnchor`（默认居中）。打开详情只传 ID，不凭客户端文字或选中态直接扣点。
- 0.15.1：横向缩放条用 `canvas-zoom:graph`。固定轨道底图与动作 stack 为同级，stack 内的滑标随当前倍率水平移动，左端对应 minZoom，右端对应 maxZoom。轨道可点击并支持滚轮，缩放以画布中心为锚点。用 `${graph.multiplier}×` 显示两位小数。动作控件放在目标画布之后，避免底层节点接收点击。悬浮提示文字可用 `text.outline` 指定描边色（RGB，额外 4 个绘制单元），裁剪不完整时不绘制外描边。
- 验收两种缩放极限、拖动后在节点上释放、快速换焦点、空数据、回中心、全图、遮挡和会话隔离。源码示例见 `official/skills/screens/main.json`。示例的学习、退点不是通用引擎动作。
