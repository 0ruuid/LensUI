# 窗口化分页

见 [auction.json](../assets/auction.json)。声明例：

```json
{"sources":{"auction":{"type":"paged","mode":"cursor","pageSize":32,"prefetch":8,"debounce":250,"timeout":8000,"cachePages":5,"cacheBytes":2097152,"search":"query"}}}
```

每个源绑定一个固定尺寸的 scroll（纵向 rowHeight 或横向 itemWidth）或动态 grid，items 写源名。不要在同一视口配置 onEnd、fitContent。多区域用独立源 ID。Grid 的 pageSize 必须是每屏格数的整数倍。搜索框与视口同页，降序可以绑定复选框。远程查询使用 request.search、sort、filters，结果不再本地排序或筛选。请用稳定 ID 作为相同排序键的次级排序；分页服务负责一致性。

业务插件用 pagedSource 或 pagedSourceAsync 注册。游标模式返回 nextCursor 和 previousCursor，边界为 null；offset 模式可直接 seek。未知总数不要显示总页数。首屏不足可自动补页；把 pageSize 配置为大于可见行数，缓存至少容纳当前视口及左右预取量。每页 1–256 行，缓存 2–32 页，cacheBytes 是行数据估算预算，不是 JVM 堆上限。一次请求只对应一个玩家、源和查询版本。

绑定 `load.auction.*`：skeleton / initial、loading、refreshing、appending、prepending、failed、retryable、error、ready、empty、end、hasNext、hasPrevious、loadedCount、totalCount、offset、state。用 visible 控制自定义骨架和重试按钮，action 设为 retry:auction。加载下一页失败时保留已加载行；不要全屏遮挡。初始 data 只用少量预览商品。取消等待是尽力而为，业务查询也应检查 request.cancellation.isCancelled() 并设置数据库超时。

Grid 的 next / prev 每次翻一屏，和 API、滚轮一致。用 `gridId.next` / `gridId.prev` 控制翻页按钮，不能只看 `load.源名.hasNext`：最后一批数据也可能有多屏。离页不清除空结果和失败状态，返回时无需强制刷新。未缓存行的非查询字段补丁不会触发整页重读，业务端应先持久化再通知会话。

有总数时，滚动条按全表进度计算，不随缓存换页重置。十万条数据时少量滚动可能不足一个逻辑像素，可用 `${list.firstVisible}` 显示固定滚动视口的首行序号（从 1 开始，空列表为 0，list 为组件 ID）。未知总数时仅表示当前缓存范围。游标列表拖动限于已加载窗口，不能凭百分比跳转到任意游标。

`prefetch` 为基本预取行数。非零时按实际请求耗时、滚动速度与未完成位移增加提前量，增量至多半批。设为 0 时仅在边界加载。
