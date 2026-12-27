# LensUI

Minecraft Java 版的交互式界面插件。用文字或参考图让 AI 设计界面，原版客户端加载资源包即可使用，无需安装 Mod。

**0.25.0** · Paper / Spigot / Folia · [安装指南](docs/deployment.md) · [AI 设计指南](docs/ai-skill.md) · [插件 API](docs/api.md)

![技能树实机画面](docs/images/skill-tree.png)

## 快速开始

1. 将 `LensUI-0.25.0.jar` 和 [PacketEvents 2.15.1（Spigot 版）](https://github.com/retrooper/packetevents/releases/tag/v2.15.1) 放入 `plugins/`，启动服务器。
2. 配置[独立资源包](docs/deployment.md#独立部署)或 [Xerr 联合包](docs/deployment.md#使用-xerr)，然后重启服务器。
3. 进入游戏，接受资源包。加载完成后，执行以下任一命令。

| 界面 | 命令 |
| --- | --- |
| 技能树 | `/lensui open skills:main` |
| 角色档案 | `/lensui open profile:main` |
| 天赋三选一 | `/lensui open augments:main` |

默认按 **F** 或 **Shift** 退出。角色档案显示真实数据，技能树和天赋选择仅供演示。[操作说明](official/README.md)

<details>
<summary>天赋三选一实机截图</summary>

![天赋三选一](docs/images/augments.png)

</details>

## 用 AI 制作界面

加载 [LensUI Design](docs/ai-skill.md) 后，直接描述需求：

```text
$lensui-design 做一本新手手册，包含领地保护、常用指令和社区规则。
正文支持滚动和返回。先预览首页和一页正文，确认后再打包。
```

[命令与权限](docs/deployment.md#命令与权限) · [组件规范](.agents/skills/lensui-design/references/components.md) · [源码架构](docs/architecture.md) · [构建与贡献](CONTRIBUTING.md)

[GPL-3.0-only](LICENSE) · [字体许可](src/main/resources/lensui/fonts/pixel-ofl.txt) · [第三方声明](THIRD_PARTY.md)

本项目不是 Minecraft 官方产品，未经 Mojang 或 Microsoft 批准，也不与其关联。
