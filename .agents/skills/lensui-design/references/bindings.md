# 数据、模板与事件

需要参数、插槽或跨包复用时，使用[组件库](library.md)。简单模板参考 [patterns.json](../assets/patterns.json)。把页面共同的按钮、物品卡片、角色卡片、导航栏、搜索框、滚动容器、进度条和标签组定义在 `components`，每次使用写 `id` 和 `use`。实例字段覆盖模板，子节点 ID 自动加实例前缀。组件可以包含子节点实例；禁止循环引用和直接把模板定义成另一个模板的别名。最终 ID 不超过 48 字符。`theme` 是扁平标量表，属性值写 `'@accent'`、`'@gap'`，不是执行表达式。

```json
{
  "format": "lensui/v1",
  "initial": "home",
  "theme": {
    "accent": "#83f4cd"
  },
  "data": {
    "coins": 80,
    "goods": [
      {
        "id": "ore",
        "name": "矿石",
        "price": 35
      },
      {
        "id": "compass",
        "name": "指南针",
        "price": 12
      }
    ]
  },
  "pages": {
    "home": {
      "id": "home-root",
      "type": "stack",
      "padding": 16,
      "children": [
        {
          "id": "wallet",
          "type": "text",
          "h": 24,
          "text": "余额 ${coins}",
          "color": "@accent"
        },
        {
          "id": "query",
          "type": "input",
          "y": 32,
          "h": 24,
          "placeholder": "搜索"
        },
        {
          "id": "list",
          "type": "scroll",
          "y": 64,
          "h": 130,
          "gap": 2,
          "rowHeight": 18,
          "items": "${goods}",
          "sort": "price",
          "filter": "query",
          "template": {
            "id": "row",
            "type": "button",
            "text": "${item.name} · ${item.price}",
            "action": "emit:inspect"
          }
        },
        {
          "id": "leave",
          "type": "button",
          "y": 202,
          "h": 28,
          "text": "返回",
          "action": "close"
        }
      ]
    }
  }
}
```

- `data` 默认值由 `LensUI.open` 的同名数据覆盖。JSON 允许标量或行列表，插件调用还可注入[物品与皮肤快照](runtime.md)；行必须有稳定且唯一的 `id`，仅 `[a-zA-Z0-9_-]`，1–64 字符。每行最多 64 个标量字段，每列表最多 10,000 行。数据只能插值，不能执行脚本或拼接业务动作。
- 文本使用 `${player}`、`${coins}`、`${field.query}`、`${input.query.active}`、`${item.name}`、`${selected.name}`。`item.src` 支持 `'${item.material}'`。动态材质用大写物品名。可选装 PlaceholderAPI 后用 `'${papi.player_level}'`，每会话缓存，缺插件为空。不能假设第三方扩展已安装。
- `visible` 与 `enabled` 接收布尔值或单个绑定，如 `'${selected}'`、`'!${list.empty}'`。空、false、0 为假，输入框字段专门按是否非空判断。隐藏不占位置，禁用不可操作。
- 列表用 `items: goods` 或 `'${goods}'` 加 `template`，不要同时写 `children`。模板内只放展示和点击组件，不嵌套动态列表、独立 tooltip、玩家或输入型控件。`filter` 指向同页输入 ID，`sort` 按字段升序，`descending: true` 反转。也可设置 `"descending":"${field.reverse}"` 或 `"!${field.reverse}"`，由同页复选框控制排序方向；`${products.count}` 是过滤后、分页前的总行数。`match` 可指定一对精确匹配条件，例如 `"match":{"kind":"${category}"}`，将行字段与会话标量比较，空串不过滤，与关键词搜索取交集。分类变化会重设关联列表的页码、滚动与选择；刷新选中行的价格或库存也会使选择失效。先筛选再排序；滚动和翻页复用结果。
- 动态 scroll 支持两个主轴：省略 `direction` 时为 `column`，用 `rowHeight`（8–270，默认 20）；`direction: "row"` 时用 `itemWidth`（8–480，默认 20）。错轴字段拒绝，两个尺寸字段都只对动态 scroll 有效；引擎按稳定 `id` 虚拟化视口附近的行或列，纵向和横向使用相同的窗口预算。静态和动态 scroll 都可写 `smoothTicks`（0–12，默认 0）与 `snapToItems`（默认 `false`）。动态 scroll 的 `onEnd` 可写成 `emit:load-more`：滚动明确到达逻辑末端时，对这个已有 emit 事件只发送一次，事件的 `itemId` 为空；`hasMore` 不是 LensUI 字段，而是业务层状态。业务方应检查它，用 `loading`/请求代次防并发，异步追加带稳定 `id` 的新行后继续滚动，失败时清除进行中标记并由业务方决定是否重试。没有追加新数据、或业务层 `hasMore=false` 时不重复触发。
- 列表更新且仍属于同一搜索/匹配组时，保留首个可见行的稳定 `id` 以及它在行内的偏移；同一列表换组、搜索词改变或显式清空过滤时从起点重置，并清理过期选择。每个 scroll 区域独立保存这些状态。动态 grid 设 `rows`、`columns`；`prev:list`、`next:list` 指向网格 ID，配合 `${list.page}`、`${list.pages}`、`${list.prev}`、`${list.next}`、`${list.empty}`。`clear:query` 清空输入，`select` 只选择，`emit:inspect` 发送意图。普通行内或已选择后触发的事件读 `itemId`，不要拆 `componentId` 推断业务主键。

下面是横向虚拟列表的最小写法；它和纵向列表共用稳定 ID、筛选、追加和滚动条契约：

```json
{
  "id": "places",
  "type": "scroll",
  "direction": "row",
  "itemWidth": 96,
  "gap": 6,
  "smoothTicks": 4,
  "snapToItems": true,
  "onEnd": "emit:load-more",
  "scrollbar": {
    "width": 2,
    "thumb": "@accent",
    "track": "@surface",
    "autoHideTicks": 20
  },
  "items": "${places}",
  "template": {
    "id": "place",
    "type": "button",
    "text": "${item.name}",
    "action": "emit:inspect"
  }
}
```
- `states` 为控件底色映射：`normal/hover/pressed/selected/disabled/focus`，支持颜色和主题引用。增强模式下，无遮挡的 raised 按钮、可操作面板和复选框由 GPU 即时响应悬停；指定 hover 色或状态过渡时只即时点亮边框，面色保留服务端过渡。只读进度条写 `type: slider`、`meter: '${progress}'`，不接受拖动。进度受 min/max/step 约束。
- `w/h` 可写 `'50%'`（1–100 的整数百分比）。`hover`、`press` 使用节点关键帧格式，`loop: true` 循环入场轨道。`alpha` 0–1 用于平面内容；实体模型与裁切中的位图不保证连续淡出。`exit` 与 `transition` 同格式，仅配置的 `close` 动作播放退出动画，异常退出直接清理。
- 大列表不要给每个数据项生成一份静态配置。用 `/lensui stats` 检查实体、包和重绘计数，核对静止状态不会反复重发；测试更新后选中行失效、两个客户端状态独立、关闭后恢复背包。
