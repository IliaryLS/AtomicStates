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
- **开场与双声道剧情世处** [everlasting-story-wp.mlog](../../scripts/everlasting-story-wp.mlog)（347 条指令，链接 `cell1`）：
  - **开局暂停刷波与核心恢复保护**：展开至中心广场 `(224, 224)` 前暂停刷波（`waves = false`），若南防波堤核心误毁自动补发防死锁；
  - **中心展开合闸**：检测到玩家核心在中心广场展开后立即写入 `cell1[10] = 1`、开启刷波、触发四向色灯波浪脉冲并播报守望-04 日志；
  - **副官喻晓暮（本机 HUD）**：复用本机 `makemarker` 架构与中心泊位全息框，响应开局、首次涨潮预警与第 40/60/90 波节点，纯原版静态兼容（无 DP 贴图时自动降级）。

- **遗迹修复检测与暗光逐级点亮世处** [everlasting-ruins-wp.mlog](../../scripts/everlasting-ruins-wp.mlog)（257 条指令，链接 `cell1`）：
  - **非线性 5 遗迹修复检测**：玩家以任意顺序为西北深炉残站、西南向光旧坞、东北天穹环台、东万机旧廊、东南守望礁垒接通电网（或给礁垒仓库供弹）即触发复燃——移交对应 `derelict` 附属设备、沿堤道向中心发射对应色系灯浪、播报守望-04 档案日志，并在东北天穹环台中心底座注入功能建筑（原版零 DP 占位 `overdrive-projector`，后续 DP 接入可替换为跃迁门），进度写入 `cell1[14]`（5-bit `ruinsMask`）。
  - **暗色环境光逐级点亮**：开局启用 `lighting = true` 与深蓝暮色暗光（`ambientLight.a = 0.78`，地热熔岩与灯火在暗光中醒目发光）；中心合闸（`litLevel = 1`）降至 `0.56`，每复燃一座外围遗迹平滑递减 `0.09`，五座全复燃（`litLevel = 6`）时降至 `0.11` 全城复明；高潮期叠加 `+0.05` 海雾暗度（[开局暗光 lighting-dark.png](lighting-dark.png) ↔ [全城点亮 lighting-lit.png](lighting-lit.png)）。

## 验证范围

- **已完成（静态 + Mlogent + v160.8 离屏客户端实机跑批）**：
  - `everlasting-tide-wp.mlog`、`everlasting-title-wp.mlog`、`everlasting-story-wp.mlog`、`everlasting-ruins-wp.mlog` 全部通过 Mlogent `mlog_check`（0 ERR / 0 SUSPECT / 0 WARN，全部可达）且 v160.8 加载零 `NoopI`。
  - `tools/EverlastingCityDraft.java` 导出 `maps/恒存城-地形初稿.msav` 后重新载入，448 × 448 三层地块、着色数据与全部世界处理器/内存单元回环一致，原版随机过滤器已清空（`genfilters = []`）。
  - 静态文件含 **0 个** `dp-*` 建筑、矿物与单位；天然矿产共计 1,935 格（铜 406、铅 337、煤 314、钛 498、钍 231、废料 149）外加两处天然油池；预置 78 处原版 `derelict` 残破设施与微叙事点缀。
  - 实机驱动完成 **低潮 → 高潮 → 低潮** 回环（3,962 格切换、矿物零丢失、高潮浸水伤害 `160 → 152 HP`）、**开场全流程**（开局 `waves = false` → 南堤核心丢失自动恢复 → 过桥片头与 12 枚本地标记 → 中心展开开启 `waves = true`）以及 **5 遗迹修复 + 暗光点亮实测**（`ruinsMask = 31`、`litLevel = 6`、东北底座注入通过、`ambientLight.a` 平滑由 `0.78` 亮至 `0.11`）。
  - 四向陆/浅滩连通检查通过，四边连续深水边界最小宽度 35 格。
- **待后续阶段完成**：
  - 地图站实传解析校验、DP 内容包接入时的跃迁门/多诺矿/特色敌军注入世处、80～100 波海陆空混合波次与终局 Boss 平衡实机测试。
