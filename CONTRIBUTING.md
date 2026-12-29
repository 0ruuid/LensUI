# 参与 LensUI

[项目首页](README.md) · [架构](docs/architecture.md) · [实机检查](.agents/skills/lensui-design/references/acceptance.md)

## 构建

- **JDK 21**：运行仓库内的 Gradle Wrapper 和 Kotlin 编译工具链。完整构建还需 JDK 25 编译独立 API 的 Java 消费者测试，目标仍为 Java 21。
- **Paper 26.2**：统一编译基线，不是唯一运行版本。[运行版本和 Java 要求](docs/deployment.md#版本与资源包)。默认从 Maven 下载固定版本的 Paper API，无需启动服务器。
- 可选：用 `uv` 运行 Python 验证脚本。修改官方素材时才需要 Node.js、Playwright Core 和 Chromium。

```sh
./gradlew clean build
```

可选：设置 `PAPER_HOME` 或 `-PpaperHome=/path/to/paper-26.2`，使用本地的 `versions/26.2/paper-26.2.jar` 和 `libraries/`。Windows 使用 `gradlew.bat`。主插件和资源输出位于 `build/libs/`，独立 API 输出位于 `api/build/libs/`：

| 文件 | 用途 |
| --- | --- |
| `lensui-api-<version>.jar` | 业务插件 compileOnly 契约；不可放入服务端 plugins |
| `LensUI-<version>.jar` | 和 PacketEvents 2.15.1 一起放进服务端的 `plugins/`，已嵌入三份官方包 |
| `augments.zip`、`profile.zip`、`skills.zip` | 单独安装、替换或恢复官方包 |
| `lensui-design.zip` | 设计 Skill、Schema、校验脚本和官方包源码 |
| `LensUI-26.2.zip` | 基础着色器构建产物；不替代服务器生成的完整资源包 |

## 单独构建设计 Skill

只需要 AI 制作工具时，在仓库根目录执行 `./gradlew lensSkill`。此任务不编译插件，不需要 `PAPER_HOME`。生成的 `build/libs/lensui-design.zip` 包含 Skill 指令、校验和打包工具、Schema 与三份官方参考包。[使用指南](docs/ai-skill.md)

## 验证

`build` 包含单元测试和 `verifyLensDistribution`。修改界面时还要检查实际包，包括可能被条件隐藏的状态。

```sh
./gradlew test verifyLensDistribution
uv run src/test/python/skill-check.py
uv run src/test/python/pack-skill-check.py
uv run .agents/skills/lensui-design/scripts/check.py build/libs/skills.zip --pack --preview --strict
```

没有 Python 时可以直接运行 `./gradlew validateLensUiPack previewLensUiPack -PuiPack=official/skills -Pstrict=true`。跨包引用追加 `-PuiPackDependencies=/path/to/packs`。散装界面使用 `previewLensUi -Pscreen=/path/to/screen.json -Part=/path/to/art`。

HTML 报告位于 `build/previews/`，只模拟静态布局。涉及输入、相机、实体和着色器时，注明实际验证的客户端版本、GUI 缩放、资源包分发方式以及未测试的情况。请勿在真实玩家数据上测试扣款、发货或删除。

<details>
<summary>可选：跨仓库 Shader 扩展契约测试</summary>

先在 LensUI 执行 `./gradlew test`，再将导出的场景样本传给独立的 Xerr 仓库：

```sh
export XERR_SCENE_FIXTURES="$PWD/build/verification/scene"
cd /path/to/Xerr
./gradlew :project:module-core:test --tests '*ShaderExtensionsTest'
```

Xerr 在 TAB 背景开关的两种状态下，对各版本分别调用真实的注册、模板加工与组合逻辑。输出位于 Xerr 的 `project/module-core/build/verification/joint/`。两边都不依赖对方的源码路径。此步骤不启动客户端，也不代表游戏已经加载生成的 GLSL。

</details>

<details>
<summary>可选：macOS 离屏着色器回归</summary>

```sh
mkdir -p build
c++ -std=c++17 src/test/opengl/camera-transition.cpp -framework OpenGL -o build/camera-test
c++ -std=c++17 src/test/opengl/cursor.cpp -framework OpenGL -o build/cursor-test
build/camera-test
build/cursor-test
```

</details>

## 渲染基准

执行 `./gradlew :test --tests '*RenderBenchmarkTest' --rerun-tasks`，查看 `build/verification/render/benchmark.txt`。基准使用 80 个标签，预热 100 帧、采样 500 帧，逐帧对照完整布局。CI 只断言渲染一致性和重复计算次数，不把机器负载敏感的耗时作为门槛。

## 持续集成和发布

向 `dev`、`main` 推送或提交 PR 时，GitHub Actions 检查 Schema、执行测试并打包插件、API 和设计 Skill。普通构建不发布版本。

发布时，先确认 `main` 的检查通过，且 `src/main/resources/lens-version.txt` 与新版本一致。只推送该提交的 `v主.次.修订` 标签。工作流校验标签及提交归属后创建 GitHub Release，不覆盖旧版本。

## 分支与提交

从最新的 `dev` 创建短期分支，如 `feat/canvas-zoom`、`fix/input-focus` 或 `docs/deployment`。不要把无关格式化、二进制更新和行为变更混进同一提交。公共分支不要强制推送。

使用 Conventional Commits 风格：`type(scope): summary`。范围可省略，标题描述实际变化，中英文均可。破坏性变更用 `!` 标记，并在正文写出迁移步骤。

```text
feat(canvas): 支持点击缩放刻度
fix(input): keep the caret aligned after a page change
docs: 补充资源包部署步骤
```

类型：`feat`、`fix`、`docs`、`refactor`、`perf`、`test`、`build`、`ci`、`style`、`chore`、`revert`。可选范围示例：`api`、`core`、`runtime`、`pack`、`canvas`、`skill`。如需本地检查，先阅读 [commit-msg](.githooks/commit-msg)，确认没有其他 hooks 路径需要保留，再在本仓库运行：

```sh
git config --local core.hooksPath .githooks
```

提交前检查 `git diff --cached --check` 和作者邮箱。PR 请说明变更原因、复现方式、验证结果、兼容性和资源包更新要求；截图应隐藏聊天、真实账号和服务器地址。提交的资源必须具有明确的再分发许可，见[第三方声明](THIRD_PARTY.md)。
