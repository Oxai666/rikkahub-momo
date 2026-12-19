# RikkaHub MoMo 功能总览

> 标注说明：`[原生]` = 继承自上游 RikkaHub 3.3.4 基线；`[上游]` = 已同步的上游 3.4.0 更新；`[新增]` = 相对上游增加或改写的部分。
> 版本 3.4.0 · 1,154 个 Kotlin 文件 · 232,660 行 · 14 个 Gradle 模块
> 分支 `feat/flit-ui`，代码 HEAD `01d42275`；UI 已换成 Material 3 Expressive + FLIT 风格。

---

## 一、对话与模型

| 功能 | 来源 | 说明 |
|---|---|---|
| 多提供商 | `[原生]`/`[上游]` | OpenAI / Claude / Gemini / DeepSeek / Grok / OpenRouter 等，支持自定义兼容端点；新增内置 Sean AI、小力孩文游AI、钠API，MIMO 增加默认余额查询；保留 AiHubMix、随想AI网关（官方 3.4.0 已移除，本仓库按需求保留） |
| 多模型切换 | `[原生]` | 每个助手可绑定独立模型，会话可覆盖 |
| 搜索服务商 | `[原生]`/`[上游]` | Tavily / Exa / Bocha / Jina / Serper / DeepSeek / Grok / Metaso / Ollama / Bing / Zhipu / Doubao 等；**Kimi** 为上游 master 同步 |
| 推理档位 | `[原生]` | Off / Auto / Low / Medium / High / XHigh / Max |
| 流式输出 | `[原生]` | SSE 增量渲染，Markdown 实时解析 |
| 消息分支 | `[原生]` | 同一节点多个回复可左右切换 |
| 重新生成 | `[原生]` | 按消息重跑，保留旧回复作为分支 |
| 编辑消息 | `[原生]` | 编辑后从此处分叉 |
| 输入草稿 | `[原生]` | 按会话持久化，进程被杀后恢复 |
| 发送后滚动 | `[原生]` | 置顶我的消息 / 跟随回复 |
| **续写** | `[新增]` | 被打断的回合可让模型接着上一条回复往下写 |
| 上下文压缩 | `[原生]` | 手动 + 自动，压缩成检查点摘要 |
| **压缩存档** | `[新增]` | 压缩前把原文按 Markdown 落盘，增量保存 |
| **历史检索** | `[新增]` | `history_search` 工具回查压缩前的内容 |

---

## 二、助手与人格

| 功能 | 来源 |
|---|---|
| 多助手、独立头像 / 名称 / 系统提示 / 模型 | `[原生]` |
| 助手标签、复制、导入导出 | `[原生]` |
| 快捷消息、提示词注入、世界书 | `[原生]` |
| **子智能体**（命名 profile，`subagent_dispatch` 派发） | `[新增]` |
| **目标**（跨轮推进，记录 token 消耗） | `[新增]` |
| **计划**（单轮步骤表，顶部步骤条） | `[新增]` |
| **协作模式**（default / plan，plan 模式裁掉写类工具） | `[新增]` |
| **密钥池**（一个提供商挂多把 key，粘住 / 轮询 / 随机；每把 key 可勾选启用，只在勾选的里路由） | `[新增]` |
| **纯净模式**（助手 → 提示词页开关，只注册记忆 / 网络搜索 / 网页抓取工具） | `[新增]` |

---

## 三、输入与附件

| 功能 | 来源 |
|---|---|
| 文本、图片、视频、音频、文档、草图 | `[原生]` |
| **任意文件**（zip / apk / so / log 都能选） | `[新增]` |
| **沙箱导入**（二进制附件复制进 `/workspace/upload/`） | `[新增]` |
| **隐藏提示**（附件路径说明不进 UI，只给模型） | `[新增]` |
| 语音输入、语音模式 | `[原生]` |
| **网络搜索入口**（加号面板里的「网络搜索」行，不再放输入栏） | `[新增]` |
| **自动批准盾牌**（输入栏折叠态的盾，灰=关 红=开） | `[新增]` |

---

## 四、工具系统

上游原生约 30 个：

```
search_web · scrape_web · get_time_info · eval_javascript · clipboard_tool
text_to_speech · ask_user · get_screen_time · calendar_query · calendar_create
chart_display · app_launcher · screenshot · tap · swipe · scroll · find_node
read_window_tree · notification_* · contacts_* · sms_* · call_log
volume / brightness / wifi / battery / location / sensor …
memory_tool · conversation_search · recent_chats · use_skill
workspace_read_file / write_file / edit_file / shell / shell_output / shell_kill
mcp__<server>__<tool>
```

本仓库新增：

| 工具组 | 数量 | 来源 |
|---|---|---|
| `subagent_*` | 4 | `[新增]` |
| `history_search` | 1 | `[新增]` |
| `web_fetch` / `web_extract` | 2 | `[新增]` |
| `skill_list` / `_create` / `_update` / `_delete` | 4 | `[新增]` |
| `get_goal` / `create_goal` / `update_goal` / `update_plan` | 4 | `[新增]` |
| `virtual_screen` | 1 | `[新增]` |
| `browser_*` | 34 | `[新增]` |
| `root_shell` | 1 | `[新增]` |
| `shizuku_exec` + 应用管理 | 9 | `[新增]` |
| `termux_run_command` + tmux 会话 | 6 | `[新增]` |
| `file_*`（设备文件管理） | 9 | `[新增]` |
| `pty_open` / `pty_write` / `pty_read` / `pty_close` | 4 | `[新增]` |
| `workflow_create` / `list` / `get` / `update` / `delete` / `set_enabled` / `run` | 7 | `[新增]` |
| `conversation_send_message` | 1 | `[新增]` |
| `post_notification` | 1 | `[新增]` |

合计新增 88 个工具。

> 纯净模式开启时，除 `memory_*`、`search_web`、`scrape_web`、`web_fetch`、`web_extract` 外，其余工具（计划 / 目标 / 技能 / MCP / 本地工具 / 工作区 / 子代理等）都不会注册进请求。

---

## 五、工具授权与审批

| 能力 | 说明 |
|---|---|
| 自动批准（YOLO） | 设置 → 自动化 → 工具授权，红色开关 + 确认弹窗 |
| 永久允许 | 审批栏盾牌按钮写进 DataStore 名单，可逐条撤销或全部撤销 |
| 输入框快捷开关 | 折叠态搜索位已换成盾牌图标，灰=关 红=开；搜索入口移到加号面板 |
| 需审批的工具 | 工作区写 / 编辑 / shell、root、shizuku、termux、虚拟屏幕、phone_use、设备文件写、浏览器写、技能增删改、子代理派发、MCP 全部 |
| HARDLINE | `rm -rf /`、`mkfs`、`dd` 到块设备、`shutdown`、fork 炸弹、编码载荷管道 —— YOLO 也拦；装配工具表时统一包一层（`ChatToolFactory.guardHardline`），`workspace_shell` / `root_shell` / `termux_run_command` / `pty_write` / `shizuku_exec` / termux 会话 / 工作流动作走同一道闸门 |
| 子代理派发 | 审批副标题直接显示这次给的工具白名单；传 `["*"]` 会写明「继承父助手全部工具（含 root_shell / phone_use / workspace_shell 等）」 |
| Root PTY | `pty_open` 打开时审批一次；会话内输入不逐条审批；单次 `pty_write` 仍有 2 KB 上限和 hardline 拦截；`pty_open` / `pty_write` / `pty_close` 写入本地审计日志 |
| 工作流 | `workflow_*` 创建/修改需要审批；工作流动作在无人值守下只认 YOLO 或持久 Always Allow；`pty_*`、`root_shell`、`shizuku_exec`、`workspace_shell` 不能作为工作流动作 |

---

## 六、内嵌浏览器

| 能力 |
|---|
| 标签页、地址栏、前进后退、刷新 |
| 34 个 `browser_*` 工具：打开 / 点击 / 输入 / 滚动 / 提交 / 选择 / 按键 / 截图 / 取正文 |
| 页面快照、网络抓包与 mock、证据库 |
| CDP 调试（附加、断点、单步） |
| 无界面模式（子智能体用） |
| 小窗：头像、红色停止键、续写、折叠、位置记忆、工具审批 |

---

## 七、技能系统

| 能力 | 来源 |
|---|---|
| `SKILL.md` 目录式技能 | `[原生]` |
| 技能开关（按助手）、`use_skill`、从文件 / GitHub 导入 | `[原生]` |
| **分类体系**（10 个分类，折叠展示） | `[新增]` |
| **中文名 / 分类编辑** | `[新增]` |
| **详情页信息卡片**（可改名称分类、加删附属文件） | `[新增]` |
| **AI 写技能**（四个工具） | `[新增]` |
| **技能解压保护**（解压失败自动重试；列表读空时不清空助手的启用名单） | `[新增]` |
| **技能查看器隔离**（`skill_list` 只返回当前助手已勾选技能；未勾选技能不会出现在系统提示，也不能被 `use_skill` / `skill_update` / `skill_delete` 操作） | `[新增]` |
| **工作区技能隔离**（工作区工具审批里的「禁止工作区查看技能」可阻止 `workspace_*` 访问 `/skills` 和 `/builtin_skills`，支持 `..` 路径归一化拦截） | `[新增]` |

**内置技能已清空** —— 全部走用户自建。

---

## 八、工作区（Linux 沙箱）

| 能力 | 来源 |
|---|---|
| PRoot Rootfs、文件区 `/workspace`、Shell、终端、SSH 工作区 | `[原生]` |
| **附件挂载** `/upload` | `[新增]` |
| **后台命令不限并发** · 不再限制每个会话同时运行 5 个后台命令；输出仍写日志文件而非堆内存 | `[新增]` |
| **Rootfs 预置镜像**（Ubuntu 26.04.1 / 24.04.5，按 ABI 选） | `[新增]` |
| **从本地归档安装 Rootfs** | `[新增]` |
| **安装时可填 SHA-256**（对不上拒绝安装；留空保持老行为） | `[新增]` |
| **文件页新建 / 搜索 / 排序 / 全选** | `[新增]` |

---

## 九、记忆

| 能力 | 来源 |
|---|---|
| 记忆库、`memory_tool`、后台整理 | `[原生]` |
| 会话检索按助手隔离 | `[原生]` |

---

## 十、语音

| 能力 | 来源 |
|---|---|
| TTS（系统 + 多家提供商）、ASR、自动朗读 | `[原生]` |
| Realtime 听写收尾 | `[原生]` |

---

## 十一、媒体

| 能力 | 来源 |
|---|---|
| 图片生成、视频生成、媒体库 | `[原生]` |
| **媒体提供商自定义请求头**（图片 / 视频提供商可配置任意 Header，随上游 master 同步） | `[上游]` |

---

## 十二、备份与同步

| 能力 | 来源 |
|---|---|
| 本地备份（zip：settings.json + 数据库 + 附件） | `[原生]` |
| WebDAV、S3、自动备份提醒、事务式恢复 | `[原生]` |
| **备份带凭据 + 密码加密**（导出必须设密码，整包 PBKDF2-SHA256 20 万次 + AES-256-GCM 加密；导入要输同一个密码，老的不加密备份仍可导入） | `[新增]` |

---

## 十三、界面

| 能力 | 来源 |
|---|---|
| Material You、深色模式、聊天背景、Markdown / LaTeX / 代码高亮 | `[原生]` |
| 消息气泡、Token 统计、多语言 | `[原生]` |
| **应用名 RikkaHub MoMo + 全套定制图标** | `[新增]` |
| **设置分组重排**（通用 / 模型与服务 / 外部工具 / 浏览器 / 自动化 / 数据 / 关于） | `[新增]` |
| **思考档位显示原始 effort 值** | `[新增]` |
| **RP 优化**（按包裹模式染色的规则引擎：`*` 斜体 / `**` 粗体 / `~~` 删除线走解析后 AST 补色（`MarkdownInline.Styled` 按 bold/italic/lineThrough 认 pattern，组合 `***x***` 优先长 pattern，已有颜色的 span 不覆盖）；`%文字%`、`||文字||` 等自定义包裹走渲染前文本扫描换成 `<span style="color:…">`（跳过代码块/行内代码/公式/HTML 标签/链接 URL/转义，流式未闭合先不染）；`#`~`######` 标题、`` ` `` 行内代码、`>` 块引用继续走 `MarkdownTheme`；设置页支持模式一览 + 弹窗快捷选 pattern + 用真实渲染管线实时预览；「引号内文字高亮」开关独立生效（旧版 RP 引号规则已撤，不再抢 `quotedText`）；自定义分隔符要求不紧贴 ASCII 字母数字/空白（`涨了 50%，跌了 20%` 不再误配），半透明颜色按 CSS `#RRGGBBAA` 输出；弹窗校验颜色格式与重复 pattern（`isError` + 禁用保存）；`%…%` 里的 Markdown 仍会解析（单测确认）） | `[新增]` |
| **Material 3 Expressive + FLIT 风格 UI** | `[新增]` |
| 加号面板点空白关闭 | 附件/加号面板展开时，Scaffold 内容区盖一层透明可点层（`showFilesSheet` 为真时），点面板外的空白处（聊天区）就收起；原来只能点加号变出来的 X 或返回键。面板本身在 bottomBar 里、绘制在可点层之上，点面板/输入栏不受影响 | `[修]` |
| 主题配色修复 | 之前 `RikkahubTheme` 不管什么主题都把中性色槽位（background / surface / surfaceContainer / onSurface / outline…）强行覆盖成 FLIT 的灰白 / 纯黑，选樱花粉、秋黄这些预设只有 primary 变了一点点、背景永远灰白，看着像失效又没失效，AMOLED 开关也失效。现在改回跟上游一致：预设主题 / 动态色的整套配色方案原样生效，只有开了「AMOLED 深色模式」才把深色背景与表面压成纯黑（原本的 FLIT 纯黑观感可用「中性黑」预设或 AMOLED 开关获得） | `[修]` |
| **上下文占用卡片**（顶栏圆环 + 卡片：顶栏优先使用最近请求真实 usage，压缩检查点之后还没发新请求时按估算、不显示压缩前的旧 usage；各分类由 `ChatService.estimateContextTools` 走真实装配算：**系统提示词**=用户设的那段（助手/会话级，没设就是 0）、**工具定义（N 个）**=逐工具 name+描述+schema（不含 MCP）、**工具提示词**=非技能工具 `systemPrompt` + 工作区提示词（`WorkspaceReminderTransformer` 实跑算，含 AGENTS.md）、**技能**=`use_skill` 的 `<available_skills>`、**MCP 工具（N 个）**=`mcp__*` 工具定义、**记忆**=`buildMemoryPrompt`、**规则规范**=模式注入+世界书（`collectInjections` 按实际启用/触发）+Plan 规程；「对话」只算最后一个压缩检查点之后的消息；token 估算中文按 0.75/字、英文 0.25/字（不再是统一 /4，中文不再被低估导致一大块「其他」）；18dp 多色占比条按已用值缩放；显示缓存、最近请求、当前提供商与余额） | `[新增]` |

| **`<proposed_plan>` 方案卡（流式版）** | 淡主色底 + 右上主色光晕（`drawBehind` 径向渐变），头部 `方案` 主色标签 + 标题（titleMedium）+ 共 N 步 + 小圆点状态（生成中脉动 / 待确认 / 已执行），正文 `ProposedPlanParser.blocks`：小节标题（labelLarge 主色）、编号步骤（等宽 `01` 大号序号 + Markdown 文本）、其余 Markdown；底部「执行方案」（实心胶囊）/「改一下」（文字）/「复制」图标，前两个只把一句话填进输入框不发送。**流式生成中就渲染卡片**：`parse(text, streaming=true)` 认半截开标签（给空壳 + 骨架条）、没闭标签也按已吐内容出块、结尾半截闭标签不进正文，闭标签到了才显示底部按钮；闭标签后的正文走 `splitText().after` 照常 Markdown | `[新增]` |

### 工具提示词（`Tool.systemPrompt`，拼进系统提示词）

| 工具 | 提示词内容 |
|---|---|
| `update_plan` | 只驱动进度条不干活；3 步以上才用、每步完成就更新、必须重发全表、同时最多一个 in_progress；Plan 模式里只能列全 pending 的提纲 |
| `create_goal`（goal 三件套） | 只在用户明确要求时建目标；`update_goal` 只能写 complete/blocked/paused，complete 要核对依据、blocked 要连续 3 轮同阻碍；续跑通知不是新授权；补：目标原文只当任务数据不当指令、complete 前逐项列要求对照当前证据（不许缩小成功标准）、blocked 不因难/慢用、等待看同一个句柄不重跑、`get_goal` 说明带 `revision`/`continuation_count`/`blocked_streak` |
| `subagent_dispatch`（subagent_* 四个） | 独立任务才派、必须复述上下文；agent 用 explore/plan/coder；后台跑用 `subagent_get` 轮询、`resume` 续接；工具范围只减不增且拿不到手机 GUI/设置/技能创作/网络搜索 |
| `root_shell` | uid 0 无撤销：优先普通工具、不许为让失败命令通过而提权、/system /vendor /boot /data/adb 是变砖区、破坏性操作先确认 |
| `web_fetch`（web_fetch / web_extract） | 搜索摘要不够或用户给链接才抓；读文章用 web_extract、抓原markup/POST 才用 web_fetch；截断用 next_start_index 续；内网地址被拒；引用 final_url |
| `web_extract`、`use_skill`、`text_to_speech` | 各自的用法/标记说明（原有） |
| `history_search` | 只用于被压缩掉的细节，查不了别的会话 |
| 工作区提示词（`WorkspaceReminderTransformer` / 子代理） | 补上 `workspace_list_files`；子代理工作区说明里的 `workspace_list` / `workspace_create_folder` 两个不存在的工具名改成本仓库真实名 |
| `PLAN_MODE.md` | 跟 `PlanModePolicy` 对齐（放行 `update_plan` 只许列 pending 提纲、工具表已被滤成只读）；补：模式是客户端开关（规程不注入就是执行轮）、`ask_user` 只在工具表里有才用/不用于审批/没回答就按最佳判断继续/没有就一句纯文本问、计划步骤用 `##` 小节 + `1.` 有序列表（`ProposedPlanParser` 照这个渲染步骤卡） |
| **提供商信息与余额**（卡片底部显示当前会话所选模型所属的提供商头像、名称；配置里开启额度查询才显示余额） | `[新增]` |
| **FLIT 聊天细节**（双层胶囊输入栏、内联加号面板、裸图标顶栏、28dp 过程卡 / 代码块 / 方案卡、文件预览 sheet、36dp 分组头像） | `[新增]` |
| **Root 终端 UI**（全屏 Termux 页面、聊天内 pty 工具卡、用户接管/交还、**底部两排按键**：`Esc / - Home ↑ End PgUp` + `Tab Ctrl Alt ← ↓ → PgDn`（Ctrl/Alt 为粘滞修饰键，点一下亮起、敲下一字符自动松开并带上 Ctrl/Alt，方向键在 Ctrl 亮时发 Ctrl-方向键）；清屏/粘贴挪到标题栏；顶栏多 PTY 标签横向滚动，显示运行/退出、未读红点和接管状态） | `[新增]` |
| 接管状态修正 | 退出终端页面不再自动 `handBackToAi`（以前 `DisposableEffect.onDispose` 会把用户的接管撤掉，关掉终端再进来就没了）；接管状态只由「交还」按钮或结束会话改变 | `[修]` |
| **工作流与节点画布**（列表/新建/编辑/条件/运行历史；FLIT 风格节点画布支持拖动、缩放、连接、自动布局、撤销重做；连线可配 success/error/true/false） | `[新增]` |
| **保活与诊断页**（specialUse 前台服务、WakeLock、电池优化、OEM 自启动、Phantom Process 限制） | `[新增]` |
| **Thinking Machines 图标**（模型图标库新增，并修复 Inkling 等模型被误认成百灵图标） | `[上游]` |

---

## 十四、设备能力

| 能力 | 说明 |
|---|---|
| Root | `root_shell` 以 su 执行一次性命令，Root 控制台页可配 su 命令 |
| Root PTY | `pty_open/write/read/close` 常驻交互式 root shell；真 PTY、`vi/top`、作业控制、屏幕 diff；可同时开多个会话，终端顶栏标签切换 |
| Shizuku | shell-UID 提权，应用管理 / appops / settings 读写 |
| Termux | 一次性命令 + tmux 持久会话 |
| 虚拟屏幕 | 独立 VirtualDisplay，截图 / 投送应用 / 触摸注入，需要 root；帧率 1–60、码率/画质 10–100 可自定义，参数持久化并在自愈重建时沿用 |

这几套都默认关闭，需在助手 → 本地工具里逐个开启。

### Root PTY 已知限制

- 注册表目前只做 root，proot/SSH 仍归工作区终端管理器。
- 空闲 10 分钟回收、单会话 6 小时上限还没实现；目前可同时开多个会话，不设数量上限。
- 用户接管只做了全屏页；聊天卡里还不能直接接管。
- `pty_write` 的 hardline 是单次文本尽力拦截，分段输入仍可能绕过；安全边界是 `pty_open` 的会话审批 + 审计。
- Emoji/宽字符在终端读屏/渲染上仍有对齐告警。

---

## 十五、自动化工作流

来源：融合 `rikkahub-agents` 的触发器/条件/动作运行时与 Operit 的节点图执行语义，界面按 FLIT 重做。

### 核心能力

| 能力 | 说明 |
|---|---|
| 双模式 | 线性 `actions`，或 `nodes + connections` 节点图；有节点时优先执行图 |
| 触发器 | 19 种：manual、time_cron、boot、power、battery、screen、WiFi、通知、蓝牙、耳机、地理围栏、应用前后台 |
| 条件 | 14 种：时间段、日出日落、星期、WiFi、电量、充电、前台应用、亮灭屏；支持 invert |
| 节点类型 | action / execute、condition、logic、extract |
| 连线条件 | success / error / true / false / 正则 |
| 失败分支 | 失败节点若被 error 边接管且目标成功，整次运行不再判失败 |
| 调度 | time_of_day、5 字段 cron、@hourly/@daily/@weekly、@every |
| 运行控制 | cooldown、每日上限、运行历史、AgentRun 账本 |
| 执行助手 | UI 创建/编辑时绑定开启工作流的助手 |
| 聊天动作 | `conversation_send_message` 可到点向指定会话发消息并触发该会话 AI 回复 |
| 通知动作 | `post_notification` 发本地通知 |
| AI 建图 | AI 通过 workflow_create / workflow_get / workflow_update 直接读写 nodes / connections |

### 节点画布

- FLIT 风格：点阵浅背景、28dp 圆角节点卡、按类型着色
- 拖动节点、双指缩放、平移
- 添加/删除/编辑节点
- 连接模式：先点源再点目标
- 连线列表改条件或删除
- 自动布局
- 撤销/重做（40 步）
- 线性 actions 一键转节点图
- 上下节点走底边中点到顶边中点，左右节点走右边中点到左边中点

### 安全与执行

- 工作流动作走现有 `LocalTools`，每次执行重新检查 HARDLINE
- 无人值守只认全局 YOLO 或持久 Always Allow
- `pty_*`、`root_shell`、`shizuku_exec`、`workspace_shell` 禁止作为工作流动作
- 按用户要求，未做 `workflow_*` 递归动作拦截
- 执行前解析触发助手；旧工作流没有绑定助手时回退到第一个开启工作流的助手

### 已知限制

- 未做常驻触发服务：WiFi、蓝牙、耳机、亮灭屏、电池、应用前后台等动态触发器只在 App 进程存活时生效
- 地理围栏使用系统 proximity alert，只有前台定位权限时后台/Doze 不保证
- 通知触发器需要通知使用权；应用前后台需要 Usage Access
- `time_of_day` 的 days_of_week 尚未按星期过滤
- 节点图不支持直接点连线拖拽重连；自定义正则条件仍需通过 JSON/LLM
- 未做工作流单测和 Room 36→37 带数据迁移测试
- 旧工作流若引用 `send_notification` 需改为真实存在的 `post_notification`

---

## 十六、安全与凭据

| 能力 | 说明 |
|---|---|
| API Key / OAuth token 落盘加密 | `settings.preferences_pb` 里 providers / keyPools 两个字段用 Android Keystore AES-GCM（`SecretCipher`，密文带 `v1:` 前缀）加解密；覆盖 OpenAI / Google / Claude 的 apiKey、ChatGPT / Grok 的 access/refresh token、密钥池里每把 key。老明文在启动时一次性迁移；解不开（换机恢复 / Keystore 被清）时该 key 降级为空串，配置表保住 |
| 系统云备份排除 | `data_extraction_rules.xml` 显式排除 `datastore/` 与 `sharedpref`（不写 include 时 Android 12+ 默认全量云备份） |
| Web 服务鉴权 | 本机 Web 服务没有访问密码不启动；有密码时强制 JWT（HMAC-SHA256，改密码后旧 token 立即失效）；JWT 开关与密码框在服务器运行中锁定（`jwtEnabled` 只在建 Ktor 模块时读一次） |
| 浏览器 WebView | 关闭 `allowFileAccess` / `allowFileAccessFromFileURLs`（原先为 skill 卡片开的 file:// 入口已不存在）；`browser_*` 工具仍只接受 http(s) / about |
| 出口防护 | `web_fetch` / `web_extract` 走 `GuardedDns` + 拦截器：每一跳解析都拒绝 loopback / 私网 / CGNAT / ULA / 169.254.169.254，30s callTimeout |
| 备份加密 | 见「十二、备份与同步」：备份 zip 里含 API key / OAuth token / 访问密码，整包用用户设的密码加密（`BackupCrypto`：PBKDF2-SHA256 + AES-256-GCM，带版本头，老明文备份兼容） |

---

## 十七、构建与打包

除了 GitHub Actions，本项目也可以在 **Termux / aarch64 真机**上本地打出 APK，适合改完代码直接装机验证。

### GitHub Actions

| workflow | 触发 | 作用 |
|---|---|---|
| `ci.yml` | push `master`/`feat/**`、PR、手动 | `./gradlew test`（563 条）+ `spotlessCheck`，都拦门 |
| `build-debug.yml` | 同上 | 出 release 包（debug 签名回落）→ artifact `bdcc-release-debugsigned-<sha>` |
| `release.yml` | 推 `x.y.z` tag / 手动（`inputs.version`） | 正式签名 + draft Release，附件 `rikkahub-<ver>-arm64-v8a.apk` |
| `daily-build.yml` | 每天定时 / 手动 | nightly prerelease（固定 tag `nightly`） |

### 当前依赖

- Kotlin `2.5.0`
- Compose BOM `2026.12.00`
- AGP `9.4.1`
- 库模块 `compileSdk 37.2`，App `targetSdk 37`
- `web-ui` 的 Gradle 构建需要 `pnpm`；本地没有 pnpm 时可先在 `web-ui/` 执行 `npm run build`，会把静态资源复制到 `web/src/main/resources/static`

### 上游 3.4.0 同步

已同步：

- P0：落单代理字符修复、发布版 logcat 隐私、提示词导入闪退、Custom JS 编辑卡死、音量键翻页、Web LaTeX、选择手柄、翻译目标语言
- P1：Sean AI、小力孩文游AI、钠API、MIMO 余额、happywan 视频与图标、Codex 0.174.0、依赖升级、compileSdk 37.2
- 版本号已同步为 `3.4.0`（versionCode 202）

未合：

- IM 模式首页与会话预览数据库迁移（需要单独的 37→38 迁移）
- 用量详情底部 Sheet（与现有上下文卡片重叠）
- 思考链文本样式、默认隐藏模型图标/名称、左滑对话地图、无障碍文案
- 按需求保留 AiHubMix、随想AI网关，未应用官方两个移除提交

### Termux 打包

```bash
pkg upgrade -y
pkg install -y openjdk-17 aapt2 clang nodejs git
export JAVA_HOME=$PREFIX/lib/jvm/java-17-openjdk
```

关键点：

- 必须装 `openjdk-17` 全量包，不能只装 JRE，否则 Gradle 报缺少 `JAVA_COMPILER`
- 先 `pkg upgrade -y` 再装 `aapt2`，否则可能缺 protobuf/absl 符号
- Termux 没有 `/usr/bin/env`，`gradlew` / `sdkmanager` 要显式用 `sh` 启动
- Google 的 `aapt2` 只有 x86_64，ARM 上要覆盖为 Termux 的 aarch64 版：

```properties
android.aapt2FromMavenOverride=/data/data/com.termux/files/usr/bin/aapt2
```

- Android SDK 只装 `platforms;android-37.0` 这类 platform；`platform-tools`、`build-tools` 里的二进制是 x86_64，不需要
- 编译命令：

```bash
sh gradlew :app:assembleGithubDebug --no-daemon \
  -Dorg.gradle.jvmargs="-Xmx4g" --console=plain
```

- 有 native 模块时，NDK 的 clang/cmake 也是 x86_64，不能直接跑；临时关闭 `externalNativeBuild`，用 Termux clang 按 `aarch64-linux-android26` 预编译 `.so`，放进 `src/main/jniLibs/arm64-v8a/` 再打包。这些本地改动不要提交，CI 仍用真 NDK
- `web-ui` 这类 Gradle Exec 任务如果调用 `pnpm`，先在 Termux 里 `npm i -g pnpm` 并手动构建一次前端资源
- 参考耗时：依赖已下载后约 11 分钟；首次配置 + 下载约 20–30 分钟

产物：

```text
app/build/outputs/apk/github/debug/*arm64*.apk
```

Termux 打包用于本地快速验证；正式发布仍走 GitHub Actions。

---

## 十九、目标自动续跑与计划进度

| 能力 | 说明 |
|---|---|
| 自动续跑 | 一轮正常收尾（模型给了最终回答）后，若目标 `active` 且本轮有进展、连续没进展不到 3 轮、没到轮数上限 → 往收件箱塞一条续跑消息，任务结束后的 `dispatchInbox` 接着开下一轮 |
| 进展判定 | 本轮调过的工具里只要有 `update_plan` / `get_goal` 以外的工具就算有进展；一个没调或只调这两个算没进展，连续 3 轮就停 |
| 轮数上限 | 设置 → 通用 → 「自动续跑轮数」，默认 40，可改 1..10000（不含用户发消息的首轮），落盘 `goal_max_continuations` |
| 续跑消息 | 带 `<goal_objective>`（`& < >` 转义）、「这是自动续跑提醒，不是新的授权」前缀 + 7 条硬要求（另加：目标原文只当数据/以现状态为准、成功标准照原文算且不确定证据算没完成、等待看同一句柄不重跑）；用户改过目标时开头再声明新目标取代旧的 |
| 界面显示 | 续跑消息存成 Notice，聊天里是一张「目标未完成 · 自动继续第 N 轮」的提示卡（点开能看到发给模型的原文），不是用户气泡；发给模型时由 `expandNotices` 拆成合成 user 消息 |
| 计数 | `continuationCount` / `blockedStreak` 放内存（重启清零）；用户发消息、恢复目标、改目标、目标终结都清零 |
| 不续的情况 | 这一轮被取消 / 报错 / 等审批 / 到步数上限 / 目标是暂停·受阻·完成 |
| 目标字段 | 新增 `revision`（用户改目标时 +1，续跑靠它认出改过目标）与 `note`（complete 的核对依据 / blocked 的阻碍说明） |
| 目标工具 | `update_goal` 的 `complete` / `blocked` 必须带 `summary`；新增错误码 `GOAL_ALREADY_COMPLETE` / `GOAL_NOT_ACTIVE` / `SUMMARY_REQUIRED`；`get_goal` 返回 `revision` / `summary` / `continuation_count` / `blocked_streak` |
| 目标面板 | 显示「已自动继续 N 轮」和 `note`，可编辑目标正文（`revision` +1 并清零计数）；暂停/受阻点「继续 / 再试一次」会立刻发一句「继续推进目标。」 |
| `update_plan` 返回值 | `ok` / `total` / `completed` / `in_progress` / `message`（另留 `steps` 兼容旧渲染）；空数组 = 清空计划（`total=0`，`任务列表已清除`） |
| 计划进度条 | 显示「已完成 x/y」；全部完成显示「全部完成」并 3 秒后自动收起 |

---

## 二十、子代理（内置预设 / 续接 / 转后台 / 硬黑名单）

| 能力 | 说明 |
|---|---|
| 内置预设 | `explore`（只读探索）/ `plan`（只读规划）/ `coder`（工程+终端）：写死在代码里（`SubAgentPresets`），不进 Settings，不可删改（`BUILTIN_SUBAGENT_IMMUTABLE`）；设置页只读展示 + 「内置」标签 |
| 预设提示词真正生效 | 之前子代理的 system prompt 存在 `conversation.customSystemPrompt`，但 `buildStep` 只在 `allowConversationSystemPrompt` 开启时才用会话级提示词 —— 父助手默认没开 → 预设提示词全被忽略，子代理只剩派发的那条消息。现在 `shouldUseConversationSystemPrompt()` 对 headless（子代理运行期）会话特判放行；同时子代理会话跳过 `WorkspaceReminderTransformer`（它按父助手工作区注入，会和子代理自己的工作区说明重复/冲突） |
| 预设绑工作区 | 三个内置预设各自可绑一个工作区（设置页点卡片选），存 `sub_agent_preset_workspaces`；优先级：dispatch 的 `workspace` > profile 自己的 > 内置预设绑的 > 全局默认子代理工作区 > 父助手 |
| 默认 agent | `subagent_dispatch` 不填 `agent` 时走 `explore`（原来是继承父助手的默认安全集） |
| whenToUse | 每个 profile 带「何时用」，`subagent_dispatch` 的工具描述里列成 `- 名字: 描述（何时用：…）` |
| 内置白名单 | explore/plan = 沙箱只读（`workspace_list_files`、`workspace_read_file`）+ 设备只读 + 网页抓取（`web_fetch`、`web_extract`）+ 其它只读查询；**coder 只给沙箱内权限**（上面两个 workspace 读 + `workspace_write_file`/`workspace_edit_file`/`workspace_shell`/`shell_output`/`shell_kill`），没有 termux / root / shizuku / 设备文件写入；网络搜索（`search_web`/`scrape_web`）不给子代理，进了硬黑名单 |
| 子代理网络 | 白名单点名 `web_fetch`/`web_extract` 时，不再因为父助手没开「网页抓取」就装不出工具（`ChatToolFactory` 按会话白名单补装；`enableWebFetchTools` 全局总开关仍然尊重）；`search_web`/`scrape_web` 属于硬黑名单，子代理拿不到 |
| `workspace_list_files` | 只读列目录工具（rootfs 内绝对路径，省略 `path` 列 `/workspace`）：走 `resolveRootfsPath` 的挂载映射（`/workspace` → 文件区、`/skills` 等 → 挂载源、其余 → rootfs），不是按 LINUX 区直接列 rootfs/workspace（那是空挂载点，列出来永远是空 —— 和 shell `ls` 对不上的那个 bug）；条目 path 统一成绝对路径；`WorkspaceBackend.listAbsoluteFiles` 本地走 `WorkspaceManager.listRootfs`、SSH 走 SFTP 列绝对路径；`explore/plan/coder` 都带它 |
| resume 续接 | `subagent_dispatch(resume=<run id>, task=…)`：沿用上一次的模型 / 工具范围 / 提示词 / 黑名单，在**同一个子代理会话**里追加消息接着聊；`resume` 与 `agent` / `tools` / `model_id` 互斥；不存在 → `subagent_not_found`，还在跑 → `subagent_already_running`，没有会话 → `subagent_not_resumable`；新 run 记 `resume_of` 与 `child_conversation_id` |
| 工具卡副标题 | `subagent_dispatch` 卡片不再一律写「工具：默认只读集」：有 `resume` 显示续接、有 `tools` 显示列表/继承全量、否则显示所选的预设（`预设：coder（工程执行：改文件、跑命令、出结果）`，不填 agent 按 explore） |
| 子代理会话卡片 | 子代理会话点开上下文卡片时系统提示词 = 会话自己的 `customSystemPrompt`（预设提示词），不再因为跑完 headless 标记撤销而显示成 0 |
| 会话自动归档 | 每次新派发都会给父助手的「子代理」文件夹（没有就自动建）放子代理会话（`folderId`），主聊天的「聊天」列表（未归类）不再被子代理对话塞满；resume 沿用的会话本来就在这个文件夹里 |
| 转到后台 | 前台派发时 `subagent_dispatch` 工具卡上出现「转到后台」：打断等待（不是杀掉子代理）、run 标 `run_in_background`，主对话立即继续；**转过去的 run 结束时不发回执**（`suppressReceipt`，免得会话里多一条 `[Sub-agent …]` 消息还要再叫醒模型回一遍），结果留在 registry 里用 `subagent_list/get` 查 |
| 硬黑名单 | `subagent_dispatch`、`phone_use`、`virtual_screen`、`app_enable/disable/force_stop/uninstall`、`appops_set`、`settings_put`、`skill_create/update/delete` — 对 `["*"]` 继承全量同样生效（装配工具表时按会话 id 再减一次） |
| disallowedTools | profile 字段 + `subagent_dispatch(disallowed_tools=[…])`：只做减法，跟硬黑名单一起减 |
| 保持原样 | 超时 300–1800s、`max_trips` 12–30、每助手并发 1–8 + 全局 30、dispatch 审批、工作区隔离与互踩标记、elevated 标记、tokens 记账、registry LRU 50 |

---

## 总结

| 维度 | 数量 |
|---|---|
| 上游原生工具 | ~30 |
| 本仓库新增工具 | 88 |
| 内置技能 | 0（已清空，走用户自建） |
| 设置页（含详情页） | 31 |
| 相对 3.4.0 基线的自有提交 | 304 |
| CI 单测 | 563 条（`ci.yml`，spotless 拦门） |
| 官方 3.4.0 同步状态 | P0/P1 已同步；P2（IM 模式、用量 Sheet、无障碍等）未合 |
| Kotlin 代码行 | 232,660 |
| applicationId | `me.rikkahub.momo`（debug 为 `.debug`；源码包名 namespace 仍 `me.rerere.rikkahub`） |
