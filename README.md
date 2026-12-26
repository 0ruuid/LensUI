# LensUI

**为 Minecraft Java 版原版客户端构建可交互的屏幕空间界面。**

LensUI 是一个 Paper 插件。它把 JSON 组件树渲染为每名玩家独立可见的 Display 实体，用资源包完成屏幕投影和指针绘制。玩家无需安装客户端 Mod，界面也不占用箱子格子。

**0.15.1** · Paper **26.2** · Java **25** · [GPL-3.0-only](LICENSE)

[安装与配置](docs/deployment.md) · [界面包](official/README.md) · [插件 API](docs/api.md) · [组件规范](.agents/skills/lensui-design/references/components.md) · [构建与贡献](CONTRIBUTING.md)

![LensUI 技能树实机画面：以营火为中心的四条路线，左下为操作提示，右下为缩略图与缩放工具](docs/images/skill-tree.png)

## 快速开始

1. [从源码构建](CONTRIBUTING.md#构建)，把 `build/libs/LensUI-0.15.1.jar` 放入 Paper 的 `plugins/`。首次启动需允许 TabooLib 获取运行依赖。
2. 启动服务器，等控制台显示 `LensUI ready`。插件会安装三个独立界面包，并生成 **`plugins/LensUI/LensUI-26.2.zip`**。
3. 按[资源包部署指南](docs/deployment.md)分发生成的 ZIP。三个官方界面都要求客户端成功应用资源包。已使用 Xerr 的服务器应分发联合包。
4. 第一人称站稳，关闭其他容器，执行 `/lensui open skills:main`。按住右键或空格平移，滚轮缩放，左键查看节点。按默认键位 F 或 Shift 退出。

> **注意文件用途：** `build/libs/LensUI-26.2.zip` 只是构建用的基础着色器包，不含已安装界面的完整素材。不要把它或 `skills.zip` 直接发给玩家。

## 三个官方界面

| 界面 | 命令 | 打开后可以做什么 |
| --- | --- | --- |
| [天赋三选一](official/augments/screens/main.json) | `/lensui open augments:main` | 比较强化前后的数值，选择、重抽或跳过 |
| [角色档案](official/profile/screens/main.json) | `/lensui open profile:main` | 查看自己的模型、六槽装备、耐久条、经验和统计 |
| [技能树](official/skills/screens/main.json) | `/lensui open skills:main` | 浏览 61 个节点，定位前置技能，学习或退还叶子节点 |

档案读取打开时的真实玩家数据。天赋和技能树的命令入口只演示交互，不发放物品、不修改属性、不保存技能点。业务插件可通过 API 接管选择、结算和持久化。三个包可以单独修改或移除，详情见[官方包说明](official/README.md)。

<details>
<summary>查看天赋选择界面实机截图</summary>

![三张天赋卡分别展示锋利、铁护腿和保护，以及重抽与跳过操作](docs/images/augments.png)

</details>

## 设计一个界面

- **布局与交互**：Stack、Flex、Grid、锚点、裁剪、独立横纵滚动区、虚拟列表与可缩放画布。支持输入框、滑块、复选框、物品提示、关键帧和页面过渡。
- **资源与数据**：支持 PNG、九宫格、TTF、Bukkit `ItemStack` 和玩家皮肤。支持按会话更新数据、异步加载、失败重试与返回栈。
- **业务接入**：用 `emit:` 派发操作意图，也可以使用 TabooLib Kether。只安装可信来源的界面包；Kether 没有安全沙盒。

例如，在 `plugins/LensUI/screens/welcome.json` 中保存：

```json
{
  "format": "lensui/v1",
  "initial": "home",
  "pages": {
    "home": {
      "id": "root",
      "type": "stack",
      "children": [
        { "id": "greeting", "type": "text", "x": 140, "y": 106, "w": 200, "h": 20, "text": "欢迎，${player}" },
        { "id": "leave", "type": "button", "x": 194, "y": 142, "w": 92, "h": 24, "text": "关闭", "action": "close" }
      ]
    }
  }
}
```

执行 `/lensui reload`，等重载成功后使用 `/lensui open welcome`。需要复用素材或交付给其他服务器时，使用[独立界面包](.agents/skills/lensui-design/references/packs.md)。仓库还提供 [LensUI 设计 Skill](.agents/skills/lensui-design/SKILL.md)、[JSON Schema](.agents/skills/lensui-design/references/screen.schema.json) 和离线预览工具。

## 命令与权限

`/lens` 是 `/lensui` 的别名。根命令和不带界面名的 `open` 只显示帮助。

| 命令 | 用途 | 权限 |
| --- | --- | --- |
| `/lensui open <id>` | 打开指定界面 | `lensui.open`，默认允许 |
| `/lensui close` | 关闭自己的界面 | 游戏内玩家 |
| `/lensui packs` | 列出界面包、版本和屏幕数 | `lensui.reload`，默认 OP |
| `/lensui reload [包名]` | 全量重载或仅重载一个包 | `lensui.reload` |
| `/lensui export <包名>` | 导出已加载的包快照 | `lensui.reload` |
| `/lensui stats` | 查看活动会话和渲染开销 | `lensui.reload` |

## 兼容范围

当前实现针对 **Paper 26.2** 的协议和原版客户端着色器，不支持 Folia。Xerr 和 PlaceholderAPI 均为可选依赖。其他修改核心着色器的资源包需要单独验证。LensUI 不提供 HUD、Toast、地图渲染或游戏内编辑器。

- [部署、Xerr 集成与排错](docs/deployment.md)
- [插件 API、回调和线程约定](docs/api.md)
- [架构与源码导航](docs/architecture.md)
- [构建、验证与 Git 规范](CONTRIBUTING.md)

## 许可

LensUI 原创代码采用 [GNU GPL 第 3 版](LICENSE)（`GPL-3.0-only`）。Fusion Pixel 字体按 [SIL OFL 1.1](src/main/resources/lensui/fonts/pixel-ofl.txt) 分发。其他组件见[第三方声明](THIRD_PARTY.md)。

本项目不是 Minecraft 官方产品，未经 Mojang 或 Microsoft 批准，也不与其关联。
