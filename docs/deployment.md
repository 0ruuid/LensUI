# 部署与运行

[返回 README](../README.md) · [配置文件](../src/main/resources/config.yml) · [官方包管理](../official/README.md)

首次启动会在 `plugins/LensUI/` 中写入配置，在 `packs/` 中初始化三个界面包，并将当前素材和着色器编译为客户端资源包。建议先在隔离服验证，再部署到玩家服务器。

## 版本与资源包

**0.17.0 起只分发一份 `plugins/LensUI/LensUI.zip`。** 它包含所有已安装的界面、共享的字体和贴图，以及按资源格式隔离的着色器。客户端按自己的资源格式选取对应层，不需要为每个版本单独做 UI。

| Minecraft Java 版 | 服务端 Java | 协议 | 资源格式 | 独立包资源层 |
| --- | --- | --- | --- | --- |
| 1.20.1 | 21 | 763 | 15 | 根目录独立入口 |
| 1.20.2 | 21 | 764 | 18 | `lens_764` |
| 1.20.3、1.20.4 | 21 | 765 | 22 | `lens_765` |
| 1.20.5、1.20.6 | 21 | 766 | 32 | `lens_766` |
| 1.21、1.21.1 | 21 | 767 | 34 | `lens_767` |
| 1.21.2、1.21.3 | 21 | 768 | 42 | `lens_768` |
| 1.21.4 | 21 | 769 | 46.0 | `lens_769` |
| 1.21.5 | 21 | 770 | 55 | `lens_770` |
| 1.21.6 | 21 | 771 | 63 | `lens_771` |
| 1.21.7、1.21.8 | 21 | 772 | 64.0 | `lens_772` |
| 1.21.9、1.21.10 | 21 | 773 | 69.0 | `lens_773` |
| 1.21.11 | 21 | 774 | 75.0 | `lens_774` |
| 26.1、26.1.1、26.1.2 | 25 | 775 | 84.0 | `lens_775` |
| 26.2 | 25 | 776 | 88.0 | `lens_776` |
| 26.3 | 25 | 777 | 97.1 | `lens_777` |
| 26.4 | 25 | 778 | 104.0 | `lens_778` |

表格是协议与资源格式的对应关系，共用协议的补丁会显示为同一目标。不代表每个平台、构建和每种跨版本组合都已实机验证。

**统一前置**：将 PacketEvents 2.15.1（Spigot 版）与 LensUI 同时放入服务端 `plugins/`，完全重启。升级旧部署时移除旧版 PacketEvents，不能同时加载两份。不需要 ProtocolLib。服务端 1.20.1–1.21.1 只支持资源包模式；任一端早于 1.21.2 时用鼠标右键拖动画布，不能依赖空格键。

- **Paper**：原有协议范围沿用上表，默认也经 PacketEvents 传输。表中是协议目标，不是本次逐个重测的版本清单。
- **Spigot / Folia**：首批验证目标为 1.21.11，不表示上述所有版本均已测试。无 Paper Tooltip API 时用名称、可见附魔和 lore 组合提示，不能保证展示所有组件。真实物品仍通过完整栈转换发送。
- **Folia**：会话绑定玩家的实体调度器。业务插件、占位符扩展、Xerr、Kether 中调用的其他插件需各自支持 Folia；不要让异步脚本跨区读取实体。使用 `/lensui reload` 刷新界面，不使用插件管理器热卸载。

**旧版差异**：1.20.1–1.21.10 客户端没有相机坐标 uniform，增强模式仅在界面打开期间使用当前连接的负 `GameTime` 标记。它不是日夜时间，不会改世界存档。不要同时用其他插件或 Shader 改写该玩家的游戏计时；依赖此值的动画在界面打开时可能不同。旧版缩放取整到 0.01。只要服务端或客户端不具备 Mannequin，玩家展示就使用未列入 TAB 的虚拟玩家；支持装备和已提供纹理的档案，不支持资源包指定的皮肤或离线名称查皮肤。

从 0.17.x 或 0.18.x 升级也须重新生成、发布 ZIP 并更新 SHA-1。从 0.16.x 升级时，旧 `LensUI-<版本>.zip` 不会自动删除。替换托管文件和 SHA-1，移除客户端手动安装的旧包。不要使用 `build/libs/` 下的基础 ZIP，不要手改 `pack.mcmeta`。使用 Xerr 时只推送重新发布的联合包。

### 跨版本连接

- 将 ViaVersion 安装在运行 LensUI 的服务端，允许新客户端进旧服。还要让旧客户端进新服时，同时安装匹配的 ViaBackwards。无需跨版本连接的服务器可以不安装它们。
- LensUI 读取 ViaVersion 的玩家协议；未安装 ViaVersion 时使用 PacketEvents 的连接协议。若只在代理上做协议转换，后端可能只看到被改写的协议，本方案不保证此部署方式。
- 未识别的协议不能使用增强渲染，`local` 模式也不会猜版本。允许简化显示的界面可降级；官方包和其他要求资源包的界面会拒绝打开。
- 通过 `/viaversion list` 和 `/lensui stats` 对照玩家协议与渲染目标。26.1 系列均显示为 26.1。进入游戏并不代表客户端已成功应用资源包。

26.4 测试使用 Paper build 71（Alpha）。Xerr 内置的 TabooLib 版本表截至 26.3，26.4 上可能有版本警告。请同时检查后续插件日志、场景注册、发包与加载结果。

## 选择一种分发方式

### 独立部署

保持 `renderer: auto`。未安装 Xerr 时使用独立资源包；已安装但不使用其集成时，设置 `xerr.enabled: false` 并全量重载。

1. 将服务端生成的 `plugins/LensUI/LensUI.zip` 上传到玩家能直接下载的 HTTPS 地址，不要使用需要登录的网页链接。
2. 取启动日志中的 SHA-1，或对**实际分发的 ZIP** 执行 `shasum -a 1`。将下例中的地址和占位符换成实际值。UUID 必须与 LensUI 配置的 `pack-id` 相同。
3. 重启服务器并重新登录，接受资源包，等待加载完成后执行 `/lensui open profile:main`。

```properties
resource-pack=https://example.org/packs/LensUI.zip
resource-pack-id=de5a0201-fb0e-4237-9c8f-7186dc169f31
resource-pack-sha1=<40 位十六进制 SHA-1>
require-resource-pack=false
```

### 使用 Xerr

同服安装时，LensUI 以 `lensui` 分别登记双方支持的全部客户端版本组，Xerr 负责组合、发布及跟踪包回执。**只向客户端分发 Xerr 联合包**；不要把 LensUI 独立包再加入 `resource-pack.merge`，也不要让玩家在本地叠加它。

1. 使用带 `ShaderExtensions.cameraSceneVersions` 的 Xerr 构建。旧接口仅兼容 26.2。支持旧版还需要 Xerr 返回对应的场景组，不能只看插件版本号。启动日志中的 `Xerr ... ShaderExtensions` 会列出支持的版本组。
2. 保持 LensUI 的 `renderer: auto`、`xerr.enabled: true`。跨版本时必须开启 Xerr 的 `feature.version.cross-version`。只发布单版本包时，只有匹配 `version-id` 的客户端可用：1.20.1 → 12001，1.20.2 → 12002，1.20.3/4 → 12003/12004，1.20.5/6 → 12005/12006，1.21–1.21.8 → 12100–12108，1.21.9/10 → 12109/12110，1.21.11 → 12111，26.1 系列 → 260100，26.2 → 260200，26.3 → 260300，26.4 → 260400。
3. 1.20.1 无法选择 overlay，跨版本联合包必须由 Xerr 按客户端版本分发独立的 `resource_pack-1.20.1.zip`；不能把共享 ZIP 一律写到 Paper 的 `server.properties`。LensUI 独立包没有这个限制。
4. 执行 `/xerr pack`，或让 Xerr 在启用进服推送后生成首包。等待生成完成，选一种方式分发：

- **Xerr 推送**：开启 Xerr 资源包托管及进服推送，清除 Paper 中重复的 `resource-pack` 地址。LensUI 通过 Xerr 查询当前玩家是否已应用。
- **Paper 推送**：关闭 Xerr 的 `resource-pack.self-host.send-on-join`，在 `server.properties` 中使用联合包地址和联合包 SHA-1，保持 UUID 与 LensUI 一致。独立包的 SHA-1 不适用于联合包。

即使启用了集成，LensUI 仍会生成独立 ZIP。有 Xerr 但接口不可用时，自动模式不会把独立包误认为联合包。替换素材后须重新发布联合包并让客户端应用。

## 配置与包管理

| 键 | 默认值 | 说明 |
| --- | --- | --- |
| `renderer` | `auto` | 启动时读取。依据登录包回执或 Xerr 确认选择增强渲染 |
| `pack-id` | [见配置](../src/main/resources/config.yml) | 启动时读取，用于核对登录资源包 |
| `xerr.enabled` | `true` | 全量重载时重新读取 |
| `session.idle-seconds` | `180` | 空闲超时；设为 0 只保留最长时限 |
| `session.max-seconds` | `1800` | 最长会话时长，范围 15–7200 秒 |
| `official.augments`、`official.profile`、`official.skills` | `true` | 对应 ZIP 的首次释放开关，不会删除已安装的包 |

- `local`：仅用于已手动安装并验证资源包的环境。此模式跳过自动资源包确认，不会替玩家安装资源包。
- `compatible`：兼容渲染，支持简化界面和可见铁砧输入。声明 `requiresPack: true` 或 `fullscreen: true` 的界面不会降级打开。
- 复制业务包到 `packs/<id>/` 或 `packs/<id>.zip`，两者不可并存。根目录必须直接包含 `manifest.json`。用 `/lensui reload <id>` 重载，用 `/lensui export <id>` 导出至 `exports/`。依赖包需独立安装。
- 散装 JSON 放在 `screens/<id>.json`，对应素材放在 `art/`。散装文件使用全量重载。根目录没有默认屏幕。
- 重载失败保留已生效的界面和资源包。资源内容变化会关闭受影响的会话，提示重新分发。改动配置后检查控制台，不要只看磁盘文件时间。

## 操作与排错

| 现象 | 检查 |
| --- | --- |
| 提示需要资源包 | 核对分发地址、UUID、实际 ZIP 的 SHA-1 和玩家应用状态。确认没有用构建目录里的基础包 |
| 提示当前视角不可用 | 关闭容器、清空光标、站稳、下坐骑，退出潜行、滑翔和旁观状态。增强模式要求正常站姿且没有乘客 |
| 更新 JAR 后界面仍是旧版 | 首次释放不会覆盖已有文件。备份后手动更新对应官方 ZIP，重载、重新发布资源包 |
| 鼠标手感不合适 | 优先用第一人称和 GUI 缩放 3 验收。检查客户端灵敏度和视角平滑；增强模式用 `localSensitivity`（7–16，默认 10），兼容模式用 `sensitivity`（1–16，默认 5） |
| 聊天或暂停菜单出现 | 非编辑时 Esc 保留原版暂停菜单。输入时 Esc 回滚，增强模式点击边缘应用，兼容模式点铁砧结果槽应用 |
| 排查卡顿 | 用 `/lensui stats` 对比静止、滚动和切页时的布局、实体与发包数。优先核对可见层数和动态行 ID 稳定性 |

F、Shift 的说明基于默认键位。受伤、传送、切换世界、死亡、打开其他容器、断线或插件停用都可能使会话结束。业务插件应在关闭回调中释放自己持有的资源。

## 0.21 运行时升级

- 只安装主插件和 PacketEvents，不要将 lensui-api 放入 plugins。业务插件应使用新 API 重新编译；具有 sources 声明的界面必须由业务插件在打开时提供同名分页加载器。
- 传输统一通过 PacketEvents，移除实验性原生对照后端和 lensui.compareNative 开关。部署时依据实际生成的 ZIP 更新分发摘要。
- /lensui stats 每秒左右更新一次会话快照。排查分页时对比 cached_rows、visible、requests、cancelled、discarded 和缓存预算；动画时检查 metadata_fields、skipped_fields 和 reused。详见[性能验收](../.agents/skills/lensui-design/references/performance.md)。
