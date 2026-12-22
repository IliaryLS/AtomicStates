# 恒存城 · 环海群岛与遗迹地形初稿

[下载地图](../../maps/恒存城-地形初稿.msav) · [剧情与演出规格](story-and-staging.md) · [任务 #122](https://github.com/IliaryLS/AtomicStates/issues/122)

在 Mindustry v160.8 编辑器中可导入 `maps/恒存城-地形初稿.msav`。本版为 **448 × 448**，地图名「恒存城 · 地形初稿」，采用纯原版静态地块（零 `dp-*` 建筑、矿物与单位），满足地图站预览解析要求。

![v160.8 客户端载入后的恒存城全图](overview.png)

## 构图与意象

结合《退潮以后》的环海岛礁与潮间带地貌，以及《潮汐纪元（Age of Tides）》亚特兰蒂斯「恒存城」设定——居民已撤离，只余守望维护 AI 仍在照看能源主轴、断桥与残破设施：

- **四面环海与自然潮间带**：四边保持至少 **35 格**连续 `deep-water` 深水航道；岛屿边缘按 `deep-water` → `shallow-water` → `sand-water` / `darksand-water` → `sand-floor` / `darksand` / `shale` 逐层过渡，外围以踏脚礁岛与浅滩衔接敌军刷兵点。
- **中心灯火主岛与南防波堤**：南端防波堤泊位预置冷白潮尺（东侧残缺一格）与初代核心占位，向北经琥珀引导灯中轴堤道直达中心八角广场（MCV 展开泊位），北、西、东三侧设倒角工业堆场并留足 4～12 人联机建造纵深。
- **五座非对称半淹没遗迹岛礁**：以正交与 45° 残破堤道连通主岛（中断处保留浅滩涉水通道），每座遗迹岛拥有独立地质与衰败特征，并在接电/接管侧保留净空。
- **克制的引导色灯**：沿用《退潮以后》色系，仅作航标、潮尺与中轴点缀——冷白 `0xc9d9dfff`、锿蓝 `0x8abcd1ff`、晶钍粉 `0xdf9eaaff`、琥珀 `0xdca659ff`。

## 区块坐标与局部预览

| 区块 | 中心坐标 | 功能与地貌特征 | 局部截图 |
| --- | --- | --- | --- |
| 南防波堤 · 登岛泊位 | `(224, 92)` | MCV 开局起手防波堤、双侧冷白潮尺、琥珀中轴堤道 | [south-pier.png](south-pier.png) |
| 恒存主岛 · 灯火广场 | `(224, 224)` | 八角中心广场与 11×11 MCV 展开泊位，四向敞开闸口与三翼倒角堆场 | [main-core.png](main-core.png) |
| 西北 · 旧热力站（深炉残站） | `(112, 330)` | 玄武岩/热岩地热岛、圆形汽轮机残厅、蒸汽喷口、富钍与钛脉 | [nw-thermal.png](nw-thermal.png) |
| 西南 · 沉没干船坞（向光旧坞） | `(102, 136)` | 朝南入海的 U 形淹没船坞、单侧坍塌防波堤、废料与钛脉 | [sw-drydock.png](sw-drydock.png) |
| 东北 · 沉寂跃迁门（天穹环台） | `(338, 334)` | 芳石/绿柱石高地、暗钢八角环台（中心 11×11 净空供后续注入跃迁门）、富钍脉 | [ne-warpgate.png](ne-warpgate.png) |
| 东 · 算子中继站（万机旧廊） | `(358, 214)` | 植被与潮沟半侵蚀的阶梯中继廊道、锿蓝中轴、煤矿与油池 | [e-relay.png](e-relay.png) |
| 东南 · 断桥炮台底座（守望礁垒） | `(332, 110)` | 页岩/英安岩海岬要塞、向西探入海面的断桥桥墩、废料与钛脉 | [se-bastion.png](se-bastion.png) |

外围敌军刷兵点（5 处原版 `spawn` 覆盖层）：北礁 `(220, 398)`、西北浅滩 `(56, 372)`、东北浅滩 `(392, 376)`、西礁 `(50, 232)`、东南浅滩 `(396, 152)`。

## 动态潮汐机制（方案 B 原型）

已集成纯原版世界处理器脚本 [everlasting-tide-wp.mlog](../../scripts/everlasting-tide-wp.mlog)（通过 Mlogent `mlog_check` / `mlog_validate` 零警告校验）与 RLE 潮间带内存表（`cell1`～`cell5`，位于 `(4, 4)`～`(8, 4)`，共 978 段游程 / 3,965 格潮间带）：

- **双态地形切换**：
  - **低潮（180s）**：5 处断桥缺口与外围礁链浅滩裸露为 `sand-water`（陆军可涉水通行），4 处低潮富矿沙洲（西沙洲 `(150, 212)`、西北湾 `(170, 304)`、东潟湖 `(306, 250)`、东南浅滩 `(286, 152)`）露滩为 `sand-floor` 可采钛/钍/废料/煤。
  - **涨潮预警（45s）→ 涨潮（分帧波浪推进）→ 高潮（150s）**：断桥缺口与外围浅滩切换为 `deep-water`（打通内海海军航道；若有建筑则降为 `shallow-water` 不强拆），4 处富矿沙洲淹没为 `shallow-water`（矿物覆盖层完整保留），且高潮期对淹没区 `sharded` 建筑施加持续浸水掉血（每轮 `max(8, 4% maxHealth)` 并伴随水花特效）。
  - **退潮预警（30s）→ 退潮**：分帧回落至低潮状态；南防波堤双侧潮尺随当前潮位实时脉冲亮灯（低潮 1 格、过渡 3 格、高潮 5 格）。
- **低潮 vs 高潮同机位对比**：
  - 整图：[低潮 overview.png](overview.png) ↔ [高潮 tide-high-overview.png](tide-high-overview.png)
  - 西北断桥与富矿沙洲特写：[低潮 tide-low-sandbar.png](tide-low-sandbar.png) ↔ [高潮 tide-high-sandbar.png](tide-high-sandbar.png)

## 开场与双声道演出脚本（已实装）

已按 [story-and-staging.md](story-and-staging.md) 实装两枚纯原版开场世界处理器（均通过 Mlogent `mlog_check` 零 ERR/WARN 校验，并与 `everlasting-tide-wp.mlog` 共享 `(4, 4)` `cell1` 状态）：

- **过桥片头世处** [everlasting-title-wp.mlog](../../scripts/everlasting-title-wp.mlog)（157 条指令，零链接，本机渲染）：沿南堤琥珀中轴北行时在镜头上方淡入片名横幅，并随位置依次点亮桥墩两侧照明灯柱（实机截帧：[opening-title.png](opening-title.png)）。
- **开场与完整副官建筑指引世处** [everlasting-story-wp.mlog](../../scripts/everlasting-story-wp.mlog)（703 条指令，链接 `cell1`，完整移植《退潮以后》副官架构）：
  - **开局暂停刷波与 MCV 安全核心恢复保护**：展开至中心广场 `(224, 224)` 前暂停刷波（`waves = false`），检测到 MCV 转运时不重复补核，无核且无 MCV 持续 1.5 秒自动于南防波堤补发初代核心防死锁；
  - **交互式副官喻晓暮（本机 HUD）**：完整移植常驻小头像、自动眨眼（3.2s）、**拖拽移位、点头像呼出/重听当前指引、点对话窗关闭**、世界坐标遥测连线与双语切换；未加载 DP 时自动降级原版 `@alpha` 图标无缺图；
  - **全息施工虚影与 5 遗迹就近建筑指引**：开局在中心泊位投影半透明 `@core-shard` 施工虚影 + 发光边框（[guidance-deploy.png](guidance-deploy.png)）；玩家飞近任意未修复外围遗迹岛时，自动锁定该遗迹的关键大电力节点并投影发光边框 + 遥测连线指引接电（[guidance-nw-ruin.png](guidance-nw-ruin.png)）。

- **遗迹修复检测与暗光逐级点亮世处** [everlasting-ruins-wp.mlog](../../scripts/everlasting-ruins-wp.mlog)（257 条指令，链接 `cell1`）：
  - **非线性 5 遗迹修复检测**：玩家以任意顺序为西北深炉残站、西南向光旧坞、东北天穹环台、东万机旧廊、东南守望礁垒接通电网（或给礁垒仓库供弹）即触发复燃——移交对应 `derelict` 附属设备、沿堤道向中心发射对应色系灯浪、播报守望-04 档案日志，并在东北天穹环台中心底座注入功能建筑（原版零 DP 占位 `overdrive-projector`，后续 DP 接入可替换为跃迁门），进度写入 `cell1[14]`（5-bit `ruinsMask`）。
  - **暗色环境光逐级点亮**：开局启用 `lighting = true` 与深蓝暮色暗光（`ambientLight.a = 0.78`，地热熔岩与灯火在暗光中醒目发光）；中心合闸（`litLevel = 1`）降至 `0.56`，每复燃一座外围遗迹平滑递减 `0.09`，五座全复燃（`litLevel = 6`）时降至 `0.11` 全城复明；高潮期叠加 `+0.05` 海雾暗度（[开局暗光 lighting-dark.png](lighting-dark.png) ↔ [全城点亮 lighting-lit.png](lighting-lit.png)）。

- **90 波潮汐联动 + 地图站兼容 DP 注入 + 终局胜利世处** [everlasting-waves-wp.mlog](../../scripts/everlasting-waves-wp.mlog)（132 条指令，链接 `cell1`）：
  - **校准版 90 波纯原版配置（67 组 `SpawnGroup`）**：以《碎月群岛》为下限、《风化海峡》为前中期标杆（`waveSpacing = 120s`，10 分钟 ≈ W05～06 对齐熟练玩家 T3 节奏），全程带递增护盾、明确阶梯退场与支援舰队混编（`retusa→oxynoe→cyerce→aegires`、`mega`、`nova→pulsar→quasar`），并按锯齿节拍在大考波后预留喘息窗口：
    - `W01` 270 → `W04` 3,670（单架带盾 `zenith` 防空提醒）→ `W05` 4,820 → `W10` 15,915 → `W15` 18,500 → **`W20` 首次大潮 56,340**（`W22` 回落 36,375）→ `W30` 维修舰队 73,110 → **`W40` 空军升级大潮 147,460**（`W42` 回落 88,570）→ **`W60` 归档大潮 T5 先遣 362,560**（`W62` 回落 128,720）→ `W75` 熄灯预警 517,460 → `W87` 决战前喘息 103,400 → **`W90` 终局旗舰总决战 759,500**（叠加 Boss 状态 + 高潮海军加刷 + DP 浮光/车前草编队，等效 95 万+ EHP）。
  - **潮汐联动刷兵**：每波自动读取 `cell1[1]`，高潮与朔望大潮波次（20/40/60/80/90）在外海深水航道加刷海军突袭编队（并在朔望大潮强制触发高潮）；低潮在外围礁石浅滩加刷陆军/爬虫侧翼单位。
  - **零 DP 动态注入**：开局检测 `@dp-ore-doralia`，若已加载原子物态 DP 内容包则自动在东北天穹环台与西北深炉外缘注入天然多诺矿簇；东北/东遗迹复燃后自动升级为 `@dp-warp-gate` / `@dp-entangle-anchor`；35 波起按周期动态 `spawn` 浮光系（`@dp-glint` / `@dp-skim`）与车前草系（`@dp-plantago` / `@dp-therap`）。未加载 DP 时零警告安全降级。
  - **90 波终局胜利判定**：第 90 波敌军清零后写入 `cell1[13] = 1`、关闭刷波、触发全城庆典灯浪与守望-04 + 副官喻晓暮终局收尾对白。

## 内嵌世界处理器总览（共 11 座，全部归 1 队，纯原版静态兼容）

### 标准原子物态套件（6 座，布局对齐 `scripts/README.md`）

| 坐标 | 脚本 | 指令数 | 链接与说明 |
| --- | --- | ---: | --- |
| `(0, 0)` | [mcv-core-wp.mlog](../../scripts/mcv-core-wp.mlog) | 574 | `cell1=(1,0)`、`(2,0)` 留空；按登岛开局要求设为 `set keep.last 0` 允许收起南堤末核 |
| `(0, 1)` | [entangle-logistics-wp.mlog](../../scripts/entangle-logistics-wp.mlog) | 855 | `cell1=(3,1)`、`cell2=(4,1)`（1 队独占） |
| `(1, 1)` | [scathe-antimissile-wp.mlog](../../scripts/scathe-antimissile-wp.mlog) | 474 | 无链接 |
| `(2, 1)` | [doralia-ecology-wp.mlog](../../scripts/doralia-ecology-wp.mlog) | 985 | 无链接 |
| `(5, 1)` | [entangle-operator-wp.mlog](../../scripts/entangle-operator-wp.mlog) | 256 | 无链接 |
| `(0, 2)` | [doralia-mining-wp.mlog](../../scripts/doralia-mining-wp.mlog) | 189 | 无链接 |

### 《恒存城》专用套件（5 座，共享 `(4, 4)` `cell1`）

| 坐标 | 脚本 | 指令数 | 职责 |
| --- | --- | ---: | --- |
| `(4, 5)` | [everlasting-tide-wp.mlog](../../scripts/everlasting-tide-wp.mlog) | 296 | 动态潮汐（RLE 978 段 / 3,962 格，`cell1`～`cell5`）+ 浸水伤害 + 潮尺 |
| `(5, 5)` | [everlasting-title-wp.mlog](../../scripts/everlasting-title-wp.mlog) | 157 | 南堤过桥本机片头 + 桥墩灯柱序列 |
| `(6, 5)` | [everlasting-story-wp.mlog](../../scripts/everlasting-story-wp.mlog) | 703 | 完整副官（可拖拽/眨眼/点头像重听）+ 中心泊位虚影 + 5 遗迹就近建筑指引 + MCV 安全恢复 |
| `(7, 5)` | [everlasting-ruins-wp.mlog](../../scripts/everlasting-ruins-wp.mlog) | 257 | 五座遗迹岛非线性修复检测 + 暗色环境光逐级点亮（`0.78 → 0.11`） |
| `(8, 5)` | [everlasting-waves-wp.mlog](../../scripts/everlasting-waves-wp.mlog) | 132 | 90 波潮汐联动刷兵 + 零 DP 动态注入 + 第 90 波终局胜利判定 |

## 验证范围

- **已完成（静态 + Mlogent + v160.8 离屏客户端实机全流程）**：
  - 全部 11 枚世界处理器（5 枚恒存城专用 + 6 枚标准原子物态套件）均在 v160.8 零 `NoopI` 加载通过，5 枚新建脚本全部通过 Mlogent `mlog_check`（0 ERR / 0 SUSPECT / 0 WARN，全部可达）。
  - `tools/EverlastingCityDraft.java` 导出 `maps/恒存城-地形初稿.msav` 后回环重载，448 × 448 地块、着色、`winWave = 90`、67 组纯原版波次与全部 11 枚世界处理器 / 8 枚内存单元完全一致，原版随机过滤器已清空（`genfilters = []`），MCV 缓存空格 `(2, 0)` 保持净空。
  - **内嵌原子物态 V3.11 精简 DP 包**：已通过 `tools/atomic_dp/assemble.py` 将 824 项 DP 资源打包进 `maps/恒存城-地形初稿.msav`（约 603 KB），v160.8 实机载入 `assets = 824, missing = 0`，同时静态地图三层与 67 组波次表仍保持 **0 个 `dp-*` 建筑、矿物与单位**（兼容地图站静态预览）。
  - 实机 DP 态全链路通过：**低潮 → 高潮 → 低潮**（3,962 格切换 + 矿物保留 + 浸水伤害 `160 → 152 HP`）、**开场与建筑指引**（暗光 `0.78` + 喻晓暮真立绘 + 中心 `@core-shard` 虚影 → 核心恢复 → 过桥片头 → 中心合闸开波 → 西北遗迹接电遥测指引）、**5 遗迹复燃 + 动态 DP 注入 + 暗光复明**（`dp-ore-doralia` 矿簇、`dp-warp-gate` 跃迁门、`dp-entangle-anchor` 算子锚点全部实机注入成功，`mask = 31`、`litLevel = 6`、`alpha 0.78 → 0.11`）以及 **波次与终局胜利**（第 20 波朔望大潮加刷 `wave20Bonus = 12`、第 90 波清零触发 `victoryFlag = 1`）。
- **待后续实机/线上验收**：
  - 地图站实传解析校验、加载 DP 内容包后的多人联机实机通关与波次节奏微调。
