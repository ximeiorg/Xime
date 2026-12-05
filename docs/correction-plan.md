# 智能纠错改造执行计划

> 配套文档：`docs/correction-redesign.md`（v3 设计报告）。本文只讲**做什么、按什么顺序、怎么验收**。
> 版本：2026-12-05。尺寸标记：**S**（一天内）/ **M**（数天）/ **L**（一到两周）。

---

## 0. 怎么读这份计划

三条原则决定了整个排期：

1. **合规与采集先行，算法最后。** 没有可用数据，训出来的模型无法评估；而隐私问题有外部压力。
2. **结构问题优先于模型精度。** 当前"效果不行"的主因是 `LookupExactCode` 要求整串命中完整词条（拼音长句必然落空），这是**结构缺陷，不是模型不够准**。阶段 C 用纯 C++ 就能解掉，**不依赖任何神经模型**。
3. **每一阶段独立可验证、可回滚。** 算法上线必须能灰度、能关掉。

---

## 1. 五个前置决策（需要先拍板，否则后面会返工）

| # | 决策 | 选项 | 建议 | 影响 |
|---|---|---|---|---|
| **D1** | 宿主策略 | ① 保留 `librime-correction` 改造 ② 新写 translator | **①** 改造。现有 764 行里有可复用的几何/参数骨架，且已打通编译与注入链路 | 选②工作量翻倍 |
| **D2** | 拼音接入方式 | ① `translator/enable_correction: true` 复用 script_translator 音节图 ② 自建拼音专用 translator | **先做基线实测再定**（T-B4）。若 `enable_correction` 的 incremental 损失可接受 → 选①，省一大块工作量 | **影响约 40% 工作量**，最关键 |
| **D3** | 推理后端 | MNN / TFLite | **MNN**。项目已有 `libmnn_jni.so` + `mnn_channel_api.cc`，ASR 的 zipformer2 也是 MNN，有现成先例；引入 TFLite 要新增 34MB 级依赖 | 换后端等于重做推理层 |
| **D4** | 数据贡献（上传） | 只做"仅本机" / 加 opt-in 上传 | **首期只做"仅本机"**。上传涉及服务端、合规、审核，等有用户规模再说 | 加 D4 会引入服务端成本 |
| **D5** | 五笔是否首期 | 首期 / 二阶段 | **二阶段**。五笔需要给 `table_translator` 开对等钩子，与拼音是两条路径 | 首期并入会拖慢拼音 |

> **D2 必须先验证再决定。** 这是唯一一个"决策错了要返工一半代码"的点。T-B4 就是为它服务的。

---

## 2. 阶段与依赖

```
A 合规与采集 ──┬─► B 评测闭环 ──┬─► C 解码器结构改造 ──┬─► D NSM v0 ──► E 真实数据与融合 ──► F 五笔与个性化
（无算法）      │   （无算法）    │   （纯 C++）          │   （模型）     （模型+融合）        （可选扩展）
                │                │                      │
                └────────────────┴──────────────────────┴─► 全程可并行：调试可视化 / 训练模式开关
```

**关键路径**：A → B → C → D → E。A 和 B 是纯工程（低风险高确定性），C 是纯 C++（不需要模型），D 才开始碰神经。

---

## 3. 任务清单

### 阶段 A：合规与采集（不碰算法）

> 目标：**合法地采到能训模型的数据**。这一阶段结束，就可以开着开关正常打字攒样本。

| ID | 任务 | 尺寸 | 依赖 | 文件 |
|---|---|---|---|---|
| **T-A1** | **隐私修复（最高优先）** | S | — | `correction/KeyTapLogger.kt:119-126,145`；`ui/settings/DeveloperScreen.kt:161-162` |
| **T-A2** | 密码框排除 | S | — | `service/XimeInputMethodService.kt`（`onStartInputView`） |
| **T-A3** | `e=sel` 候选选择事件 | M | — | `service/ImeKeyRouter.kt:1090/1391/1456/1536`；`XimeInputMethodService.kt:2421` |
| **T-A4** | 会话 id + 会话起止 | S | — | `KeyTapLogger.write()`；`XimeInputMethodService.onStartInputView` |
| **T-A5** | `dw`（dwell）+ `e=tapx`（被手势取消） | S | — | `ui/keyboard/KeyButton.kt:626-635` |
| **T-A6** | `cmp` 候选展示索引 `di` | S | — | `ImeKeyRouter.kt:48-51`（promote 之后） |
| **T-A7** | 修 trim 的 `readLines()` OOM | S | — | `KeyTapLogger.kt:172-179` |
| **T-A8** | L2 聚合器（WorkManager）+ 选择性保留 | M | T-A1~A7 | 新增 `correction/SampleBuilder.kt` |
| **T-A9** | 导出入口 + 健康度面板 | S | T-A8 | `viewmodel/LogViewerViewModel.kt:161`；`DeveloperScreen.kt` |

**T-A1 具体做法（推荐删字段，不是改文案）**
- 删 `recordCommit` 的 `tx`（只留长度 + 是否粘贴）；删 `recordComposition` 的候选文本 `c[].t`（只留 comment 类型与索引）；删 `pre`。
- 理由：NSM 标签是 `cmp.in`（纯字母编码串），**不需要汉字**。删掉就从结构上保证不含输入内容，比"改文案承认记录内容"彻底。
- 验收：日志里搜不到任何汉字；`commit` 行只剩长度/布尔；UI 文案与实现一致；单测覆盖"日志不含非 ASCII 文本"。

**T-A3 具体做法**
- 在四个 `selectCandidate*` 与 `selectCandidateOrSpace` 入口记录：`i`（引擎索引）、`di`（展示索引）、`c`（comment，用来判定是否纠错候选）、`in`（当时输入串）、`src`（tap/space/digit）。
- 验收：一次输入会话能完整还原"候选栏出现过什么、用户点了第几个、点的是不是纠错候选"。

**T-A8 验收**：一次 10 键会话产出 1 条 L2 样本；难例 100% 保留、干净样本 1/10 抽样；样本内无汉字、无包名；存储占用可控。

---

### 阶段 B：评测闭环（不碰算法）

> 目标：**先有数字，再动模型**。这一阶段结束，任何改动都有对照。

| ID | 任务 | 尺寸 | 依赖 | 产出 |
|---|---|---|---|---|
| **T-B1** | 回放器：jsonl → 会话切分 → 样本 | M | T-A3,A4 | `tools/correction/replay.py` |
| **T-B2** | 指标实现（CER / WMR / 召回 / 误纠 / 纠错候选占比 / 延迟 P95） | M | T-B1 | `tools/correction/metrics.py` |
| **T-B3** | 跑出基线数字（四类错误占比、整串命中率、纠错采纳率） | S | T-B2 | 一份数字报告 |
| **T-B4** | **原生纠错 baseline 实测（为 D2 决策服务）** | S | — | 一次真机对比记录 |

**T-B4 具体做法**：`pinyin_simp.schema.yaml` 加一行 `translator/enable_correction: true`，**不改任何代码**，真机打字，记录：① 拼音候选是否变成"每键都重算"（incremental 丢失）；② 纠错候选质量；③ 主观延迟。这组数据直接决定 D2。

**T-B3 要统计的三个关键数字**
1. 四类错误占比（sub / del / ins / trans）→ 决定 `max_edits` 与代价标定；
2. **"整串是否命中完整词条"的比例** → 直接量化结构缺陷吃掉了多少机会；
3. 纠错候选采纳率 → 决定 trigger 模型的必要性。

---

### 阶段 C：解码器结构改造（纯 C++，无模型）

> 目标：**不训任何模型，先把拼音长句能纠这件事做成**。这是投入产出比最高的一段。

| ID | 任务 | 尺寸 | 依赖 | 文件 |
|---|---|---|---|---|
| **T-C1** | 修 `dead_end_len` 对拼音的误判 + 删死代码 | S | — | `jni/librime_jni/correction_jni.cc:176-190`；`correction_module.cc:25`（`GetCorrectionSchemaPatches` 死代码）；删 `correction/mode` |
| **T-C2** | 侧信道改按 composition 位置索引 | M | T-B3 | `correction_translator.cc` 的 `TapsFor`（尾部对齐 `matched*2 >= n`） |
| **T-C3** | **加权 trie beam 解码器（替换 `LookupExactCode`）** | L | T-C2 | `correction_translator.cc:80-164` |
| **T-C4** | 规则代价标定（ins/del/trans） | S | T-B3 | 参数化到配置 |
| **T-C5** | 拆掉语言项五源混算，语言侧交回 Rime | M | T-C3 | `correction_translator.cc:408`（`wubi_freq.bin` 依赖）；删 `assets/corrector/wubi_freq.bin` |
| **T-C6** | `quality = exp(weight) - 0.5` → credibility 注入 | M | T-C3 | `correction_translator.cc:678`；`librime/src/rime/algo/syllabifier.cc:29`、`spelling.cc:11`、`dictionary.cc:174`、`script_translator.cc:714` |

**T-C3 是这一段的核心**
- 在**现有 prism trie** 上做带权编辑距离 beam search，替换"整串命中完整词条"的硬要求；
- 状态 `(trie 节点, 输入位置, 已用编辑数)`；替换用几何/规则代价，插入/删除/换位用标定代价；
- 剪枝：只在"该位置精确匹配为 0"或"原串不可切分"时展开（正常输入零开销，天然防误纠）；
- **不复活 `EditDistanceCorrector`**（它被双重 `#if 0`，要额外资产；直接在 prism 上跑零新资产）。

**验收**：拼音长句（≥3 音节）在打错一个字母时能出纠错候选；正常输入零额外延迟；误纠率不上升。

---

### 阶段 D：NSM v0（开始碰模型）

> 目标：把**训练与推理管线跑通**，而不是追求指标。合成数据训一版，能接进 C 的解码器即可。

| ID | 任务 | 尺寸 | 依赖 | 产出 |
|---|---|---|---|---|
| **T-D1** | 特征规范（触点级 + 候选级，版本化命名） | M | T-C2 | `docs/correction-features.md` |
| **T-D2** | 合成数据生成器（布局快照 + 噪声模型 + 键序模拟） | L | T-A5（`layout` 事件） | `tools/correction/synth.py` |
| **T-D3** | 训练脚本（Bi-GRU，27 类，导出 ONNX → MNN） | L | T-D1,D2 | `tools/correction/train.py` |
| **T-D4** | MNN 推理通路（替换 `channel.mnn`） | M | T-D3 | `jni/librime-correction/src/correction_channel.cc`；`jni/mnn_channel_api.cc` |
| **T-D5** | v0 vs 高斯核离线对比 | S | T-D4,B2 | 对比报告 |

**T-D4 必须重写的加载纪律**（现有 dlopen 有 SIGSEGV 历史）
- 一次性初始化 + 严格判空 + 失败降级到纯几何核；
- 禁止空函数指针调用；不要在 `build_predict` / `build_grammar` 等独立工具里引入符号依赖。

**T-D2 要覆盖 Gboard 的四类错误**：替换（邻键/认知）、遗漏、插入、换位。噪声参数先用 `personal_offset.json` 的 σx/σy 初始化。

---

### 阶段 E：真实数据与融合（决定成败）

> 目标：把 NSM 的分数真正注入 Rime，并补上 Gboard 的 trigger/rank 两层（设计报告 §11.4）。

| ID | 任务 | 尺寸 | 依赖 | 说明 |
|---|---|---|---|---|
| **T-E1** | 真实数据微调 | M | T-A8 攒够样本 | 用 T-A8 的 L2 样本 |
| **T-E2** | credibility 注入（NSM 累计 log 似然比） | L | T-C6,T-E1 | 替换 `syllabifier.cc:29` 的 `log(0.01)` 常数 |
| **T-E3** | **trigger 模型**（要不要纠错）+ 自适应阈值 | L | T-E2 | 对标 Gboard `KcThreshold` / `AcThreshold`；**不要用手调固定 margin** |
| **T-E4** | rank 模型（纠错候选排第几） | M | T-E3 | 输入候选级特征（`scores-delta`、`second-candidate-scores` 那类） |
| **T-E5** | 候选呈现（comment "原码 → 纠错码"） | S | T-E2 | 去掉写死的中文 `"纠错"`（i18n 隐患） |
| **T-E6** | `max_corrections_` 可配 | S | T-E2 | `script_translator.cc:212` 硬编码 4 |

**T-E3 是最容易被忽略但最关键的一项。** 误纠率优先级高于召回率 —— 没有独立 trigger，纠错一多就泛滥。

---

### 阶段 F：五笔与个性化

| ID | 任务 | 尺寸 | 依赖 | 说明 |
|---|---|---|---|---|
| **T-F1** | `table_translator` 纠错钩子 | L | T-C3 | 五笔走 `LookupWords` + `CommonPrefixSearch`，目前**没有**纠错钩子 |
| **T-F2** | per-user 落点/混淆矩阵（升级 `CorrectionPriors.kt`） | M | T-A5 | 对标 Gboard 的 `UserSpatialStats` / `kcv2_p13n_best_key_dx/dy` |
| **T-F3** | 端上轻量微调（可选） | L | T-F2 | 充电+空闲时 WorkManager |

---

### 阶段 G：增强（可选，有明确增益才做）

RNN-T 替换逐位置后验 / 候选 reranker（IMK semantic decoder 思路）/ NN-LM 动态搜索空间（EMNLP 2024）/ **调试可视化** / **解码器训练模式开关**。

> 后两项（可视化、训练模式）建议**提前到阶段 D**，它们是后续所有调试的前提 —— Gboard 有 `key-correction-visualizer.cc` 和训练模式开关，不是可有可无的。

---

## 4. 本周可开工的五件事（互不阻塞）

| 顺序 | 任务 | 为什么是它 |
|---|---|---|
| 1 | **T-A1 隐私修复** | 唯一有外部压力的一项（文案承诺与实现不符） |
| 2 | **T-A2 密码框排除** | 与 A1 同一处代码，一起改完合规就闭环 |
| 3 | **T-A3 `e=sel`** | 没有它，纠错采纳率/被拒率都算不出来，Gboard 那套闭环无法启动 |
| 4 | **T-B4 原生纠错 baseline** | 零代码改动（加一行 yaml），直接为 D2 决策提供数据 |
| 5 | **T-C1 `dead_end_len` + 删死代码** | 低风险、立即收益，且是 C 阶段的前置 |

做完 1-3，就可以**开启开关正常打字攒样本**；做完 4-5，就能在不动模型的前提下判断"结构改造值不值得做"。

---

## 5. 明确不做的事（scope control）

| 不做 | 原因 |
|---|---|
| **端到端出词**（IMK SA-NCD 那套） | 会丢掉码表约束、用户词典、整句组装、方案自定义。神经模型只做 `C`，`L`/`G` 必须留给 Rime |
| **复活 `EditDistanceCorrector`** | 被双重 `#if 0`，需要额外 `.correction.bin` 资产；加权 beam 直接在 prism 上跑，零新资产 |
| **直接照搬 Gboard 模型/权重** | 别人的专有资产，且不符合 F-Droid 合规 |
| **现在做联邦学习** | 需要服务端与用户规模；首期只做"仅本机" |
| **上传原始触点** | 端上聚合优先，只让统计量出设备 |
| **手调固定 margin / 三档投影门** | Gboard 的做法是阈值自适应，不是固定值 |
| **先训模型再建评测** | 没有指标，训出来也不知道好坏 |

---

## 6. 关键风险与触发条件

| 风险 | 何时会发生 | 对策 |
|---|---|---|
| **D2 选错**（`enable_correction` 关掉 incremental，手势打字体验退化） | T-B4 之后 | 若损失明显 → 走自建 translator；或纠错只在"无精确匹配"处介入 |
| **拼音 abbrev/derive 放大误纠** | 阶段 C 上线时 | 禁止对 abbrev 派生键纠错；单字母音节不参与纠错；与模糊拼音互斥或定优先级 |
| **数据量不够** | 阶段 E 开始微调时 | 合成数据先训 v0；难例全留、干净样本抽样；必要时用公开语料 + 布局增广 |
| **trigger 缺失导致纠错泛滥** | 阶段 E 上线时 | T-E3 不得跳过；先把误纠率压住再提召回 |
| **MNN dlopen 崩溃** | T-D4 | 一次性初始化 + 判空 + 降级到纯几何核 |
| **F-Droid 二进制检查** | 新增模型文件时 | `assets/corrector/*.bin` 有 `Found binary` 先例（issue #1282）；新增模型需评估 `scanignore`，或改为运行时下载 |
| **与上游 librime 分叉扩大** | T-C6 / T-F1 | 改动收敛成最小 patch 集并单独记录（已有 `librime-t9` fork 先例）；优先扩展而非替换 |

---

## 附：任务与设计报告的对应关系

| 计划 | 设计报告 |
|---|---|
| A 合规与采集 | §4.2 缺口表、§4.6 隐私、§4.10 改造清单 |
| B 评测闭环 | §8 指标、§10 立刻可做的三件事 |
| C 解码器结构改造 | §1.1 结构缺陷、§3.3 加权 beam、§3.4 credibility、§6 现有实现怎么改 |
| D NSM v0 | §3.2 模型设计、§4.8 冷启动、§11.3 特征工程 |
| E 真实数据与融合 | §3.4 融合、§4.4 自动标签、§11.4 trigger/rank、§11.9 修正 2 |
| F 五笔与个性化 | §3.4 五笔、§11.6 个性化、§6 保留并改造 |
| G 增强 | §3.2 RNN-T、§5 reranker、§11.2 NN-LM |
