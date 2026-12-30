# 退潮以后 · 喻晓暮与旧热力站

[下载可编辑地图](../../maps/退潮以后.msav) · [首次投钍 #78](https://github.com/IliaryLS/AtomicStates/issues/78) · [任务 #64](https://github.com/IliaryLS/AtomicStates/issues/64) · [双翼 #66](https://github.com/IliaryLS/AtomicStates/issues/66) · [北区 #69](https://github.com/IliaryLS/AtomicStates/issues/69) · [副官剧情 #70](https://github.com/IliaryLS/AtomicStates/issues/70) · [MCV 第一课 #71](https://github.com/IliaryLS/AtomicStates/issues/71) · [环海地形 #63](https://github.com/IliaryLS/AtomicStates/pull/63) · [教学顺序 #57](https://github.com/IliaryLS/AtomicStates/issues/57)

用 Mindustry v160.8 编辑器导入 [退潮以后.msav](../../maps/退潮以后.msav)，或创建沙盒对局。地图内嵌原子物态，初始无波次，建造需要实际扣料。你从南堤起飞，驾驶的是核心机。接管 MCV 后才能开车搬核心。

## 全队共用的航线

1. **南堤到圆厅**　开局可以沿桥飞，也可以从两侧海面绕过片头。开车的人沿蓝色箭头过桥。
2. **东西两翼**　把核心展开在北岸红点 (248,162)。蓝灯指向辐照台，粉灯指向嬗变室。此时可以分头行动。
3. **全岛**　全队给圆厅的电磁离心浓缩机投满 24 份钍。机器开始发热后，北边的地幔井、淬相车间和外围的[六个选修区](#六个选修区)全部开放。沿琥珀色箭头可以飞到北站。

[两翼开放时的指引](wings.png) · [启动后的圆厅](island.png)

区域由 (219,171) 的[路标世处](../../scripts/tutorial-signs-wp.mlog)通过 `setrule mapArea` 控制。地图在编辑器里保持完整，开局首轮限制为 (208,52) 起的 80×140 格，再扩大到 (166,48) 起的 164×178 格，最后解除限制。矩形范围内的东南物流站也会随两翼提前开放。全队进度写入 `as-tide-docked`、`as-tide-powered` 两个标志。重新收核、复位、换机、读档都不会缩回去。客户端只在附近看见短暂的提示光圈，聊天和飞行不受影响。

## 全量联调版

V3.2 内嵌 1,012 项资源。试射岬为 8×8 的神曲留出完整占地，维护台能够在空位恢复炮台和相邻电源。B 区采用[标准纠缠物流](../../scripts/entangle-logistics-wp.mlog)，配有两个专用世界内存元和[独立算子世处](../../scripts/entangle-operator-wp.mlog)。

早期版本整合了 [B1 徽标](https://github.com/IliaryLS/AtomicStates/pull/68)、[MCV 修复](https://github.com/IliaryLS/AtomicStates/pull/75)、[车前草系和采掘](https://github.com/IliaryLS/AtomicStates/pull/77)与[热量调整](https://github.com/IliaryLS/AtomicStates/pull/80)。换热器在 10 热时每帧产出 0.5 临界蒸汽，400 热时达到上限。释热器的造价为 75 钢化玻璃、60 钛、35 相织布和 13 万象合金。教程仍从收核、过桥和手投 24 钍开始。

本版还包含[地幔钻机调整](https://github.com/IliaryLS/AtomicStates/pull/83)和[多诺晶、浓缩钍新贴图](https://github.com/IliaryLS/AtomicStates/pull/85)。旧站井口仍产 18 矿渣/秒。将钻机完全铺在热岩或岩浆岩上，产量分别为 42 和 54 矿渣/秒。

全图共 41 座世处。彼岸花现在每 30 秒自行释放一架珠芽，旧的 (263,90) 位置留空。更新旧图时移除该处的 `plantago-logistics-wp.mlog`，避免重复放机或扣除纠缠算子。

两座无链接世处使用[车前草系 #77 的脚本](https://github.com/IliaryLS/AtomicStates/tree/2698280ff55ac51104e8d75f262bcf70ae2d5c76/scripts)。(262,90) 直接装入 `doralia-mining-wp.mlog`。(261,90) 装入 `doralia-ecology-wp.mlog` 时，在 `sensor seed.type seed.u @type` 前插入以下判断，让双舱的十秒实验独立管理四个样本。

```mlog
jump F_lab_check notEqual seed.y 108
jump L_seed_next_u equal seed.x 373
jump L_seed_next_u equal seed.x 383
jump L_seed_next_u equal seed.x 409
jump L_seed_next_u equal seed.x 419
F_lab_check:
```

## 误拆与复位

本图[设施维护 #76](https://github.com/IliaryLS/AtomicStates/issues/76) 将**拆除返还设为 0**。自己造的建筑也一样，拆前先确认位置。开关、物品源和装卸器都可以直接调整。

固定设备误拆后，维护台连续两次发现缺件且整块占地都空着，就会补回设备。若有施工框或其他建筑挡住，先移走占位。修复不会恢复设备原有库存或生产进度。关键设备旁加了备用电源，重建后不依赖旧的远程电线。装有[服务器保护](../../tools/tutorial/server/README.md)时还会提前拦截玩家拆除、覆盖或搬走固定设施的请求。

![晓暮提示嬗变室的设备已补回](repair.png)

想重新做实验时，在本区维护台打开**左侧开关**，8 秒内打开**右侧开关**确认。随后有 5 秒倒计时，关掉任一开关即可取消。维护台由全队共用，同一区的其他人也能取消。

![嬗变室复位倒计时](countdown.png)

- 维护台会恢复本区预置设备、管带、供料和默认配置，清空实验物料。可拆的实验管带留给玩家排查，等主动复位才补回。
- 旧站的换热器和传输机、辐照台的合金墙、地幔井的脉冲导管会重新留空。只清除指定位置上符合教学要求的建筑。相同队伍在原位补建的同型号也算预置件。
- 七只样品箱只清理单一指定产物，靠近核心或混有其他物品时跳过。B 区只清理独立收发端的铜、铅和纠缠算子。贴核共享库存或混有其他货物时保留整仓。复位前请先取出要保留的实验材料。
- 核心、共享库存、MCV 收放区和自由堆场不在复位清单内。复位不重置玩家的剧情记录。

## 00 把核心开到北岸

![开场，水面上的屋顶](reef.png)

开局从南堤出生时，镜头先带你去看那块「礁石」。两句通讯自动播完，镜头回到核心机，才开始收核。此时可以点对白快进，或点晓暮的头像收起、重听。

南堤有两座核心。左边那座留给大家重生。这次要搬的是桥口正中的一座。

1. **先在空地按住射击。** 直接点核心会打开物品菜单。跟着晓暮的指引，把准星放在核心上方的空地 (248,95)。
2. **不要松手**，把准星移到正中的核心 (248,92) 上，停半秒。看到核心收成 MCV 再松开。停留时间从移入核心时开始算。
3. 按住 Ctrl 单击车身接管 MCV，触屏用双击。沿桥向北开。队友已经在开车时，其他人可以先飞到北岸接应。
4. 停在六条送料带之间，瞄准虚影中心的红点 (248,162) 按住射击一秒。准星可以贴着车身，读条时车不会被拖向准星。展开前看清 3×3 轮廓，偏一格可能覆盖送料带。展开后，左排送入铜、钢化玻璃、石墨，右排送入铅、巨浪合金、钛。观察核心库存变化。

![在核心北边的空地起手](ground.png)
![保持射击，准星移到核心](landing.png)
![北岸接料台的 3×3 虚影](dock.png)

车停进泊位后还要展开。热交换器需要 75 铜、50 钢化玻璃和 25 石墨。核心库存由全队共享。放偏了可以重复前两步收核。车辆丢失时，保持南堤原位 3×3 范围空闲，约六秒后补回一座核心，已有库存不变。

**看完整片头**可以沿桥中央一直向北行进。上桥后速度调整为每秒 4 格。四组署名依次上移、淡出，每屏约 2.5 秒。到北岸时，徽标与《退潮以后》一起出现。停在桥上时，当前页最多显示五秒。

**跳过片头**时，核心机可以从出发点向左或向右偏几格，沿海面直接飞到旧站。超过南端入口后再回桥上，名单不会半途开始。已经上桥也可以中途飞离。回到南堤再沿桥北行即可重看。

[主要作者](credits-a.png) · [贴图绘制　sage　Gemini4-Neon](credits-b.png) · [本地图制作](credits-c.png) · [社区支持](credits-d.png)

![北岸桥头标题](title.png)

## 间章 · 礁石

《碎月群岛》之后，前往《蚀月沙洲》之前。喻晓暮已经做了一段时间的副官。说好由她带路，这一次却是指挥官先在海面上标出了一块礁石。

开场之后，长桥留给制作名单。进圆厅时，晓暮直接教你给离心机投钍。队友已经开炉时，她会根据现场接着讲。

**三处值得停留的地方**

1. 从圆厅向北飞到两翼之间，例如 (248,211)。错过开场的玩家可以在这里点头像补听屋顶那段，对话结束后再点一次。已经听过开场的玩家点一次就能听她讲[碎月群岛的第一张海图](chart.png)。中途离开也可以回来重听。
2. 留心西罐进汽后她提到的本地习惯。想知道她为什么这么谨慎，可以去东南的[隔离岛](precautions.png)听完任意一舱的提醒。两间都能直接参观，不要求启动实验。
3. 北线朝向正确、北侧换热器收到热且北罐有汽时，回旧站听听晓暮在南堤看见了什么。随后飞回南堤桥口 (248,92)。开头、隔离舱和老海图的阅读记录各自生效，迟到的玩家也能听到完整的返程对白。

两条支线都可以跳过。返程没有胜负判定，也不会替大家切换地图。多人共享实验结果，每个人听到的细节取决于自己的行程。首次通关后想看另一种返程，可以重新进入地图。

- 轻点正在打出的对白，立即看完这一句。再点可往下读，最后一句读完可收起。
- 点头像可以收起或重看当前现场的对白。按住头像拖动可以挪位置。两翼之间的旧事需要主动点开。在其他没有实验提示的空地上点头像可以查看操作提示。
- 交互借用单位的射击输入，点按时也可能开火。各人独立阅读，机器和库存仍由全队共用。剧情不会因为原地折返而反复弹出。收核、取钍和投料等操作按当前进度继续提示，重新连接后会重新判断。
- 试着把旧站的声子传输机转向南，再转回来。晓暮会看箭头和罐里的蒸汽。西翼则可以先等一颗晶体进箱，接着拆掉靶墙，观察她如何判断现场。

[取钍](guide.png) · [投钍](handoff.png) · [送热箭头接反](backwards.png)

## 圆厅内的一次检修

![先点西侧补给箱取钍，01 读数牌显示投料进度](guide.png)

**拿到钍以后**，按住核心机，拖到正中的电磁离心浓缩机上再松开。看南侧的「01 钍」读数，全队凑满 24 份后装卸器就会接手。

![携带钍时，晓暮把引导线移到离心机上](handoff.png)

水、电已经接好。中央留给玩家接设备，四角的偏舱保留旧水箱、料箱、电池和断管。沿环廊可绕开机器，从两侧穿过。现场读数只在控制单位离圆厅中心 17 格内出现，离开后撤掉。

编号沿用整张地图的教学顺序。从圆厅向西北和东北飞能分别到达 03A、03B。沿西翼向北到 05 地幔井，再沿送渣管向东到 06 淬相车间。多人共用机器，分头做西、东两面时不需要抢同一个物品源。

| 检修位 | 在地图里做什么 | 怎样看出接对了 |
| --- | --- | --- |
| 01 西箱取钍 | 从 (245,168) 的箱子向 (248,174) 的电磁离心浓缩机手投至少 24 份。 | 装卸器开始续钍，热量从 0 升至 15。首批 8 个浓缩钍经装甲带进入右下料箱。 |
| 02 西侧接汽 | 在 x=245…246、y=173…174 空位放一台热交换器。 | 它与浓缩机接触两格，收到 10 热。西罐开始进汽。 |
| 04 东侧熔融 | 在 (250,171) 和 (251,171) 两个物品源分别选多诺晶、銰。 | 熔炉在 10 热下工作，东罐收到熔液。 |
| 07 北侧修复 | 参照南门旁的旧传输机，在红点 (248,176) 放一台朝北的声子传输机。 | 北侧收到 5 热。转向南，管内余汽排完后北罐读数停涨。转回北，读数继续上升。 |

施工时按浅蓝框内的虚影对位。头像收起后虚影仍在。施工、已有建筑占位或离开现场时隐藏。北线需要先把北箱里的四份万象合金交给核心，另外备好八份巨浪合金。

[热交换器虚影](exchanger.png) · [声子传输机虚影](relay.png)

![在客户端副本中修复后，热源与三只罐子的实测读数](active.png)

三只罐子显示各自存量的整数部分。满罐时先排出一部分再观察。图中运行状态来自本地试验，分发的地图仍是未选物料、留有两处检修位的冷机状态。

## 03A 西翼辐照台

![尚未摆墙的靶位](target.png)

临界蒸汽已经接好。飞到 (196,201)，在两块金色墙中间的红点 (195,201) 放一块 **巨浪合金墙**。左侧三格是射线通道，保持空旷。射线从 (191,201) 向东照射。约 23 秒后，北面的箱子收到第一颗多诺晶，靶墙仍然完整。

拆掉中间一格，观察停产。补回靶墙，在西南角的液体源 (188,197) 选择多诺莉安，比较同样时间的出晶量。若误拆增值仪，先放回靶墙，再让增值仪朝东落位。

![照射时的靶面、出料箱与蒸汽支路](irradiation.png)

## 03B 东翼原子嬗变室

在 (294,201) 机器南侧，左边 (293,196) 的物品源选 **浓缩钍**，右边 (295,196) 选 **铅**。分类器让銰直行，送到右上箱。钛经侧面分流进入右下箱。每批消耗两份浓缩钍和一份铅，产生一份銰和三份钛。先到达的一路可能短暂领先。北侧的高压气罐回收临界蒸汽。

![嬗变室分料，两只箱子分别收到 4 份銰和 12 份钛](transmutation.png)

目前两间实验室使用本地物品源和液体源，可以分头练习。现场显示的是箱内现有数量。旧站 04 工位可按三份多诺晶配一份銰的比例试熔，这两路物品尚未接到旧站。

## 05 地幔井

![井口南面的缺口，东侧的矿渣缓冲罐](well.png)

从辐照台向北飞，在井口下方两块金色墙之间的 (190,241) 补一格**朝北的脉冲导管**。临界蒸汽从下方高压气罐送进钻机。若箭头朝反了，提示会提醒你转向。东侧矿渣罐开始进料后，沿着管道向东就能找到淬相炉。

[送汽后的井口](well-active.png)显示缓冲罐的实时存量。淬相炉也在运转时，罐内可能只剩很少的矿渣。拆掉刚才那格导管，可以观察到井先停、管内余料耗尽后炉子再停。

## 06 淬相车间

![淬相车间试车，万象合金向北，副产物向东](smelter.png)

| 位置 | 操作 | 观察 |
| --- | --- | --- |
| 炉东 (249,244) | 液体源选多诺莉安 | 绿色支路向西进炉 |
| 炉南 (240,236) | 物品源选巨浪合金 | 金色物品沿传送带向北 |
| 炉西 (232,241) | 井已开时留空。单独试车时可选矿渣 | 矿渣从西侧容器入炉 |
| 炉北 (240,250) | 观察预设的分类器 | 万象合金直行入北箱，其余样品进东箱。东箱满后，多余副产物从溢流支路排空 |

每次产出随机，先看能否持续排料。东南角 (253,238) 是独立的备件物品源。可以从这里给旧站 07 的送热检修备料，右侧备件箱不计入淬相读数。

## 六个选修区

从圆厅往西飞到 (219,174)，往东飞到 (277,174)，靠近[路牌](wayfinding.png)就能看到方向。设备和开关全队共用，读数跟着各自的单位走。晓暮在每个房间首次到访时给出提示，点头像可重听。堆场和隔离岛两舱各有独立提示。

| 区域和实景 | 从哪里开始 | 看什么 |
| --- | --- | --- |
| [A 热能工程](heat.png) | 西厅 (108,189) 和 (108,179) 两个物品源都选钍，等离心机升温 | 上排直送 15 热，下排北、东、南各 5 热。东厅用无穷换热器把热存入临界蒸汽。拨动 (141,185) 释热，关闭后再蓄汽 |
| [B 纠缠物流](logistics.png) | (295,123) 选铜，(301,123) 选铅。等铜到仓，清空 (319,131) 装卸器的筛选，再从 (317,131) 接收仓取走试送的 1 件铅 | 同种货攒到 31 才发。空选时每种货先试送 1 件，取走后才成批补给。单种低于 100 时最多补到 200。这里每收 1 件花 1 个本地产出的算子 |
| [C 材料防御](materials.png) | (342,207) 选沙，(342,204) 选多诺晶。看右侧水箱。再给 (341,197) 接临界蒸汽 | 谐振转化室回收水，共振晶塔生成晶体。东架 (360,207) 选钍启动雷达，(364,195) 选銰让复合墙展开屏障。换错液可改回，排液口会清管，罐中可能留有旧液 |
| [D 试射岬](range.png) | (344,273) 开关启动神曲，预热时再按可取消。缩小视野看东侧 52 格的红靶 | 观察激光和后续弹道。每次只打一轮，扣弹后停火。靶心是地面标定点，计数记发射轮数，不统计命中和伤害 |
| [E 机库](hangar.png)与[船坞](launch.png) | 北排六个机位选钛。第二条是星辉改浮光。东南的 (140,126) 选硅，观察浮光逐级升为掠影、天衡 | 成品停在挡墙前。船厂展示潮界配方。按 (128,120) 单独放下一艘潮痕，去 (120,89) 接管后向南出海。全队共用一艘，损失后可再申请 |
| F 隔离岛 [西舱](isolation.png)与[东舱](blight.png) | 从物流区沿海上栈桥向东。按 (378,115) 看同化，按 (414,115) 看凋零 | 左槽对照，右槽处理。首秒记录结束后显示结果，10 秒自动复位。随时再按可中止，两舱互不干扰。只处理本舱生成的晶种 |

**两处练习空地与扩展选修区（V3.12+）**　从热能工程向北，(102,239) 起有 72 × 48 格堆场，南沿 (135,237) 有万象合金备料；堆场北/东/西三翼已增设 **G 跃迁门试验区**（双门跨距传送与末核安全提示）、**H 悖论反应堆试验台**（临界蒸汽 + 纠缠算子发电与黑洞警示）及 **I 超临界钍堆供热示范 / 车前草系说明**，中央保留开阔自由堆场。物流区东南 (323,112) 起的 12 × 12 格留给核心收放。船厂以南 x=109…132 的 24 格深水航道直通地图边缘。

## 地图维护与复验

- B 区物流世处在 (303,118)，只链接 (304,118) 的 `cell1` 和 (305,118) 的 `cell2`。前者供核心出货排序，后者记录各仓按物品试送和取用的状态。(306,118) 的算子世处无链接。两座世处都属于黄队。B 区维护台另用 (309,119) 的内存元。
- 练习贴核收发时，同队的多个核心共用库存。让货物经过一个贴核端和一个独立端。两个贴核端之间不互送。
- (262,87) 的 [MCV 世处](../../scripts/mcv-core-wp.mlog) 链接 (263,87) 世界内存元，(264,87) 留空。教程专用程序由 `TutorialStationCheck.tutorialMcv()` 拼合。仅扫描 1 队，保留末核保护，锁定 (238,94) 的重生核心，桥上速度交给长桥世处。驾驶时须瞄准三格内才能展开，避免在界面上长按时意外展开。[救援逻辑](../../scripts/tutorial-mcv-recovery.mlog) 在主循环末尾执行，检查核心数、车辆和空位后决定是否恢复。
- [喻晓暮世处](../../scripts/tutorial-story-wp.mlog) 在 (262,89)，无链接。沿用 [#55 的副官界面](https://github.com/IliaryLS/AtomicStates/pull/55)，用本图坐标替换单一目的地。开局前 1800 tick 首次在南堤连接时，若桥口核心仍在且没有其他过场，则在本机播放两句开场。主动回正镜头后释放控制，超时、换机或死亡也会退出。标记从 5400000 加十倍地块序号起算。末两项为建筑纹理与边框。开场连线约 2.5 秒，常规连线约 5 秒，使用原图提示音、框体淡入和头像纵向展开。长桥上不显示头像或引导线。
- 剧情分支按地点和状态选取，保存本机已读记录。`scene` 是当前片段，`beat` 是该段的句序，`seen` 负责避免重复弹窗。`knewReef`、`logged`、`penStory` 与 `caution` 分别记录屋顶、北线、海图和隔离舱的关键句是否完整显示。点按快进同样有效。地点经过时对白还没打完，不会提前解锁对应的回忆。`en`、`en_US`、`en_GB` 使用英文，其他语言使用中文。设备移动后需一同修改条件、指引坐标和对应房间的读数世处。
- [长桥世处](../../scripts/tutorial-title-wp.mlog) 在 (263,89)，第一条链接指向 (253,95) 的 `dp-AtomicStates`。主机在 |x−248|<2.5、102≤y<108 的入口识别北行玩家。用 `setprop @speed` 指定每秒 4 格，离开桥面、到达 y=156、南返或换机后解除。跳过已有加速或永久动态属性的单位。
- `@status-dynamic` 到时不自动撤销。世处把 86400 到 86438 秒之间的剩余时长作为本图的识别范围，主动清理，分批检查换机和掉线后归还 AI 的单位。其他程序请避开同样的动态状态时长，并在拆除长桥世处之前让玩家离桥。
- 各客户端按本地位置在 y=115、125、135、145 依次换页，y≥156.5 清理，回到 y<102 重置。文字、描边、徽标和底板一起渐变。标记从 8000000 加四倍世处地块序号起算。
- [北区读数](../../scripts/tutorial-north-wp.mlog) 在 (260,238)，按地幔井和淬相车间的入口、设备和储箱给出检修提示。标记从 11000000 加四倍地块序号起算。
- [两翼读数](../../scripts/tutorial-labs-wp.mlog) 在 (205,194)，按玩家所在房间切换同一组四个标记。编号从 10000000 加四倍地块序号起算。读数只观察设备和储箱。
- [物资补给世处](../../scripts/tutorial-supply-wp.mlog) 在 (261,89)。原有 36 个物品源中，北岸 6 路、中央 1 路和选修区 8 路改用仓库或容器，保留 21 个手动选料口。主机每 30 tick 检查库存，只补原位、同队且未贴核的补给箱。北岸两座仓库各接 3 台装卸器。中央钍箱只放钍，(247,168) 的装卸器每帧检查浓缩机库存及旧站复位请求。实验复位后必须重新手投第一批。选修区的料箱位置和物品见 [ElectiveSupply](../../tools/tutorial/ElectiveSupply.java)。
- [读数世处](../../scripts/tutorial-station-wp.mlog) 在 (254,160)，按地图坐标读取热源和三只指定容器。搬动设备后要一起修改读取点、距离中心与文字位置。标记编号从 9000000 加四倍地块序号起算。四组编号与 [#54 副官](https://github.com/IliaryLS/AtomicStates/issues/54) 的预留范围分开。
- 在编辑器里把修改后的脚本导入对应世处，另存时包含资源。单独修改仓库的 `.mlog` 文件不会改变地图里的程序。

使用 JDK 17 和原版 `server-release.jar`（#217 复测使用 v160.7）。从仓库根目录运行。测试只在内存里补设备和配置物料。

```powershell
$jar = 'server-release.jar'
$out = 'dist/tutorial-check'
New-Item -ItemType Directory -Force -Path $out | Out-Null
$labs = Get-ChildItem tools/tutorial -Filter '*.java' | Where-Object { $_.Name -notin 'TutorialDistricts.java','MaintenanceExport.java','StoryExport.java' }
javac -encoding UTF-8 -cp $jar -d $out tools/TutorialStationCheck.java tools/TutorialMcvCheck.java tools/TutorialStoryCheck.java $labs.FullName
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" TutorialStationCheck "maps/退潮以后.msav" "$out/game-$([DateTime]::Now.Ticks)"
foreach ($room in 'FlightCheck','HeatMaterials','LogisticsDock','Range','Isolation','ResetCheck','MaintenanceCheck') {
    java "-Dfile.encoding=UTF-8" -cp "$jar;$out" DistrictCheck "maps/退潮以后.msav" $room
    if ($LASTEXITCODE) { throw $room }
}
```

复现 #217 局部升级时，用 v160.7 原版服务端运行[迁移工具](../../tools/tutorial/TutorialLogisticsUpgrade.java)。工具只接受 `b93ff80` 的正式教程原件，按 SHA-256 核对，拒绝覆盖已有文件。它检查新增两格是否空闲，通过游戏序列化逻辑与链接，只改写 B 区物流、第二个内存元、算子、B3 留言、B 区维护台程序、双语副官和 MCV 共七格。地形、规则、资源和其余建筑保留原始数据。以下命令沿用上面编译好的目录，另存副本后回读。

```powershell
git archive --format=zip --output="$out/tutorial-base.zip" b93ff80 -- "maps/退潮以后.msav"
Expand-Archive -LiteralPath "$out/tutorial-base.zip" -DestinationPath "$out/base"
$candidate = "$out/ready.msav"
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" DistrictCheck "$out/base/maps/退潮以后.msav" TutorialLogisticsUpgrade $candidate
if ($LASTEXITCODE) { throw "TutorialLogisticsUpgrade" }
foreach ($room in 'LogisticsDock','MaintenanceCheck') {
    java "-Dfile.encoding=UTF-8" -cp "$jar;$out" DistrictCheck $candidate $room
    if ($LASTEXITCODE) { throw $room }
}
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" TutorialStoryCheck $candidate scripts/tutorial-story-wp.mlog
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" TutorialStationCheck $candidate "$out/upgrade-game"
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" TutorialMcvCheck $candidate "$out/upgrade-mcv"
```

[六区生成器](../../tools/tutorial/TutorialDistricts.java) 只接受尚未摆放六区设备的旧底图。复现本次布局可从 `d802ac2` 单独取出该图。在独立空目录里保存输出，不要覆盖正在编辑的版本。下例另需 v160.8 桌面版。预览只在另存和回读后才开启设备。

```powershell
$client = 'Mindustry.jar'
git archive --format=zip --output="$out/base.zip" d802ac2 -- "maps/退潮以后.msav"
Expand-Archive -LiteralPath "$out/base.zip" -DestinationPath "$out/base"
javac -encoding UTF-8 -cp "$client;$jar;$out" -d $out tools/tutorial/TutorialDistricts.java
java "-Dfile.encoding=UTF-8" -cp "$client;$out;$jar" TutorialDistricts "$out/base/maps/退潮以后.msav" "$out/export" --preview
python tools/tutorial_rules.py "$out/export/interior.msav" "$out/ready.msav"
```

[维护版生成器](../../tools/tutorial/MaintenanceExport.java) 从六区版 `8fa5357` 出图。它从编辑器读出固定设施的类型、位置、方向、配置和留言，写入[各区巡检程序](../../scripts/tutorial-maintenance.mlog)与服务器保护清单。增加固定设施时在维护前的底图上改，检查[分区和分类](../../tools/tutorial/Maintenance.java)，再生成一次。请勿用玩家存档生成清单。

```powershell
git archive --format=zip --output="$out/six.zip" 8fa5357 -- "maps/退潮以后.msav"
Expand-Archive -LiteralPath "$out/six.zip" -DestinationPath "$out/six"
javac -encoding UTF-8 -cp "$client;$jar;$out" -d $out tools/tutorial/TutorialDistricts.java tools/tutorial/MaintenanceExport.java
java "-Dfile.encoding=UTF-8" -cp "$client;$out;$jar" MaintenanceExport "$out/six/maps/退潮以后.msav" "$out/maintenance" --preview
python tools/tutorial_rules.py "$out/maintenance/interior.msav" "$out/maintenance/ready.msav"
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" DistrictCheck "$out/maintenance/ready.msav" ResetCheck
```

[航线测试](../../tools/tutorial/FlightCheck.java)实测偏一格展开、两翼解锁、初次投钍、提示消退与两次保存重载。其余分区的独立测试从开放全岛后开始。

[复位测试](../../tools/tutorial/ResetCheck.java)覆盖超时、取消、不同工位和本地提示。[维护测试](../../tools/tutorial/MaintenanceCheck.java)在沙盒规则下实际拆墙核对返还，破坏供电、开关、源和多格建筑，再检查补回、占位、混装货物和 12 区复位。服务器过滤另按[模组说明](../../tools/tutorial/server/README.md)测试。

[双人收核测试](../../tools/TutorialMcvCheck.java) 通过游戏的 `aim` 和 `controlWeapons` 输入，覆盖从空地持续射击移入、提前松开、争抢车辆、桥面行驶、实心障碍、贴车展开、材料不足、实际施工扣料、补仓和救援。三代车的单位定义均设 `aimDst: 0`。手动更新旧图时，需同时更新单位定义与本图专用的 MCV 程序。

```powershell
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" TutorialMcvCheck "maps/退潮以后.msav" "$out/mcv-$([DateTime]::Now.Ticks)"
```

v160.8 编辑器另存时会省略默认关闭的无限资源和波次。沙盒预设会重开两项。发布前用 [tutorial_rules.py](../../tools/tutorial_rules.py) 生成新副本并对该副本运行检查。例如 `python tools/tutorial_rules.py "另存的退潮以后.msav" "验收副本.msav"`。仅接受本图的 v13 格式，输出路径必须尚不存在。

[复验程序](../../tools/TutorialStationCheck.java) 检查空地、出海航道、[教学世处与源码](../../scripts/README.md)的一致性、冷机、供料、两路产汽、熔融、反向断热和首批出料。本轮 #217 用 v160.7 无头端复测。此前版本通过 v160.8 无头端检查，并在桌面端做过编辑器读入、另存、重新载入和实际渲染。早期的首次投钍版保留 721 项内嵌资源、地板和矿层。北岸两块装饰墙让位给仓库，重新生成的维护清单保护 749 处设施。

成图复测中，热台稳定后测得 15 与 5/5/5。B 区先送 31 铜，清空筛选后试送 1 铅。样品留仓时不再发送，取走后再送 31 铅，共扣 63 个算子。两个核心各贴一个收发端，共享库存中的 64 硅和 128 算子在 120 tick 内保持不变。神曲连续两轮均向东发射，预热取消未计数。六个专精机位和天衡进阶线均有成品，重复申请只放下一艘潮痕。两舱同开时对照样本都是 100，首秒同化约 98.3、凋零 44，同格旁观晶种保持 100。

长桥复验用七名模拟玩家和一台 AI 同场。两名北行玩家同时限速，另测左右海路、重新汇入、南返、换机、保留加速与已有自定义移速。桌面端沿桥持续北飞的五屏分别显示 144、150、150、150、169 tick。另测两侧绕行、中途离开、原地超时与重新上桥。

北区复验检查了冷机、供汽、矿渣输送、实际分料、拆管停机、独立供渣、备件隔离，以及副产物满箱溢流和腾空恢复。一次 1800 tick 联测中得到 7 份万象合金和 59 份副产物，验收只检查出料与分流，不限定随机数量。

双翼联测覆盖补墙、撤墙、增速、分料和蒸汽回收。从补墙、双源供料开始，第 505 tick 收齐第一组銰和钛，第 1359 tick 收到首颗多诺晶。分拣 12 批后两箱分别为 12 銰与 36 钛。

### 更新《礁石》对白

[对白表](../../tools/tutorial/dialogue.json)的每句依次填写头像、引导点、中文和英文。头像用常、笑、疑、工表示。引导点填坐标、跟随载具的「车」或无指引的 `null`。数字键是场景号，其他键用于开场回扣、海图、触屏接管等替换句。运行 [tutorial_dialogue.py](../../tools/tutorial_dialogue.py) 只改写副官脚本的生成段。整个程序受 1000 条指令限制，替换句也计入总数。

[StoryExport](../../tools/tutorial/StoryExport.java) 可直接读取当前地图。[海岸与航标](../../tools/tutorial/IslandDetails.java)只改地板，可重复执行。导出时同步更新副官、圆厅读数、区域开放、路标、补给程序、留言和 12 份维护表。使用前文的 `$client`、`$jar`、`$out` 和已编译的无头测试类，输出到新目录。预览模式只在一次性编辑器副本里模拟出生、取钍、投料与升温。

```powershell
python tools/tutorial_dialogue.py
python tools/tutorial_dialogue.py --check
javac -encoding UTF-8 -cp "$client;$jar;$out" -d $out tools/tutorial/TutorialDistricts.java tools/tutorial/MaintenanceExport.java tools/tutorial/StoryExport.java
java "-Dfile.encoding=UTF-8" -cp "$client;$out;$jar" StoryExport "maps/退潮以后.msav" "$out/story" --preview
python tools/tutorial_rules.py "$out/story/interior.msav" "$out/story/ready.msav"
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" TutorialStationCheck "$out/story/ready.msav" "$out/story/game"
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" DistrictCheck "$out/story/ready.msav" MaintenanceCheck
```

[副官交互测试](../../tools/TutorialStoryCheck.java) 在两个独立的模拟客户端中运行原生逻辑执行器。它覆盖错过开头、两人不同返程、支线重听、混合语言、铜筛选转为全物品、井口接反和余汽判定。使用上面的 JDK 和服务端环境执行以下命令。

```powershell
javac -encoding UTF-8 -cp $jar -d $out tools/TutorialStoryCheck.java
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" TutorialStoryCheck "maps/退潮以后.msav" scripts/tutorial-story-wp.mlog
```

另用模拟玩家接管试航船，沿深水航道从下水点驶到距南边界约 5 格处。五个路口的方向牌与离场清除均已复验。真实多客户端同时操作、移动端字号和手动驾驶待验收。

桌面端加载时仍有既有的 `Sound not found: dp-sonar` 警告。此次未修改声音资源。双翼向旧站的物品运输和主线判定尚未接入。
