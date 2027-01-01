# 安装与部署

[首页](../README.md) · [更新界面包](#更新界面包) · [命令与权限](#命令与权限) · [常见问题](#常见问题)

## 版本与资源包

| Minecraft 版本 | 服务端 Java |
| --- | --- |
| 1.20.1–1.21.11 | 21 |
| 26.1、26.1.1、26.1.2、26.2、26.3、26.4 | 25 |

以上为 Paper 的支持范围。Spigot 和 Folia 已在 1.21.11 验证。三个内置界面均需资源包。

## 安装插件

将 `LensUI-0.27.0.jar`（[构建方法](../CONTRIBUTING.md#构建)）和 [PacketEvents 2.15.1（Spigot 版）](https://github.com/retrooper/packetevents/releases/tag/v2.15.1) 放入 `plugins/`，启动服务器。控制台显示 `LensUI ready` 后，按以下方式之一分发资源包。

### 独立部署

上传 `plugins/LensUI/LensUI.zip`，获取无需登录的 HTTPS 下载直链。在 `server.properties` 中填写：

```properties
resource-pack=https://example.org/packs/LensUI.zip
resource-pack-id=de5a0201-fb0e-4237-9c8f-7186dc169f31
resource-pack-sha1=<实际 ZIP 的 SHA-1>
```

替换示例地址和 SHA-1。SHA-1 见资源包生成日志。若修改过 [`pack-id`](../src/main/resources/config.yml)，请同步修改 `resource-pack-id`。

### 使用 Xerr

执行 `/xerr pack`，**只分发生成的联合包**。启用 Xerr 登录推送时，清除 `server.properties` 中重复的资源包地址。若由服务器推送，则关闭 Xerr 登录推送，按上例填写联合包的地址和 SHA-1。

## 打开界面

重启服务器，进入游戏并接受资源包。加载完成后执行 `/lensui open skills:main`。[其他命令](../README.md#快速开始)

## 更新界面包

以 `handbook.zip` 为例：

1. 备份旧包，将新包放入 `plugins/LensUI/packs/`。同名目录和 ZIP 不能并存。
2. 执行 `/lensui reload handbook`。如果素材有变化，重新分发资源包并更新 SHA-1。
3. 客户端加载完成后，执行 `/lensui open handbook:main`。

仅安装来源可信的界面包。包内的 Kether 脚本会在服务端执行。

## 命令与权限

`/lens` 是 `/lensui` 的别名。输入 `/lensui` 查看帮助。

| 命令 | 功能 | 权限 |
| --- | --- | --- |
| `/lensui open <id>` | 打开界面 | `lensui.open`，默认允许 |
| `/lensui close` | 关闭当前界面 | 仅游戏内 |
| `/lensui packs` | 查看界面包和版本 | `lensui.reload` |
| `/lensui reload [包名]` | 重载全部或指定包 | `lensui.reload` |
| `/lensui export <包名>` | 导出到 `exports/` | `lensui.reload` |
| `/lensui stats` | 查看会话和渲染统计 | `lensui.reload` |

`lensui.reload` 默认授予 OP。其他设置见 [config.yml](../src/main/resources/config.yml)。

## 常见问题

| 现象 | 处理方法 |
| --- | --- |
| 已接受资源包，仍提示需要加载 | 核对下载地址、资源包 ID 和 SHA-1。不要把界面包或构建目录中的基础 ZIP 发给客户端 |
| 无法打开界面 | 关闭容器，清空鼠标上的物品，退出骑乘、潜行和旁观状态，站稳后重试 |
| 升级后仍显示旧界面 | 更新插件不会覆盖已安装的界面包。请[替换对应的 ZIP](../official/README.md#更新与恢复) |
| 如何取消输入或退出 | 编辑时按 Esc 取消输入；非编辑时默认按 F 或 Shift 退出界面 |
