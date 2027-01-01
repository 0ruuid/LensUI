# 插件 API

[首页](../README.md) · [API 源码](../api/src/main/kotlin/com/hiusers/mc/lensui) · [Java 示例](../src/test/consumer/ConsumerCheck.java) · [按需分页](#按需分页) · [交互锁](#异步交互锁)

## 依赖

1. 在 LensUI 仓库执行 `./gradlew :api:jar`。将 `api/build/libs/lensui-api-0.27.0.jar` 复制到调用项目的 `libs/`。
2. 在 `build.gradle.kts` 中添加编译依赖，在 `plugin.yml` 中声明 `depend: [LensUI]`。

```kotlin
dependencies {
    compileOnly(files("libs/lensui-api-0.27.0.jar"))
}
```

运行时由 LensUI 提供 API。不要将 API JAR 放入 `plugins/`，也不要把 LensUI 或 TabooLib 打进调用项目。

也可执行 `./gradlew :api:publishToMavenLocal`，通过 `mavenLocal()` 引用 `com.hiusers.mc.lensui:lensui-api:0.27.0`。

## 打开与关闭

```kotlin
import com.hiusers.mc.lensui.LensUI
import org.bukkit.entity.Player

fun showProfile(player: Player) {
    LensUI.open(player, "profile:main")
}
```

Paper、Spigot 在主线程调用；Folia 使用玩家的实体调度器。每位玩家同时只能打开一个界面。

| 操作 | 方法 |
| --- | --- |
| 检查界面是否存在 | `LensUI.hasScreen(id)` |
| 打开并自动提示失败原因 | `LensUI.open(player, id)` |
| 自行处理错误 | `LensUI.tryOpen(player, id)`，读取 `session` 或 [`failure`](../api/src/main/kotlin/com/hiusers/mc/lensui/LensOpenResult.kt) |
| 查询当前会话 | `LensUI.session(player)` |
| 新增、替换、重置页面或返回 | `session.push(id)`、`replace(id)`、`reset(id)`、`back()` |
| 关闭并清理 | `session.close()`；在 `options.onClose` 释放资源 |

## 弹窗与浮层

在界面 JSON 中[声明浮层](../.agents/skills/lensui-design/references/overlays.md)，用组件动作或 API 打开。浮层使用独立数据，底层页面保留滚动位置和输入草稿。

```kotlin
val modal = session.showModal("confirm-purchase") {
    data("row.name", "钻石")
    data("row.icon", "DIAMOND")
    data("row.stock", 25)
    data("row.price", 100)
}
modal.onResult { result ->
    if (result.confirmed) {
        val amount = result.int("amount") ?: return@onResult
        // 校验数量、权限和当前报价后再提交交易。
    }
}
modal.update("row.price", 120)

// 在弹窗已显示、info 按钮可见时调用
session.showPopover("order-help") {
    anchor("info")
    placement(LensPlacement.BOTTOM_END)
    offset(0, 4)
}
```

- `session.overlays` 提供 `top()`、`depth`、`closeTop()` 和 `closeAll()`。关闭顶层不会退出页面。
- `resolve("confirm")` 返回确认，`close()` 返回取消。监听器在浮层移除后收到一次结果。异步任务使用 `modal.scope`，关闭后旧句柄不能更新新实例。
- 监听 `OVERLAY_OPEN`、`OVERLAY_CLOSE` 和 `OVERLAY_RESULT`，通过 `overlayInstanceId` 区分实例。页面切换或会话结束时自动清理。
- 通过列表按钮打开时，样例的 `onConfirm` 会触发 `buy`。商品在确认前发生变化则返回 `SOURCE_CHANGED`，不提交购买。使用 API 直接打开时，通过 `onResult` 处理结果。

## 接管天赋选择

通过 API 打开时，使用回调处理选择。以下示例只显示结果。

```kotlin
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
```

`emit:choose` 先触发 [LensActionEvent](../api/src/main/kotlin/com/hiusers/mc/lensui/LensActionEvent.kt)，会话仍开放时再调用回调。**只在一个入口执行写操作**。发放奖励前，在服务端核对权限、轮次和选项并去重。

## 视口与界面状态

打开时可用 `options.viewport(1920, 1080, 3)` 提供已知窗口像素与实际 GUI 缩放，或用 `options.layout("compact")` 指定布局。未提供时使用默认布局；不猜测客户端设置。

用 `session.uiState("details")`、`session.setUiState("details", "true")` 读写配置中声明的当前层状态。业务完成后可调用 `session.feedback(true)` 或 `session.feedback(false)` 播放已配置音效。参见[完整示例](../.agents/skills/lensui-design/references/presentation.md)。

## 动态数据

| 场景 | 接口 |
| --- | --- |
| 打开时提供数据 | `options.data(key, value)` |
| 同时更新多个字段 | `session.update(map)` |
| 刷新全部或指定缓存 | `session.refresh()`、`session.refresh(key)` |
| 一次性异步加载 | `options.source(id) { … }`，用 `sourceState`、`retry`、`reloadSource` 管理 |
| 只加载当前窗口 | `options.pagedSource` 或 `pagedSourceAsync` |

更新生命值等单项数据时，直接调用 `session.update("health", 80)`。固定布局中的文字和进度条会按绑定局部更新，无需再调用 `refresh()`。

Bukkit `ItemStack` 和 `PlayerProfile` 在玩家所属线程传入。LensUI 保存快照，原对象变更后需再次提交。后台查询只使用 UUID 等独立数据，不读取玩家、世界或背包。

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

- **列表**：每行使用稳定的 `id`。`patchRow` 不新增行、不修改 ID。新增或替换使用 `appendRows`、`prependRows`、`upsertRow`、`replaceRows` 或 `clearRows`。
- **批量更新**：通过参数 `data` 写入。同一批中的整表替换会覆盖此前对该表的行操作。`batch` 不是数据库事务。
- **任务**：`pageScope` 在离页时取消，`scope` 在会话关闭时取消。外部回调写入前需回到玩家所属线程，确认会话和目标仍有效。
- **组件**：`session.components["query"].focus()` 聚焦输入框，`scrollTo` 使用逻辑像素。返回时按行 ID 恢复滚动位置。

## 按需分页

将[交易所样例](../.agents/skills/lensui-design/assets/auction.json)放入 `plugins/LensUI/screens/`，执行 `/lensui reload`。通过以下 API 注册数据源；`auctionService` 由业务插件提供。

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
}
```

查询函数返回 `LensPage`。若返回 `CompletionStage<LensPage>`，请改用 `pagedSourceAsync`。两者都在工作线程发起。未注册数据源时返回 `MISSING_SOURCE`。

- **游标**：返回 `LensPage(rows, nextCursor, previousCursor, total, version)`。边界游标为 `null`。反向加载需要 `previousCursor`，`version` 表示查询快照版本。
- **排序**：使用字段白名单，按排序字段和唯一 ID 稳定排序。先提交业务变更，再更新界面。
- **翻页**：通过 `session.sources["auction"]` 调用 `next()`、`previous()`、`refresh()`、`retry()` 或 `cancel()`。仅 OFFSET 模式支持 `seek(offset)`。

[分页配置与状态绑定](../.agents/skills/lensui-design/references/pagination.md) · [分页接口](../api/src/main/kotlin/com/hiusers/mc/lensui/LensPaging.kt)

## 事件与异步写操作

使用 `options.listen` 或 `session.events.listen` 订阅事件。在 `BEFORE` 阶段调用 `cancel()` 拦截操作。`AFTER` 仅用于通知，强制清理不可取消。

交易所样例在确认后触发 `buy`。`ROW` 让不同商品的购买请求相互独立。

```kotlin
options.onActionAsync("buy", LensActionOptions(scope = LensLockScope.ROW)) { intent ->
    val amount = requireNotNull(intent.values["amount"]?.toIntOrNull()).also { require(it in 1..64) }
    auctionService.buy(intent.playerId, requireNotNull(intent.rowId), amount)
        .thenApply { receipt -> mapOf("balance" to receipt.balance) }
}
```

`LensIntent` 提供组件、行和字段快照。详情按钮可绑定 `actionContext` 拒绝过时点击。价格、库存、权限和订单去重仍由服务端校验。

### 异步交互锁

默认按动作名加锁，重复提交时忽略。所有锁只在当前会话内生效。

| `LensLockScope` | 锁定范围 |
| --- | --- |
| `ACTION` | 同名动作，默认 |
| `ROW` | 当前页的同一行 ID |
| `COMPONENT` | 当前页的完整组件 ID，含行路径 |
| `PAGE` | 当前页面 |
| `SESSION` | 当前会话，仍可关闭 |
| `CUSTOM` | 自定义键，可跨动作共用 |

`LensActionPolicy` 支持 `IGNORE`（忽略重复）、`LATEST`（只接收最新结果）、`QUEUE`（串行）和 `PARALLEL`（并行）。

**超时不代表交易已撤销。** 默认 15 秒，含排队时间，范围为 50 毫秒至 5 分钟。超时释放界面锁并忽略迟到结果，重试前应核对订单状态。

`CUSTOM` 通过 `LensActionOptions.key` 生成非空白键，最多 128 字符。键在玩家所属线程计算，不应查询数据库。

按钮可绑定 `action.buy.busy` 和 `action.buy.failed`。列表内按行绑定 `action.buy.rowBusy` 和 `action.buy.rowFailed`。

## 延伸阅读

[事件规范](../.agents/skills/lensui-design/references/events.md) · [字段与动态行](../.agents/skills/lensui-design/references/bindings.md) · [物品与皮肤](../.agents/skills/lensui-design/references/runtime.md) · [Kether](../.agents/skills/lensui-design/references/kether.md)
