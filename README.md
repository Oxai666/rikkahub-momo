> **Fork 声明**：本项目是 [RikkaHub](https://github.com/rikkahub/rikkahub) 的分支，按上游的 **AGPL-3.0** 发布，保留上游版权声明（见 `LICENSE` / `NOTICE`）。
> 上游作者：[rikkahub](https://github.com/rikkahub)。上游的问题请提到上游仓库，本分支不代表上游。

<div align="center">
  <img src="docs/icon.png" width="112" alt="RikkaHub momo" />
  <h1>RikkaHub momo</h1>
  <p><b>你要的聊天手感，加一个真能碰到手机的 Agent 运行时。</b></p>
  <p>Android 8.0+ · arm64-v8a / x86_64 · Kotlin + Jetpack Compose · AGPL-3.0</p>

  <img src="https://img.shields.io/github/v/release/Oxai666/rikkaHub-momo?style=flat-square" />
  <img src="https://img.shields.io/github/downloads/Oxai666/rikkaHub-momo/total?style=flat-square" />
  <img src="https://img.shields.io/badge/Material%203-Expressive-6750A4?style=flat-square" />

  [下载 APK](../../releases) · [完整功能清单](docs/FEATURES.md) · [从源码构建](#从源码构建) · [常见问题](#常见问题) · [问题反馈](../../issues)
</div>

---

## 它是什么

一个 Android LLM 客户端。底座用 RikkaHub 3.4.0 的模块化架构（保留 `ui`、`material3`、`web`、`terminal`、`workspace` 等十四个模块），界面按 [FLIT](https://github.com/54xzh/FLIT) 的思路在 3.4.0 上重写，往内加了浏览器、系统级工具与 Agent 运行时。

同类产品通常只能选一边：工具面板做得足的，聊天区像遥控器；聊天手感好的，碰不到沙盒、Shizuku、root。这个分支两边都要——**23 万行里，一半是 agent，一半是手感。**

## 和上游比，独特在哪

- **内置浏览器 + CDP 调试**：多标签、地址栏、阅读模式提取，自实现 WebSocket 帧编解码后接 Chrome DevTools Protocol，可附着页面做检查与脚本执行
- **请求拦截与 Hook 注入**：命中规则可改写请求、读取响应体，事件走管线落入证据库
- **定时任务**（照 Kelivo 重做，替代原来的自动化工作流）：每天 / 工作日 / 自定义星期 / 一次性，到点往新对话或指定会话发消息并触发生成，AlarmManager 精确闹钟 + 开机/改时间自动重排 + 每任务 20 条运行记录；真正执行时由前台服务跑完整轮生成，长回复不会被广播超时打断
- **Shizuku / root / Termux / 虚拟屏**：四条独立的提权与执行通道，各配偏好页；虚拟屏可在设置里固定选 Shizuku 或 root（选择会记住，AI 工具也按同一后端启动）
- **虚拟屏 H.264 串流**：helper 进程建 VirtualDisplay → MediaCodec 硬件编码 → 管道帧（不监听端口）→ App 硬解；默认 1080×1920@30fps、画质 10–100 可调；缓存 SPS/PPS 与最近 GOP，切大窗、收起再展开不黑屏；预览与悬浮小船可拖动、折叠、角落缩放，✕ 只关窗、⏹ 停屏；AI 工具支持 start / launch / tap / swipe / key / screenshot / status / diagnose / stop，截图走纯 ByteBuffer 解码避开 ImageReader 原生崩溃
- **权限 / 工具页一套亮眼 UI**：渐变状态大卡（**绿=运行/可用、红=未运行/不可用**、琥珀=差一步）+ 状态胶囊 + 数据芯片 + 带打勾的步骤行；Shizuku / root / Termux / 虚拟屏 / 子代理 / 浏览器工具 / 工具授权 / 定时任务都换成这套，深色 / AMOLED / 动态色跟主题走
- **Plan 模式与方案卡**：`<proposed_plan>` 渲染成方案卡——小节 / 等宽编号步骤、**流式生成中就边出边长**、正文可选中复制，底部「执行方案 / 改一下」只把一句话填进输入框；旁边的步骤条一个环一直在转，长按就能复制整张计划。规程对着 Codex 的 `plan.md` 补强（客户端开关语义、`ask_user` 规则、步骤写有序列表才对得上卡片）
- **Goal 与自动续跑**：目标跨会话跟进；一轮正常结束后自动接着推，连续 3 轮没进展就停，总轮数上限可配（默认 40）；提示词按 Codex 补了完成审计 / 受阻审计 / 等待看同一句柄 / 目标原文只当数据
- **子代理**：内置 `explore` / `plan` / `coder` 预设（不可删改、各自绑工作区）+ 自建 profile；`resume` 续接、前台等结果 / 后台跑、前台可「转到后台」且转过去之后不再回执；工具范围只减不增 + 硬黑名单；会话自动归到「子代理」文件夹
- **上下文卡片按真实装配算**：工具定义、工具提示词、工作区提示词（含 AGENTS.md）、技能列表、MCP 工具（带个数）、记忆、模式注入 + 世界书（按实际触发）、Plan 规程分项列；中文按 0.75 token/字估算；用量行压成「步数 · tok/s · 上下文（已缓存）」一行
- **备份整包密码加密**：AES-256-GCM + PBKDF2 20 万轮，导出必设密码、导入要输密码；老的明文备份仍可导入
- **运行恢复**：`AgentRun` 落库，进程被杀后重启接着跑
- **工具护栏**：硬命令拦截、凭据保护、DNS 守卫、token 预算、日志脱敏；工具审批由中央表 + `NO_ALWAYS_ALLOW` 统一判定——表单里的工具不再纸面免审，子代理等 headless 会话永不静默执行逐次确认工具，「永久允许」也不能绕过
- **Root PTY**：`pty_open` 开出真 PTY，`vi`、`top` 能跑，多个会话分标签，随时可以接管；`pty_write` 与 Termux 会话输入每次都需确认
- **纯净模式**：只注册记忆、网络搜索、网页抓取，别的工具不进请求
- **双层胶囊输入栏**（上游是单层圆角容器）：外层 35dp 装工具键、内层 28dp 装输入区、8dp 抬升、按压 0.85 回弹、加号 45° 旋转、空态把发送键换成模型 logo
- **代码块收起只留标题栏**（上游是 10 行截断）：不截断也不留半行，展开就是全文
- **设置页分区卡片**（上游是分隔线列表）：标题 + 一行副标题 + 右侧取值

## 界面

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/chat.png" width="185" alt="聊天页：思考卡片、token 明细行、消息工具栏" /></td>
    <td align="center"><img src="docs/screenshots/input.png" width="185" alt="输入栏折叠面板：拍摄/图片/表情/文件四宫格，计划模式与目标" /></td>
    <td align="center"><img src="docs/screenshots/input-list.png" width="185" alt="同一面板下半部：网络搜索、工作区、MCP 服务器、扩展管理、压缩历史" /></td>
    <td align="center"><img src="docs/screenshots/settings.png" width="185" alt="设置页：分区卡片、右侧取值、通知卡" /></td>
    <td align="center"><img src="docs/screenshots/provider.png" width="185" alt="提供商详情：密钥池、Base URL、余额、胶囊保存条" /></td>
  </tr>
  <tr>
    <td align="center">思考卡片 + token 明细行<br/><code>961 tokens · 640 cached · 67 输出 · 146 tok/s</code></td>
    <td align="center">一个加号展开<br/>拍摄 / 图片 / 表情 / 文件</td>
    <td align="center">同一面板往下<br/>网络搜索 · 工作区 · MCP · 扩展 · 压缩历史</td>
    <td align="center">分区卡片流<br/>不用分隔线列表</td>
    <td align="center">密钥池 · 余额 · 胶囊保存条<br/>底部胶囊导航</td>
  </tr>
</table>

## 特性

### 浏览器，不只是打开网页

- **多标签 + 地址栏 + 搜索引擎**：站内切换、前进后退、缓存清理都在 App 内完成
- **CDP 附着**：自实现 WebSocket 帧编解码，接 Chrome DevTools Protocol 做检查与脚本执行
- **请求拦截与 Hook 注入**：命中规则可改请求、读响应体，事件走管线落进证据库
- **阅读模式与截图流式回传**：正文提取后喂回对话，页面截图按帧回传
- 分表层 / 协议层 / 注入层，浏览器工具按开关逐项注册

### 真能动手的工具链

- **Shizuku**：以 shell 身份执行系统命令，含状态查询与用户服务
- **root**：`RootShell` 直接跑 su，配独立偏好页
- **Termux 会话**：持久会话执行，支持长任务与输出流；会话输入同样要审批
- **虚拟屏**：Shizuku / root 双后端可选，H.264 硬件编解码 1080p30，可缩放悬浮小船 + 预览页，实时触摸注入（`IInputManager` binder）与 AI 截图 / 点按 / 滑动 / 按键 / 投送应用
- **文件与网页**：文件管理、网页抓取、正文提取、历史记录搜索
- 工具从上游约 30 个扩展到六十余个本地工具（含 `workspace_list_files` 这种按 Rootfs 绝对路径走挂载映射的只读列目录），外加一整组按开关启用的浏览器 / CDP 工具

### Agent 运行时

- **Plan 模式**：`ProposedPlanParser` 解析模型给出的计划，`PlanStepsBar` 在对话里逐步打勾，可切换协作模式
- **Goal**：目标与模板持久化，跨会话跟进
- **子代理**：`SubAgentEngine` 派发并行任务，结果回收进主线
- **运行恢复**：`AgentRun` 落库，进程被杀后重启接着跑
- **上下文压缩**：超限自动归档，历史可回溯
- 数据库 v38，含 34→35、35→36 手写迁移与 36→37、37→38 自动迁移（37→38 删掉工作流的表、建定时任务表）

### 开了侧门，就配好闸门

- **硬命令拦截**（`HardlineCommandGuard`）、**文件凭据保护**（`FileCredentialGuard`）
- **DNS 守卫**（`GuardedDns`）、**token 预算**（`TokenBudgetTracker`）、**工具运行时限额**
- **敏感内容检测**、**日志脱敏**（`LogRedactor` + 已知密钥前缀表）
- **工具审批白名单**：一次授权可复用于同类调用

## 与上游的差异

| 维度 | RikkaHub 3.4.0 | 本分支 |
|---|---|---|
| 输入栏 | 单层圆角容器 | 双层胶囊 + 抬升 + 按压动效 |
| 包名 | `me.rerere.rikkahub` | `me.rikkahub.momo`（可共存） |
| 浏览器 | 外链 / WebView 页 | 内置多标签 + CDP 调试 + Hook |
| 本地能力 | 工作区沙盒 | 追加 Shizuku / root / Termux / PTY / 虚拟屏（H.264 串流 + 悬浮小船） |
| Agent | 单轮工具调用 | Plan 方案卡（流式）/ Goal 自动续跑 / 子代理预设 + resume / 运行恢复 |
| 数据库 | v36 | v38（带迁移） |

## 下载

**本仓库不再发布 GitHub Release**（Releases 页面不提供 APK）：正式签名包走 Actions → *Signed release (artifact only)* 手动触发（artifact `momo-release-signed-<sha>`，不建 Release），或者从下面的源码构建。

- 包名 `me.rikkahub.momo`（debug 构建后缀 `.debug`），与官方 RikkaHub（`me.rerere.rikkahub`）不同，**可以共存**
- 架构：`arm64-v8a`、`x86_64`
- 最低系统：Android 8.0（API 26）
- 目标 SDK：37
- 默认分支**不含主题商店**（只保留在 `feat/theme-store` 分支，不再维护）

## 从源码构建

```bash
# 需要 JDK 21、Android SDK 37、Node 22 + pnpm
cd web-ui && pnpm install --frozen-lockfile && cd ..
./gradlew assembleGithubDebug
```

## 常见问题

**模型列表是空的？** 先在「提供商」里配好 Base URL 与密钥，再回「默认模型和提示词」选一次；模型清单随提供商刷新，不会自己出现。

**MCP 服务器不显示？** 检查是否已保存并启用，STDIO 类型的服务需要工作区已绑定；配置错误会在扩展管理里标红。

**提权工具报权限错误？** Shizuku 需要先在系统里启动服务并授权；root 通道需要 `su` 可用；Termux 会话依赖 Termux 本体安装。三者任一未就绪时，工具调用会被拦截而不是静默失败。

**虚拟屏起不来 / 黑屏？** 去「设置 → 虚拟屏」确认启动方式选的是 Shizuku 还是 Root（对应服务需已就绪，AI 会用同一个选择）；默认 1080×1920@30fps，画质与分辨率可调。

**装了没反应 / 打不开？** 确认装的是对应 ABI 的包（手机选 `arm64-v8a`）；包名是 `me.rikkahub.momo`，和官方版（`me.rerere.rikkahub`）可以共存。

## 安全与免责

root、Shizuku、Termux、虚拟屏都能改动系统状态。所有这类调用都要过审批卡片与上述闸门：逐次确认工具（`NO_ALWAYS_ALLOW`）不能靠永久允许或子代理静默放行，headless 会话也不会替你按下同意，但**最终授权由你决定**：不理解的命令不要放行。本仓库是个人向衍生版本，不代表上游。

## Built With

Kotlin · Jetpack Compose · Material 3 Expressive · Room · Paging · Media3 · Navigation 3 · HugeIcons Compose · haze（毛玻璃）· Apache SSHD（SFTP）· bettertext（Markdown 与代码高亮）

## 致谢

- [RikkaHub](https://github.com/rikkahub/rikkahub) — 架构与上游功能（AGPL-3.0）
- [FLIT](https://github.com/54xzh/FLIT)、[LastChat](https://github.com/Cocolalilal/LastChat) — 界面语言与思路来源
- [Kelivo](https://github.com/Chevey339/kelivo) — 定时任务设计与调度参考（周期/自定义星期/一次性、运行记录与编辑页按它的思路重做）
- [Maple_Code](https://github.com/FengQiuFQ/Maple_Code) — 虚拟屏参考（Shizuku/root 提权建 VirtualDisplay、悬浮窗与触摸注入、截图与权限探测思路）
- material-color-utilities 移植、HugeIcons Compose

## 许可证

AGPL-3.0。保留上游版权声明，修改与分发须同样以 AGPL-3.0 开源。
