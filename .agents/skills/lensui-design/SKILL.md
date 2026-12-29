---
name: lensui-design
description: 用自然语言、参考截图或现有项目为 Minecraft Java 的 LensUI 创建或修改界面。适用于设计预览、制作像素素材、调整布局和交互、接入业务数据，以及校验、打包交付可安装的界面 ZIP。不要将原版箱子菜单、HUD 或客户端 Mod 当作 LensUI 屏幕。
---

# LensUI 界面设计

为 LensUI 0.27.0 制作界面。默认交付可编辑的源目录和可安装的独立界面包。自行完成布局、素材整理和 JSON 配置。先确认服务端平台、PacketEvents 2.15.1 和客户端版本（1.20.1–1.21.11、26.1–26.1.2、26.2、26.3、26.4），同一份界面源跨版本使用，环境差异由引擎处理。

## 先理解玩家要做的事

- 从对话、用户提供的截图和现有项目中确定入口、主要动作、返回与关闭、数据来源和视觉偏好。只追问会影响功能、范围或授权的缺口。包名、组件 ID、尺寸、文件结构等技术选择由你处理。
- **只看设计**：先交付可看的预览，说明交互与假数据；用户要求先确认时停在此处，不部署。**直接制作**：完成界面文件、素材、验证和交付。**修改已有界面**：先找到权威源文件或生成器，在工作副本中修改，保留未要求改变的界面 ID、绑定和行为，并对比相同页面和状态。
- 以用户要求和目标项目的视觉语言为准。参考图只借鉴用户指定的部分，不照搬素材。没有指定风格时按业务选择，不默认套用 Ore 或某个官方包。按需读[视觉方向](references/styles.md)和[分离式界面](references/ore.md)。
- 区分展示、游戏内交互与真实业务。先检查现有接口；没有服务端能力时，明确标记演示状态，禁用不成立的动作。不可把按钮点击、选中态或示例数据当作已扣款、已发货或已学习。

确认弹窗、锚定菜单和提示请先读[浮层规范](references/overlays.md)。复用组件树，不能用页面跳转模拟弹窗。

## 先查组件库

检查当前屏幕与 `shared.json` 的私有组件。已有包时运行 `uv run "$SKILL/scripts/catalog.py" <包目录或ZIP>`，按[组件库规范](references/library.md)选择匹配的参数和插槽，优先复用已验证的组件。缺少可复用部件时才新建；同时检查组件预览与调用页面，不为简单页面强加依赖。

## 大型业务界面

先确认[数据源](references/data-sources.md)是本地、一次性加载还是[分页](references/pagination.md)。使用 [API](references/api.md) 和[行补丁](references/incremental-updates.md)定义交付契约；按[事件](references/events.md)、[生命周期](references/lifecycle.md)、[Folia](references/folia.md)与[性能](references/performance.md)检查交互。可参考 [交易所测试样例](assets/auction.json)，不要把它当作官方包或真实交易逻辑。预览时覆盖首屏、追加、失败、无结果、搜索、禁用、忙碌和末页。

## 布局、排版和反馈

使用[自适应与反馈](references/presentation.md)规划默认布局和断点；参考[远行手记](assets/journey.json)制作多行富文本、局部状态、物品对比与可选音效。没有视口信息时，默认布局仍须可用。先保证可读与点击安全，再加装饰。

## 制作

1. 新建独立工作目录，例如 `ui/handbook/`。根部放 `manifest.json`，入口放 `screens/main.json`，运行时素材放 `assets/`。示例入口为 `handbook:main`。设计源、预览、日志和成品 ZIP 放在包目录外。使用 [包规范](references/packs.md)、[清单 Schema](references/pack.schema.json) 和[屏幕 Schema](references/screen.schema.json)。
2. 按 [组件规范](references/components.md) 在 480×270 逻辑画布安排主要动作与出口，再处理动画、层级、边缘裁剪、长文字和空状态。生成必要的 PNG、九宫格和图标；只使用可分发的资源。要用随引擎提供的像素字体，可在屏幕根设置 `"font":"lensui:pixel"`。
3. 动态内容使用[数据绑定](references/bindings.md)的稳定行 ID 和模板。横向滚动用 `direction: row` 与 `itemWidth`，纵向用 `rowHeight`。需要全屏关系图时用画布，明确给出实际支持的按键提示。参考[组件样本](assets/patterns.json)。
4. 需要物品、皮肤、装备、导航、异步加载或重试时读[业务接入](references/runtime.md)。简单跳转和关闭使用内置动作；脚本只用 [TabooLib Kether](references/kether.md)。不要拼接玩家输入为脚本或命令。交易等写操作由可信服务端做鉴权、校验和去重。
5. 参考官方包时，源码仓库使用仓库根的 `official/`，独立 Skill ZIP 使用 Skill 根的 `official/`。复制为自己的包时同时改目录名、清单 ID 和动态图片命名空间，移除 `data.preset`。不要覆盖官方包或假设复制 JSON 会复制演示回调。

## 自检和交付

以 `handbook` 为例，替换为实际路径。先确定 Skill 根目录和可用的 LensUI 源码根目录。由助手执行以下命令并报告结果。

- 有可信的 LensUI 源码和 JDK 21 时，执行完整校验和预览（可选设置 `PAPER_HOME` 使用本地 Paper 26.2）：

  ```sh
  uv run "$SKILL/scripts/check.py" ui/handbook --pack --project "$LENSUI" --audit --dist dist
  ```

  有跨包引用时追加 `--dependencies <依赖包目录>`。先读 `build/previews/handbook/main.audit.json`，按节点修正问题并重跑；再检查 `$LENSUI/build/previews/handbook/main.html`，必要时截图给用户。HTML 不运行 Kether，物品和玩家只是占位。只看设计时不加 `--dist`。
- 只有独立 Skill 时，执行 `uv run "$SKILL/scripts/check.py" ui/handbook --pack --schema-only --dist dist`。这只能确认结构及打包结果，**不能**声称引擎校验、离线渲染或实机已通过。缺工具时说明未测项；需要视觉评审时可另做明确标注的设计稿。
- `--dist` 对实际 ZIP 校验通过后才写出 `dist/handbook.zip`。如果文件已经存在，改用新的交付目录，不要覆盖旧版。修正问题后再校验。校验已有 ZIP 时直接传入 ZIP 路径，不加 `--dist`。
- 未经明确授权，不改服务器文件、不重载、不启动服务端或客户端。获准后按[实机清单](references/acceptance.md)验收。启动完成后询问用户验收后是否关闭，尊重已有指示。
- 最终用用户的语言提供：**可看的结果、源目录、界面 ZIP、安装位置、重载与打开命令、资源包是否需要更新、验证到哪一步**。涉及业务时补充已接入接口与缺口。不要用大段配置代替交付物。
