# 恒存城 · 环海群岛生存地图

[下载直接版](../../maps/S-恒存城-地形初稿.msav) · [下载世处替换版](../../maps/S-恒存城-世处替换版.msav) · [剧情与演出规格](story-and-staging.md) · [任务 #122](https://github.com/IliaryLS/AtomicStates/issues/122)

从南防波堤出发，沿琥珀灯北上。部署核心后，主网点亮，整座城向你开放。五座遗迹可以按任意顺序修复。涨潮时，断桥间的浅滩和富矿沙洲都会被淹没。守望-04 的灰队日蚀在城内巡航，清除孢子设施、多诺晶种与活化多诺晶。

两版均为 **448 × 448**，游戏内同名「Everylasting City 恒存城」，内嵌相同的 904 项资源，使用相同的 90 波规则。Mindustry v160.8 编辑器可直接打开两版。

| 版本 | 适用场景 | 地形与世界处理器 |
| --- | --- | --- |
| 直接版（保留文件名「地形初稿」） | 查看完整地貌、编辑地图 | 静态保存 13,500 格自定义地板和 1,074 格植被、矮垣。共 14 座世处。 |
| 世处替换版 | 需要原版静态地块的地图预览工具 | 静态地板、覆盖层和方块均为原版。开局由第 15 座世处还原自定义地貌，编辑器里看到的是还原前的地形。 |

![v160.8 客户端载入后的恒存城全图](overview.png)

## 构图与意象

结合《退潮以后》的环海岛礁与潮间带地貌，以及《潮汐纪元（Age of Tides）》亚特兰蒂斯「恒存城」设定——居民已撤离，只余守望维护 AI 仍在照看能源主轴、断桥与残破设施：

- **四面环海与自然潮间带**：四边保持至少 **35 格**连续 `deep-water` 深水航道；岛屿边缘按 `deep-water` → `shallow-water` → `sand-water` / `darksand-water` → `sand-floor` / `darksand` / `shale` 逐层过渡，外围以踏脚礁岛与浅滩衔接敌军刷兵点。
- **中心灯火主岛与南防波堤**：南端防波堤泊位预置冷白潮尺（东侧残缺一格）与初代核心占位，向北经琥珀引导灯中轴堤道直达中心八角广场（MCV 展开泊位），北、西、东三侧设倒角工业堆场并留足 4～12 人联机建造纵深。
- **五座非对称半淹没遗迹岛礁**：以正交与 45° 残破堤道连通主岛（中断处保留浅滩涉水通道），每座遗迹岛拥有独立地质与衰败特征，并在接电/接管侧保留净空。
- **克制的引导色灯**：沿用《退潮以后》色系，仅作航标、潮尺与中轴点缀——冷白 `0xc9d9dfff`、锿蓝 `0x8abcd1ff`、晶钍粉 `0xdf9eaaff`、琥珀 `0xdca659ff`。

## 灯火广场的旧街景

从南堤进城，路两边还看得出候车长椅留下的印子。再往前，人行横道的白漆磨掉了几截。广场北面的地砖钟停在九点刚过，东边那串彩色跳房子格还差最后一跳就到家了。

往西走，花园边的山茶花拼砖还在。往东，顺着褪色的蓝砖能找到一艘小帆船。北面的花丛快把育苗床盖住了。东南岸两户人家只剩下门槛和几块相间的地砖，一棵树已经长进了前屋。

![上图是灯火广场和东西两侧的拼砖，下排从左到右是候车区、育苗床和临海旧宅](mainland.png)

这些图案都铺在地面上，原先能建造的地方仍然可以直接铺产线。广场正中 **11×11 格** 的 MCV 展开泊位保持原样，取水草地、矿脉和三翼工业堆场的通道也都保留。

## 区块坐标与局部预览

| 区块 | 中心坐标 | 功能与地貌特征 | 局部截图 |
| --- | --- | --- | --- |
| 南防波堤 · 登岛泊位 | `(224, 92)` | 泊位四角留有止挡标线。冷白潮尺旁刻着长短刻度，东侧缺了一格 | [south-pier.png](south-pier.png) |
| 恒存主岛 · 灯火广场 | `(224, 224)` | 八角中心广场与 11×11 MCV 展开泊位，四向敞开闸口与三翼倒角堆场 | [main-core.png](main-core.png) |
| 西北 · 旧热力站（深炉残站） | `(112, 330)` | 圆形残厅西侧的冷却管接入检修台，三道格栅的西南角已有磨损。附近有蒸汽喷口、钍和钛 | [nw-thermal.png](nw-thermal.png) |
| 西南 · 沉没干船坞（向光旧坞） | `(102, 136)` | 吊轨沿南滑道延伸，东侧在坍塌的堤岸前断开。两岸散落废料与钛脉 | [sw-drydock.png](sw-drydock.png) |
| 东北 · 沉寂跃迁门（天穹环台） | `(338, 334)` | 蓝色信标内侧留有一圈校准刻线，东南段剥落。中央保留 11×11 格跃迁门净空 | [ne-warpgate.png](ne-warpgate.png) |
| 东 · 算子中继站（万机旧廊） | `(358, 214)` | 植被与潮沟半侵蚀的阶梯中继廊道、锿蓝中轴、煤矿与油池 | [e-relay.png](e-relay.png) |
| 东南 · 断桥炮台底座（守望礁垒） | `(332, 110)` | 页岩/英安岩海岬要塞、向西探入海面的断桥桥墩、废料与钛脉 | [se-bastion.png](se-bastion.png) |

外围敌军刷兵点（共 8 处原版 `spawn` 覆盖层，全部按兵种显式绑定 `SpawnGroup.spawn`，杜绝多刷兵点重复倍增）：
- **5 处外围礁石陆/空刷兵点**：北礁 `(220, 398)`、西北浅滩 `(56, 372)`、东北浅滩 `(392, 376)`、西礁 `(50, 232)`、东南浅滩 `(396, 152)`。
- **3 处外海深水海军/空军刷兵点**（对齐原版《风化海峡》深水海刷模式，避免海军在干陆礁石搁浅损毁）：正北深海 `(224, 424)`、正西深海 `(26, 224)`、正东深海 `(422, 224)`。

## 动态潮汐机制（方案 B 原型）

[潮汐世处](../../scripts/everlasting-tide-wp.mlog) 读取位于 `(4, 4)`～`(8, 4)` 的 `cell1`～`cell5`，按 978 段游程更新 3,962 格潮间带。

- **双态地形切换**：
  - **低潮（180s）**：5 处断桥缺口与外围礁链浅滩裸露为 `sand-water`（陆军可涉水通行），4 处低潮富矿沙洲（西沙洲 `(150, 212)`、西北湾 `(170, 304)`、东潟湖 `(306, 250)`、东南浅滩 `(286, 152)`）露滩为 `sand-floor` 可采钛/钍/废料/煤。
  - **涨潮预警（45s）→ 涨潮（`setrate 40` 5× 提速分帧波浪推进，约 32s）→ 高潮（150s）**：断桥缺口与外围浅滩切换为 `deep-water`（打通内海海军航道；若有建筑则降为 `shallow-water` 不强拆），4 处富矿沙洲淹没为 `shallow-water`（矿物覆盖层完整保留），高潮期对淹没区 `sharded` 建筑施加持续浸水掉血（每轮 `max(8, 4% maxHealth)` 并伴随水花特效；水下正常工作的 `@dp-current-generator` 洋流发电机豁免浸水掉血）。
  - **退潮预警（30s）→ 退潮（`setrate 40` 5× 提速，约 32s）**：分帧回落至低潮状态，同时自动摧毁落潮后裸露在浅水/干滩水面的 `@dp-current-generator` 洋流发电机（记录于 `cell1[6]`，零 DP 安全）；南防波堤双侧潮尺随当前潮位实时脉冲亮灯（低潮 1 格、过渡 3 格、高潮 5 格）。
- **低潮 vs 高潮同机位对比**：
  - 整图：[低潮 overview.png](overview.png) ↔ [高潮 tide-high-overview.png](tide-high-overview.png)
  - 西北断桥与富矿沙洲特写：[低潮 tide-low-sandbar.png](tide-low-sandbar.png) ↔ [高潮 tide-high-sandbar.png](tide-high-sandbar.png)

## 开场、渐进扩图与双声道演出脚本（已实装）

已按 [story-and-staging.md](story-and-staging.md) 与 `/grill-me` 对齐方案，将**主机控制 / 守望-04 播报**与**纯本机副官 HUD** 物理拆分为独立世界处理器（全部通过 Mlogent `mlog_check` 0 ERR / 0 SUSPECT / 0 WARN 校验，并与 `everlasting-tide-wp.mlog` 共享 `(4, 4)` `cell1` 状态）：

- **主机控制与渐进扩图世处** [everlasting-host-wp.mlog](../../scripts/everlasting-host-wp.mlog)（356 条指令，链接 `cell1`，含联机客户端镜像分支）：
  - **开局受限视野（保持神秘感）→ 过桥平滑扩图 → 任意位置放下核心即先展全图再亮灯开波**：开局以 `setrule mapArea` 锁定南防波堤与半段南堤长桥 `(164, 60, 120, 80)`（实机俯视：[opening-maparea.png](opening-maparea.png)）；玩家或 MCV 沿桥北进时平滑扩展至整座中心主岛 `(110, 44, 228, 282)`；无论玩家是否将核心放在中心广场，只要放下核心（含 MCV 任意位置展开或异地建核）即进入 `openingPhase = 1`，**保持深蓝暗光并暂停刷波**，分帧平滑将视野展开至 448 × 448（解除 `limitMapArea`），全部展完瞬间切入 `openingPhase = 2`、通过可靠 TCP `setflag`（`ec_open1`/`ec_open2`/`ec_ftide`/`ec_w20..90`）与 `sync deployPos` 实时推送全客户端，无需 `/sync` 即刻在客户端同步开启波次、触发主网闪白亮灯与守望-04 播报；
  - **MCV 安全核心恢复保护与守望-04 播报**：检测 MCV 转运时不误补核，无核且无 MCV 持续 1.5 秒自动在南防波堤补发初代核心防死锁；守望-04 全部市政日志独占本世处 `message announce`（客户端镜像分支同步播放，彻底解决无头服务器 `announce` 丢弃问题），物理杜绝串进副官对话框。
- **过桥片头世处** [everlasting-title-wp.mlog](../../scripts/everlasting-title-wp.mlog)（180 条指令，零链接，本机渲染，`drawLayer = 156/157` 高于 `Layer.light`）：沿南堤琥珀中轴北行时在镜头上方清晰淡入带 **`@dp-AtomicStates` 原子物态徽标**的片名横幅（零 DP 环境自动隐藏徽标不缺图），并随位置依次点亮桥墩两侧照明灯柱（实机截帧：[opening-title.png](opening-title.png)）。
- **纯本机副官 HUD 与精准缺口虚影世处** [everlasting-story-wp.mlog](../../scripts/everlasting-story-wp.mlog)（884 条指令，链接 `cell1` + `message1`，1:1 复刻《退潮以后》视觉与交互 + 外接《蚀月沙洲》副官播报协议，零 `announce`，全程通过可靠 TCP `getflag ec_*` 读取进度，彻底脱离不同步的 `world-cell`）：
  - **1:1 视觉、交互与鲜活人味对白**：像素尺度蓝框（`radius = side * 0.563`、`stroke = side * 0.015`、`%8abcd1` 边框与 `%1a2636ed ↔ %415963ff` 悬停高亮）、悬停困惑表情（`@dp-Yumu-confused`）、空置时隐藏署名、5 秒来电展开动画（`〈 收到通讯请求 〉`）、随机眨眼（2.6～5.1s）、支持 `[...]` 颜色标签原子输出的逐字打字机、7 句空闲点击轮播闲聊、拖拽移位、点头像开关与点对话窗快进/翻页；未加载 DP 时安全降级 `@alpha`；
  - **全息施工虚影与 5 遗迹精准缺口指引**：开局在中心 `core-zone` 泊位投影半透明 `@core-shard` 施工虚影 + 发光边框（[guidance-deploy.png](guidance-deploy.png)）；靠近 5 座未修复遗迹岛时，逐格校验净空并在精准缺口投影对应方块与朝向虚影 + 遥测连线 + 小地图标点——西北 `(95, 324)` 朝东 `@pulse-conduit`（[guidance-nw-ruin.png](guidance-nw-ruin.png)）、西南 `(103.5, 143.5)` `@power-node-large`、东北 `(338.5, 344.5)` `@power-node-large`、东 `(358, 224)` `@power-node`、东南 `(331, 112)` 朝南 `@titanium-conveyor`；复燃单座遗迹、全图亮灯合闸、首次涨潮及 W40/W60/W90/通关时给出自然口吻短句反应；
  - **全城点亮无黑圈冷白闪光光幕**：监听可靠标志 `ec_flash1` / `ec_flash2` 脉冲，在 `drawLayer 154`（高于光源层消除 `light.frag` 黑圈，低于副官 HUD）触发 0.85 秒二次缓出全屏冷白闪白（[lighting-flash.png](lighting-flash.png)）。
- **蚀月沙洲同款副官战场态势播报世处** [everlasting-broadcast-wp.mlog](../../scripts/everlasting-broadcast-wp.mlog)（286 条指令，独立部署于 `(10, 5)`，链接 `processor1=(6,5)`、`message1=(9,4)`、`cell1=(4,4)`、`cell2=(10,4)`，改读 `ec_open2`/`ec_ftide`/`ec_trwarn`/`ec_tlow` 并按 `localMode` 隔离客户端 EMA 缓存）：
  - 全图亮灯开波后自动在空闲间隙推送战术播报（不打断主线/遗迹施工指引），完整复刻《蚀月沙洲》四大监控频道并适配潮汐：我方「经纬」核弹井装填 ≥ 95% 标点提醒、敌军逼近核心 30 格实时动态遥测跟踪（实机截帧：[guidance-broadcast.png](guidance-broadcast.png)）、16 原版 + 3 原子物态核心资源（浓缩钍 / 多诺晶 / 锿）EMA 亏损/亏空预警、电网入不敷出与蓄电跌破 50% 节点标点预警，以及后续周期涨潮战术提醒。

- **遗迹修复检测与暗光逐级点亮世处** [everlasting-ruins-wp.mlog](../../scripts/everlasting-ruins-wp.mlog)（456 条指令，链接 `cell1`，含联机客户端镜像分支）：
  - **双通道非线性 5 遗迹修复检测**：玩家**既可按虚影补齐 1～2 格精准缺口**（西北朝东脉冲导管、西南/东北大节点通电、东节点通电、东南朝南钛带），**也可直接给各遗迹既有残破电力节点通电/仓库供弹**，任一方式均触发复燃——主机写入 `cell1[14]` 并通过可靠 TCP `setflag`（`ec_rnw`～`ec_rse`）同步全客户端，主客两端实时同步执行 `setprop @team` 移交 `derelict` 附属设备、发射对应色系灯浪、播报守望-04 档案日志，并在东北天穹环台中心底座注入功能建筑（原版零 DP 占位 `overdrive-projector`，DP 接入后自动升级跃迁门）。
  - **暗色环境光逐级点亮与全城亮灯闪白**：开局及合闸扩图期间（`openingPhase = 0 / 1`）维持深蓝暮色暗光（`ambientLight.a = 0.78`）；全图展开完成（`ec_open2`）与五座遗迹全复燃（`litLevel = 6`）瞬间，主客两端同步将 `setrule ambientLight` 暗度瞬拉至 `0` 并通过 `ec_flash1` / `ec_flash2` 触发全屏冷白闪光（[lighting-flash.png](lighting-flash.png)），随后平滑落定至目标明度（合闸 `0.56`，每座遗迹 `-0.09`，全亮 `0.11`；高潮 `ec_thigh` 叠加 `+0.05` 海雾暗度；中途加入客户端直接对齐当前明度不重播旧闪白；[开局暗光 lighting-dark.png](lighting-dark.png) ↔ [全城点亮 lighting-lit.png](lighting-lit.png)）。

- **90 波潮汐联动 + 地图站兼容 DP 注入 + 终局胜利世处** [everlasting-waves-wp.mlog](../../scripts/everlasting-waves-wp.mlog)（150 条指令，链接 `cell1`，含联机客户端终局镜像）：
  - **校准版 90 波纯原版配置（80 组全显式绑定 `SpawnGroup`，0 组未绑定）**：参考原版《风化海峡》（同样 100% 绑定单刷兵点）与《碎月群岛》下限，每组均通过 `Point2.pack(x, y)` 指定单一进攻方向（海军全绑 3 处外海深水刷点，陆军全绑 5 处礁石刷点，大考波拆分为多向钳击），`waveSpacing = 120s`（10 分钟 ≈ W05～06 对齐熟练玩家 T3 节奏），全程带递增护盾、阶梯退场与支援舰队混编（`retusa→oxynoe→cyerce→aegires`、`mega`、`nova→pulsar→quasar`）：
    - 实际 `WaveSpawner` 总量：`W01` 3 只 / 270 EHP → `W04` 12 只 / 3,670（单架带盾 `zenith` 防空提醒）→ `W05` 13 只 / 4,820 → `W10` 37 只 / 15,915 → `W15` 24 只 / 18,500 → **`W20` 首次大潮 57 只 / 56,340** → `W30` 维修舰队 47 只 / 73,110 → **`W40` 空军升级大潮 43 只 / 147,460** → **`W60` 归档大潮 T5 先遣 26 只 / 362,560** → `W75` 熄灯预警 24 只 / 517,460 → **`W90` 终局旗舰总决战 29 只 / 759,500**（叠加 Boss 状态 + 潮汐世处加刷 + DP 浮光/车前草编队，等效 90 万+ EHP）。
  - **潮汐联动刷兵**：每波自动读取 `cell1[1]`，高潮与朔望大潮波次（20/40/60/80/90）在外海深水航道加刷海军突袭编队（并在朔望大潮强制触发高潮）；低潮在外围礁石浅滩加刷陆军/爬虫侧翼单位。
  - **零 DP 动态注入**：开局检测 `@dp-ore-doralia`，若已加载原子物态 DP 内容包则自动在东北天穹环台与西北深炉外缘注入天然多诺矿簇；东北/东遗迹复燃后自动升级为 `@dp-warp-gate` / `@dp-entangle-anchor`；35 波起按周期动态 `spawn` 浮光系（`@dp-glint` / `@dp-skim`）与车前草系（`@dp-plantago` / `@dp-therap`）。未加载 DP 时零警告安全降级。
  - **90 波终局胜利判定**：第 90 波敌军清零后写入 `cell1[13] = 1`、关闭刷波、触发全城庆典灯浪与守望-04 + 副官喻晓暮终局收尾对白。

## 内嵌世界处理器总览

### 标准原子物态套件（6 座，布局对齐 `scripts/README.md`）

| 坐标 | 脚本 | 指令数 | 链接与说明 |
| --- | --- | ---: | --- |
| `(0, 0)` | [mcv-core-wp.mlog](../../scripts/mcv-core-wp.mlog) | 574 | `cell1=(1,0)`、`(2,0)` 留空；按登岛开局要求设为 `set keep.last 0` 允许收起南堤末核 |
| `(0, 1)` | [entangle-logistics-wp.mlog](../../scripts/entangle-logistics-wp.mlog) | 855 | `cell1=(3,1)`、`cell2=(4,1)`（1 队独占） |
| `(1, 1)` | [scathe-antimissile-wp.mlog](../../scripts/scathe-antimissile-wp.mlog) | 474 | 无链接 |
| `(2, 1)` | [doralia-ecology-wp.mlog](../../scripts/doralia-ecology-wp.mlog) | 985 | 无链接 |
| `(5, 1)` | [entangle-operator-wp.mlog](../../scripts/entangle-operator-wp.mlog) | 256 | 无链接 |
| `(0, 2)` | [doralia-mining-wp.mlog](../../scripts/doralia-mining-wp.mlog) | 189 | 无链接 |

### 《恒存城》专用套件（两版共用 8 座，世处替换版另有 1 座）

| 坐标 | 脚本 | 指令数 | 职责 |
| --- | --- | ---: | --- |
| `(4, 5)` | [everlasting-tide-wp.mlog](../../scripts/everlasting-tide-wp.mlog) | 420 | 动态潮汐（`setrate 40` 5× 提速，RLE 978 段 / 3,962 格，`cell1`～`cell5`）+ 高潮浸水伤害 + 落潮摧毁裸露洋流发电机 + 联机 `ec_t*`/`sync tideSync` 客户端潮尺与任务栏镜像 |
| `(5, 5)` | [everlasting-title-wp.mlog](../../scripts/everlasting-title-wp.mlog) | 180 | 南堤过桥本机片头（`@dp-AtomicStates` 徽标 + `drawLayer=156/157`）+ 桥墩灯柱序列 |
| `(6, 5)` | [everlasting-story-wp.mlog](../../scripts/everlasting-story-wp.mlog) | 884 | 纯本机 1:1 副官 HUD（可靠 `getflag ec_*` 联机同步、蓝框/悬停/眨眼/来电动画/颜色标签打字机/7 句空闲闲聊/全屏冷白闪光）+ 5 遗迹精准缺口施工虚影 |
| `(7, 5)` | [everlasting-ruins-wp.mlog](../../scripts/everlasting-ruins-wp.mlog) | 456 | 五座遗迹岛双通道修复检测 + 联机客户端阵营移交/灯浪/守望播报与暗光逐级点亮镜像（`0.78 → 0 → 0.56 → 0.11`） |
| `(8, 5)` | [everlasting-waves-wp.mlog](../../scripts/everlasting-waves-wp.mlog) | 150 | 90 波潮汐联动刷兵 + 零 DP 动态注入 + 第 90 波终局胜利判定与联机客户端停波庆典镜像 |
| `(9, 5)` | [everlasting-host-wp.mlog](../../scripts/everlasting-host-wp.mlog) | 356 | 主机控制：开局受限 `mapArea` → 过桥平滑扩图 → 任意位置放下核心先展全图再亮灯开波 + MCV 安全核心恢复 + 联机客户端 `setrule waves`/守望-04 播报镜像 |
| `(10, 5)` | [everlasting-broadcast-wp.mlog](../../scripts/everlasting-broadcast-wp.mlog) | 286 | 蚀月沙洲同款独立副官态势播报（可靠 `getflag ec_*` 同步 + `localMode` 隔离 EMA 缓存：经纬核弹井 / 敌近核心动态追踪 / 19 资源 EMA / 电网 / 周期涨潮，`cell2=(10,4)`） |
| `(11, 5)` | [everlasting-terrain-wp.mlog](../../scripts/everlasting-terrain-wp.mlog) | 59 | 仅世处替换版。开局从 `(12..21, 4)` 的 10 个内存元读取 4,708 段地形数据，恢复遗迹铺装、温泉和植被等 |
| `(12, 5)` | [everlasting-guardian-wp.mlog](../../scripts/everlasting-guardian-wp.mlog) | 302 | 守望-04 检疫巡航。开局 1 架灰队日蚀巡守南堤，扩图后 3 架分区巡逻 |

## 双版验证 · [#179](https://github.com/IliaryLS/AtomicStates/issues/179)

两版各更新 **644 格地板**。首轮共 302 格，分布在南防波堤、向光旧坞、深炉残站和天穹环台。第二轮在主岛补绘 342 格，其中 162 格使用原版彩色地板。与各自的主线原图相比，覆盖层、方块、世处及内存、规则与内嵌资源均未改变。所有改动都避开了潮汐和世处还原区域。

| v160.8 验证方式 | 结果 |
| --- | --- |
| 无头运行 | 两版均无缺失资源、未解析的 DP 常量或空指令。开局还原后，两版地板和覆盖层完全相同，方块仅差 11 个还原设备。 |
| 逐格对照 | 清除首批两名附加敌人以排除战损干扰。分别对照每轮修改前后的载入、开场、展图、五站复燃、高潮及退潮六个阶段，差异仅在当轮目标地板及其颜色。 |
| 主岛建造空间 | 对比第二轮修改前后，在两版展图后和高潮时，遍历横纵坐标均为 136～311 的区域。对传送带、钻头、抽水机、重构厂、跃迁门等 32 种建筑逐格检查四个朝向。共 15,859,712 次 `Build.validPlace` 对照，结果全部一致。通行、矿物和地板资源属性也保持原样。 |
| 离屏客户端 | 复测 MCV 展开与扩图、五处缺口复燃、灯光、潮汐往返和副官播报。第 1、3 波实刷。跳波验证第 20 波加刷、第 90 波清敌后设置胜利标志并停波。联机同步与中途加入仅做客户端仿真。 |
| 编辑器 | 分别导入、另存副本并读回，逐格对照 200,704 格的地板、覆盖层、方块、附加数据及世处代码，均与导入时一致。 |

仍待实测的项目包括独立服务器多客户端联机、地图站实际上传解析、完整 90 波节奏与终局结算。

## 初版验证记录 · #122

- **已完成（静态 + Mlogent + v160.8 离屏客户端实机全流程 + 联机 `@client == 1` 无 `/sync` 仿真）**：
  - 全部 13 枚世界处理器（7 枚恒存城专用 + 6 枚标准原子物态套件）均在 v160.8 零 `NoopI` 加载通过，7 枚新建脚本全部通过 Mlogent `mlog_check`（0 ERR / 0 SUSPECT / 0 WARN，全部可达）。
  - 严格基于作者编辑后的 `maps/S-恒存城-地形初稿.msav` 原地无损补丁（`tileDiffs = 0`、`rulesIdentical = true`、`nameIdentical = true`、`descIdentical = true`，完整保留 `(223..225, 223..225)` `core-zone` 地面与 824 项内嵌 V3.11 精简 DP 资源，静态三层与 80 组全绑定波次表保持 0 个 `dp-*`、0 个未绑定刷兵组）。
  - 实机 DP 态全链路通过：**低潮 → 高潮 → 低潮**（`setrate 40` 5× 提速：`riseTicks = 1999` / `fallTicks = 1935`，3,962 格切换 + 矿物保留 + 浸水伤害 + 水下洋流发电机豁免 + 落潮自动摧毁裸露 `@dp-current-generator` `ebbDestroyed = 2`）、**开局渐进扩图与任意落核先展后闪白亮灯**（南堤 `(164,60,120,80)` → 过桥带徽标片头 → 补核保护不误触 → 中心落核、非中央 `(176,200)` 落核与 MCV 任意位置再展开均在扩图期维持暗光 `0.78`、满图解锁瞬间触发 `flashSeq = 1` 无黑圈全屏冷白闪光 + `ambientLight.a = 0 → 0.56` 并开波）、**1:1 副官 HUD 与精准缺口修复**（全部 5 座遗迹精准缺口补齐触发 `mask = 31`、`litLevel = 6`、二次全城闪白 `flashSeq = 2`、`alpha → 0.11` 与 `dp-ore-doralia` / `dp-warp-gate` / `dp-entangle-anchor` 注入）、**独立副官战术播报**（敌近核心实时触发外接播报渲染于副官 HUD）、**实机 `WaveSpawner` 定向刷兵与终局胜利**（W01 实刷精确 3 架 `flare`、W03 实刷 4 艘 `risso` 在外海深水区 100% 存活 + W20 朔望大潮加刷 + W90 清零通关）。
  - **多人联机无 `/sync` 仿真通过**：在真实 `Vars.net.setClientConnected()`（`@client == 1`）且客户端本地 `cell1[1..20]` 全零未同步的前提下，仅注入服务端实际下发的 `SetFlag`（`ec_open1`/`ec_open2`/`ec_flash1`/`ec_rnw`/`ec_thigh`/`ec_win`）与 `SyncVariable`（`deployPos`/`tideSync`），实测验证客户端无需 `/sync` 即可实时开启 `waves`、触发环境光闪白与明度落定、翻转广场灯柱与遗迹建筑归属 `@sharded`、触发副官合闸/遗迹/终局剧情与全屏冷白闪光、刷新潮汐任务栏倒计时并激活独立态势播报；另测中途加入客户端直接对齐 `litLevel = 2` 明度且零旧台词/旧闪白重播。
- **待后续人工实机/线上验收**：
  - 真实独立服务器（Dedicated Server）多客户端实测落核扩图亮灯与遗迹复燃同步表现、地图站实传解析校验、客户端交互手感与 90 波全程节奏微调。
