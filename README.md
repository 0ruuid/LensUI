# LensUI

**用自然语言设计 Minecraft 界面，让原版客户端直接使用。**

告诉 AI 玩家要做什么、界面要长什么样，或者直接给一张参考图。**[LensUI Design · AI Skill](docs/ai-skill.md)** 指导 AI 制作布局和素材、检查交互并打包。你看预览、提修改意见，确认后再安装，通常不需要打开配置文件。

LensUI 在服务端运行界面，玩家无需安装 Mod。AI 只参与制作，不需要在游戏服务器上配置模型或 API 密钥。

**0.21.0** · Minecraft Java **1.20.1–1.21.11、26.1.x、26.2、26.3、26.4** · Java **21 / 25** · [GPL-3.0-only](LICENSE)

[用 AI 制作界面](docs/ai-skill.md) · [安装与配置](docs/deployment.md) · [界面包](official/README.md) · [插件 API](docs/api.md) · [组件规范](.agents/skills/lensui-design/references/components.md) · [构建与贡献](CONTRIBUTING.md)

![LensUI 技能树实机画面：以营火为中心的四条路线，左下为操作提示，右下为缩略图与缩放工具](docs/images/skill-tree.png)

**业务插件开发者**：使用 [独立 API](docs/api.md#依赖) 接入事件、会话任务与增量数据。大型列表可使用 [按需分页](docs/api.md#按需分页)，由查询服务提供当前窗口，而不是把全表交给玩家会话。交易所是[测试样例](.agents/skills/lensui-design/assets/auction.json)，不随插件安装。

## 用 AI 制作第一个界面

**1. 加载 Skill。** 在本仓库中直接使用 [`$lensui-design`](.agents/skills/lensui-design/SKILL.md)。在自己的项目中，将 `lensui-design.zip` 解压到项目的 `.agents/skills/` 下。[获取与安装说明](docs/ai-skill.md)

**2. 把需求发给 AI。** 例如：

```text
$lensui-design 给我的生存服做一本新手手册。
首页显示玩家名，下面有「领地保护」「常用指令」「社区规则」三个入口。
点进去看正文，能返回首页，也能直接关闭。文字太长时允许滚动。
用深色石板和暖黄色像素图标，不要大背景。先给我看首页和一页正文。
确认后再交付 handbook.zip，入口用 handbook:main。先不要改服务器。
```

**3. 看预览，继续修改。** 直接说「正文再高一些，关闭按钮缩小一点，保留点击范围」即可。让 AI 保留原有交互，重新检查再交付。

**4. 安装确认过的成品。** 例如，将 `handbook.zip` 放进 `plugins/LensUI/packs/`，执行 `/lensui reload handbook`。如资源包发生变化，先更新客户端资源，再执行 `/lensui open handbook:main`。实际命令以 AI 交付的界面 ID 为准。

> `lensui-design.zip` 给 AI 使用，`handbook.zip` 是本例生成的服务端界面包，玩家只需要服务器分发的资源包。新手手册不是第四个内置界面。

## 安装插件并体验官方界面

> **升级到 0.21.0**：Paper、Spigot、Folia 均需在服务端安装 [PacketEvents 2.15.1](https://github.com/retrooper/packetevents/releases/tag/v2.15.1) 的 Spigot 版。只装一份，玩家无需安装。1.20.1–1.21.1 服务端仍仅支持资源包模式。

1. [从源码构建](CONTRIBUTING.md#构建)，把 `build/libs/LensUI-0.21.0.jar` 放入服务端的 `plugins/`。首次启动需允许 TabooLib 获取运行依赖。
2. 启动服务器，等控制台显示 `LensUI ready`。插件会安装三个独立界面包，并生成统一资源包 `plugins/LensUI/LensUI.zip`。升级旧版本时需替换下载地址与 SHA-1。
3. 按[资源包部署指南](docs/deployment.md)分发生成的 ZIP。三个官方界面都要求客户端成功应用资源包。已使用 Xerr 的服务器应分发联合包。
4. 第一人称站稳，关闭其他容器，执行 `/lensui open skills:main`。按住右键平移（两端均为 1.21.2 及以上时也可用空格），滚轮缩放，左键查看节点。按默认键位 F 或 Shift 退出。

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

## 界面能力

- **布局与交互**：Stack、Flex、Grid、锚点、裁剪、独立横纵滚动区、虚拟列表与可缩放画布。支持输入框、滑块、复选框、物品提示、关键帧和页面过渡。
- **资源与数据**：支持 PNG、九宫格、TTF、Bukkit `ItemStack` 和玩家皮肤。支持按会话更新数据、异步加载、失败重试与返回栈。
- **业务接入**：用 `emit:` 派发操作意图，也可以使用 TabooLib Kether。只安装可信来源的界面包；Kether 没有安全沙盒。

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

一个插件 JAR、一份资源包。支持原版客户端同版本连接，也支持在 Paper 上使用 [ViaVersion / ViaBackwards](docs/deployment.md#跨版本连接) 跨协议连接。Spigot、Folia 的验收范围见[部署说明](docs/deployment.md#版本与资源包)。Xerr 和 PlaceholderAPI 均为可选依赖。其他修改核心着色器的资源包需要单独验证。LensUI 不提供 HUD、Toast。

- [部署、Xerr 集成与排错](docs/deployment.md)
- [AI Skill 使用指南与提示词示例](docs/ai-skill.md)
- [手写界面、插件 API 与回调](docs/api.md)
- [架构与源码导航](docs/architecture.md)
- [构建、验证与 Git 规范](CONTRIBUTING.md)

## 许可

LensUI 原创代码采用 [GNU GPL 第 3 版](LICENSE)（`GPL-3.0-only`）。Fusion Pixel 字体按 [SIL OFL 1.1](src/main/resources/lensui/fonts/pixel-ofl.txt) 分发。其他组件见[第三方声明](THIRD_PARTY.md)。

本项目不是 Minecraft 官方产品，未经 Mojang 或 Microsoft 批准，也不与其关联。
