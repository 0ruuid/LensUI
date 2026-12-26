---
name: lensui-design
description: 为 LensUI 0.15.1 的 Paper 26.2 插件设计或排查自定义风格的屏幕空间 UI，包括技能树、可缩放画布、主菜单、商城、表单、物品和人物展示；创作 lensui/v1 JSON、TabooLib Kether、PNG、九宫格、字体与动画，制作 lensui/pack-v1 界面包，执行 Schema、离线 HTML 布局检查和实机截图验收。
---

## 先确定业务和风格

- 先列玩家要完成的动作、入口、返回与关闭、必要数据、失败状态和 `emit` 意图。优先生成独立 JSON，不为单个界面新增 Kotlin 画面类。用户只要设计时不要部署或启动游戏。
- 顺序：**用户本次明确要求 → 用户提供的品牌、参考与目标项目现有风格（含目标项目的 STYLE.md）→ 符合任务的候选方案**。不要套用 Skill 来源仓库的偏好。无固定主题、禁色、栏数、人物或背景要求。参考图片不等于要求复刻所有元素。
- 制作物品、皮肤装备、异步加载或跨页操作时，先读 [运行时与业务接入](references/runtime.md)，验证失败、重试和返回。
- 读 [风格选择和业务模板](references/styles.md)。需要分离式像素面板时才读 [Ore 示例](references/ore.md)。官方界面只供参考，不限定用户的视觉风格。

## 制作

1. 读 [组件规范](references/components.md)、[数据绑定](references/bindings.md)、[八种复用模板](assets/patterns.json) 和 [屏幕 Schema](references/screen.schema.json)。用 UTF-8 严格 JSON，文件名作为屏幕 ID。先备份，不静默覆盖。仓库根目录和 Skill ZIP 的 `official/` 均含三份官方包。
2. 在 480×270 逻辑画布排主要操作与出口，再处理层级、对齐和装饰。复用 `theme` 和 `components`，动态行用 `items` / `template`，避免复制 N 份控件。核对裁剪、边框、透明留白和字体授权。只使用允许再分发的资源。
   动态 `scroll` 的字段、默认值、双主轴虚拟化、稳定 ID 锚点和 `onEnd` 异步追加契约以 [数据绑定](references/bindings.md) 为准；横向列表使用 `direction: row` + `itemWidth`，纵向列表使用 `rowHeight`，不要混写错轴字段。
3. 涉及条件、事件或回调先读 [Kether 规范](references/kether.md)。脚本只用 TabooLib Kether，不使用 JavaScript/JEXL，不把玩家输入拼成源码或命令。未接入服务时给出明确的预览状态，禁止假成功。交易由业务端鉴权、校价、去重，UI 仅表达意图。
4. 独立包参考 `official/augments/`、`official/profile/`、`official/skills/`。根目录放 `manifest.json`，屏幕放 `screens/`，素材放 `assets/`。复用官方包要改包 ID、动态图片命名空间并移除 `data.preset`，自行接管业务回调。[界面包契约](references/packs.md) · [Manifest Schema](references/pack.schema.json)

## 校验与交付

1. 对最终包目录或 ZIP 执行 `uv run <Skill目录>/scripts/check.py <包目录或 ZIP> --pack --preview --strict`。有跨包引用时追加 `--dependencies <已安装的依赖包目录>`。用 `minLensUI` 声明引擎最低版本。先通过整包检查，再在服务端验证 Kether 和业务交互。[命名与体积限制](references/packs.md#当前加载限制)
2. 单独校验旧入口界面时，在 LensUI 源码项目设置 `PAPER_HOME` 为准备好的 Paper 26.2 依赖目录。执行 `uv run <Skill目录>/scripts/check.py <文件或目录> --project <LensUI源码根> --art <完整素材目录> --preview --strict`。省略 `--art` 时不加载散装素材。只有 Skill ZIP 时可先使用 `--schema-only`。
3. 逐项解决可定位到页面和 ID 的告警。查看 `build/previews/*.html` 的默认页布局，检查长文、点击区、主次和裁剪。按需用数据副本检查空列表、长名字、禁用、失效和异常。
4. 界面包放在 `plugins/LensUI/packs/`，散装文件放在 `plugins/LensUI/screens/` 和 `plugins/LensUI/art/`。不提供默认界面，打开时显式指定 ID。更改素材后同步资源包与 SHA-1。独立部署使用 LensUI 生成的 ZIP，Xerr 集成使用 Xerr 发布的联合包。
5. 获得授权后按 [实机检查](references/acceptance.md) 验收，区分静态、构建、游戏内证据与未测项。列出开启命令、权限和需要业务端接收的事件。未授权不启动，要求停服时保持关闭。

如界面依赖增强渲染，可设置 `requiresPack`。读取详情后执行领取等动作时，将按钮的 `actionContext` 绑定到详情数据的稳定 ID。
