# 架构与源码导航

[首页](../README.md) · [插件 API](api.md) · [构建与验证](../CONTRIBUTING.md)

LensUI 将界面包编译为可共享的界面定义。每个玩家会话独立维护页面、输入和数据，只向对应的客户端发送变化。

## 从界面包到屏幕

| 阶段 | 主要实现 | 职责 |
| --- | --- | --- |
| 加载 | `ScreenLoader`、`UiPackages`、`TreeParser` | 校验包依赖、资源和组件树，生成界面定义 |
| 编译 | `Art`、`ShaderCompiler`、`ClientPack` | 将字体、图片和各版本着色器组装为资源包 |
| 会话 | `ScreenSession`、`TreeState` | 维护页面栈、输入、数据与任务 |
| 布局 | `Layout`、`ComponentPainter` | 计算可见区域、命中范围和绘制指令 |
| 发送 | `PacketStage`、`MetadataDiff` | 复用显示实体，合并同帧写入，只发送变化字段 |

`ComponentCompiler` 在解析前展开参数、插槽和局部 ID。组件库重载时，引用方使用上次通过校验的源文件快照重新编译。预览页面不会成为游戏入口。

重载时先在后台准备候选版本，再由全局调度器检查材质、编译脚本并提交。失败时保留当前版本。点击必须同时匹配已发送的画面与当前布局，避免数据变化后误选其他行。

## 源码边界

| 目录 | 内容 |
| --- | --- |
| [api](../api/src/main/kotlin/com/hiusers/mc/lensui) | Java / Kotlin 编译期接口，由主插件提供运行时实现 |
| [LensPlugin.kt](../src/main/kotlin/com/hiusers/mc/lensui/LensPlugin.kt) | 插件生命周期、会话检查和重载 |
| [core](../src/main/kotlin/com/hiusers/mc/lensui/core) | 组件树、数据、动画、画布和布局，不直接调用 Bukkit 或 NMS |
| [runtime](../src/main/kotlin/com/hiusers/mc/lensui/runtime) | 交互、会话、模型快照和数据包 |
| [assets](../src/main/kotlin/com/hiusers/mc/lensui/assets) | 包校验、资源编译和快照 |
| [platform](../src/main/kotlin/com/hiusers/mc/lensui/platform) | 协议、元数据索引和线程调度 |
| [integration](../src/main/kotlin/com/hiusers/mc/lensui/integration) | 资源包回执、Xerr 和 PlaceholderAPI |
| [command](../src/main/kotlin/com/hiusers/mc/lensui/command) / [script](../src/main/kotlin/com/hiusers/mc/lensui/script) | 命令、权限和 TabooLib Kether |
| [official](../src/main/kotlin/com/hiusers/mc/lensui/official) | 内置包安装、角色数据和演示操作 |
| [authoring](../src/authoring/kotlin/com/hiusers/mc/lensui/authoring) | 离线校验和 HTML 预览，复用引擎解析器，不进入插件 JAR |

## 会话与线程

- **交互**：`InteractionController` 处理点击、滚动和拖动；`FocusController` 管理文本输入；`NavigationController` 统一组件、API 和脚本的页面切换。
- **事件**：`SessionEvents` 管理本地订阅和 Bukkit 事件。`ActionJobs` 控制异步操作。离页后丢弃旧页面回写，不回滚已提交的交易。
- **调度**：Paper 和 Spigot 使用 Bukkit 主线程，Folia 使用玩家实体调度器。全局调度器负责配置发布和导出。统计命令只读取已发布的快照。
- **关闭**：传送、重载、断线或停用时清理任务、输入监听和显示实体。玩家仍在线时恢复手持物和视角，真实传送优先。

## 浮层

`OverlayStack` 为每层保留独立的组件树和数据，共用指针、相机与渲染舞台。只有最上层接收输入，Tooltip 和光标最后绘制。进入和退出动画期间不向下传递点击。

`OverlayController` 管理实例句柄、任务和结果。页面切换时从栈顶开始清理；异步操作通过实例 ID 检查是否仍可回写。参见[浮层 API](api.md#弹窗与浮层)。

## 数据与渲染

- `SourceJobs` 处理一次性查询。`PageController` 将可见范围交给 `PagedRows`，按页数和估算字节限制缓存。只有当前请求能发布结果。
- `SessionUpdates` 按顺序合并变更。`RowStore` 索引行 ID 并缓存排序键。更新库存等无关字段不会重排列表。
- `BindingIndex` 和 `Invalidation` 按页面选择更新范围。普通字段只更新可见节点。可见性变化仅影响一个固定父容器时，重排该子树；跨容器依赖、动态窗口和不确定的命中变化回退完整布局。
- 固定页面的关键帧复用容器分配的槽位，过渡动画复用已求解的目标。每帧仍更新裁剪、深度和命中区域。动态组件参数由 `DynamicProp` 在读取时校验，不改变原始数据。
- `ComponentDamage` 记录当前布局内需要更新的图层。内容、样式和交互快照可局部更新；布局或子树变化后重新计算索引。
- `PacketStage` 只复用同类型显示实体，重新分配时重置元数据。人物、装备和摄像机保留各自的发送顺序。

## 平台集成

- **PacketEvents**：`PacketGateway` 管理输入和资源包回执。按服务端协议编码数据包，按客户端协议选择着色器和文字布局。
- **Xerr**：`XerrShaderApi` 注册 LensUI 的着色器和资源，由 Xerr 发布联合包。
- **Kether**：`ScreenQuestService` 适配 Folia 的等待和命令调度，每次调用使用独立的 `ScriptQueue`。

## 扩展与维护

新增组件时同步更新解析、预算、绘制、命中、预览、Schema 和测试。业务逻辑通过事件、回调或 Kether 接入，不在渲染器中判断业务 ID。

修改核心着色器需检查独立包和 Xerr 扩展路径。`verifyLensDistribution` 检查插件、资源包、许可和 Skill；`verifyApi` 使用独立 API JAR 编译 Java 示例。[验证步骤](../CONTRIBUTING.md#验证)
