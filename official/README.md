# 内置界面包

[首页](../README.md) · [安装与更新](../docs/deployment.md#更新界面包) · [插件 API](../docs/api.md)

三个界面包可独立使用，首次启动时安装到 `plugins/LensUI/packs/`。已有同名包不会被覆盖。

## 操作

- **[技能树](skills/manifest.json)**：左键选择节点，按住右键平移，滚轮缩放。右下角可定位、回中和查看全树。初始 4 点，退出后重置。
- **[角色档案](profile/manifest.json)**：打开时读取皮肤、属性、经验、统计和六个装备槽。悬停查看物品信息，不能直接更换装备。
- **[天赋三选一](augments/manifest.json)**：点击卡片选择，也可重抽两次或跳过。演示不会修改属性或装备。

[打开命令](../README.md#快速开始) · 默认按 **F** 或 **Shift** 退出。

## 更新与恢复

替换前备份自定义内容。要恢复默认界面，直接[安装对应的原始 ZIP](../docs/deployment.md#更新界面包)。

`official.<id>: false` 只禁止首次安装。移除已安装的包后，`.installed-<id>` 标记会阻止自动恢复。

## 接入插件

通过 API 打开时，天赋和技能树不注册命令演示回调。实际效果、扣费和保存进度由业务插件处理。

| 界面 | 数据与操作 |
| --- | --- |
| 技能树 | 传入 `graph`、`points`。`inspect` 更新 `focus`、`revision` 和详情，`apply` 校验目标、前置和点数，`dismiss` 清除选择 |
| 角色档案 | 默认读取当前玩家。`gear0` 至 `gear5` 接收 `ItemStack`，顺序为头、胸、腿、脚、主手、副手 |
| 天赋三选一 | 传入 `level`、`offers`、`remaining`、`round`。三项使用不同 ID，`number` 为 1–3。监听 `choose`、`roll`、`skip`，重抽时一并更新选项和轮次 |

<details>
<summary>复制、构建与素材源</summary>

复制为自定义包时，修改包 ID 和动态图片命名空间，移除 `data.preset`。包格式为 `lensui/pack-v1`，字体 `lensui:pixel` 及许可由引擎打包。

- 构建 ZIP：`./gradlew augmentsPack profilePack skillsPack`。
- 重新生成素材：`node design/official/compile.cjs`。需要 `playwright-core` 和 Chromium，可用 `CHROME` 指定路径。此命令会覆盖同名文件，执行后检查[设计源](../design/official)与生成文件的差异。

</details>
