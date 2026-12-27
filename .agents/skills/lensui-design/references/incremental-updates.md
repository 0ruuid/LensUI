# 增量数据

普通字段直接使用 `session.update("health", 80)`。固定布局的文字、`color`、`meter` 和物品可局部刷新。用 `${health}` 同时绑定文字和进度，不要再调用 `refresh()`。结构变化、筛选或动画需要时由引擎重算布局。

用稳定行 id，字段为标量或支持的视觉对象。patchRow(source,id,fields) 只更新已有行，不能修改 id；upsertRow 用完整行；appendRows、prependRows、removeRow、replaceRows、clearRows 维护列表。批量使用 session.batch { data -> … }；同一批中后到的整表更新覆盖此前的同源补丁。revision(source) 是本地修订号，不是业务版本。

本地搜索默认扫描全部字段，推荐显式 searchFields，例如 ["name","seller"]。sortType 用 auto、string、number、decimal、timestamp（毫秒或 ISO 时间）。价格建议 decimal。远程源更新库存等非查询字段时只改缓存行。变更价格等排序、筛选依赖时，先显示已缓存行的新值，再按来源的 debounce 合并重新查询；等待时用 refreshing 做非阻塞提示，不要盖住列表。增删等结构变化仍需重新加载。业务端先持久化再发补丁，以服务端结果为准。
