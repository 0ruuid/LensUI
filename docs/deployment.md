# 部署与运行

[返回 README](../README.md) · [配置文件](../src/main/resources/config.yml) · [官方包管理](../official/README.md)

首次启动会在 `plugins/LensUI/` 中写入配置，在 `packs/` 中初始化三个界面包，并将当前素材和着色器编译为客户端资源包。建议先在隔离服验证，再部署到玩家服务器。

## 版本与资源包

使用同一个插件 JAR 和同一套界面包。根据 Paper 版本选择对应的原版客户端，插件会自动生成下表中的独立包。升级或降级游戏后，请重新分发资源包并更新 SHA-1；旧文件不会自动删除。

| Paper / Java 版客户端 | Java | 协议 | 资源格式 | 服务端输出文件 |
| --- | --- | --- | --- | --- |
| 1.21.11 | 21 | 774 | 75 | `LensUI-1.21.11.zip` |
| 26.1、26.1.1、26.1.2 | 25 | 775 | 84 | `LensUI-26.1.zip` |
| 26.2 | 25 | 776 | 88 | `LensUI-26.2.zip` |
| 26.3 | 25 | 777 | 97.1 | `LensUI-26.3.zip` |
| 26.4 | 25 | 778 | 104 | `LensUI-26.4.zip` |

26.1 系列共用一个目标，优先选 26.1.2。这里只覆盖同版本组合，不会根据 ViaVersion 或 ViaBackwards 自动转换着色器。不要用修改 `pack.mcmeta` 的方式跨版本复用旧包。

26.4 已在 Paper 26.4 build 71（Alpha）、Java 25 和同版本原版客户端（GUI 缩放 3）上验证三个官方界面。实测使用本地安装的独立包（`renderer: local`），覆盖天赋重抽、技能树按住拖动与缩放、装备显示和物品提示。联合包另用 Xerr 自托管验证。Xerr 内置的 TabooLib 版本表截至 26.3，在 26.4 上仍会输出版本警告。确认日志中出现当前版本的 ShaderExtensions 登记、发包 URL 以及客户端成功加载记录；若有后续异常，不要仅凭启动成功判断兼容。

## 选择一种分发方式

### 独立部署

以下以 26.2 为例，其他版本替换文件名和哈希。保持 `renderer: auto`。未安装 Xerr 时使用独立资源包；已安装但不使用其集成时，设置 `xerr.enabled: false` 并全量重载。

1. 将服务端生成的 `plugins/LensUI/LensUI-26.2.zip` 上传到玩家能直接下载的 HTTPS 地址，不要使用需要登录的网页链接。
2. 取启动日志中的 SHA-1，或对**实际分发的 ZIP** 执行 `shasum -a 1`。将下例中的地址和占位符换成实际值。UUID 必须与 LensUI 配置的 `pack-id` 相同。
3. 重启服务器并重新登录，接受资源包，等待加载完成后执行 `/lensui open profile:main`。

```properties
resource-pack=https://example.org/packs/LensUI-26.2.zip
resource-pack-id=de5a0201-fb0e-4237-9c8f-7186dc169f31
resource-pack-sha1=<40 位十六进制 SHA-1>
require-resource-pack=false
```

### 使用 Xerr

同服安装时，LensUI 以 `lensui` 登记当前服务器版本组的资源和着色器，Xerr 负责组合、发布及跟踪包回执。**只向客户端分发 Xerr 联合包**；不要把 LensUI 独立包再加入 `resource-pack.merge`，也不要让玩家在本地叠加它。

1. 使用带 `ShaderExtensions.cameraSceneVersions` 的 Xerr 构建。旧接口仅兼容 26.2。启动日志应同时显示 `Xerr ... ShaderExtensions` 和当前游戏版本。
2. 保持 LensUI 的 `renderer: auto`、`xerr.enabled: true`。Xerr 的 `feature.version.cross-version` 可保持开启；若关闭，`version-id` 必须匹配目标：1.21.11 → 12111，26.1 系列 → 260100，26.2 → 260200，26.3 → 260300，26.4 → 260400。
3. 执行 `/xerr pack`，或让 Xerr 在启用进服推送后生成首包。等待生成完成，选一种方式分发：

- **Xerr 推送**：开启 Xerr 资源包托管及进服推送，清除 Paper 中重复的 `resource-pack` 地址。LensUI 通过 Xerr 查询当前玩家是否已应用。
- **Paper 推送**：关闭 Xerr 的 `resource-pack.self-host.send-on-join`，在 `server.properties` 中使用联合包地址和联合包 SHA-1，保持 UUID 与 LensUI 一致。独立包的 SHA-1 不适用于联合包。

即使启用了集成，LensUI 仍会生成独立 ZIP。有 Xerr 但接口不可用时，自动模式不会把独立包误认为联合包。替换素材后须重新发布联合包并让客户端应用。

## 配置与包管理

| 键 | 默认值 | 说明 |
| --- | --- | --- |
| `renderer` | `auto` | 启动时读取。依据登录包回执或 Xerr 确认选择增强渲染 |
| `pack-id` | [见配置](../src/main/resources/config.yml) | 启动时读取，用于核对 Paper 登录资源包 |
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
