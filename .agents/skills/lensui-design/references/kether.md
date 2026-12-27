# LensUI · 只用 TabooLib Kether

保留 `lensui/v1` JSON。结构、纯数据绑定和 `page:`、`emit:`、`close` 等固定操作不是脚本。需要运行逻辑时，使用 `scripts` 命名的 **Kether** 源码，`action: "kether:名称"` 引用。不要引入 JavaScript、JEXL、其他表达式解释器或 Invero 依赖。

```json
{
  "format": "lensui/v1",
  "initial": "home",
  "scripts": {
    "start": "lens-set status *请选择",
    "available": "check &field_ready == *true",
    "remind": "lens-set status *请先勾选",
    "confirm": ["lens-set status *已提交", "lens-emit confirm"]
  },
  "on": {"open": "start"},
  "pages": {
    "home": {
      "id": "root", "type": "stack",
      "children": [
        {"id":"message", "type":"text", "x":150, "y":70, "w":180, "h":20, "text":"${status}"},
        {"id":"ready", "type":"checkbox", "x":150, "y":100, "w":180, "h":24, "text":"我已确认"},
        {"id":"submit", "type":"button", "x":150, "y":132, "w":180, "h":24, "text":"提交", "condition":"available", "denied":"remind", "cooldown":10, "action":"kether:confirm"},
        {"id":"leave", "type":"button", "x":150, "y":164, "w":180, "h":24, "text":"关闭", "action":"close"}
      ]
    }
  }
}
```

## 编写约定

- `scripts` 每屏最多 128 个名字。值可以是一个字符串，或按换行连接的字符串数组（最多 128 行），每段至多 16384 字符。允许 `def main = { ... }`；普通片段自动包装。字符串常量优先使用 Kether 的 `*` 字面量语法。顶层拼错的动作不应当作普通字符串。
- 屏幕 `on.open` 仅首次打开触发，`on.page` 切入其他页触发，`on.close` 是同步关闭通知，传送、离线、死亡等强制清理路径不保证通知。输入组件用 `on.submit`、`on.cancel`（撤销后），`clear:输入框ID` 的清除按钮用 `on.clear`（清空后），复选框/可交互滑块用 `on.change`，只在值变化时触发。带 `action: "select"` 的节点支持 `on.select`，在每次成功选中后读取新行，可用于清除旧警告。不在渲染循环执行脚本。
- 可交互节点的 `condition`、`denied` 都是**已声明的脚本名**，不是源码。先检查原有 `enabled` 与 `cooldown`（0–1200 tick，每玩家、每组件/数据行独立），再执行条件。条件必须立即返回 `true`、`1` 或对应字符串；其他值、异常及挂起都拒绝。`denied` 仅在条件不满足时调用。不要让条件或关闭通知产生 UI 写操作。
- `&screen`、`&page`、`&viewer`、`&component`、`&event`、`&value`、`&itemId`、`&selectedId`，以及 `&field_输入ID`、`&data_字段`、`&item_行字段`、`&selected_选中字段` 来自触发时的快照。数据均以普通变量传入，表单值是字符串；空值一般为空串。不要在脚本中写 `${...}`。动态行优先用 `&itemId`，不要拆组件 ID。`&field_team` 可取队名，`&item_name` 可取当前商品名。`scroll.onEnd` 也走已有的 `emit:<name>` 事件，但它是“继续加载”的意图，不对应某一行，所以 `&itemId` 为空；业务端必须自己判断 `hasMore`、去重进行中的请求并决定失败后的重试。

## 私有 `lensui` 动作

| 语句 | 效果 |
|---|---|
| `lens-set status &value` | 设置会话数据标量，页面使用 `${status}`。后续同一段 Kether 可读 `&data_status`。不是永久存储。 |
| `lens-refresh` | 清除筛选和占位符缓存，刷新当前会话。 |
| `lens-page review` | 切换同一界面的页面。`on.page` 不可再触发切页。 |
| `lens-back` | 返回上一页，历史为空则不操作。 |
| `lens-replace review` | 替换当前页，不把当前页加入历史。 |
| `lens-reset home` | 清空返回历史后进入指定页。 |
| `lens-retry rank` | 重试会话中已失败的 rank 数据源，不重复提交进行中的查询。 |
| `lens-emit depart` | 玩家所属线程发送 `LensActionEvent`，再调用尚有效的会话回调。不执行交易。 |
| `lens-close` | 结束当前会话并恢复场景。 |

使用 `&ui_session_depth`、`&ui_session_canBack`、`&ui_load_rank_ready` 等读取[运行状态](runtime.md)。一次脚本最多选择导航、重试、emit、close 之一。LensUI 写操作在脚本完成后提交；其他 Kether 原生副作用不在这个提交范围。动作允许 `wait 1s` 等异步等待；同一组件同名等待中的点击去重，值变化以最新调用为准，每会话最多 16 个未完成任务，等待上限 600 tick。切页、关闭或重载成功会取消旧任务。等待期间不要假设玩家数据、价格或权限保持不变。

## 验收与权限

Schema 与离线 `validateLensUi` 只检查结构、事件、脚本引用与资源；Kether 必须由真实服务端运行时编译。先部署到隔离测试实例，运行 `/lensui reload`，确认没有脚本错误，再试 `/lensui open kether`。测试未勾选拒绝、撤销输入、修改后返回、连续点击与延迟期间关闭。仅加载来源可信的脚本。Kether 没有安全沙盒；禁止把玩家输入拼进命令或二次求值。LensUI 在自身 Kether 解析中拒绝 JS、JEXL、动态内联求值及外部命名空间，不更改其他插件的注册表。

LensUI 使用 TabooLib 的 Kether 解释器，不加载其原生计分板模块。`scoreboard` 不可用；需要计分板等外部功能时，通过 `emit` 交给业务插件。

### Folia 运行约束

- 保持 Kether 语法：`command "..." as player` 在玩家所属区域执行，`command "..." as console` 在全局线程执行，后续动作回到该会话的实体 tick。控制台命令本身必须支持 Folia；不要将用户输入拼接进命令。禁止 `as op`。
- `wait`、`delay`、`sleep` 按会话 tick 等待，切页或关闭时丢弃未执行的延迟动作。已执行的命令不回滚。同步条件和关闭钩子不使用等待或控制台命令。
- 跨区域传送优先用 `lens-emit` 交给业务插件，在玩家所属线程检查权限、关闭旧会话，再用 `teleportAsync`；不要在区域线程同步等待。其他 Kether 动作、外部命令与占位符并不因此自动获得线程安全保证。

### 事件钩子

根 on 可声明 sourceLoading、sourceLoaded、sourceFailed、sourceCancelled、pageAppended、rowsChanged，脚本读取 &source。输入框支持 focus、blur、input；滚动列表支持 scrollStart、scrollEnd、reachStart、reachEnd；画布支持 dragStart、dragEnd；交互组件支持 hoverEnter、hoverLeave、doubleClick。它们是通知，不是可取消的业务授权。不要用 input 每次输入手动发查询，分页源自行防抖。

浮层：`lens-modal confirm`、`lens-popover menu`、`lens-resolve confirm`、`lens-dismiss`。每次调用仅允许一个导航或浮层动作。浮层内的 `lens-set` 更新当前实例。详见[浮层规范](overlays.md)。
