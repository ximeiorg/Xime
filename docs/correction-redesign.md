# 智能纠错重设计报告 v3 —— 神经空间模型 + Rime 作为词典/语言模型/解码器

> **v1 的方向性错误**：v1 建议"基于 librime 自带 `Corrector` 改造"，那本质是**高斯核 + 邻接规则**路线。
> 而 Gboard 官方博客明确说这套已被替换：
> *"Gboard 使用高斯模型来估计按到相邻按键的概率，并使用基于规则的模型来表现认知运动错误。这些模型简单直观，但**不允许我们直接优化与打字质量相关的指标**。我们用一个单一、高效的 LSTM 模型 + CTC 训练标准，取代了高斯与基于规则的模型。"*
>
> **v3 更新（2026-12-05）**：对**已安装的 Gboard 18.6.3** 做了实机结构分析（§11），拿到 578 条源码路径与 60 个用户特征 proto，据此**修正了 v2 的 6 处判断**。最关键的三条：
> 1. Gboard **没有消除阈值**，而是把阈值做成 per-user 自适应（`KcThreshold` / `AcThreshold` + p13n learner）—— v2 说"不需要 margin 门"过于激进；
> 2. 纠错决策是**独立的 trigger + rank 两个模型**，不只靠解码器内部的分数 —— v2 只提了 credibility 注入，漏了这一层；
> 3. 训练标签是**在解码当时内联捕获到 decoder state** 的，不是事后从日志重建 —— 直接影响 §4 的采集设计。
>
> 本报告方向：**神经空间模型（NSM）做"触点 → 意图字符"的声学模型，Rime 做词典 + 语言模型 + 解码器** —— 即 Gboard 的 `C∘L∘G` 结构在 Rime 上的映射。

---

## 0. 参考架构：Gboard 到底怎么做的

### 0.1 核心框架（Google Research 博客, 2017）

Gboard 把触屏输入**当作语音识别来解**：

| 语音识别 | Gboard | Xime 对应物 |
|---|---|---|
| 声学模型（帧 → 音素） | **神经空间模型 NSM**：LSTM + CTC，把原始触点/滑动轨迹序列映射到按键序列 | **本项目要建的东西** |
| 发音词典（音素 → 词） | `L`：key-to-word transducer | **Rime 的 prism + 词典**（拼音音节表 / 五笔码表） |
| 语言模型 | `G`：n-gram LM FST（n-gram 64k 词、unigram 170k 词） | **Rime 词典 weight + 用户词典 + grammar** |
| 解码 | FST 组合 `C∘L∘G` + beam search，按 **LM 分数 + 空间分数** 联合剪枝 | **Rime translator / Syllabifier 音节图 + 候选排序** |

- `C` 是 **bi-key key-to-key transducer**（键到键混淆转换器），编码"按了这个键其实想按那个键"；
- `C` 与 `L` 体积小，**离线静态组合**；`G` 太大，**运行时动态组合**；
- 解码时不会展开整个搜索空间，**只展开靠近用户输入的状态**，用 LM 分 + 空间分联合剪枝。

### 0.2 NSM 的关键工程事实（可直接抄的结论）

- 单一 LSTM + **CTC** 训练，替换高斯 + 规则模型；
- **训练数据来自用户交互信号的半监督学习**：自动更正/建议被接受 = 正样本，被修改/拒绝 = 负样本。因为"无法转录数百万条触点序列和滑动轨迹"；
- 用语音识别文献里的模型压缩技术让 NSM **小到能在任何设备上跑**；
- 结果：模型**快 6 倍、小 10 倍**，离线数据集上**错误自动更正减少约 15%**、错误手势解码减少 10%；
- 错误类型明确分四类：**替换**（相邻键 or 认知拼写错误）、**遗漏**、**插入**、**换位**；
- 无解码时每字母错误率约 **8%–9%**（Azenkot & Zhai 2012）。

### 0.3 后续演进（EMNLP 2024 Industry, *Neural Search Space in Gboard Decoder*）

- 把 n-gram LM 的 `G` 换成 **NN-LM**，解码时**动态构建搜索空间**：把 NN-LM 在给定上下文下的输出**运行时转换进语言 FST**；
- 涉及 FST 结构重设计、剪枝策略调优、数据结构优化；
- 线上 WMR（Words Modified Ratio）下降 **0.26%–1.19%**，延迟增加可接受。

> **对 Xime 的意义**：不需要把 Rime 换掉。Rime 的 translator 就是那个"搜索空间"，把神经模型的输出**运行时转成 Rime 的拼写代价**即可 —— 与 v1 发现的 `credibility` 注入点是同一件事，只是分数来源从"手调高斯"换成"神经网络"。

### 0.4 IMK / SA-NCD（IJCAI 2021, arXiv 2108.09030）

`github.com/sahngmin/invisiblemobilekeyboard` 的三段式训练：

1. **Geometric Decoder（Bi-GRU）**：归一化坐标序列 → 字符概率；
2. **Semantic Decoder 预训练为 Masked Character LM（Bi-GRU）**；
3. **端到端微调**（self-attention，SA-NCD）。

数据字段：user index、age、device type、typed text、坐标序列、屏幕尺寸、每短语打字耗时；坐标按设备宽高归一化到 `[0,1]`。论文强调"解码输出能利用额外输入上下文**后纠错**"。

> **能用的部分**：几何解码器 + 语义解码器的**双塔结构**、坐标归一化、用户/设备条件特征、masked-LM 预训练。
> **不能照搬的部分**：IMK 是**无键盘**场景，几何解码器必须从数据里学出布局；Xime 有可见键盘，布局是已知强先验。而且 IMK 端到端出字符，**会丢掉 Rime 的词典、用户调频、方案自定义**（见 §5）。

### 0.5 关于你给的第三个链接

`codechina.net/article/weixin_29061509/293117` 是一篇 SEO 转载（讲"ADWDWDWDWW"式相邻误触 + Levenshtein 玩具代码），**不是 Gboard 的技术资料**，没有可参考的模型设计。真正有价值的是 Google Research 博客、EMNLP 2024 那篇、以及 IMK 论文。

---

## 1. 现有 DL 尝试为什么失败（这才是"效果不行"的真因）

项目里其实已经有过一次深度学习尝试，但姿势全错：

| 问题 | 现状 | Gboard 的做法 |
|---|---|---|
| **训练数据** | `channel.mnn` 注释写明来自 **TSI 数据集**（英文、别的键盘） | 自家用户的交互信号（接受/拒绝自动更正） |
| **模型形态** | 逐位置独立 MLP：输入 `(off_x, off_y, 26维 one-hot)` → 26 类 | **序列模型**（LSTM/GRU + CTC），带上下文 |
| **错误类型** | 只能表达"替换" | 替换 / 遗漏 / 插入 / 换位 |
| **输出用法** | 直接当 `log p` 用（`correction_translator.cc:486-489`），与语言项硬相加 | 空间分与 LM 分在**同一个 beam search** 里联合剪枝 |
| **默认路径** | `use_mlp = false`，实际跑的是手调高斯核 + 三档投影门 + 方向先验 | 高斯 + 规则**已被整体替换** |
| **个性化** | 只校准落点偏移与 σ（`personal_offset.json`） | 用户/设备条件特征 + 交互信号持续学习 |
| **数据闭环** | `KeyTapLogger` 全量落盘但**从未用于训练** | 交互信号就是训练集 |

**一句话**：现有实现是"用 2017 年之前 Gboard 的模型（高斯 + 规则），配一个 2017 年之前的数据集（TSI），再加一个被关掉的 MLP"。方向对（想上深度学习），但每一步都没踩在 Gboard 的经验上。

### 1.1 除此之外还有三个结构性问题（v1 已论证，仍然成立）

1. **只做"单字母邻键替换"，且要求整串命中完整词条**：`LookupExactCode`（`correction_translator.cc:80-164`）要求整串可切分且 `LookupAll` 全长桶有词条 → 拼音长句必然落空（`produced == 0` 直接返回空）。**这套实现本质是为五笔设计的**，拼音是硬塞进来的。
2. **语言项是拼出来的**：`-30 / -6 / 0 / 真实 weight / wubi_freq.bin` 五种来源混在一个 nats 域相加；词频包要求词典同名（`:408`），`pinyin_simp` 拿不到 → 拼音语言项区分度塌掉。
3. **出词绕过 Rime 排序语义**：`quality = exp(weight) − 0.5`（`:678`）、comment 写死中文"纠错"、不参与整句组装与 grammar。

### 1.2 已发现的实际 bug

- `GetCorrectionSchemaPatches()`（`correction_module.cc:25`）是**死代码，全仓库无调用**；真正注入在 `correction_jni.cc:176-190`，只写 8 个键 → `dead_end_len` 保持默认 4，**`pinyin_simp` 打到第 4 个字母且无完整词条就被判"死路"进入激进模式**（与 `correction_translator.h:78` 的注释矛盾）。
- `correction/mode` 读了从不使用。

---

## 2. 关键映射：Xime 里谁是谁

```
                    Gboard                      Xime（目标）
─────────────────────────────────────────────────────────────────
触点序列       raw touch points / swipe    KeyButton 触点 (lx, ly, 键矩形, 键盘矩形, 密度)
声学模型       NSM (LSTM + CTC)            神经空间模型 NSM（Bi-GRU / 小 Transformer）
C (键→键)     bi-key transducer           NSM 的逐位置字符后验（可蒸馏成混淆矩阵）
L (键→词)     key-to-word transducer      Rime prism + 词典（拼音音节表 / 五笔码表）
G (语言模型)   n-gram LM FST → NN-LM       Rime 词典 weight + 用户词典 + grammar
解码           C∘L∘G + beam search         Rime translator / Syllabifier 音节图 + 候选排序
剪枝           LM 分 + 空间分联合          credibility（空间分）+ quality（语言分）联合
训练信号       自动更正接受/拒绝           KeyTapLogger 的 del / commit / 候选采纳
```

**这就是"无缝融合"的定义**：NSM 只负责"触点 → 意图字符"的似然，**不产出任何词**。词典、用户词典、整句组装、模糊拼音、lua 扩展、候选排序全部还是 Rime 的事。

---

## 3. 目标架构

### 3.1 总体数据流

```
KeyButton 触点
  └─ 特征构造（Kotlin）
       per-tap: [abs_x, abs_y（键盘矩形归一化）, off_x, off_y（键心相对，键宽/键高单位）,
                 dt_since_prev, dwell, pressed_key_onehot(26), 布局邻接几何]
  └─ 侧信道（按 composition 位置索引，非尾部对齐）
                    │
                    ▼
        ┌───────────────────────────┐
        │  NSM（端上，MNN 推理）      │  Bi-GRU ×2 / 小 Transformer encoder
        │  输入 T 帧 × F 维           │  输出 T × 27（26 字母 + ε）
        └───────────────────────────┘
                    │  log p(char_t | 触点序列)
                    ▼
        ┌───────────────────────────┐
        │  加权 trie 解码（C++）      │  在 Rime prism 上做带权编辑距离 beam search
        │  替换 = NSM 后验            │  遗漏/插入/换位 = 显式代价（数据标定）
        └───────────────────────────┘
                    │  候选音节/码 + 累计 log 代价
                    ▼
        ┌───────────────────────────┐
        │  注入 SpellingProperties   │  credibility = NSM 累计 log 似然比
        │  .credibility（rime 内部）  │  （取代写死的 log(0.01)）
        └───────────────────────────┘
                    │
                    ▼
        Rime 正常流程：词典查询 → 用户词典 → 整句组装(poet/grammar)
                    → quality 排序 → uniquifier → simplifier → 候选栏
```

### 3.2 NSM 模型设计

**输出空间**：`27 = 26 字母 + ε`。ε 表示"这一帧不产出字符"，用来表达**多按（插入）**；**漏按（遗漏）**由解码器的"插入操作"表达（见 3.3）。

**为什么不直接照抄 CTC**（重要工程判断）：

- 标准 CTC 要求帧数 `T ≥ 目标长度 L`。敲击场景下漏键会让 `T < L`，**CTC 直接不可行**；
- 三条可选路：
  1. **每帧拆成 k 个子帧**（按 dwell 插值）让 `T ≥ L` 恒成立 —— 简单，但浪费算力，漏键建模是间接的；
  2. **RNN-T / encoder-decoder**（IMK 的 SA-NCD 就是 encoder-decoder）—— 天然支持 `T ≠ L`，最优雅，但需要更多数据与更重工程；
  3. **（推荐）逐位置后验 + 显式编辑操作解码**：NSM 只出 `T × 27` 后验，漏键/插入/换位交给 trie 解码器用**标定代价**处理。

**推荐先走 3，把 2 留作数据量起来后的升级路径。**理由：与现有 `correction_translator` 架构兼容、改动最小、可解释、可分阶段验证。

**结构建议**（起点，按数据量调整）：

```
输入: T ≤ 16 帧, F ≈ 40 维
  → Linear(F → 128) + LayerNorm
  → Bi-GRU × 2 (hidden 128, 双向 → 256)
  → Linear(256 → 27) + log_softmax
参数量: ≈ 400K (fp32) → int8 量化后 ≈ 120KB
```

- **双向**必须有（"value / vampire"那类空间相似词只能靠上下文区分）；
- 加 **user embedding / 设备条件**（IMK 数据里就有 user index、age、device type）：个人偏移与握持姿势是稳定特征，比事后减中位数更有效；
- 可选：**蒸馏成 per-user 混淆矩阵**（26×26 + ε 行）作为无模型时的快速回退 —— 它就是 Gboard 的 `C` transducer。

**延迟预算**：T ≤ 16、hidden 128 的 Bi-GRU 在中端 ARM 上单次推理 < 1ms；MNN 已在项目内（`libmnn_jni.so`），复用现成通路。

### 3.3 解码：在 Rime prism 上做加权 beam search

代价来自 NSM：

```
状态 = (prism trie 节点, 输入位置 t, 已用编辑数 e)
代价 = Σ 替换: −log p_NSM(char_t)          （NSM 后验）
     + 插入: cost_ins                      （漏键：标定）
     + 删除: cost_del                      （多键：标定，或用 ε 后验）
     + 换位: cost_trans                    （标定）
剪枝: max_edits(默认 2) / beam width(8–16) / 累计代价上限
输出: top-K (syllable_id / 码, 累计 log 代价, 消耗长度)
```

**关键剪枝**：
- **只在"该位置精确匹配数为 0"或"原串不可切分"时展开搜索** —— 正常输入零开销，也天然防误纠；
- 现有 `syllabifier.cc:136-152` 是**无条件** `ToleranceSearch`，这是最大的浪费。

**代价标定**：`cost_ins / cost_del / cost_trans` 不要拍脑袋。用 §4 的日志做极大似然或网格搜索标定（对每类真实错误统计"用户实际做了什么"）。

**不复活 `EditDistanceCorrector`**：它被双重 `#if 0`（`corrector.cc:293` 组件创建 + `dict_compiler.cc:517` 构建 `.correction.bin`），需要额外资产；加权 beam 可直接在**现有 prism trie** 上跑，零新资产、零词典编译改动。

### 3.4 融合：把 NSM 分数注入 credibility

v1 发现的注入点依然正确，只是分数来源换了：

```
// syllabifier.cc:29  现状：写死
const double kCorrectionCredibility = -4.605170185988091;  // log(0.01)

// 目标：NSM 累计 log 似然比
props.is_correction = true;
props.credibility = nsm_loglik_ratio(segment_pos, syllable);
```

下游全自动：

```
credibility ─► spelling.cc:11 Compose 累加（多处纠错代价叠加）
           ─► dictionary.cc:174  entry->weight = e.weight − log(1e8) + chunk.credibility
           ─► script_translator.cc:714  quality = exp(weight) + initial_quality + quality_len/full_code_length
           ─► 引擎正常排序 / uniquifier / simplifier / 整句组装
```

**这一处是整个方案"无缝"的支点**：不新增 translator、不改候选管线、不引入 `quality − 0.5` 这类经验值。落点明确偏向邻键 → 惩罚小 → 纠错候选自然靠前；落点还在原键格 → 惩罚大 → 自动被压到正常候选之后。**不需要任何 margin 门。**

**拼音 / 五笔分别怎么接**：

- **拼音**：`translator/enable_correction: true` 打开既有钩子（`script_translator.cc:232` → `Syllabifier::EnableCorrection`），纠错音节作为正常边进音节图。
  - 必须**禁止对 abbrev 派生键纠错**（`pinyin_simp` 的 `speller/algebra` 有 `abbrev/^([a-z]).+$/$1/`，`z→x` 这类简拼纠错毫无意义）；
  - 与**模糊拼音**同在音节层放宽，需要互斥或优先级。
- **五笔**：`table_translator` 目前**没有**纠错钩子（走 `LookupWords` + `MakeSentence` 里的 `CommonPrefixSearch`），需开对等口子；五笔 prism 键就是整码/字码，**同一套加权 trie 搜索完全适用**。
- **`max_corrections_`**：`script_translator.cc:212` 硬编码 4，改为可配。

### 3.5 候选呈现

`is_correction` 已沿路径传播（`script_translator.cc:451-464`），直接用它：
- comment 显示"原码 → 纠错码"；
- UI 可选"纠错候选不显示 / 折叠"；
- 去掉现有写死的中文 comment `"纠错"`（i18n 隐患）。

---

## 4. 数据采集与训练数据工程（成败所在）

**整个方案最重要的一环**，也是现有实现完全缺失的一环。

### 4.0 核心判断：采集不是一个"日志开关"，是一个产品功能

现状是：`KeyTapLogger` 挂在**开发者选项**里（`DeveloperScreen.kt:138-166`），默认关闭，文案写着"开启后记录每次按键的触摸坐标"+"不上传、不含输入内容"。这意味着：

- 普通用户**永远看不到、也不会开**这个开关 → 真实用户数据量为 **0**；
- 采集逻辑与训练需求**从未对齐**（缺关键标签，见 4.2）；
- 采集的隐私承诺**与实现不符**（见 4.6，这是必须先修的合规问题）。

Gboard 的 NSM 之所以能训出来，靠的不是"日志开关"，而是**产品化的数据闭环**：自动更正被接受/被改回，天然就是标注好的正负样本，用户零感知、零额外操作。Xime 要复制的是这个**机制**，不是"打开日志"。

**因此本章的设计目标是：让用户在完全正常打字的情况下，自动产出可直接训练的样本——不需要标注、不需要额外操作、不泄露输入内容。**

### 4.1 现有资产（能复用的部分）

`KeyTapLogger`（180 行）已经把以下事件全量落盘到 `filesDir/logs/key_tap.jsonl`：

| 事件 | 字段 | 对 NSM 的价值 |
|---|---|---|
| `tap` | `key`, `lx/ly`（键内局部坐标）, `bl/bt/bw/bh`（键矩形）, `kl/kt/kw/kh`（键盘矩形）, `d`（密度） | **NSM 的输入特征**，质量不错 |
| `cmp` | `in`（输入串）, `pre`, `cmt`（上屏增量）, `a`（ascii）, `c`（候选数组 `{t,c}`） | 对齐、候选采纳判定 |
| `del` | `in`（退格前输入串）, `pe` | **纠错信号**（用户确实打错了） |
| `commit` | `tx`（上屏文本）, `p`（是否粘贴） | **真值**（但也是隐私风险源，见 4.6） |
| 公共 | `v`（格式版本）, `seq`, `t`（时间戳）, `s`（schema id） | 切分、去噪、时序特征 |

**已经做对的三件事**（不要推翻）：

1. **"记录全部原始事件，不预过滤"**（`:25-26` 的注释）—— 错误分型在离线做，规则可迭代重跑。这是正确的数据工程纪律。
2. **单线程 executor 异步写 + 异常全吞**（`:53-55`、`:166-168`）—— 采集绝不能影响输入。
3. **`.jsonl` 而非 `.log`**（`:28`）—— 避开 `FileLogger` 轮转清理。

### 4.2 真实缺口：现有日志训不出 NSM

我逐字段核对了采集链路，**缺的不是"数据量"，是"标签"和"上下文"**。按重要性排序：

| # | 缺口 | 后果 | 补法 | 位置 |
|---|---|---|---|---|
| **1** | **没有候选选择事件** | 不知道用户选了第几个候选 → **纠错采纳率、纠错候选被拒、首选被改全部无法计算**。这是 Gboard 最核心的训练信号，现状完全没有 | 新增 `e=sel` | `ImeKeyRouter.kt:1090/1391/1456/1536`（四个 `selectCandidate*` 入口，**都没接 logger**） |
| **2** | **没有上屏后修改信号** | 无法算 **WMR**（Gboard 的线上主指标），也无法知道"纠错上屏后用户又改回去了"（最强负样本） | 新增 `e=post`（commit 后 N 秒内的组合外退格/重输） | `XimeInputMethodService.kt:3419` 附近 + 组合外退格路径 |
| **3** | **没有会话 id** | 只能靠 `commit`/`del` 边界猜会话；跨输入框、跨应用、方案切换、键盘重建全部混在一起 → 切分噪声大 | 每行加 `sid`（会话递增 id）+ 会话起止事件 | `KeyTapLogger.write()` |
| **4** | **没有 dwell（按压时长）** | dwell 是区分"轻扫误触"与"认真按键"的强特征，也是子帧插值（3.2 的 CTC 备选方案）必需 | `tap` 加 `dw` | `KeyButton.kt:626-635 emitClick`（需在 down 时记时间戳） |
| **5** | **没有布局快照** | 离线无法重建完整 26 键几何。`correction_geometry.cc:12-39` 硬编码 26 键心就是历史遗留 | 布局变化时写一条 `e=layout`（layoutId、行数、键宽高、单手模式、键盘高度、fontScale） | `KeyboardLayout.kt:277`（已在上报 `keyboardBounds`，扩一下） |
| **6** | **被手势取消的按键没记** | `emitClick` 里 `if (swiped \|\| gesturePeakDx >= threshold) return`（`KeyButton.kt:631`）直接丢弃 → "按了但被判成滑动"这类**误判样本全丢**，而这正是手势误触的黄金负样本 | 新增 `e=tapx`（按下坐标 + 取消原因） | `KeyButton.kt:626-635` |
| **7** | **纠错候选的展示位置没记** | `promoteCorrectionCandidates`（`ImeKeyRouter.kt:79-91`）会重排候选，但日志记的是**引擎序**（`result.candidates`）→ 离线看到的顺序与用户看到的不同，位置特征全错 | `cmp` 的候选加 `i`（引擎索引）与 `di`（展示索引） | `ImeKeyRouter.kt:48-51`（在 promote **之后**记录，或同时记两套） |
| **8** | **32MB / 20 万行滚动** | 只够 **约 6 天**（估算见 4.5），且 trim 时 `file.readLines()` 把 32MB 全读进内存（`:177`）→ **OOM 风险** | 改流式截断；引入"选择性保留"（4.5） | `KeyTapLogger.kt:172-179` |
| **9** | **没有采集健康度监控** | 采了多久、有多少可用样本、字段是否为空，全靠手动翻日志 | 开发者页加一行统计 | `DeveloperScreen.kt` |

> **第 1 项是致命的**。没有 `sel` 事件，就只能知道"用户最终上屏了什么"，不知道"候选栏里发生了什么"。Gboard 的整个半监督闭环建立在"自动更正被接受 / 被改回"上——这两个信号在 Xime 现状里**一个都没有**。

### 4.3 采集的三层模型（设计骨架）

不要在原始事件上直接做训练。分三层，各层职责清晰、可独立重跑：

```
L1 原始事件层（raw）      filesDir/logs/key_tap.jsonl
   目的：忠实记录，永不加工，滚动保留（32MB / ~6 天）
   事件：tap / tapx / cmp / sel / del / post / commit / layout / ses（会话起止）
   纪律：全量、不过滤、异常全吞、绝不阻塞输入

        │  后台聚合（WorkManager：充电 + 空闲 + 键盘收起后）
        ▼

L2 会话样本层（session）   filesDir/corrector/samples/*.bin（或紧凑 jsonl）
   目的：把 raw 切成"一次输入会话 = 一条训练样本"，并**自动打标签**
   内容：会话元信息 + tap 序列特征 + 意图编码串 + 编辑操作序列 + 标签
   保留：选择性保留（错误会话全留 / 干净会话抽样），长期累积（数月）
   脱敏：**不含任何汉字文本**（见 4.6）

        │  导出（用户主动）/ 端上训练
        ▼

L3 训练集层（dataset）     离线训练用
   目的：与训练脚本直接对接
   格式：每条 = (特征张量 T×F, 标签序列, 权重/质量标记)
```

**为什么必须分层**：`raw` 会被滚动覆盖（32MB），但 `session` 是长期资产；标签规则会迭代（今天认为的"漏键"明天可能重判），`raw` 让你能**重跑规则**，但只有 `session` 累积到一定量才值得训。

### 4.4 L2 会话切分与自动标签（零人工标注）

**会话定义**：从"组合开始"到"上屏或清空"的一段连续事件。

切分规则（按优先级）：

1. 遇到 `commit` / 清空 / 方案切换 / 输入框切换（`onStartInputView`）/ 键盘重建 → **结束当前会话**；
2. 相邻 tap 间隔 > 5s → 强制切分（用户走神了）；
3. 遇到 `e=layout`（布局变化）→ 切分（几何不可比）。

**自动标签构造**（对应 Gboard 的"交互信号半监督"）：

1. **真值编码串 = 会话结束时用户最终接受的输入串**（`commit` 前最后一次 `cmp.in`）。
   - ⚠️ 关键：**不是"标准拼音"**。用户经常故意打简拼，所以标签是"用户想打的编码"；NSM 学的是"触点 → 用户意图编码"的映射，简拼/全拼的语义交给 Rime。
2. **对齐**：用带权编辑距离把 `tap` 的按下字母序列对齐到真值编码串 → 得到每个 tap 的意图字符标签，以及 **ε（多按）**与**缺失（漏按）**位置。
3. **正样本**：无 `del`、直接 `commit` 的会话（用户满意）。
4. **负样本 / 难例**（信息量远高于正样本，**必须全量保留**）：
   - 出现 `del` 的会话 → 被退掉的部分确实打错了，是纠错的黄金样本；
   - `sel` 选中的是**纠错候选**（comment 标记）→ **强正样本**；
   - `cmp.c` 里出现过纠错候选但用户没选、随后 `del` 重打 → **强负样本**；
   - `post` 事件显示上屏后被改回 → **纠错失败，最强负样本**（直接对应 WMR）。
5. **去噪**：剔除粘贴（`p=true`）、ascii 模式、T9/反查、方案切换中的会话、极短会话（< 2 键）、`tapx` 占比过高的会话。
6. **置信度**：每条样本带一个 `q`（0~1）。规则冲突时降权而不是丢弃，训练时按 `q` 加权。

**用户零操作**：以上全部由后台聚合完成，用户不需要标注任何东西——这正是"正常使用中采集"的核心含义。

### 4.5 存储预算与选择性保留（数据量实测估算）

按现有字段实测单行体积：

| 事件 | 单行约 | 一次 10 键拼音会话 |
|---|---|---|
| `tap` | ~150 B | 10 行 ≈ 1.5 KB |
| `cmp`（8 候选） | ~450 B | 10 行 ≈ 4.5 KB |
| `del` / `commit` / `sel` | ~120 B | 2~4 行 ≈ 0.5 KB |
| **合计** | | **≈ 6.5 KB / 会话** |

重度用户日均约 800 次多键组合会话 + 大量单键（英文/符号/数字）会话 → **≈ 5~6 MB/天**。

**结论：32MB 只够约 6 天，20 万行只够约 9000 次会话。**这个量级：
- 够做**统计与评测**（P0 足够）；
- 够做**单用户个性化微调**；
- **不够训通用 NSM**（需要几十万条会话）。

因此 L2 必须做**选择性保留**（主动学习思路）：

```
保留策略（配额制，例如总上限 200MB / 约 300 万条会话）
  ├─ 难例（del / 纠错采纳 / 纠错被拒 / post 修改）：100% 保留
  ├─ 罕见键位组合、罕见方案、低频字符：100% 保留
  ├─ 干净正样本：按 1/10 抽样保留（信息量低，避免淹没难例）
  └─ 丢弃：粘贴、ascii、密码框、超短会话、q 过低
```

**为什么抽样干净样本**：NSM 的难点在错误建模，干净样本只需要足够覆盖"正常落点分布"。1/10 抽样后仍能给出稳健的落点分布估计，却把存储让给难例。

### 4.6 隐私与合规（必须先修，这里有一个现存的实现问题）

**⚠️ 现状与文案不符**：`DeveloperScreen.kt:161-162` 的说明文字是"**不上传、不含输入内容**"，但实现里：

- `recordCommit` 写入 `tx` = **上屏文本原文**（最多 256 字符，`:145`）；
- `recordComposition` 写入 `c` = **候选文本数组**（`:119-126`）。

也就是说日志里**确实含有用户输入的完整内容**（可能是聊天内容、搜索词、甚至误输入的密码）。文案与实现不一致，这是必须先修的合规问题，不是设计选择。

**好消息：NSM 训练根本不需要汉字。** NSM 只学"触点 → 意图字母"，标签是**编码串**（`cmp.in`，纯字母）。因此：

| 字段 | 训练是否需要 | L2 处置 |
|---|---|---|
| `cmp.in`（输入编码串，纯字母） | ✅ 必需（真值标签） | 保留 |
| tap 几何、时间、布局 | ✅ 必需（特征） | 保留 |
| 编辑操作（del/sel/post） | ✅ 必需（标签） | 保留 |
| `commit.tx`（上屏汉字） | ❌ **不需要** | **丢弃**，只留长度与是否粘贴 |
| `cmp.c[].t`（候选汉字） | ❌ **不需要** | **丢弃**，只留 comment 类型（是否纠错）与索引 |
| `cmp.pre`（preedit，含汉字） | ❌ 不需要 | 丢弃 |
| 应用包名 / 输入框类型 | ⚠️ 仅用于"密码框排除" | 不记录包名，只记 `isPassword` 布尔 |

**L2 样本因此天然不含任何汉字文本** —— 这比"加密存储"更彻底，是结构性保证。

**必须补的采集红线**：

1. **密码框完全不采集**：`onStartInputView` 读 `EditorInfo.inputType`，命中 `TYPE_TEXT_VARIATION_PASSWORD` / `VISIBLE_PASSWORD` / `WEB_PASSWORD` 时，整段会话不写 L1（连 raw 都不写）；
2. **三档模式，默认"关"**（现状默认关，正确，保持）：
   - **关**（默认）：不采集；
   - **仅本机**（推荐给尝鲜用户）：采集 + 端上训练，**数据永不出设备**；
   - **贡献数据**（显式 opt-in）：允许导出/上传脱敏后的 L2 样本（无汉字、无包名、无原始时间戳——时间戳归一化为会话内相对毫秒）；
3. **一键删除**：设置里提供"清除全部纠错数据"（L1 + L2 + 端上模型权重）；
4. **可撤回**：关闭开关即刻停止写入，并可选清理历史；
5. **透明说明**：把开关从"开发者选项"提到**设置 → 输入 → 纠错**下，文案如实写明"记录按键坐标与按键顺序，用于在本机改进纠错；不含输入的文字内容；不会上传"（**"仅本机"档**）或"不含文字内容，可能导出脱敏数据用于训练"（**"贡献"档**）。

**关于端上训练**：优先做**本机轻量微调**（per-user 混淆矩阵 / 落点偏移 / 小 adapter），原始触点不出设备。若未来做联邦或聚合训练，必须显式 opt-in 且只传梯度/统计量。个性化产物存 `filesDir`，**不进 APK**（避免把某个人的偏移带给所有人）。

### 4.7 导出与训练闭环（两条路）

**路线 A：离线集中训练（先走这条）**

```
开发者本人 / 贡献用户
  └─ 设置 → 纠错 → 导出训练数据
       └─ 打包 L2 样本 → zip（无汉字）→ 系统分享 / SAF 另存
            └─ 训练机：python 脚本读样本 → 训 Bi-GRU → 量化 int8 → 产出 nsm.mnn
                 └─ 替换 assets/corrector/channel.mnn（注意 F-Droid scanignore，见 §9）
```

现有 `LogViewerViewModel` 已有 `.jsonl` 的查看/分享/删除能力（`:79-80`、`:161` `shareLogFile`），**导出入口可直接复用**，不必新造。

**路线 B：端上增量学习（P3）**

```
L2 样本累积 → 充电+空闲时 WorkManager 触发
  └─ 本机微调：更新 per-user 混淆矩阵 / 落点偏移 / 小 adapter
       └─ 写回 filesDir/corrector/personal_*.bin
            └─ 推理时与通用 NSM 融合（用户条件特征）
```

这条路线让**每个用户自己的数据立刻改善自己的体验**，是 Xime 相对 Gboard 的差异化优势：小众输入法没有百万用户，但可以给每个用户做专属适配。现有 `CorrectionPriors.kt`（456 行，`personal_offset.json` 落点自校准）已经是这个思路的雏形，**保留并升级**即可。

### 4.8 冷启动：没有用户数据时怎么办

按 Gboard 的演进顺序：**先用合成数据训一版，再上真实数据**。

1. **合成数据**：公开拼音/五笔语料 → 生成编码串 → 按**真实键盘布局**（从 `e=layout` 快照取真实键宽高，不用硬编码）→ 注入噪声模型（各向异性高斯 + 邻键误触 + 漏键/多键/换位）采样触点 → 训 NSM v0；
2. 噪声模型参数先用现有 `personal_offset.json` 的统计量（σx/σy、各键偏移）初始化；
3. **这一版不会比现有高斯核好太多**，但它是可迭代的起点，且训练管线先跑通；
4. **半监督自训练**：合成模型 → 对真实无标注 tap 序列预测 → 高置信度伪标签 → 迭代（用 `sel`/`del` 信号做一致性校验）。

### 4.9 采集健康度监控（防止"采了半年发现不能用"）

在开发者页加一个只读统计面板，每次开关变化/每天首次启动刷新：

| 指标 | 含义 | 红线 |
|---|---|---|
| raw 文件大小 / 行数 / 最老时间戳 | 采集是否在跑 | 开启 1 天后仍为 0 → 采集坏了 |
| 有效会话数（切分后） | 真实数据量 | — |
| 难例占比（del/sel纠错/post） | 信息量 | < 3% 说明标签构造有问题 |
| 字段缺失率 | 各字段 null 比例 | 关键字段（lx/ly/dw/in）> 1% → 采集 bug |
| 密码框排除次数 | 合规自检 | 应 > 0（否则排除逻辑没生效） |
| L2 样本总量 / 存储占用 | 长期资产 | 逼近配额时提示 |

**这条不是可选的**：数据采集最常见的失败模式是"以为在采，其实字段全是 null"，没有监控就要等到训模型时才发现。

### 4.10 采集改造清单（按落地顺序）

| 优先级 | 改动 | 文件 |
|---|---|---|
| **P0-1** | 修隐私文案与实现不符（要么删 `tx`/候选文本，要么改文案） | `KeyTapLogger.kt:145`、`:119-126`；`DeveloperScreen.kt:161-162` |
| **P0-2** | 密码框排除 | `XimeInputMethodService` 的 `onStartInputView` |
| **P0-3** | 加 `e=sel` 候选选择事件（**最关键标签**） | `ImeKeyRouter.kt:1090/1391/1456/1536` |
| **P0-4** | 加会话 id `sid` + 会话起止事件 | `KeyTapLogger.write()` |
| **P0-5** | `tap` 加 `dw`（dwell）；`emitClick` 早退分支加 `e=tapx` | `KeyButton.kt:626-635` |
| **P0-6** | `cmp` 候选加展示索引 `di` | `ImeKeyRouter.kt:48-51`（promote 之后记录） |
| **P1-1** | 加 `e=layout` 布局快照 | `KeyboardLayout.kt:277` |
| **P1-2** | 加 `e=post` 上屏后修改（WMR） | `XimeInputMethodService.kt:3419` 附近 |
| **P1-3** | 修 trim 的 `readLines()` OOM 风险（改流式截断） | `KeyTapLogger.kt:172-179` |
| **P1-4** | L2 聚合器（WorkManager）+ 选择性保留 + 脱敏 | 新增 `correction/SampleBuilder.kt` |
| **P1-5** | 导出入口（复用 LogViewer 分享能力）+ 健康度面板 | `LogViewerViewModel.kt`、`DeveloperScreen.kt` |
| **P2-1** | 开关从开发者选项提到"设置 → 输入 → 纠错"，三档模式 | 设置页 |

**P0 全部是低风险、纯增量改动**，不碰纠错算法本身，却决定了后面所有阶段有没有数据可用。

---

## 5. 为什么不做端到端出词（不照搬 IMK 的 SA-NCD）

IMK 是**无键盘**场景，只能端到端出字符。Xime 端到端出词会丢掉：

| 丢掉的东西 | 后果 |
|---|---|
| Rime 词典（拼音音节表 / 五笔码表） | 出词不受码表约束，五笔/双拼/自定义方案全部失效 |
| 用户词典与调频 | 用户词、个性化词频全部失效 |
| 整句组装（poet / grammar） | 长句质量下降 |
| 方案自定义（模糊拼音、lua 扩展、filter 链） | 与用户的方案配置冲突 |
| `uniquifier` / `simplifier` 既有语义 | 候选去重与排序行为突变 |

**正确姿势就是 Gboard 的 `C∘L∘G`**：神经模型只当 `C`（空间/键混淆），`L` 和 `G` 必须是 Rime。

**可选增强（不是现在）**：IMK 的 semantic decoder / Gboard 的 post-correction 可作为**候选排序微调**（小 reranker，输入候选 + 上下文，输出微调分），但**绝不产出词**。留到 P4。

---

## 6. 现有实现怎么改

### 保留并改造

| 组件 | 处置 |
|---|---|
| `correction_translator` | **不退役**，改造成"NSM 后验 → Rime 拼写代价"的适配层 + trie 解码器；去掉 `margin` / 三档投影门 / 方向先验 / `dead_end_len` |
| `CorrectionPriors.kt` 端上自校准 | 保留，但**降级为 NSM 的用户条件特征 / 冷启动噪声模型**，不再是主路径 |
| `KeyTapLogger` | 保留并加强（`dwell`、`dt`、方案 id、候选采纳标记），成为训练数据源 |
| MNN 通道（`correction_channel.cc`） | 保留 MNN，但**重写加载纪律**（现有 dlopen + dlsym 有 SIGSEGV 历史，必须一次性初始化 + 判空 + 失败降级到纯几何核） |

### 替换

| 现状 | 替换为 |
|---|---|
| `channel.mnn`（TSI 训练的逐位置 MLP，36KB，默认关闭） | 自训 NSM（Bi-GRU，int8 ≈ 120KB），标签来自本项目日志 |
| 各向异性高斯核 + 方向先验（TSI 英文分布） | NSM 后验（几何与认知错误统一由数据学） |
| `quality = exp(weight) − 0.5` | `credibility` 注入（与 Rime 同域） |
| 15 个配置键 | 收敛到：`enable_correction` / `max_edits` / `geometry`(auto/off/model) / `max_candidates` / `penalty_scale` |
| `TapsFor` 尾部对齐（`matched*2 ≥ n`） | 按 composition **位置索引**的证据表（缺失即退化，几何退化为"仅按下键 one-hot"） |

### 删除

- `GetCorrectionSchemaPatches()`（死代码）与 `correction_jni.cc` 里第二套注入 —— 参数表只留一处；
- `correction/mode`（读了不用）；
- `wubi_freq.bin`（803KB）：语言项应来自 Rime 词典/用户词典，不再外挂词频包（这是"语言侧交给 Rime"的前提）。

---

## 7. 迭代路线

| 阶段 | 内容 | 验收 |
|---|---|---|
| **P0 数据采集与评测**（最高优先） | ① 修隐私文案与实现不符 + 密码框排除（合规前置）；② 补 `sel` / `sid` / `dw` / `tapx` / `di` 五类缺失事件；③ L2 聚合器 + 选择性保留 + 脱敏；④ 健康度面板；⑤ 离线评测器（CER / WMR / 召回 / 误纠 / 延迟）；⑥ 统计四类错误占比 | 采集跑通且字段缺失率 < 1%；能出基线数字；**先有指标再动模型** |
| **P1 合成数据 NSM v0** | 布局几何（用 `e=layout` 真实快照）+ 噪声模型合成数据 → 训 Bi-GRU → 接入 trie 解码（无几何也能跑） | 离线指标 ≥ 现有高斯核；延迟 < 1ms |
| **P2 真实数据微调 + credibility 注入** | 用 L2 累积的真实样本微调；打通 `syllabifier` credibility 注入；拼音开 `enable_correction`；`max_corrections` 可配；候选标记 | 召回升、误纠不升；**拼音长句能纠**（当前结构做不到） |
| **P3 五笔 + 个性化** | `table_translator` 纠错钩子；user embedding / 混淆矩阵蒸馏；端上轻量微调（路线 B） | 五笔/拼音双场景达标 |
| **P4 增强（可选）** | RNN-T 替换逐位置后验；候选 reranker（IMK semantic decoder 思路）；NN-LM 风格动态搜索空间（EMNLP 2024 思路） | 与 P3 对比有明确增益才上 |

**每阶段独立可验证、可回滚。P0 之前不要训模型** —— 没有指标，训出来也不知道好坏。

---

## 8. 评测指标

**离线**（同一份日志可重复跑）：

| 指标 | 定义 |
|---|---|
| **CER / WER** | 触点序列 → 编码串的字符/词错误率（NSM 本身的质量） |
| **纠错召回率** | 真实打错（`del` 佐证）且最终上屏的词中，纠错能在前 1 / 前 3 候选给出 |
| **误纠率** | 原码本有正确候选、纠错却抢占或干扰的比例（**优先级高于召回**） |
| **WMR**（Words Modified Ratio） | Gboard 用的线上指标：上屏后被用户修改的词比例 |
| **纠错候选占比** | 每百次输入产生多少纠错候选（防泛滥） |
| **每键延迟 P95/P99** | `Query` + NSM 推理总耗时（性能红线） |
| **四类错误分布** | sub / del / ins / trans 占比 → 决定 `max_edits` 与代价标定 |

**在线**：WMR、纠错采纳率、上屏后修改率。

---

## 9. 风险与对策

| 风险 | 对策 |
|---|---|
| **数据量不足**（冷启动） | 合成数据先训 v0；真实数据只做微调；必要时用公开语料 + 布局几何增广 |
| **开纠错会关 incremental**（`script_translator.cc:251`） | 让纠错只在"无精确匹配"处介入，尽量保住增量；否则量化增量关闭对拼音候选稳定性的影响 |
| **拼音 abbrev/derive 放大误纠** | 禁止对 abbreviation 派生键纠错；单字母音节不参与纠错；与模糊拼音互斥或定优先级 |
| **CTC 在漏键场景不可行**（`T < L`） | 用"逐位置后验 + 显式编辑代价"解码（推荐），或 RNN-T |
| **MNN dlopen 崩溃史** | 一次性初始化 + 严格判空 + 失败降级到纯几何核；禁止空函数指针调用 |
| **与上游 librime 分叉** | 改动收敛成最小 patch 集并单独记录（已有 `librime-t9` fork 先例）；优先扩展而非替换 |
| **隐私** | 端上训练优先；原始触点不出设备；联邦/聚合需显式 opt-in |
| **模型进 APK 的体积与合规** | 通用模型可进 APK（不含个人信息）；个性化产物只存 `filesDir` |
| **F-Droid 二进制检查** | `assets/corrector/*.bin` 曾被 scanner 报 `Found binary`（issue #1282 相关）；新增模型文件需评估 `scanignore` |

---

## 10. 立刻可做的三件事

1. **先补采集，别的都往后放**（不需要任何模型）：
   - **合规先行**：修 `commit.tx` / 候选文本与"不含输入内容"文案不符的问题，加密码框排除 —— 这是唯一有时间压力的一项；
   - **补 `e=sel` 候选选择事件** —— 没有它，纠错采纳率/被拒率全部算不出来，Gboard 那套半监督闭环无法启动；
   - 顺手补 `sid`（会话 id）、`dw`（dwell）、`tapx`（被手势取消的按键）。
   - 做完这四项，**开启开关正常打字一周**，就能拿到第一批可用样本。
2. **开原生纠错当 baseline**：`pinyin_simp.schema.yaml` 加 `translator/enable_correction: true`（零代码改动），真机感受 `NearSearchCorrector` 的水平，作为 NSM 的对照组。
3. **修 `dead_end_len` 对拼音的误判 + 删死代码**：低风险、立即收益，且是 P2 改造的前置。

> **顺序很重要**：不要先训模型。现有日志缺 `sel`、缺会话 id、含汉字文本，直接拿去训会得到一堆无法评估的样本。**先把采集修对，再让数据自己长出来。**

---

## 11. Gboard 18.6.3 实机结构分析（2026-12-05）

### 11.0 方法与边界

对象：`com.google.android.inputmethod.latin`，`versionName=18.6.3.1002251336-release-arm64-v8a`，`versionCode=176071766`（minSdk 32 / targetSdk 37）。

**只做结构与架构观察**：APK 目录构成、原生库依赖与导出符号、二进制内的源码路径字符串与 protobuf 描述符、段大小分布。**没有提取、也不会使用 Gboard 的任何模型权重或私有资产** —— 那是别人的专有资产，且不符合 F-Droid 合规要求。分析产物仅用于校准 Xime 的设计取舍。

**证据强度分级**（下文标注）：
- **【实证】** 直接来自文件/符号/字符串，可复现；
- **【推断】** 由命名与组合关系合理推断，可能有偏差。

### 11.1 总体构成【实证】

| 项 | 数值 |
|---|---|
| `base.apk` | 87.7 MB |
| `lib/arm64-v8a/` | 34.5 MB（14 个 `.so`） |
| └ `libintegrated_shared_object.so` | **34.0 MB**（单体原生库） |
| 　 ├ `.text` | **23.24 MB**（机器码） |
| 　 ├ `.rodata` | 4.00 MB |
| 　 └ 其余（`.eh_frame` / `.data.rel.ro` / `.rela.dyn` / `.bss`） | ~6.7 MB |
| 导出动态符号 | 160 个（113 个 `Java_*` JNI 入口） |
| 二进制内可还原的源码路径 | **578 条** |
| `keyboard.decoder.ufc.*` 用户特征 proto | **60 个** |
| `assets/` | 仅主题/表情/gif，**无模型文件** |
| `res/iZX.dict` | 6.2 MB，**xz 压缩**词典 |
| `res/7Yz` | 3.1 MB，**OpenPecha 藏文 n-gram LM**（MIT 许可，文本头部可读） |

**关键结论【实证】：模型不内嵌在 APK 里。** 二进制中找不到 TFLite flatbuffer 魔数（`TFL3` 命中 0 次），而加载路径字符串明确是从文件 mmap：`%s.tflite`、`/model.litertlm`、`Failed to mmap model from stream: path = %s`、`Failed to open the model file by mmap. Please ensure that your model file is on local disk.`。34 MB 几乎全是**代码**（TFLite/LiteRT 运行时 + FST 引擎 + 解码器 + protobuf）。

> **对 Xime 的意义**：模型与 APK 解耦，可独立更新。但 Xime 面向 F-Droid / 离线场景，不宜依赖私有下载服务 —— 建议**通用模型内置 APK + 可选的本地替换机制**（见 §11.9 修正 5）。

其余 13 个 `.so` 都是小体积 JNI 桩（18.5 KB 量级）：`libscam_{scorer,partition,partitioner}.so`、`libgrammar-checker_jni.so`、`libexpressive_concepts_model_less_predictor_jni_native.so`、`libfilterframework_jni.so` 等。

### 11.2 解码器架构：`decoder/` 目录全貌【实证】

从二进制还原的 `inputmethod/keyboard/decoder/` 子目录文件数：

```
featurepool        66   特征工程（最大模块）
nebulae            44   训练数据物化 + 离线指标
fst                40   FST 解码（C∘L∘G 主体）
runtime5           36   生产解码运行时（含 keycorrection/）
metrics_aggregation 28  端上指标聚合
userfeaturecache   20   用户特征缓存（个性化数据层）
neural_decoder     20   神经解码器（NSM / tap search / n-gram trie）
dual               18   seq2seq + attention 解码器
crank              17   独立推理引擎框架（TFLite 模型调度）
spelling           15   拼写检查/纠错
autocorrection     15   纠错决策（trigger + rank）
neural_search_space 14  NN-LM 动态搜索空间（EMNLP 2024 已上线）
tnt                 8   TNT 解码器 + TNT 空间模型
base / p13n / lm    7/6/6
inputprocess / inputminer / inputcontext / proto / inputmetrics  4/4/3/3/3
postcorrection / custom_ops / concurrent  2/2/2
```

**`fst/` 里 2017 年博客的结构仍然在【实证】**：

- `bikey/bikey-model.cc` —— 就是那个 **bi-key key-to-key transducer**（`C`）；
- `char-to-word-fst.cc` —— `L`；
- `fst-keyboard-decoder.cc`、`two-stage-decoder.cc`、`keyboard-weight-combiner.cc`、`weight-discounter.cc`；
- `dynamic-lm-rescoring-model.cc`、`multi-dynamic-rescoring-lm.cc`、`multiple-keyboard-rescoring-lm.cc`、`subword-rescoring-lm.cc` —— **重打分 LM** 是主流做法；
- `neural/neural-rescoring-model.cc`、`neural/tflite_model.cc`、`neural/tflite_multi_graph_rnn_lm_model.cc` —— **TFLite RNN-LM 重打分（多图）**；
- `dynamic-words-fst.cc`、`domain-lm-manager.cc`、`subword-completions.cc`、`next-word-predictor.cc`；
- `spatial-model-features.cc`。

**`neural_search_space/` 证实 EMNLP 2024 那篇已进生产【实证】**：`nn-fst.cc` / `nn-fst.h`、`nn-fst-modifier.cc`、`nn-decoder-graph.cc`、`nn-compose.cc`、`nn-composite-lm.cc`、`nn-lm-rescoring-lm.cc`、`nn-lm-scorer.cc`、`rnn-lm.cc`、`nn-next-word-predictor.cc`、`nn-keyboard-decoder.cc`。

**`runtime5/` 是 tap 打字的 生产路径【实证】**，其中 `keycorrection/` 是最值得学的目录：

```
keycorrection/key-correction-manager.cc
keycorrection/key-correction-sentence-piece-decoder.cc   ← SentencePiece 解码
keycorrection/key-correction-spatial-model.cc            ← 空间模型
keycorrection/key-correction-tflite-smartkeys-model.cc   ← TFLite "smart keys"
keycorrection/key-correction-tflite-triggering-model.cc  ← TFLite 触发模型
keycorrection/variable-keysize-gaussian-estimator.cc     ← 变键宽高斯估计器
keycorrection/key-correction-visualizer.cc               ← 调试可视化
```

同层还有：`fst/personalized-decoder.cc`（**个性化解码器**）、`fst/streaming-decoder.cc`（**流式/增量解码**）、`fst/dynamic-oov-words.cc`、`userhistory/user-history-learner.cc`（用户历史学习器）、`ufctracker/default-ufc-pcv2-revert-tracker.cc`（**revert 追踪器**）、`revert-transformer.cc` / `delete-transformer.cc` / `commit-transformer.cc` / `key-press-transformer.cc`（变换器流水线）、`blocklist.cc`、`clearcut-logger.cc`、`gesture-revert-adapter.cc`。

> **重要细节【实证】**：`variable-keysize-gaussian-estimator.cc` 说明**高斯并没有被彻底淘汰** —— 它作为空间模型的一个组件与神经模型并存。v2 报告里"高斯 + 规则已被整体替换"的表述需要按 §11.9 修正 1 调整。

### 11.3 神经空间模型 NSM 的真实形态【实证】

`neural_decoder/` 目录：

```
nsm.cc                      ← NSM 本体
ctx_tp_nsm.cc               ← context + touch point NSM
multi_ctx_nsm.cc            ← 多上下文 NSM
neural_keyboard_decoder.cc / neural_keyboard_decoder_models.cc
tap_search.cc               ← tap 搜索（敲击场景）
translit_tap_search.cc      ← 转写 tap 搜索
ngram_model.cc / ngram_score_trie.cc / ngram_word_context.cc
sentencepiece_model.cc      ← SentencePiece
sequence_tracker.cc / inference.cc
tflite_ops/multi_context_uniform_attn.cc
tflite_ops/opt_dynamic_uniform_attn.cc
tflite_ops/opt_multi_context_uniform_attn.cc
tflite_ops/tflite_lookahead_attn.cc
tflite_ops/uniform_attn_no_clear.cc
```

**手势侧的 LSTM 空间打分【实证】**（`i18n/input/engine/gesture/lstm/`）只有三个特征提取器：

```
distance_score_feature_extractor.cc
one_hot_feature_extractor.cc
spatial_score_feature_extractor.cc
```

**这是对 v2 最重要的修正之一**：Gboard 的神经空间模型**不是原始触点端到端**，而是 **LSTM + 精心构造的特征**。`featurepool/` 有 66 个特征 producer，且**带版本迭代**：

- 空间/触点：`spatial-distance-feature-producer`（另有 **v3、v4**）、`spatial-stats-feature-producer`、`touch-points-feature-producer`（另有 **v2**）、`touch-points-distance-feature-producer`、`touch-frame-sequence-feature-producer`、`gesture-feature-producer`；
- 纠错/编辑：`key-correction-feature-producer`（另有 **v2**）、`edit-distance-v2-feature-producer`、`top-k-candidates-edit-distance-v3-feature-producer`、`post-correction-feature-producer`；
- **候选级特征**（v2 完全没提）：`candidate-list-`、`candidate-scores-`、`candidate-text-`、`candidate-type-`、`second-candidate-scores-`、`scores-delta-`、`top-k-candidates-scores-`、`top-k-candidates-text-`、`top-k-candidates-spatial-distance-`；
- 语言模型：`main-lm-`、`dynamic-lm-`、`language-model-type-`；
- 用户/行为：`user-history-`、`typing-speed-`、`typing-intervals-histogram-`、`input-pattern-`、`decoder-state-`、`timestamp-`、`train-context-`、`domain-`、`multilingual-`、`physical-keyboard-`、`submission-type-`；
- 词形/字符：`oov-num-`、`char-num-`、`char-sequence-`、`word-form-`、`case-correction-`、`apostrophe-`、`diacritics-`、`grammar-`；
- 统计：`auto-correction-stats-`、`spell-checker-stats-`；
- **合成数据工具**：`impls/utils/typing-simulator.cc`、`impls/utils/key-correction-data-generator.cc`（**直接验证 §4.8 冷启动方案**）。

> **结论**：特征工程仍是核心工作。v2 估的"F ≈ 40 维"方向对，但**低估了两件事**：① 特征要**版本化迭代**（Gboard 的 spatial-distance 已到 v4）；② 除了触点级特征，还有大量**候选级 / LM 级 / 用户级特征** —— 因为下游的 trigger/rank 模型吃的是这些。

### 11.4 纠错决策：trigger + rank 分离（v2 最大的遗漏）【实证】

`autocorrection/` 目录结构一目了然：

```
autocorrection/
├── trigger/                              ← "要不要纠错？"
│   ├── heuristic-trigger-predictor.cc
│   ├── gbm-trigger-predictor.cc          ← 梯度提升树
│   ├── ranked-trigger-predictor.cc
│   ├── federated-trigger-predictor.cc    ← 联邦学习版
│   ├── neural-trigger-model.cc / .h
│   ├── lazy-neural-trigger-model.cc
│   ├── tensorflow/lite/trigger_predict.cc
│   └── trigger-predictor-factory.cc
└── rank/                                 ← "纠错候选排第几？"
    ├── lr-rank-predictor.cc              ← 逻辑回归
    ├── federated-rank-predictor.cc
    ├── neural-rank-model.cc
    ├── fake-rank-predictor.cc
    └── rank-predictor-factory.cc
```

**这是一个与解码器解耦的独立决策层**，每个模型都有多种实现（启发式 / GBM / LR / 神经网络 / **联邦**），通过 factory 切换（对应 `experimental_ints_on_device` 端上实验）。

配套的准则与阈值字符串【实证】：

- `keyboard.decoder.AutocorrectionCriteria`、`keyboard.decoder.AutocorrectionCriteria.SpatialCriteria`、`keyboard.decoder.BaseSpatialParams`；
- `dominate_threshold_for_advantage_over_other_candidates`、`dominate_threshold_for_single_word_completions`、`dominate_threshold_for_single_word_predictions`、`adjusted_threshold`、`ac_revert`；
- `keyboard.decoder.ufc.ACTThreshold` / `AcThresholdFeatureNames`、`keyboard.decoder.ufc.KcThreshold` / `KcThresholdFeatureNames`。

**对 Xime 的直接含义**：误纠控制**不能只靠解码器内部的分数**。Gboard 用了两层：解码器给出带空间分的候选，然后**独立的 trigger 模型**决定"这次要不要纠错"、**rank 模型**决定"纠错候选排第几"。v2 报告只设计了 credibility 注入，缺了这一层 —— 而这恰恰是"误纠率优先于召回"这个指标真正落地的地方。

`postcorrection/` 只有 `trigger/impls/{fake,heuristic}-trigger-predictor.cc` —— 后纠错目前还是启发式【实证】。

### 11.5 数据采集与训练闭环（对 §4 的验证与修正）【实证】

**这一节几乎逐条验证了 §4 的设计，同时补上了两个 v2 没想到的点。**

**(a) 训练标签在解码当时内联捕获 —— v2 没想到【实证】**

```
decoder_state_key_correction_training_label
decoder_state_key_correction_training_prod
getTrainingContextNative / getTrainingContextWithHandleNative
Input text contains ... while training mode is enabled.   ← 解码器有"训练模式"开关
```

Gboard 不是"记日志 → 离线重建标签"，而是**让 decoder state 直接携带 key correction 的训练标签**，并在生产/训练两种模式下分别产出。好处是标签在决策当时就固定了，不受后续日志切分规则影响。

**(b) 三层采集管道与 §4 的 L1/L2/L3 高度吻合【实证】**

| §4 设计 | Gboard 对应物 |
|---|---|
| L1 原始事件 | `input_actions`（`InputProcessUtils_applyInputActions` 可**重放**） |
| L2 会话聚合 | `metrics_aggregation/on_device_session_pipeline.cc` + `session_plugins/` |
| L2 特征统计 | `userfeaturecache/processor/*_processor.cc` |
| L2 训练样本物化 | `nebulae/nativematerializer/impls/*-materializer.cc` |
| L3 离线指标 | `nebulae/metric/impls/{typing-quality, candidate-recall, post-correction-v2, counts-exporter, basis}.cc` |
| 周期任务 | `InputMetricsPeriodicTask_generateInputMetrics` |
| 健康度/计数 | `NebulaeUtils_getCounts`、`NebulaeUtils_checkInputActions` |

**`userfeaturecache/processor/` 就是 §4.5 说的"选择性保留 + 统计"层【实证】**：

```
auto_correction_stats_processor.cc   ← 自动更正统计
typo_stats_processor.cc              ← 错字统计（对应 §4.2 错误分型）
spatial_stats_processor.cc           ← 用户落点统计
kc_threshold_processor.cc            ← 纠错阈值（自适应）
p13n_feature_processor.cc            ← 个性化特征
patterns_processor.cc                ← 打字模式
muse_stats_processor.cc
topics_processor.cc
local_exp_processor.cc               ← 端上 A/B 实验
stats_utils.cc
jni/input_actions_processor_jni.cc
```

**`nebulae/nativematerializer/impls/` 就是 §4.4 的样本构造器【实证】**，且**按场景拆分**：

```
key-correction-materializer.cc          ← 邻键纠错
contextual-tap-typing-materializer.cc    ← 上下文 tap 打字
auto-correction-materializer.cc
post-correction-materializer.cc / post-correction-v2-materializer.cc
reward-materializer.cc                   ← 强化学习奖励
bias-materializer.cc
gesture-materializer.cc / augmented-gesture-materializer.cc
input-pattern-materializer.cc / input-segment-materializer.cc
language-materializer.cc / ngram-materializer.cc / token-materializer.cc
p13n-materializer.cc / user-history-materializer.cc
tnt-materializer.cc / mozc-materializer.cc / japanese-commit-materializer.cc
metrics-materializer.cc / state-report-materializer.cc / raw-materializer.cc
gec-trigger-materializer.cc / emoji-candidate-materializer.cc / expression-materializer.cc / voice-materializer.cc
```

**`metrics_aggregation/event_plugins/` 就是 §8 的指标体系【实证】**：

```
key_correction_plugin.cc          post_correction_plugin.cc / post_correction_v2_plugin.cc
typing_latency_plugin.cc          words_per_minute_plugin.cc
hmm_typing_speed_plugin.cc        hmm_prediction_quality_plugin.cc / hmm_suggestion_quality_plugin.cc
accidental_gesture_plugin.cc      ← 误触
language_model_scores_plugin.cc   next_word_prediction_plugin.cc
general_text_typing_plugin.cc     text_span_typing_plugin.cc
space_metrics_plugin.cc           capitalization_plugin.cc
multilingual_accuracy_plugin.cc   nga_biasing_metrics_plugin.cc
auto_language_switch_plugin.cc    function_key_ignore_correction_plugin.cc
inline_suggestion_metrics_plugin.cc  unified_ime_plugin.cc  writing_tools_plugin.cc
```

**(c) 隐私保护方式 —— v2 没想到【实证】**

```
Java_..._ondevicemetricaggregation_OnDeviceMetricAggregationProcessor_getAggregatedMetrics
```

Gboard 在**端上算好聚合指标**再上报，而不是上传原始事件。§4.6 设计的"三档模式 + 不含汉字"方向正确，但可以更进一步：**端上先聚合成统计量，只让统计量出设备**。

**(d) 纠错学习闭环是独立模块【实证】**

```
Java_..._nga_impl_corrections_CorrectionsControllerNative_nativeGetAllInMemoryCorrections
Java_..._nga_impl_corrections_CorrectionsControllerNative_nativeGetNewlyLearnedCorrections
Java_..._nga_impl_corrections_CorrectionsControllerNative_nativeLoadPersistedCorrections
Java_..._nga_impl_corrections_CorrectionsControllerNative_nativeOnInputContextSnapshot
Java_..._nga_impl_corrections_CorrectionsControllerNative_nativeGetSelectedText
Java_..._nga_impl_corrections_CorrectionsControllerNative_nativeSetConfig
Java_..._trainingcache_personalization_languagemodel_NeuralRescoringModelPackager_packageFilesNative
```

`nativeOnInputContextSnapshot` + `nativeGetSelectedText` 正是 §4.2 缺口表里"**候选选择事件**"和"**输入上下文**"两项 —— Gboard 不但有，还做成了可持久化的"已学习纠错"（`nativeLoadPersistedCorrections` / `nativeGetNewlyLearnedCorrections`），即**纠错结果本身会被记住并复用**。

**revert（改回）是独立追踪器【实证】**：`ufctracker/default-ufc-pcv2-revert-tracker.cc`、`revert-transformer.cc`、`gesture-revert-adapter.cc`、`keyboard.decoder.ufc.GestureRevertStats`、`ac_revert`。这正是 §4.2 第 2 项（post-commit edit / WMR）。

### 11.6 个性化：p13n learner + 自适应阈值（v2 判断偏激进）【实证】

`p13n/` 目录 + proto 描述符显示这是一个**在线学习 / bandit 框架**：

```
p13n/learner.cc / learner_factory.cc / model.cc / simple_generators.cc
p13n/acceptors.h / threshold_evaluator.h
proto: AcceptorParams  BernoulliState  Buckets  EvaluatorParams
       GeneratorParams  LearnerParams  ThresholdSpaceParams
```

接口符号：`AcceptorInterface` / `EvaluatorInterface` / `GeneratorInterface` / `CompareMetricsInterface`。

**per-user 键偏移【实证】**：`kcv2_p13n_best_key_dx`、`kcv2_p13n_best_key_dy`、`kcv2_p13n_tapped_dx`、`kcv2_p13n_tapped_dy`、`kcv2_has_p13n_offsets`。

**60 个 `keyboard.decoder.ufc.*` 用户特征 proto【实证】**，与 Xime 最相关的：

| 类别 | proto |
|---|---|
| 落点/空间 | `UserSpatialStats`、`SpatialStatsSnapshot`、`SpatialStatsProcessorParams`、`GestureSpatialStats` |
| 错字 | `UserTypoStats`、`TypoNumber`、`EditStats` |
| 时间 | `TypingIntervalStats` |
| 重复键 | `DupKeyStats`、`DupKeyStatsPerLayout` |
| 姿态/设备 | `HandednessStats`、`ResizeStats` |
| 纠错行为 | `AutoCorrectionStats`、`GestureRevertStats`、`SpellCheckerStats` |
| 自适应阈值 | `AcThreshold`、`ACTThreshold`、`AcThresholdFeatureNames`、`KcThreshold`、`KcThresholdFeatureNames`、`LiteralStartPenaltyProcessorParams` |
| 触点序列 | `TouchPointList` |
| 模式/上下文 | `Pattern`、`Patterns`、`PatternCache`、`ContextualPhrasesList`、`ContextualPersonas`、`ConversationContexts`、`ConversationLanguageProfiles`、`Topics` |
| 调参/实验 | `Param`、`ParamSpace`、`Scenario`、`LocalExp`、`ExpData`、`Pcv`、`MuseStats` |

> **对 v2 的修正**：`UserSpatialStats` + `DupKeyStatsPerLayout` + `HandednessStats` + `ResizeStats` 说明 Gboard 的个性化**颗粒度比"落点偏移"细得多**，而且 `ResizeStats` 与 Xime 的键盘宽度调节直接对应。现有 `CorrectionPriors.kt`（`personal_offset.json`）方向是对的，但只覆盖了其中一小块。

### 11.7 拼音 / CJK 路径（对 Xime 最直接相关）【实证】

`i18n/input/engine/hmm/` 是 i18n 引擎（89 个文件在 `engine/hmm`），其 **corrector 按文种拆分**：

```
i18n/input/engine/hmm/internal/corrector/
├── auto_corrector.cc
├── latin_correction_model.cc
├── korean_correction_model.cc
└── pinyin_correction_model.cc        ← 拼音专用纠错模型
```

符号佐证：`N10i18n_input6engine3hmm21PinyinCorrectionModelE`、`N10i18n_input6engine3hmm25BFSDictionaryStateDecoder24PinyinInitialPathArbiterE`。

**解码器（15 个）【实证】**：

```
bfs_dictionary_state_decoder.cc   ← 拼音走这个（BFS 字典状态解码）
bfs_token_decoder.cc / korean_sm_bfs_token_decoder.cc
bulk_input_lattice_builder.cc     ← lattice 构建
confident_state_decoder.cc
least_initial_filter.cc
lstm_viterbi_decoder_delegate.cc  ← LSTM 打分 delegate
ngram_viterbi_decoder_delegate.cc ← n-gram 打分 delegate
touch_spatial_decoder.cc          ← 触点空间解码
state_decoder.cc / token_decoder.cc / input_decoder.cc
prediction_candidate_list.cc / hmm_engine.cc / hmm_engine_factory.cc
```

lattice 侧：`lib/lattice/lattice_best_path_from_start_recorder.cc`、`lattice_best_path_to_end_recorder.cc`（前向/后向最优路径记录）。

**存储层（64 个）【实证】** —— 与 Rime 的数据结构选择同源：

```
marisa_trie_builder.cc     ← 与 Rime prism 相同的 marisa trie
louds_trie.h / louds_ngram_model_reader.cc / louds_reverse_ngram_model_reader.cc
da_trie.cc / da_trie_builder.cc          ← 双数组 trie
darts_clone_trie.cc
base_polyphone_word_dictionary.cc        ← 多音字词典
mutable_dictionary.cc / mutable_dictionary_builder.cc   ← 可变词典（用户词学习）
lstm_model.cc / sentence_piece_model.cc
class_ngram_model_reader.cc / composed_ngram_model_reader.cc
double_level_language_model_reader.cc / array_bigram_model_reader.cc
bloom_filter_blacklist.cc / annotation_dictionary.cc
korean_pronunciation_generator.cc / generation_model.cc / key_generator.cc
```

**日文路径是完整神经管线【实证】**（`i18n/cjk/ja/composition_spelling/`）：`corrector.cc`、`gpt_lm.cc`（**GPT 语言模型**）、`layout.cc`、`lm.cc`、`reranker.cc`、`stack_decoder.cc`、`vocab.cc`；另有 Mozc 的 `louds_trie` / `connector` / `tokenizer`。

**后处理模型【实证】**（`i18n/lm/formatting/`）：`capitalization/`、`spoken_punctuation/`、`text_segmentation/`、`inference/pqrnn/`（**PQ-RNN**，Google 的 RNN 压缩技术）。

> **对 Xime 最重要的结论**：Gboard 明确为**拼音单独做了纠错模型**，并用 **BFS 字典状态解码 + lattice/Viterbi + 可替换打分 delegate（LSTM 或 n-gram）**。这从工程上印证了 v1 §1.1 的判断 —— "拉丁那套直接套拼音"是不行的 —— 但 Gboard 给出的答案不是"整串命中完整词条"，而是**BFS 字典状态解码 + lattice**。

### 11.8 模型交付与量化【实证】

- **交付**：模型文件与 APK 解耦，运行时 mmap（`%s.tflite`、`/model.litertlm`）；存在 `greco.TfLiteModelResourceParams` / `greco.TfLiteSessionParams` 等资源描述。
- **量化**：TFLite 全套整数路径 —— `kTfLiteInt8` / `kTfLiteInt4` / `kTfLiteInt2` / `kTfLiteInt16` / `kTfLiteUInt8`，**per-channel 量化**（`2 bit weights must be per channel and not per tensor quantized`），`affine_quantization`。另有 `compact/quantized_packed_fst.h`（量化压缩 FST）。
- **自定义 TFLite 算子**：`uniform_attn` 系列、`lookahead_attn`、`tensorflow/lite/shortest_distance.cc`（**把最短路/编辑距离做进 TFLite 图**）、`custom_ops/`。
- **多引擎并存**：`crank/`（`tflite-rnn-language-model`、`tflite-transformer-model`、`tflite-nwp-engine`、`tflite-concept-pred-engine`、`rule-based-ranker`、`runtime-engine-graph`）+ 测试替身（`fake-engine` / `fake-sleeping-engine` / `fake-dependent-engine`）；`dual/`（`attention_model`、`seq2seq_model`、`best_first_seq2seq_expansion`、`best_first_attn_state_expansion`、`neural_t13n_model`）。

### 11.9 对本报告 v2 的 6 处修正

| # | v2 的说法 | 实机证据 | 修正后 |
|---|---|---|---|
| **1** | "高斯 + 规则已被整体替换"、"不需要 margin 门" | `variable-keysize-gaussian-estimator.cc` 仍在；`KcThreshold` / `AcThreshold` / `dominate_threshold_*` / `adjusted_threshold` / `ACTThresholdProcessor` 全在 | **阈值没有消失，而是变成 per-user 自适应**。Xime 应保留阈值机制，但阈值要由 `CorrectionPriors` 那类统计**自动标定**，不手调固定值。高斯可作为神经模型的**兜底/特征之一**，不必先拆掉 |
| **2** | 只设计了 credibility 注入 | `autocorrection/{trigger,rank}/` 是独立决策层，各有 heuristic/GBM/LR/neural/federated 实现 | **增加独立的 trigger + rank 两层**：trigger 决定"这次要不要纠错"（控误纠），rank 决定"纠错候选排第几"。特征来自 featurepool 的候选级/LM 级/用户级特征 |
| **3** | 采集靠"记日志 → 离线重建标签" | `decoder_state_key_correction_training_label` / `_prod`、训练模式开关、`nativeOnInputContextSnapshot` | **训练标签在解码当时内联捕获到 decoder state**。Xime 应在 `correction_translator` 里直接产出标签，与 `KeyTapLogger` 的事件流互为校验，而不是只靠离线对齐 |
| **4** | 隐私靠"三档模式 + 不含汉字" | `OnDeviceMetricAggregationProcessor_getAggregatedMetrics` | **再加一层：端上先聚合成统计量，只让统计量出设备**。原始触点永不出设备是更强的承诺 |
| **5** | 模型 int8 ≈ 120KB，进 APK | 模型不内嵌（无 `TFL3`），运行时 mmap；量化到 int8/int4/int2 per-channel | 体积估算可更乐观（int4/int2 可用）；但**交付方式**要按 Xime 的 F-Droid/离线约束定：**通用模型内置 APK + 可选本地替换**，不依赖私有下载服务 |
| **6** | 特征 F ≈ 40 维 | `featurepool` 66 个 producer，`spatial-distance` 已迭代到 v4，另有大量候选级/LM 级/用户级特征 | **特征工程是主要工作量，且必须版本化**。先做触点级 + 候选级两组，命名带版本（`spatial_distance_v1`），便于灰度对比 |

**同时被证实的 v2 判断**（可以放心做）：

- ✅ **合成数据是一等公民**：`typing-simulator.cc` + `key-correction-data-generator.cc`（§4.8）；
- ✅ **三层采集模型**：`input_actions` → `userfeaturecache` / `on_device_session_pipeline` → `nebulae materializer`（§4.3）；
- ✅ **revert / 上屏后修改必须独立追踪**：`revert-tracker` + `ac_revert`（§4.2 第 2 项）；
- ✅ **难例统计要按类型分开**：`typo_stats_processor` / `spatial_stats_processor` / `auto_correction_stats_processor`（§4.4）；
- ✅ **可回放是生产级能力**：`InputProcessUtils_applyInputActions`（§7 P0 的回放器）；
- ✅ **Rime 的数据结构选择没问题**：`marisa_trie` / `louds_trie` / `da_trie` 与 Gboard 存储层同源；
- ✅ **拼音需要专用纠错模型**：`pinyin_correction_model.cc`（§1.1 的判断成立，但实现路径应参考 BFS 字典状态解码 + lattice，而非"整串命中完整词条"）；
- ✅ **双向/上下文建模必要**：`ctx_tp_nsm.cc` / `multi_ctx_nsm.cc` / `sequence_tracker.cc`；
- ✅ **增量/流式解码要保住**：`streaming-decoder.cc`（对应 §9 的 incremental 风险）。

**v2 之外值得补进 Xime 的三件事**：

1. **调试可视化**：`key-correction-visualizer.cc`。纠错是"看不见的算法"，没有可视化就只能靠手感 —— 这是 §8 指标体系的必要配套；
2. **解码器训练模式开关**：`while training mode is enabled`。让同一套代码在"生产"和"训练数据采集"两种模式下跑，便于对齐；
3. **多实现 + factory 切换**：`*-predictor-factory.cc` + `experimental_ints_on_device` + `local_exp_processor.cc`。纠错算法一定要能灰度、能回退、能 A/B —— 单一路径无法安全迭代。

### 11.10 没能确认的部分

以下需要 root 或运行时观测，本次未取得，**不应据此下结论**：

- 各模型的实际体积、层数、超参（模型文件是下载的，未在 APK 内）；
- `nsm.cc` / `ctx_tp_nsm.cc` 的输入特征维度与是否用 CTC；
- `key-correction-tflite-smartkeys-model` / `triggering-model` 的具体结构；
- trigger/rank 模型的实际特征权重与阈值取值；
- 联邦学习的具体协议（`federated-*-predictor` 只看到命名）；
- 端上是否真的做梯度训练（`NeuralRescoringModelPackager_packageFilesNative` 暗示打包上传，但训练在哪一侧不确定）；
- `/data/data/com.google.android.inputmethod.latin/` 无 root 不可读，下载的模型与用户特征缓存实际内容未知。

---

## 附录：关键代码位置索引

**要改造的现有实现**
- `app/src/main/jni/librime-correction/src/correction_translator.cc`（764 行；`:80-164 LookupExactCode` 整串查词、`:438-447` 单字母替换枚举、`:481-496` 几何分、`:540-622` 门限、`:678` `quality = exp(w) − 0.5`、`:486-489` MLP 当似然用）
- `.../correction_translator.h:41-89`（15 个参数）、`:78 dead_end_len = 4`
- `.../correction_geometry.cc:12-39`（硬编码 26 键心）、`:63-139`（FreqTable / DeltaOf / DirOf）
- `.../correction_channel.cc`（MNN dlopen，`:19-20` 记录过 SIGSEGV）
- `.../correction_module.cc:25`（**死代码** `GetCorrectionSchemaPatches`）
- `app/src/main/jni/librime_jni/correction_jni.cc:176-190`（真正的注入，只 8 个键 → `dead_end_len` 泄漏到拼音）
- `app/src/main/java/com/kingzcheung/xime/correction/CorrectionPriors.kt`（456 行，校准+对齐；`:51 personal_offset.json`、`:204 observe`、`:221 reestimate`、`:374 onTapLetter`）
- `app/src/main/java/com/kingzcheung/xime/correction/KeyTapLogger.kt`（**训练数据源**，180 行；`:63 recordTap`、`:106 recordComposition`、`:131 recordDelete`、`:141 recordCommit`、`:150 write`、`:172 appendBounded` trim 的 OOM 风险）

**采集链路（§4.2 缺口表对应位置）**
- `app/src/main/java/com/kingzcheung/xime/ui/keyboard/KeyButton.kt:626-635`（`emitClick`：`:631` 早退分支丢弃被手势取消的按键 → 缺 `tapx`；`:633 recordTap` 无 dwell）
- `app/src/main/java/com/kingzcheung/xime/ui/keyboard/KeyboardLayout.kt:277`（上报 `keyboardBounds` → 扩为 `e=layout` 布局快照）
- `app/src/main/java/com/kingzcheung/xime/service/ImeKeyRouter.kt:48-51`（`recordComposition` 在 promote **之前**记录 → 展示索引缺失）；`:79-91 promoteCorrectionCandidates`（候选重排）；`:1090/1391/1456/1536`（四个 `selectCandidate*` 入口**均未接 logger** → 缺 `sel`）
- `app/src/main/java/com/kingzcheung/xime/service/XimeInputMethodService.kt:735-737`（logger 初始化 + schemaProvider）、`:3419 recordCommit`（附近补 `e=post` 上屏后修改）
- `app/src/main/java/com/kingzcheung/xime/ui/settings/DeveloperScreen.kt:138-166`（开关藏在开发者选项；`:161-162` **文案"不含输入内容"与实现不符**）
- `app/src/main/java/com/kingzcheung/xime/viewmodel/LogViewerViewModel.kt:79-80`（`.jsonl` 复用查看/导出）、`:161 shareLogFile`（导出入口可复用）
- `app/src/main/java/com/kingzcheung/xime/settings/SettingsPreferences.kt:28`（`key_tap_log` 开关持久化）
- `app/src/main/assets/corrector/{channel.mnn, wubi_freq.bin}`

**Rime 侧注入点**
- `librime/src/rime/algo/syllabifier.cc:29`（`kCorrectionCredibility`，**要换成 NSM 分数**）、`:136-152`（无条件 `ToleranceSearch`，要加剪枝）、`:182-185`（纠错边属性）
- `librime/src/rime/algo/spelling.h:22-30`（`SpellingProperties`）、`spelling.cc:11`（credibility 累加）
- `librime/src/rime/algo/calculus.cc:14-16`（`kFuzzySpellingPenalty` / `kAbbreviationPenalty` / `kCorrectionPenalty`）
- `librime/src/rime/dict/dictionary.cc:174`（`credibility` → `weight`）
- `librime/src/rime/dict/corrector.{h,cc}`（`keyboard_map:22-70`、`SubstCost:153-161`、`RestrictedDistance:196-227`、`NearSearchCorrector:249-291`、`EditDistanceCorrector` 被 `#if 0`）
- `librime/src/rime/gear/script_translator.cc:212`（`max_corrections_ = 4`）、`:232`（`enable_correction`）、`:251`（关 incremental）、`:451-464`（`IsCorrection`）、`:714`（quality）
- `librime/src/rime/gear/table_translator.cc`（无纠错钩子；`:167,178,196 LookupWords`、`:637 CommonPrefixSearch`）

**方案与配置**
- `app/src/main/assets/rime/pinyin_simp.schema.yaml`（`script_translator` + `speller/algebra` 的 abbrev/derive）
- `app/src/main/assets/xime.yaml:45-49`（`correction.schemas`）

**参考文献**
- Google Research Blog, *The Machine Intelligence Behind Gboard*（NSM = LSTM + CTC；C∘L∘G；交互信号半监督；快 6×/小 10×/错误自动更正 −15%）
- Zhang et al., *Neural Search Space in Gboard Decoder*, EMNLP 2024 Industry（NN-LM 动态搜索空间；WMR −0.26%~1.19%）—— **§11.2 证实 `neural_search_space/` 已在 Gboard 18.6.3 生产二进制中**
- Yoo et al., *Type Anywhere You Want: An Introduction to Invisible Mobile Keyboard*, IJCAI 2021（arXiv 2108.09030；SA-NCD = 几何解码器 + 语义解码器 + 端到端）
- Azenkot & Zhai 2012（无解码时每字母错误率 8%–9%）
- **Gboard 18.6.3 实机结构分析（2026-12-05，§11）**：`versionName=18.6.3.1002251336-release-arm64-v8a` / `versionCode=176071766`；仅结构观察，未提取任何模型权重或私有资产

**§11 分析的可复现步骤**（仅结构观察，不涉及模型提取）

```bash
ADB=~/Library/Android/sdk/platform-tools/adb
$ADB shell pm path com.google.android.inputmethod.latin
$ADB pull <base.apk 路径> /tmp/gboard/base.apk

# 1) 目录构成与原生库体积
unzip -l /tmp/gboard/base.apk | awk 'NR>3 && $4!="" {print $1, $4}' | sort -rn | head -40

# 2) 导出符号（NDK llvm 工具链）
NDK=~/Library/Android/sdk/ndk/29.0.14206865/toolchains/llvm/prebuilt/darwin-x86_64/bin
$NDK/llvm-nm -D --defined-only /tmp/gboard/ext/lib/arm64-v8a/libintegrated_shared_object.so

# 3) 段大小（确认 23MB 是 .text、无内嵌模型）
$NDK/llvm-readelf -SW /tmp/gboard/ext/lib/arm64-v8a/libintegrated_shared_object.so

# 4) 源码路径映射（架构目录）
strings -a -n 6 /tmp/gboard/ext/lib/arm64-v8a/libintegrated_shared_object.so \
  | grep -oE "(inputmethod|i18n)/[a-zA-Z0-9_/.-]+\.(cc|h|proto)" | sort -u

# 5) 用户特征 proto 清单
strings -a -n 6 /tmp/gboard/ext/lib/arm64-v8a/libintegrated_shared_object.so \
  | grep -oE "keyboard\.decoder\.ufc\.[A-Za-z_]+" | sort -u

# 6) 确认模型不内嵌（TFLite flatbuffer 魔数命中应为 0）
strings -a -n 6 /tmp/gboard/ext/lib/arm64-v8a/libintegrated_shared_object.so | grep -c "TFL3"
```
