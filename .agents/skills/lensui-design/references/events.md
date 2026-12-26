# 事件与动作

会话监听使用 options.listen(type, phase, listener) 或 session.events.listen，后者返回 LensSubscription。BEFORE 可同步取消打开、主动关闭、导航、点击、选择和数值修改、输入变更、业务动作。AFTER 是通知，不用于阻止已提交的行为。系统强制退出不可否决。双击是通知，不把它作为第二个购买入口。

Bukkit 只桥接 OPEN、CLOSE、INVALIDATE、ERROR、NAVIGATE、ACTION；鼠标高频事件使用会话订阅。旧 LensActionEvent 是已接受的业务意图通知。不要同时在桥、回调和 Kether 执行同一项写操作。为交易按钮配置 actionContext 绑定已展示的版本，后端再验价和鉴权。

异步操作用 action.<name>.busy / failed 表示状态。IGNORE 防止同动作重复提交，LATEST 只保留最新 UI 结果，QUEUE 串行，PARALLEL 独立执行。取消 UI 不表示退款；最终状态取服务端。

异步动作默认 ACTION；按场景选择 SESSION、PAGE、COMPONENT、ROW、ACTION、CUSTOM。交易所购买建议 LensActionOptions(scope = LensLockScope.ROW)，按钮用 `"enabled":"!${action.buy.rowBusy}"`，出错用 `${action.buy.rowFailed}`。不要把整列按钮绑定到全局 busy。ROW 以页面和稳定行 ID 分组，跨列表有同名行时改用 CUSTOM。全局指示可用 `${action.buy.busy}`、`${page.busy}`、`${session.busy}`。排队计入超时，默认 15 秒；超时仅释放 UI 锁，迟到结果不写回，不代表交易失败。
