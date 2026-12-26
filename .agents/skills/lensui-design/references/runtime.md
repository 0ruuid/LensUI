# 业务插件与会话

Paper / Spigot 使用 Bukkit 主线程；Folia 使用该玩家的实体调度器。调用会话 API、读取装备和处理异步结果时都要遵守这一边界。不同区域的玩家不能相互直接读取背包。

`profile:main` 打开时读取查看者的真实档案。外部插件通过 API 打开 `augments:main` 或 `skills:main` 时，自行提供业务数据与回调。

## 物品和人物

```json
{"id":"sword","type":"item","src":"${weapon}","w":32,"h":32}
```

在玩家所属线程把 `ItemStack` 直接传给 `options.data("weapon", stack)`、`session.update("weapon", stack)` 或列表行的某一字段。不要序列化为 JSON、NBT、Base64 或仅传 `stack.type.name`。LensUI 取完整副本；同材质换模型、附魔或组件也会更新。更新原对象后必须再调用 `update`。客户端须已装载该模型的资源，LensUI 不会生成第三方模型。组件保留不代表自动显示 Lore 提示框。展示数据会发给客户端，不应包含机密。

- `src` 写单个绑定，不能拼字符串。支持 `${item.icon}`、`${selected.icon}`、`${goods.preview.icon}` 以及详情页 `${picked.outfit.icon}`（来源页 `outfit` 的选中行）。行 `id` 始终是稳定标量。文本和 Kether 只能读取材质名或档案标识，不会拿到 Bukkit 对象。
- 在详情页用 `${picked.outfit.id}` 控制可见性。选中行失效时提供返回和重新选择路径，不能拿旧物品或显示价格直接发货。`itemId` 默认来自当前页；跨页业务需由服务端根据对应意图重新校验。

```json
{
  "id":"figure","type":"player","w":105,"h":156,
  "skin":"pack:pilot","model":"wide","inheritEquipment":false,
  "equipment":{"head":"AIR","chest":"IRON_CHESTPLATE","mainhand":"${weapon}","offhand":"SHIELD"}
}
```

- 兼容 1.20.1–1.21.8 服务端或客户端时，优先展示查看者或绑定带纹理的 PlayerProfile；仅在线玩家可按名称或 UUID 取档案。不要依赖 `pack:` 皮肤、自选体型或远程皮肤解析。
- 不写 `skin` 展示查看者；也可写玩家名、带连字符的 UUID、`"${profile}"` 绑定 Bukkit `PlayerProfile`，或 `pack:名称` 指向 `art/skin.名称.png`（标准 64×64 UV 布局、无九宫格边距）。固定包皮肤可指定 `model: wide` 或 `slim`，动态包皮肤默认 wide。改图后重新分发 ZIP 和 SHA-1。名称、UUID 或档案的实际皮肤受客户端解析与签名限制。资源包不可用时不要依赖包皮肤。
- 六个槽 `head/chest/legs/feet/mainhand/offhand` 分别支持材质或单一绑定（含 ItemStack）。`inheritEquipment` 默认 true，未指定槽继承查看者；设 false 创建独立服装。显式 `AIR` 清空槽位。旧字段 `chest` 仅是胸甲为空时的后备。只修改查看者私有的展示模型。

## 会话级异步数据源

业务插件通过 `options.source("rank", 5000L, supplier)` 注册，打开时自动提交。后台 Supplier 返回 `Map<String, ?>` 数据补丁，不接触 Bukkit 实体、世界或背包。只捕获先前取好的 ID 等不可变数据。异步线程不要新建 Bukkit 物品或操作玩家；需要时使用玩家所属线程已制作并停止修改的物品快照。返回的 Map 及其子项不可再修改。

| 绑定 | 用法 |
|---|---|
| `${load.rank.loading}` | 加载提示，避免重复按钮 |
| `${load.rank.ready}` | 成功内容。另写空列表状态 |
| `${load.rank.failed}` | 展示失败说明和带 `action: "retry:rank"` 的重试按钮 |
| `${load.rank.error}` | `timeout`、`busy`、`failed`、`invalid` 或空字符串。不要展示异常堆栈 |
| `${load.rank.attempt}` | 从 1 计数，包括刷新 |

每会话最多 16 个源，超时 50–120000 毫秒（默认 10000），全插件 4 个工作线程和 128 个排队位。队满直接失败。失败保留上一次成功数据，危险操作应要求 ready 并重新鉴权。每个源用独立字段名；不同源写同名键按实际应用顺序覆盖。`retry(id)` 只重试失败源，`reloadSource(id)` 主动换代；关闭、重载、离线和换代后不再接收旧结果。取消仅尽力中断，业务方要自行设置 I/O 超时。重试只用于可重复读取，不当作交易重放。跨页加载继续，输入时延后应用；`refresh()` 只刷新本地绑定，不发网络请求。

## 导航与状态

- `page:detail` 进入下一页并压入当前页，`back` 返回，`replace:pageId` 替换当前页，`reset:home` 清空返回历史并跳转，不清表单。根页返回无操作，历史最多 32 条，超出移除最早条目。`back` 与关闭不同。`on.page` 不许递归切页。
- `${session.page}`、`${session.depth}`、`${session.canBack}` 分别是页名、历史长度、是否可返回。单会话按页保留选择、搜索、翻页、滚动和控件值，不还原过期业务数据。`session.*`、`load.*`、`picked.*` 保留给引擎。
- `LensUI.session(player)` 获取现有句柄或 null。`sessionId` 标识一次打开，`state` 为 ACTIVE/EDITING/CLOSING/CLOSED。玩家所属线程读取 `pageId/history/canGoBack/values/selectedId`；调用 `push/replace/back/reset`，输入中、关闭中、已关闭或无效目标返回 false。`options.onClose` 在清理后收到句柄，检查 `closeReason` 并释放引用。关闭原因 USER/API/TIMEOUT/INVALIDATED/DISCONNECT/RELOAD/DISABLE/ERROR。不要将会话 ID 当作玩家 ID。


## 打开结果与提交时机

`LensUI.tryOpen(player, screen, options)` 返回 `LensOpenResult`。玩家所属线程读取 `session` 或 `failure`，可区分未知界面、权限、状态、资源包和初始化失败。设置了 `requiresPack` 的界面需要增强渲染。

同一帧前到达的多个 `update` 按调用顺序合并。每次调用仍在玩家所属线程取快照和检查数据，读取选中项时会先应用待处理更新。滚动、点击和导航处理前应用相关数据。点击只作用于最后一次发送的画面上仍然有效的目标。页脚按钮的业务对象独立于行选中状态时，用单个绑定 `"actionContext": "${mailKey}"` 将动作关联到当前对象。绑定为空或变化时点击失效。服务端仍需检查当前业务状态。
