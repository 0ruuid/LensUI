# 数据源选择

固定按钮、少量已缓存行：options.data。整份结果一次加载：options.source，绑定 load.<id>.loading / ready / failed，失败使用 retry:<id>。十万条商品、滚动邮件、排行榜：[分页](pagination.md)。同一字段不得由多个异步源竞争写入。

先给出数据字典（字段、类型、唯一行 ID、空值策略、排序、权限、错误码），再做静态样例。不要把十万行放入 JSON。每次只返回请求中的 limit；标题和说明按控件宽度测试中英文及长文本。仅在所属线程构造需要 Bukkit 的对象。
