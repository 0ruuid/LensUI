# API 契约

只依赖独立的 lensui-api（compileOnly）。调用插件声明 depend: [LensUI]，不打包 API 或实现。调用 LensUI.tryOpen(player, "包名:页面") 时通过 options 配置 data、source、pagedSource、onAction 等。先核对实际业务服务的接口、字段和权限。未经证实的接口标为待接入，不能假设购买等操作已存在。LensUI 的数值、文本字段在事件快照中为字符串，视觉对象只暴露标签。

Kotlin 与 Java 共享 java.util.function SAM。使用 options.onAction("buy") 或 options.onActionAsync("buy") 二选一。只在玩家所属线程使用 session、components、navigation、sources；后台传 UUID 与不可变 DTO。
