# 用 AI 制作界面

[首页](../README.md) · [Skill 源码](../.agents/skills/lensui-design/SKILL.md) · [组件规范](../.agents/skills/lensui-design/references/components.md)

AI 只参与设计和打包。运行已有界面无需安装 Skill 或配置模型。

## 加载 Skill

- **在 LensUI 仓库中**：打开项目根目录，直接使用 `$lensui-design`。
- **在其他项目中**：将 `lensui-design.zip` 完整解压到项目的 `.agents/skills/`。可在 LensUI 仓库运行 `./gradlew lensSkill` 生成该文件，输出目录为 `build/libs/`。

## 描述需求

描述页面内容、点击结果和视觉偏好，也可附上参考图。

```text
$lensui-design 参考截图的配色，制作新手手册，入口为 handbook:main。
首页显示玩家名和三个入口：领地保护、常用指令、社区规则。
正文可以滚动，返回时保留阅读位置。
先预览首页和一页正文，确认后交付源文件和 handbook.zip。
```

## 复用现有设计

把已有界面包目录交给 AI，说明要沿用的组件和风格。AI 可以[查找组件库](../.agents/skills/lensui-design/references/library.md)，替换文字、数据和操作区，不必为每个页面重新制作。

## 预览与安装

让 AI 运行 [自动检查](../.agents/skills/lensui-design/references/presentation.md#自动验收)，再查看 HTML 中的各个布局和交互状态。人物、物品、输入和脚本效果以游戏内为准。

确认后，按[界面包安装步骤](deployment.md#更新界面包)加载 `handbook.zip`。保留源文件，便于后续修改。
