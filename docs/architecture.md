# 架构

[返回 README](../README.md) · [构建与验证](../CONTRIBUTING.md)

根项目整合插件、离线工具与测试；独立的 `:api` 子项目提供 compileOnly 契约。游戏内与离线工具共享解析器、布局和资源编译器，避免维护第二套界面语义。

## 源码边界

下表路径相对于 [com.hiusers.mc.lensui](../src/main/kotlin/com/hiusers/mc/lensui)。

| 位置 | 责任 |
| --- | --- |
| [api](../api/src/main/kotlin/com/hiusers/mc/lensui) | 面向 Java / Kotlin 业务插件的公开契约 |
| `LensPlugin.kt` | 组装各模块、生命周期、会话准入、重载与资源释放 |
| `command/` | 命令解析、权限、自动补全与 Bukkit 分发 |
| `core/` | JSON 组件树、绑定、布局、命中测试、动画、画布与会话状态；不直接调用 Bukkit 或 NMS |
| `assets/` | 界面包读取、命名空间与依赖校验、字体和贴图编译、资源快照 |
| `platform/` | 协议与资源目标表、元数据索引、玩家和全局任务的调度适配 |
| `runtime/` | 玩家连接、输入桥、Display 舞台、模型快照与绘制差异更新 |
| `integration/` | PacketEvents 资源包确认、Xerr 着色器扩展、PlaceholderAPI 适配 |
| `script/` | TabooLib Kether 的编译、执行和 LensUI 动作 |
| `official/` | 官方包首次释放、档案数据与隔离的命令演示逻辑 |

[离线工具](../src/authoring/kotlin/com/hiusers/mc/lensui/authoring) 通过 `authoring` 源集访问内部接口。Gradle 运行它们生成 HTML 或检查配置，插件 JAR 不包含这些类。[回归样本](../src/test/fixtures/) 只供测试使用。

## 多版本边界

以 26.2 为编译基线。直接装配 `minecraft-kether`，不引入 Kether 预设附带的计分板 NMS 模块；在 LensUI 的解析入口拒绝 `scoreboard`，不修改共享的动作注册表。0.21 移除 NMS 对照实现。PacketGateway 统一管理输入路由和资源回执，保留 HIGH、MONITOR 两个不同优先级。服务端未知版本不猜测兼容性。版本适配不进入 UI Schema、业务 API 或界面包。

`ShaderCompiler` 将内嵌基础包编译为当前目标：支持的 1.21.x 和 26.1 使用分离的文本入口，26.2 直接使用基线，26.3 和 26.4 使用显式位置和 OIT 输出。后两者用独立显示实体的亮度标记区分文字与背景，保留本地指针、裁剪和面板反馈。资源编译仍发生在发布之前；局部重载复用同目标的基础快照。

`ClientPack` 从原始基线分别编译十六组程序。共享素材只写到 ZIP 根目录一次，1.20.1 不识别 overlay，使用根目录的私有着色器名；其余版本通过十五个精确 overlay 覆盖入口。局部重载从未改写的基线重建，避免多次叠加编译。

`ClientProtocols` 在玩家所属线程优先读取 ViaVersion 的玩家协议。打开时把目标固定到玩家自己的 `ScreenSession`，由 `Stage` 决定背景亮度标记与透明度编码。未安装 ViaVersion 时读取 PacketEvents 的连接协议。已安装但查询失败、返回未知协议或会话协议发生变化时，不继续增强渲染。Netty 处理的仍是服务端版本的数据包。

### TextDisplay 对齐

`TextDisplayMetrics` 按观看者的协议计算显示实体的变换，不按服务端版本选择。1.20.1–1.21.1 客户端用 `10 × 行数` 作为排版高度；1.21.2 起为 `10 × 行数 − 1`。字形和位图需要在缩放前修正一个字体单位。纯背景四边形的原始高度也由 11 变为 10，单独归一化高度、保留下沿。图文共用的 Tooltip 保留文字缩放，旧版着色器只多裁掉底部一行。上述修正不改变布局、命中框、物品或玩家坐标。

### 旧版舞台识别

- 1.21.11 及之后仍用相机位置签名，不改写时间。1.20.1–1.21.10 使用 `LegacyClock`：负游戏刻的有符号余数区分舞台和正常游戏，14 刻一个编码槽，携带编辑态、指针增益和缩放。每 4 刻刷新一次，无需同步逐帧指针。退出时在拆除舞台的 Bundle 内恢复真实游戏时间；发送玩家的日间时间及推进标记，避免 ViaBackwards 用游戏刻差值推算日夜。
- 1.20.1–1.21.1 为每个渲染通道生成独立程序，1.20.4 及之前先用 IViewRotMat 还原顶点。1.21.2–1.21.4 使用带命名空间的程序 JSON，1.21.5 不再使用 JSON 但仍用独立 uniform；1.21.6–1.21.8 使用 GLSL 150 和 uniform 块；1.21.9/10 使用 GLSL 330。进入编辑态只切换旧版标记，不切换摄像机。
- `PacketInput` 用一个监听器按 PacketEvents 连接路由不可变输入，队列由玩家所属线程消费。`PacketStage` 使用服务端协议编码 Bundle；视口和文字位置按客户端版本选择。退出后的短窗口只拦截虚拟舞台坐标及其私有确认，真实移动直接放行。
- `SessionScheduler` 在普通服使用 Bukkit 调度器，在 Folia 用实体任务推进各自的会话。全局任务负责配置发布与导出；会话在玩家线程检测旧定义和资源摘要失效。统计命令只读已发布的字符串快照，不跨区遍历布局。
- `PacketReceipt` 在同一连接上匹配配置 / 游戏阶段的 UUID、散列和加载回执，退出或撤包清理。ViaBackwards 连接的 1.20.1 客户端必须在游戏阶段实际回应成功，不能只用配置阶段的代答。

### Xerr 接入

`XerrShaderApi` 通过公开 API 查询完整相机场景版本组，LensUI 比对协议组后才登记，不按插件版本号猜测功能。每个可用协议组分别注册自己的资源及 hook；26.1 三个版本作为一组。多组注册与 ZIP 发布共用回滚路径。每名玩家仅查询对应目标的发布摘要和加载结果。旧 API 保留 26.2 路径。缺少 API 或组不匹配时，自动模式不信任独立包回执。

Xerr 保留文本与 GUI 入口、TAB 和 HUD 逻辑；LensUI 贡献资源、场景谓词和函数体。26.3/26.4 通过公开场景通道传递指针、裁剪和面板信息，并由 Xerr 完成透明度和雾效处理。无需向 Xerr 注册界面业务或在 UI JSON 中指定版本。

## 从界面包到屏幕

1. `ScreenLoader` 读取安装目录中的独立包及具名 JSON。`UiPackages` 校验包结构、相互依赖、资源引用和预算，`TreeParser` 把页面编译为可共享的定义。
2. `Art` 将图片、字体及 [基础着色器](../pack/) 组装成资源包。重载在后台准备候选快照，全局调度器检查材质、编译脚本并提交。校验失败时保留旧快照。组件声明不直接操作文件或发布资源。
3. `ScreenSession` 为一个查看者持有状态。`InteractionController` 处理点击、滚动和拖动，`FocusController` 管理文本输入，`NavigationController` 统一组件、API 与脚本的页面切换。`TreeState` 接受输入和数据补丁，`Layout` 计算最终可见区域，`ComponentPainter` 生成绘制指令，`Stage` 只向该玩家发送差异。点击需要同时匹配已发出的布局和当前布局。
4. 页面退出、会话失效或插件停用时清理输入桥、异步任务和显示实体，同步玩家实际的手持物与视角状态。

## 扩展与维护

- 扩展组件时同步更新解析器、预算、绘制、命中、预览、Schema 与测试。交互状态属于会话，不写回共享的屏幕定义。
- [官方包](../official/) 和自定义包使用同一加载路径。业务逻辑通过事件、回调或 Kether 接入，不在通用渲染器中判断业务 ID。
- 核心着色器改动必须同时检查独立包与 Xerr 的扩展路径。Xerr 类型只能从 `integration/XerrShaderApi.kt` 直接引用。
- `verifyLensDistribution` 检查最终 TabooLib JAR、许可证、资源包、设计 Skill、可选依赖隔离和公开 API，而不仅检查 Kotlin 编译输出。

### Folia 与脚本

`ScreenQuestService` 仅在本插件的 Folia 解析环境适配 Kether 等待与命令，不替换全局动作注册。每个脚本调用拥有独立 `ScriptQueue`，等待由玩家会话推进，控制台分发经过全局调度，结果由玩家的下一次有效 tick 提交。传送、重载、断线时取消未完成任务，不向旧玩家回写。除 Bukkit 事件外，还监听真实服务端的定位包，以处理目标坐标不变的传送；客户端私有舞台使用负数确认 ID。

## 数据与渲染边界

- `SourceJobs` 接收一次性结果；`PageController` 将每个活动视口的可见区间交给独立的 `PagedRows`。工作线程只完成结果对象，只有当前请求能在所属线程发布。缓存按页数和估算字节限制；首尾追加和淘汰提交为行操作。
- `SessionUpdates` 保留操作次序；`RowStore` 的 ID 索引与按列预解析的排序键独立于可见窗口。普通字段变更不重建排序。可见行内容更新可跳过布局；条件显示、排序、筛选、预览依赖和动画采用保守路径。点击仍校验已发送帧的行快照。
- `SessionEvents` 统一局部订阅与 Bukkit 桥。Kether 扩展通知延迟到会话安全点消费；业务操作经过 `ActionJobs`。离页放弃过期结果，不回滚已提交的事务。
- `ComponentDamage` 只在当前布局内合并图层脏标记。内容、样式和命中快照可局部更新，重新布局或替换子树后不复用旧图层索引。
- `PacketStage` 按展示槽位及实体类型复用，先确定最后一次绘制，再由 `MetadataDiff` 对比字段。销毁或重用清理旧基线；人物、设备、摄像机和输入控制包保持各自顺序。
