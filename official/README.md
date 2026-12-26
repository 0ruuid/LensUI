# LensUI 官方包

天赋、档案 1.1.0 和技能树 1.2.0 需要 LensUI 0.15.1 或更高版本。都使用屏幕级 `"font":"lensui:pixel"`。字体及 SIL OFL 1.1 许可由引擎按需加入客户端资源包，三套界面无需互相依赖。升级已有安装时需同时更新插件、三个官方 ZIP 及客户端资源包；自定义修改请先备份。

| 入口 | 默认命令行为 | 给业务插件的接口 |
| --- | --- | --- |
| `/lensui open augments:main` | 三张强化卡、两次重抽、跳过。数字是选项编号，鼠标点击；不会替换装备或添加属性。 | 传 `level`、`offers`（三个不同 ID，`number` 为 1–3）、`remaining`、`round`，监听 `choose` 的 `itemId`、`roll`、`skip`。换牌原子更新本轮数据和轮次。 |
| `/lensui open profile:main` | 当前玩家真实皮肤、等级、经验、生命、饥饿、护甲、统计和六个只读装备槽。打开时取一次快照；不显示模式或世界。 | `LensUI.open` 同样填充当前玩家数据，可覆盖绑定。装备按头、胸、腿、脚、主手、副手排序；`gear0` 至 `gear5` 接收 Bukkit ItemStack，悬停使用物品提示。 |
| `/lensui open skills:main` | 营火出发，61 节点。左下提示按默认键位显示，F 或 Shift 均可退出。全屏画布，按住右键平移（两端均为 1.21.2 及以上时也可用空格），松开即停，左键选择，滚轮缩放，右下缩略图定位。点击分段刻度设置倍率；点击倍率回到 1:1，营火回中，四角图标显示全树。初始 4 个可用点，能定位前置、学习和退还叶子节点；退出重置。 | 传 `graph`、`points`。监听 `inspect` 的 `itemId`，设置 `focus`、`revision`、详情字段；监听 `apply` 重新核验当前目标、前置、余额，`dismiss` 清空焦点。业务自行管理持久化和效果。 |

每个子目录都是独立的 `lensui/pack-v1`。JAR 内的 `official/<id>.zip` 在启用时首次释放到 `plugins/LensUI/packs/`；`official.<id>: false` 可禁止首次释放。已有同名目录或 ZIP 不覆盖，启动后用 `.installed-<id>` 记录处理过的包。之后删除包或升级插件不会重新安装；要恢复出厂版，停服备份并移走对应包和标记，启用首次释放后启动，或直接安装发行 ZIP。目录和同名 ZIP 不可并存。改素材后重载并重新发布生成的资源包。

命令演示按屏幕 ID 及 `data.preset` 两者匹配。复制为自己的业务包时改命名空间和动态图片 ID，移除 preset。通过 API 打开天赋或技能树时不会注册演示回调，使用 `LensOptions.on` 或事件监听器之一接管，勿重复执行。发放、消耗、去重和持久化均由可信业务服务端完成。官方包不注入永久玩法，也不会监听升级自动打开界面。

构建：`./gradlew augmentsPack profilePack skillsPack`；只需已入库 JSON 和 PNG。设计源位于 [design/official](../design/official)，运行 `node design/official/compile.cjs` 可从这些源重新生成包（需 playwright-core 与 Chromium；通过 CHROME 指定可执行文件）。该命令会覆盖生成的同名文件；修改源后检查差异及废弃素材。浏览器预览的背景、人物占位、快捷键和测试录屏不随包分发。游戏内使用 LensUI 的舞台和真实玩家模型。
