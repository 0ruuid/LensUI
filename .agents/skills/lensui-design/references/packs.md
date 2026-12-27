# LensUI 界面包

界面包用于在服务端安装和分发一组 LensUI 界面、素材与可信 Kether 代码。安装前审查包及其依赖的脚本。Kether 在服务端执行，执行环境没有沙盒。引擎通过 Gradle 工具校验和预览目录或 ZIP。

## 安装与命名

将包放入服务端 `plugins/LensUI/packs/<id>/` 或 `plugins/LensUI/packs/<id>.zip`，同一 ID 选择一种形式。目录和 ZIP 内部布局相同。`manifest.json` 位于根层，ZIP 中不要再包裹一层 `<id>/`。包 ID 必须与目录名或 ZIP 文件名一致。

```text
shop/
├── manifest.json
├── shared.json
├── components/
│   └── badge.json
├── screens/
│   └── home.json
└── assets/
    ├── fixtures/
    │   └── signal-well.4.png
    ├── navigation/
    │   └── signals/
    │       └── bearing.png
    └── stationery/
        └── ledger.png
```

`screens/<id>.json` 使用 `lensui/v1`，公开入口为 `<包ID>:<屏幕ID>`。包 ID、屏幕文件名中的 ID 和普通素材 ID 使用 `[a-z][a-z0-9_-]{0,47}`。保留命名空间 `ui`、`skin`、`lensui`、`minecraft`、`xerr`。独立文件用 `screens/`、`art/`，不再加载根目录默认屏幕。

## manifest.json

使用 UTF-8 严格 JSON。顶层需要 `format`、`id`、`version`，并允许 `dependencies` 和 `minLensUI`。解析阶段拒绝重复键、注释和尾逗号。[Manifest JSON Schema](pack.schema.json)

```json
{
  "format": "lensui/pack-v1",
  "id": "shop",
  "version": "1.0.0",
  "dependencies": {
    "common": "1.0.0"
  }
}
```

`version` 是区分大小写的精确字符串，匹配 `[A-Za-z0-9][A-Za-z0-9._+-]{0,63}`。依赖值可写同格式的精确版本或 `"*"`。星号允许任何已安装版本，依赖包仍须存在。精确版本按字符串相等判断，无范围求值。打包自己的界面时可省略 `dependencies`；发布有依赖的包时请一并列出需要安装的依赖。运行时检查包名、依赖缺失、版本不符、循环依赖和资源引用。

## shared.json 与素材

- 可选 `shared.json` 只允许 `theme`、`components`、`scripts` 三张对象表，只合并到同一包的屏幕。同名条目以屏幕自己的条目完整覆盖，组件属性和脚本内容按条目替换。跨包只引用资源和 [components/ 导出的组件](library.md)，不合并依赖包的共享表。[屏幕 Schema](screen.schema.json) · [Kether 约定](kether.md)
- `assets/` 中的目录用于分类，可嵌套。普通素材按文件 basename 定本地 ID，去掉扩展名和九宫格边宽。例如 `navigation/signals/bearing.png` 的 ID 是 `bearing`，`fixtures/signal-well.4.png` 的 ID 是 `signal-well`。同一包的普通素材 ID 必须唯一，`bearing.png`、`bearing.4.png`、`bearing.ttf` 任意两项都冲突，分开放到不同目录也一样。
- 普通 PNG 对应用 `image` 或 `icon` 的 `src`，`<id>.<边宽>.png` 对应 `nine` 的 `src`，TTF 对应 `font`。无命名空间的引用自动限定到当前包，如 `"src": "bearing"` 指向 `shop:bearing`。引用其他包的普通素材需写 `"src": "other:name"` 并在当前 manifest 直接声明 `other`。素材引用不含分类目录。[组件字段](components.md)
- 皮肤 `skin.<id>.png` 使用独立命名，为 64×64 普通 PNG，本地写 `"skin": "pack:<id>"`。皮肤所属的包 ID 与皮肤 ID 均不得含 `__`，两者用 `__` 拼接后总长最多 48 个字符，含分隔符。例如 shop 的 `skin.pilot.png` 对应拼接名 `shop__pilot`，屏幕引用写 `"skin": "pack:pilot"`。

## 当前加载限制

| 范围 | 上限 |
| --- | --- |
| 单个 ZIP 文件 | 40 MiB。 |
| 单个包解压后或目录内的源文件 | 合计 32 MiB，最多 512 个条目，目录条目也计数。最多 32 个屏幕文件、256 个素材文件。 |
| 单文件 | `manifest.json` 与可选的根目录 `LICENSE` 各 64 KiB，`shared.json` 和每个屏幕或组件 JSON 各 512 KiB，每个素材 16 MiB。 |
| 路径 | 包内相对路径最多 512 个字符。`assets/` 下最多 8 层分类目录，目录段沿用普通 ID 格式。 |
| 已加载的界面包集合 | 最多 64 个包，源文件合计 64 MiB，最多 128 个屏幕、16,384 个展开后的节点。 |
| 屏幕和共享表 | 每包最多导出 256 个组件。单屏最多 16 页、512 个展开后的节点。合并后 `theme` 和 `components` 各最多 256 条，`scripts` 遵循 Kether 的每屏脚本限制。 |
| 服务端合计素材 | 旧 `art/` 与所有界面包素材合计最多 1024 个文件、32 MiB，PNG 合计最多 16,777,216 像素。普通 PNG 每边最多 960 像素，九宫格 PNG 每边最多 240 像素。 |

对独立包使用下面的整包校验。只有 Skill ZIP 时可用 `scripts/check.py <包目录或 ZIP> --pack --schema-only` 检查 manifest 和屏幕结构。

## 管理与分发

| 命令 | 权限 | 操作 |
| --- | --- | --- |
| `/lensui open profile:main` | `lensui.open` | 打开当前玩家的角色档案。 |
| `/lensui packs` | `lensui.reload` | 列出已加载的包。 |
| `/lensui reload` | `lensui.reload` | 重新读取旧入口、界面包与客户端资源。 |
| `/lensui reload profile` | `lensui.reload` | 重新读取 `profile`，在当前已加载的依赖集合中重新校验。 |
| `/lensui export profile` | `lensui.reload` | 将已加载的 角色档案快照导出到 `plugins/LensUI/exports/profile.zip`。 |

依赖包分别安装及导出。重载失败后继续使用之前已提交的界面与资源。将 `profile.zip` 放入服务端的 `packs/`。独立部署分发 `plugins/LensUI/LensUI.zip`，素材变化后同步托管地址上的 ZIP 和 SHA-1。集成部署在 `/lensui reload [pack]` 重新注册变化的资源后执行 `/xerr pack`，通过 Xerr 推送或 `server.properties` 分发 Xerr 发布的联合包。[分发与验收](acceptance.md#xerr-集成验收)

## 官方包

仅 `augments:main`、`profile:main`、`skills:main` 随插件提供。首次启用按 `official.<id>` 释放，不覆盖已有同名包，删除后不会自动恢复。使用 `./gradlew verifyLensDistribution` 核对 JAR、Skill 和三个 ZIP 的一致性。

## 整包校验和预览

`manifest.json` 可用 `"minLensUI": "0.11.0"` 声明最低引擎版本，按三段数字比较。使用尚未在旧引擎提供的字段时应声明这个版本。部署前对最终 ZIP 使用与服务器相同的解析、命名空间和资源检查。

```sh
./gradlew validateLensUiPack previewLensUiPack -PuiPack=/path/to/shop.zip -Pstrict=true
uv run .agents/skills/lensui-design/scripts/check.py /path/to/shop.zip --pack --preview --strict
```

同样支持安装用的包目录。包有跨包引用时，Gradle 用 `-PuiPackDependencies=/path/to/packs`，Skill 校验器用 `--dependencies /path/to/packs`。HTML 按包 ID 写入 `build/previews`，使用默认数据和实际编译的位图。Bukkit 材质、Kether 执行和实时玩家行为在服务端验收。

## 从工作目录交付 ZIP

`check.py <源目录> --pack --dist <交付目录>` 生成与包 ID 同名的 ZIP。源目录名、清单 ID 与 ZIP 名（不含扩展名）应一致。交付目录不得位于源目录内。只打包清单、可选共享表和许可、屏幕及运行时素材。遇到无关文件、符号链接或已有同名成品时停止，不更改旧版。纯素材依赖包可验证，但此交付命令面向至少有一个屏幕的界面包。

默认调用 LensUI 源码项目的解析器，跨项目加 `--project`。配合 `--preview --strict` 时，布局告警阻止输出。独立 Skill 可使用 `--schema-only` 交付结构检查版，不能替代引擎的资产引用、依赖解析、Kether 编译或实机检查。
