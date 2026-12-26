# 接入业务插件

[返回 README](../README.md) · [API 入口](../src/main/kotlin/com/hiusers/mc/lensui/LensUI.kt) · [会话接口](../src/main/kotlin/com/hiusers/mc/lensui/LensSession.kt)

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

用插件 JAR 作为编译期依赖，不将 LensUI 或 TabooLib 打进调用方插件。以下示例假设使用 Gradle Kotlin DSL，并已配置 Paper API。

```kotlin
dependencies {
    compileOnly(files("libs/LensUI-0.20.0.jar"))
}
```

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

- `tryOpen` 返回包含会话或[失败原因](../src/main/kotlin/com/hiusers/mc/lensui/LensOpenResult.kt)的结果；`open` 失败时直接提示玩家并返回 `null`。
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

`emit:choose` 先派发 [LensActionEvent](../src/main/kotlin/com/hiusers/mc/lensui/LensActionEvent.kt)，会话仍开放时再调用已注册的回调。**两种入口只选一个执行写操作**。在服务端重新核验权限、会话、轮次、选项和余额；用业务记录去重。不要信任显示的价格、按钮启用状态或客户端输入。

动态行用稳定的 `id`。非行按钮可以把 `actionContext` 绑定到当前详情版本，以拒绝重新布局期间的过时点击。这个检查不能代替业务授权。

## 动态数据

- `data` 提供初始字段；`session.update(map)` 适合同时替换列表、余额和状态。显式失效缓存使用 `refresh()` 或 `refresh(key)`。
- 在玩家所属线程传入 Bukkit `ItemStack` 和 `PlayerProfile`。LensUI 读取快照；后续修改原对象时，需再次更新字段。
- `source(id, timeoutMillis, supplier)` 的加载函数运行在工作线程。捕获 UUID 等不可变参数，不在后台读取玩家、世界或背包。结果回到玩家所属线程提交。用 `sourceState`、`retry` 和 `reloadSource` 管理可重试失败。
- 外部异步回调应回到玩家所属线程，并检查会话仍有效、请求仍对应当前业务对象。

## 延伸阅读

[字段与动态行](../.agents/skills/lensui-design/references/bindings.md) · [物品、皮肤和异步状态](../.agents/skills/lensui-design/references/runtime.md) · [Kether](../.agents/skills/lensui-design/references/kether.md) · [Java 调用样例](../src/test/consumer/ConsumerCheck.java)
