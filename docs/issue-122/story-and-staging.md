# 《恒存城》剧情与演出规格（Issue #122）

本文档定义多人联机生存地图 **《恒存城》** 的叙事结构、双声道文风约束、中英文台词表与世界处理器（`world-processor`）演出接口，作为后续实现 `everlasting-story-wp.mlog` 与 `everlasting-title-wp.mlog` 的依据。

---

## 一、故事前提

取自《潮汐纪元（Age of Tides）》亚特兰蒂斯「恒存城」与「第二次熄灯」候选设定，并延续《退潮以后》的海岸遗迹质感：

- **城内 · 守望-04（`WATCHKEEPER-04`）**：居民在「第二次熄灯」撤离后留下的维护系统，只持有维护命令——按最低值守功耗维持灯火、潮尺、能源主轴与档案完整，等待居民归来。
- **外海 · 封存拆解集群（敌军）**：当年同步下达的弃城回收协议，负责拆解空置设施、清除未经登记的能源重启信号。
- **冲突起点**：玩家驾驶 MCV 从南防波堤登岛，在中心灯火广场展开核心。守望-04 将玩家记为「归来居民 / 临时维护授权」；外海集群监测到主电网合闸，按强度逐级派出陆、海、空与原子物态特种集群，试图重新熄灯。

---

## 二、双声道文风约束

联机生存以建造与防守为主，演出绝不抢戏、绝不锁操作。两个声道各司其职：

| 声道 | 载体 | 语调与文风规则 | 禁写项 |
| --- | --- | --- | --- |
| **副官 · 喻晓暮** | 本机 `makemarker` 副官窗（复用 `Yumu*.png` 5 帧立绘，可点按快进、可拖拽） | 延续《退潮以后》`dialogue.json` 口吻：自然口语短句、落到具体物件（灯、潮尺、沙洲、钻头、船坞），带一点日常感与分寸；单句 `< 80` 字、最多 `1` 次换行。 | 禁止翻译腔、抒情长独白、中二感叹词、口头禅堆砌、复述游戏数值公式。 |
| **守望-04（旧城维护 AI）** | 顶部/左下 `announce` / `mission` 系统日志 + 实地 `derelict` 标牌 + 灯光/潮尺物理反馈 | 市政供电与水文监测站式的冷日志：短句、客观事实、编号与读数，不带情绪修饰，让时间跨度与空置记录自己说话。 | 禁止拟人化诉苦、煽情修辞、使用副官立绘位。 |

---

## 三、主线分幕与双语台词表（90 波标准局）

> 表情码沿用《退潮以后》：`常`（平静）、`笑`（微笑）、`疑`（疑惑）、`工`（作业/指路）。目标坐标为世界格坐标或 `车`（跟随 MCV）。

### 序幕 · 南防波堤登岛与过桥片头（第 0 波）

| 触发条件 | 声道 | 表情 / 标点 | 中文 | English |
| --- | --- | --- | --- | --- |
| 开局 2s（南防波堤） | 守望-04 | — | `南防波堤泊位：未登记移动核心靠岸。中轴照明已调至 30%。` | `South Pier: unregistered mobile core docked. Axis lights at 30%.` |
| 开局 4s | 喻晓暮 | `常` · `[224, 224]` | `堤道上的灯还亮着。\n把车开进中间那块广场展开吧。` | `The causeway lights are still on.\nDrive into the central plaza to deploy.` |
| 过南堤长桥（`y = 112..176`） | 片头世处 | — | 淡入徽标 + `恒存城` / `EVERLASTING CITY`（不锁操作，桥墩灯柱随车逐盏点亮） | Same |
| MCV 中心展开（开波） | 守望-04 | — | `主市政网合闸。距上次用电记录：4,192 潮周期。` | `Main municipal grid closed. Last load recorded: 4,192 tide cycles ago.` |
| 展开后 3s | 守望-04 | — | `警告：外海封存集群已侦测到电网信号，先遣单位正在抵近。` | `Warning: offshore reclamation units detected grid activity. Inbound.` |

### 第一幕 · 潮汐与防线（第 1～30 波）

| 触发条件 | 声道 | 表情 / 标点 | 中文 | English |
| --- | --- | --- | --- | --- |
| 首次涨潮预警（45s） | 守望-04 | — | `潮位上升。45 秒后低潮矿洲淹没，外围断桥浅滩转为深水航道。` | `Tide rising. Mineral sandbars flood in 45 s; broken fords open to ships.` |
| 首次涨潮预警 +2s（仅一次） | 喻晓暮 | `工` · `[170, 304]` | `沙洲要涨水了。\n趁没淹，把上面的钻头先挪走。` | `The sandbars are going under.\nPull your drills off before the water hits.` |
| 第 20 波（首次朔望大潮） | 守望-04 | — | `第 20 波与高潮重合。外海深水区检出水面舰艇特征。` | `Wave 20 coincides with high tide. Naval signatures in outer deep water.` |

### 第二幕 · 唤醒旧城（第 31～60 波）

| 触发条件 | 声道 | 表情 / 标点 | 中文 | English |
| --- | --- | --- | --- | --- |
| 第 40 波（空军与高阶接入） | 守望-04 | — | `外海协议已将本城状态由「残余漏电」改判为「异常复苏」。空中编队接入。` | `Offshore protocol upgraded city status from leak to restart. Air units inbound.` |
| 第 40 波 +3s | 喻晓暮 | `疑` · `null` | `外海那些机器把咱们当成漏电了。\n现在连空军都派出来了。` | `Those offshore units thought we were a leak.\nNow they're sending aircraft.` |
| 第 60 波（守望档案节点） | 守望-04 | — | `归档核对：距市政议会关闭已过去 4,192 潮周期。维护指令未设终止期限。` | `Archive check: 4,192 tide cycles since council closure. Maintenance has no expiry.` |
| 第 60 波 +3s | 喻晓暮 | `常` · `null` | `四千多回涨退潮。\n这城还真一直留着灯。` | `Over four thousand tides.\nAnd the city still kept the lights on.` |

### 第三幕 · 熄灯审判与终局（第 61～90 波）

| 触发条件 | 声道 | 表情 / 标点 | 中文 | English |
| --- | --- | --- | --- | --- |
| 第 75 波 | 守望-04 | — | `外海已调用最高层级「彻底熄灯」编队。建议核查反导与跃迁补给线。` | `Offshore fleet escalated to full blackout protocol. Verify anti-missile and warp lines.` |
| 第 90 波（终局 Boss · 朔望大潮） | 守望-04 | — | `最终回收旗舰进入外海深水区。全部市政备用权限已移交。` | `Final reclamation flagship entering outer waters. All reserve grid overrides transferred.` |
| 第 90 波 +2s | 喻晓暮 | `工` · `null` | `最后一批了，稳住中心广场。\n别让它把这儿的灯掐了。` | `Last push. Hold the central plaza.\nDon't let it cut the lights.` |
| 通关（击毁第 90 波 Boss） | 守望-04 | — | `外海拆解信号归零。熄灯协议已终止。维护目标「等待居民」：已交接。` | `Offshore signals zeroed. Blackout protocol terminated. Standing order "Await Residents": handed over.` |
| 通关 +3s | 喻晓暮 | `笑` · `null` | `外头安静了。\n这回的灯，算咱们自己点着的。` | `Quiet out there now.\nThis time, the lights are ours.` |

---

## 四、五座外围遗迹岛微叙事（非线性，点亮即触发）

玩家按任意顺序修复（通电 / 供料 / 补齐缺口）外围遗迹，只触发该遗迹对应的 **1 行守望日志 + 沿堤道向中心广场传递的一道色灯脉冲**，不锁死通关路线。

| 遗迹岛 | 触发条件 | 守望-04 日志（中 / 英） | 复燃演出与实用回报 |
| --- | --- | --- | --- |
| **西北 · 深炉残站** `(112, 330)` | 残站接入电网或冷却液 | `深炉残站复燃。末次供暖去向：三号保种温室（已空置）。`<br>`Deep Furnace relit. Last heating log: Seed Conservatory #3 (vacant).` | 沿西北断桥向中心闪一道晶钍粉灯浪（`%df9eaa`）；激活残存地热发电与蒸汽接口。 |
| **西南 · 向光旧坞** `(102, 136)` | 船坞维修位接通主网 | `向光旧坞龙门通电。末批撤离船由南滑道离港。`<br>`Sunward Drydock powered. Final evacuation vessels cleared south slip.` | 沿西南断桥闪一道锿蓝灯浪（`%8abcd1`）；激活船坞自动修复支援。 |
| **东北 · 天穹环台** `(338, 334)` | 环台底座通电供料 | `天穹环台信标重连。轨道环已断开，近岸跃迁通道可用。`<br>`Sky-Ring Platform online. Orbital ring severed; coastal warp channel intact.` | 底座旋转光环充能 2s 后，世处 `setblock` 注入 DP 跃迁门（静态地图零 DP）。 |
| **东 · 万机旧廊** `(358, 214)` | 中继脊线接通主网 | `万机旧廊总线恢复。无人期调度日志已开放只读。`<br>`Myriad Relay bus restored. Autonomous scheduling logs set to read-only.` | 沿东堤闪一道锿蓝灯浪；开放预置纠缠物流中继位与算子增益点。 |
| **东南 · 守望礁垒** `(332, 110)` | 炮台底座通电且仓库供弹 | `守望礁垒火控校准完成。原定用途：驱离风暴漂浮物。`<br>`Watch Bastion fire-control calibrated. Original role: storm debris clearance.` | 沿东南断桥闪一道琥珀灯浪（`%dca659`）；激活残存炮击/防空辅助底座。 |

---

## 五、世处分工与演出技术规格

所有演出均严格遵守 **静态 `.msav` 零 DP** 与 **多人联机本机无冲突** 原则：

1. **三世处解耦结构（通过 `(4, 4)` 的 `cell1` 共享状态）**：
   - `everlasting-tide-wp.mlog`（已实装）：负责低潮/涨潮/高潮/退潮状态机、RLE 潮间带切换、浸水伤害与南堤潮尺脉动，写入 `cell1[1] = tideState`。
   - `everlasting-title-wp.mlog`（待建，复用 `tutorial-title-wp.mlog`）：本机监听玩家经过南堤长桥 `y = 112..176`，渲染非阻塞《恒存城》片头卡与桥墩灯柱序列。
   - `everlasting-story-wp.mlog`（待建，复用 `tutorial-story-wp.mlog` + `tutorial_dialogue.py` 查表架构）：本机渲染副官喻晓暮 HUD（`drawLayer 153..157`）与世界全息泊位虚影（`drawLayer 112..113`），服务端/主机侧监听开波、波次节点与 5 座遗迹复燃，广播守望-04 日志、触发堤道灯浪（`effect lightBlock`）与大潮天色微调（`setrule ambientLight`）。
2. **零 DP 降级兼容**：
   - 副官立绘（`Yumu*.png`）与徽标均以字符串贴图名调用 `setmarker texture`，不向静态地图写入任何 `dp-*` 方块、矿物或单位；若在无 DP 资源环境下打开，隐藏立绘框仍可完整显示文本与世界标点。
3. **联机运镜安全**：
   - 日常波次与遗迹复燃**不抢镜头**，只靠指引线与灯浪提示方向；
   - 仅第 90 波终局 Boss 登场前，先检测 `cutscene active`，对空闲客户端执行约 `2.5s` 的外海 `cutscene pan` 后立即归还镜头。
