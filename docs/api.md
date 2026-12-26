# 接入业务插件

[返回 README](../README.md) · [API 入口](../api/src/main/kotlin/com/hiusers/mc/lensui/LensUI.kt) · [会话接口](../api/src/main/kotlin/com/hiusers/mc/lensui/LensSession.kt)

## 可选：手写最小界面

通常由 [AI Skill](ai-skill.md) 生成独立界面包。开发插件或排查布局时，也可直接使用一个具名的 JSON 文件。

例如，在 `plugins/LensUI/screens/welcome.json` 中保存：

```json
{
  "format": "lensui/v1",
  "initial": "home",
  "pages": {
    "home": {
      "id": "root",
      "type": "stack",
      "children": [
        { "id": "greeting", "type": "text", "x": 140, "y": 106, "w": 200, "h": 20, "text": "欢迎，${player}" },
        { "id": "leave", "type": "button", "x": 194, "y": 142, "w": 92, "h": 24, "text": "关闭", "action": "close" }
      ]
    }
  }
}
```

执行 `/lensui reload`，重载成功后用 `/lensui open welcome` 打开。需要复用素材或交付给其他服务器时，使用[独立界面包](../.agents/skills/lensui-design/references/packs.md)。

## 依赖

执行 `./gradlew :api:jar`，复制 `api/build/libs/lensui-api-0.21.0.jar` 作为编译期依赖，不将 LensUI 或 TabooLib 打进调用方插件。以下示例假设使用 Gradle Kotlin DSL，并已配置 Paper API。

```kotlin
dependencies {
    compileOnly(files("libs/lensui-api-0.21.0.jar"))
}
```

也可执行 `./gradlew :api:publishToMavenLocal`，使用 `mavenLocal()` 和 `compileOnly("com.hiusers.mc.lensui:lensui-api:0.21.0")`。此命令不发布到公共仓库。0.20.x 调用方应重新编译，特别是对枚举进行穷尽匹配或自行实现接口的代码。

调用方的 `plugin.yml` 声明 `depend: [LensUI]`。以下函数在玩家所属线程调用（Paper、Spigot 为 Bukkit 主线程，Folia 为该玩家的实体调度器，不能用全局调度器替代），`player` 是已经进入游戏的玩家。

## 打开与关闭

```kotlin
import com.hiusers.mc.lensui.LensUI
import org.bukkit.entity.Player

fun showProfile(player: Player) {
    val result = LensUI.tryOpen(player, "profile:main")
    result.failure?.let { player.sendMessage(it.message) }
}
```

- `tryOpen` 返回包含会话或[失败原因](../api/src/main/kotlin/com/hiusers/mc/lensui/LensOpenResult.kt)的结果；`open` 失败时直接提示玩家并返回 `null`。
- 对要求增强渲染的界面，`UNSUPPORTED_PROTOCOL` 表示协议未知或未适配；`RESOURCE_PACK_REQUIRED` 表示没有匹配该客户端目标的有效回执。两者都不会创建会话。业务插件无需自行调用 ViaVersion 或选择着色器。
- `hasScreen(id)` 查询当前目录；`session(player)` 查询活动会话。每位玩家同时只能拥有一个会话。
- `push`、`replace`、`reset` 和 `back` 操作当前界面的页面栈。`close()` 关闭会话，`onClose` 适合释放调用方资源。

## 接管天赋选择

命令入口有独立的演示逻辑。通过 API 打开界面时，把服务端提供的选项作为本轮的唯一依据。以下示例仅回显选项，不赋予效果。

```kotlin
fun showOffers(player: Player) {
    LensUI.open(player, "augments:main") { options ->
        options.data("level", player.level)
        options.data("remaining", 0)
        options.on("choose") { event ->
            val id = event.itemId ?: return@on
            event.player.sendMessage("选择了 $id")
            event.session.close()
        }
        options.on("skip") { it.session.close() }
    }
}
```

`emit:choose` 先派发 [LensActionEvent](../api/src/main/kotlin/com/hiusers/mc/lensui/LensActionEvent.kt)，会话仍开放时再调用已注册的回调。**两种入口只选一个执行写操作**。在服务端重新核验权限、会话、轮次、选项和余额；用业务记录去重。不要信任显示的价格、按钮启用状态或客户端输入。

动态行用稳定的 `id`。非行按钮可以把 `actionContext` 绑定到当前详情版本，以拒绝重新布局期间的过时点击。这个检查不能代替业务授权。

## 动态数据

- `data` 提供初始字段；`session.update(map)` 适合同时替换列表、余额和状态。显式失效缓存使用 `refresh()` 或 `refresh(key)`。
- 在玩家所属线程传入 Bukkit `ItemStack` 和 `PlayerProfile`。LensUI 读取快照；后续修改原对象时，需再次更新字段。
- `source(id, timeoutMillis, supplier)` 的加载函数运行在工作线程。捕获 UUID 等不可变参数，不在后台读取玩家、世界或背包。结果回到玩家所属线程提交。用 `sourceState`、`retry` 和 `reloadSource` 管理可重试失败。
- 外部异步回调应回到玩家所属线程，并检查会话仍有效、请求仍对应当前业务对象。

## 按需分页

配合[交易所样例](../.agents/skills/lensui-design/assets/auction.json)。将其放入测试服的 `plugins/LensUI/screens/`，使用业务 API 打开，以下代码假设业务服务返回 `LensPage`。单独使用命令不会替你注册数据源，缺失时返回 `MISSING_SOURCE`，不会把预览数据作为真实商品。

```kotlin
LensUI.open(player, "auction") { options ->
    options.pagedSource("auction") { request ->
        auctionService.query(
            viewer = request.viewerId,
            cursor = request.cursor,
            limit = request.limit,
            keyword = request.search,
            sort = request.sort,
            filters = request.filters,
            direction = request.direction
        )
    }
    options.beforeValueChange("amount") { event ->
        if ((event.newValue?.toIntOrNull() ?: 0) !in 1..64) event.cancel()
    }
    options.onActionAsync("buy", LensActionOptions(scope = LensLockScope.ROW)) { intent ->
        auctionService.buy(intent.playerId, requireNotNull(intent.rowId))
            .thenApply { receipt -> mapOf("balance" to receipt.balance) }
    }
}
```

- 同步查询使用 `pagedSource`；已有异步查询使用 `pagedSourceAsync` 返回 `CompletionStage<LensPage>`。两者都从有界工作线程发起。不可在后台读玩家、背包或世界，不调用阻塞式等待。行数据转交后不要再修改。
- 返回 `LensPage(rows, nextCursor, previousCursor, total, version)`。每行有唯一稳定的标量 `id`；同一查询在业务端按排序键及唯一 ID 稳定排序。游标不透明，边界用 null，允许未知总数。需要反向加载时提供 previousCursor；淘汰首块后缺少回读游标将按无效响应处理。version 是可选的统一快照版本，不是行的版本号。
- OFFSET 用 request.offset 和 limit；`session.sources["auction"].seek(5000L)` 仅对 OFFSET 有效。控制器还支持 status、next、previous、refresh、retry、cancel。每个列表使用独立源名；不要把客户端排序字符串直接拼到 SQL。
- Grid 的 `next()` / `previous()` 每次移动一屏，先使用缓存，越过缓存边界才请求下一批。滚动列表的同名调用用于加载相邻批次，不代替 `scrollTo`。分页视口隐藏时不会主动发起请求。
- 离页保留已完成的空结果和失败目标，返回后可用 `retry()` 重试原游标。取消正在等待防抖或返回结果的查询只发一次 `SOURCE_CANCELLED`，重复取消无效；只有接受了新响应才发 `SOURCE_LOADED`。
- 首屏、分页、失败与空态绑定详见[分页规范](../.agents/skills/lensui-design/references/pagination.md)。JSON 未指定的策略取默认值；API 传入完整策略时覆盖 JSON。声明的分页列表只能由分页源替换。

## 增量行与会话任务

```kotlin
session.batch { data ->
    data.patchRow("products", "diamond", mapOf("stock" to 25))
    data.removeRow("products", "sold")
    data.update("balance", 12000)
}
session.pageScope.delay(20) { it.refresh("balance") }
session.scope.async({ service.readBalance(viewerId) }) { session.update("balance", it) }
```

`appendRows`、`prependRows`、`upsertRow`、`replaceRows`、`clearRows` 用于本地列表。patch 不创建缺失 ID，不允许更改 ID。批次内用参数 data 写入，不读未提交结果；一次提交不是数据库事务。整表替换覆盖先前同源的行操作。远程源用 patch 更新已缓存的非查询字段，涉及排序、筛选或结构时从服务端重新查询；先提交业务变更，再更新 UI。

`session.navigation`、`session.data` 是原有常用操作的分组入口。`session.components["query"].focus()` 聚焦输入框，`scrollTo` 使用组件逻辑像素。返回时按稳定行 ID 恢复滚动锚点，不保证已删除商品仍被选中。页面任务离页取消，会话任务关闭取消；退役路径不访问失去线程所有权的玩家。

## 事件与异步写操作

用 `options.listen(LensEventType.CLICK, LensPhase.BEFORE) { ... }` 或 `session.events.listen(...)`，后者返回可关闭的订阅。事件包含行 ID、只读行快照、字段、组件和指针。BEFORE 阶段同步调用 `cancel()`，AFTER 只作通知。强制清理不可取消。完整语义见[事件规范](../.agents/skills/lensui-design/references/events.md)。

`onActionAsync` 只接收脱离 Bukkit 的 LensIntent，返回异步字段补丁。策略：IGNORE（同会话同动作忙时忽略，默认）、LATEST（只接收最后一次结果）、QUEUE（串行）、PARALLEL（并行）。已经提交的操作不会因关闭屏幕自动回滚。业务层必须设置超时、幂等键、鉴权和库存事务。只选择一个写入入口；不要同时在事件观察者里执行交易。

## 延伸阅读

[字段与动态行](../.agents/skills/lensui-design/references/bindings.md) · [物品、皮肤和异步状态](../.agents/skills/lensui-design/references/runtime.md) · [Kether](../.agents/skills/lensui-design/references/kether.md) · [Java 调用样例](../src/test/consumer/ConsumerCheck.java)

### 异步交互锁

`onActionAsync(name, handler)` 和按策略注册的写法继续使用 ACTION。需要其他粒度时传入 `LensActionOptions(policy, scope, timeoutMillis, key)`。所有锁仅属于本次会话，不能替代跨玩家的业务事务。

| scope | 冲突范围 |
| --- | --- |
| SESSION | 当前会话中的交互，仍可关闭 |
| PAGE | 当前页面，其他页面独立 |
| COMPONENT | 页面和完整组件 ID，包含重复列表中的行路径 |
| ROW | 页面和稳定行 ID；同页不同列表可能重名时请用 CUSTOM |
| ACTION | 同一个动作名，默认 |
| CUSTOM | 业务自定义的字符串键，可跨动作共用 |

```kotlin
val lock = LensActionOptions(
    scope = LensLockScope.CUSTOM,
    timeoutMillis = 8_000,
    key = java.util.function.Function { intent ->
        "auction:" + requireNotNull(intent.rowId)
    }
)
options.onActionAsync("buy", lock) { intent -> auctionService.purchase(intent) }
```

自定义键在玩家所属线程同步计算，必须非空且不超过 128 字符，不能查询数据库。ROW 缺少行 ID、COMPONENT 缺少组件 ID 时拒绝执行并发出 ACTION_FAILED。PARALLEL 不拦截并行请求。超时从提交起算，包含排队，默认 15 秒，可设置 50–300000 毫秒。排队超时不启动；已提交的交易只释放 UI 锁、忽略迟到结果，不会强制取消或退款。关闭页面会丢弃未开始的队列与旧页面回写。

绑定 `action.buy.busy` / `action.buy.failed` 用于动作汇总；列表模板使用 `action.buy.rowBusy` / `action.buy.rowFailed`。SESSION 和 PAGE 另有 `session.busy` 和 `page.busy`。重试前应向服务端核对订单状态。
