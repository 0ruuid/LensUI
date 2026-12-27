# 性能验收

记录 /lensui stats 中 visible、cached_rows、requests、active_requests、cache_hits、cancelled、discarded、rows_changed、sorts、filters、content_passes、layouts、metadata_fields、skipped_fields、spawned、destroyed、reused、tick_us_p95。metadata_bytes_est 仅为估算，不是网络抓包值。

至少测试：一万行按价格排序后改库存，离屏不重排，可见内容不改变命中；连续跨越缓存窗口，再往回滚；两个列表独立搜索；失败重试；快速切换排序；打开详情后返回；双击购买；页面关闭后丢弃过期结果。只移动的 Display 不应重发缩放、文本、亮度和颜色。

`layout_us_p95` 与 `render_us_p95` 分别统计布局和渲染；`source_us_p95_max` 是所有分页源中最高的最近请求 P95（微秒，包含队列和等待提交的时间）。`cache_bytes_est` 是估算的分页缓存行数据。cache_hits 表示已驻留视口的范围变化次数，不代表数据库的缓存命中率。

`sparse_frames` 统计走局部重绘的帧数，`inspected` 为实际参与绘制比较的累计图层数。对比操作前后的差值；库存补丁、悬停样式变化不应逐一检查无关图层。布局、可见子树、空间变换和提示层切换允许完整刷新。

滚动诊断：`wheel_steps` 与 `wheel_batches` 对比滚轮步数和合并批次；`prefetch_extra` 为当前最大额外预取量；`interpolation_starts` 为原生插值触发数。输入入队到消费、到渲染 flush 完成的 P95 分别为 `input_queue_us_p95`、`input_flush_us_p95`（微秒）。后者统计触发渲染帧的首个输入，不含网络往返、客户端和显示器延迟。手感对照使用相同分辨率和 GUI 3，临时关闭垂直同步，记录 30、60、120 FPS 上限及实际 FPS，保留原有鼠标灵敏度。
