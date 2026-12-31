# MCV 投影与碾压验证 · #247

[部署说明和地图配置](../../scripts/README.md#碾压与展开) · [主世处](../../scripts/mcv-core-wp.mlog) · [显示世处](../../scripts/mcv-display-wp.mlog)

## 操作与判定

- 主世处 v2.9 负责碾压、收放、库存和判负。标准版 677 条指令，保留 v2.7 的预览执行节奏。直接删去特效指令会提前采样，影响移动目标的接触伤害，因此用等长的诊断取样记录上一次收放和地块探测。越界时先清零可用标记。3、4、5 格核心的整数锚点分别向左下扩展 1、1、2 格。
- 显示世处 v1.1 共 502 条指令。用 `@clientUnit` 判断本机操作者。全图复用 47 个标记 ID，关闭小地图显示。依据车身中心和落点分别计算光源与边框。四条光束、四块渐变扇面跟随移动的定位角，内层扫描框和填充从中心同步向四边扩散，收起时反向运动。
- 外框、四角和落核淡出通过 `lookup team` 和 `@color` 读取驾驶员队色。整组投影绘制在 51–56 层，高于炮塔热光（50.1），低于车辙扬尘（58）和地面单位（60）。像素化模式下引擎会单独抬高文字层。
- [#271](https://github.com/IliaryLS/AtomicStates/issues/271) 修正了覆盖判定。主控 v2.9.1 和显示 v1.1.1 只允许直接覆盖同队非实心建筑。黄色敌方建筑必须先压掉，超限或友方实心格仍标红。混合时保留各格颜色，红色优先。地形和边界独立否决。受本机画面更新、队内同时操作和网络延迟影响，进度为估计值。显示器仅在读回落点、所属队伍和类型都匹配的核心后播放确认。
- 只有合法长按展开才检查同队地面单位的完整碰撞框。只在主机对普通单位施加 4–12 格/秒的外向速度，保留切向和更快的外向分量。玩家、其他基地车和最近出口受阻的友军只等待。空中单位和敌军不阻挡。落核前再查，仍有占用就保留已达进度。检查最近一格出口，不做绕障寻路，持续受阻可松手或换位置。
- 加入、死亡、取消与换控清理本机标记。编辑器强制停用正在投影的显示器会使它无法自行清理，重新启用并退出驾驶即可。不要在收放中重载主世处。

## 复查

用 JDK 17、Mindustry v160.8 客户端和对应 Arc 无头后端。PowerShell 中将 `$client`、`$headless` 指向本地 JAR。在仓库根目录执行以下命令。

```powershell
$out = "dist/mcv-" + [guid]::NewGuid().ToString("N")
New-Item -ItemType Directory -Path $out | Out-Null
$map = "maps/辐射病-原子物态4队PvP.msav"
$cp = "$out;$client;$headless"
$old = "$out/mcv-27.mlog"
git show f142421:scripts/mcv-core-wp.mlog | Set-Content $old -Encoding utf8NoBOM
javac -encoding UTF-8 -cp $cp -d $out tools/WpMcvDisplayCheck.java tools/WpMcvCrushCheck.java tools/WpMapCheck.java
if ($LASTEXITCODE) { throw "javac" }
java "-Dfile.encoding=UTF-8" -cp $cp WpMcvDisplayCheck $map scripts/mcv-display-wp.mlog
if ($LASTEXITCODE) { throw "display" }
java "-Dfile.encoding=UTF-8" -cp $cp WpMcvCrushCheck $map $old scripts/mcv-core-wp.mlog 1800
if ($LASTEXITCODE) { throw "crush" }
java "-Dfile.encoding=UTF-8" -cp $cp WpMcvCrushCheck $map $old scripts/mcv-core-wp.mlog --clearance
if ($LASTEXITCODE) { throw "clearance" }
foreach ($mode in "--corners", "--mcv", "--mcv-mobile", "--mcv-deploy", "--mcv-stock") {
    java "-Dfile.encoding=UTF-8" -cp $cp WpMapCheck $map $mode
    if ($LASTEXITCODE) { throw $mode }
}
```

| 检查 | 结果 |
| --- | --- |
| [显示回归](../../tools/WpMcvDisplayCheck.java) | v160.7 和 v160.8 验证 0–6、10–13 队配色、各标记图层、三代占地、半格中心、偏置投影、47 个标记清理、低帧、换车、快照导入、末核和教程分支。未观察到显示器发送网络包 |
| [碾压回归](../../tools/WpMcvCrushCheck.java) | v160.8 每场 1,800 刻，33 个原场景的逐刻伤害、扫描次数、击杀刻和发包统计与 v2.7 相同。另测 12 个建筑和阵营组合。上限为 1、2、3 格，超限零脉冲，友方零伤害 |
| [友军让位](../../tools/WpMcvCrushCheck.java) | 三代共 36 项。检查正横向与负纵向推力、边缘内外、受困、其他玩家和车队、空中、敌军、落点受阻、出口实心墙或深水。另在预检通过后临时加入友军，三代均保留长按、车辆、传送带和库存 |
| [敌方传送带回归](../../tools/WpMapCheck.java) | #271 在 v160.8 持续长按展开，以 1,200 生命值的敌方传送带延长碾压过程。原版第 79 刻直接覆盖，修复后第 151 刻压毁、第 232 刻展开。同队传送带仍在第 79 刻被覆盖。三代均复查临时进入占地的敌方传送带 |
| [收放与存档](../../tools/WpMcvCheck.java) | 蓝图实验室主回归 201 项，贴核接口 39 项。四队 25 种物品隔离、读档、余量补仓、贴车长按、末核规则与教程双人救援通过 |
| OpenGL 实机 | v160.8 隐藏窗口加载新《辐射病》地图。测试程序关闭其他世处，布置蓝队二代车、同队尖刀、传送带与两方墙体。外框跟随蓝队颜色，车身和尖刀遮住投影。实际主程序压毁敌墙、将尖刀推出占地、第 392 刻展开并移除车辆，显示器播放确认后清理标记 |

## 地图升级

[嵌入工具](../../tools/update_mcv_maps.py) 接受已识别的开局地图，核对旧程序、链接、坐标、空闲缓存格和显示器用地。输出到新文件。复查时按原压缩流还原世处和显示器位置，核对其余区段。不要把本工具用于正在进行的存档。

```powershell
python tools/update_mcv_maps.py $original $candidate
python tools/update_mcv_maps.py $original $candidate --check
```

- 《辐射病》在 (5,0) 用一格静态暗金属墙放置显示器，保留地板、覆盖层及原九处可建空位。《避风港》两座主世处共用一个显示器。
- 《机械推进》A 图使用左下角墙内 (27,10) 的一格泥墙，保留英安岩外墙和 (27,8) 缓存位。同一命令也能修复已安装 #247 的开局图，仅将 (29,8) 的无链接投影原样移入墙内，原位恢复空地。已修复的图无需重复升级。再按 A 图流程运行 `prepare_mechanical_map.py` 并用 `WpMapCheck --mcv` 检查。
- 《蚀月沙洲》保留 0–5 队和每队 23 项库存。缺少万象合金、算子时，直接使用标准物品表会卡在注册阶段。专版共 673 条指令，沿用 0–137 库存、150–209 读条、210–215 补仓唤醒、250–272 物品表、273–295 临时数据。只要还有基地车就暂停判负，空服也能完成过场。[原图三车近瞄修正](../../tools/sandbar_mcv_aim.py) 只给对应的三个单位定义补上 `aimDst=0`，保留其余内容和缓存路径。
- 《蚀月沙洲》原生无头实测，空服与单玩家各跑 3,600 刻，过场第 183 刻拆核、第 1,882 刻还原。另测末核收起，0.125 格贴车展开后 23 种物品共 10,051 件逐项守恒。撤走两台护送车后恢复判负。旧图已有内容补丁数组索引警告。剧情脚本只保存 13 种物品，过场前新增的砂未被该剧情恢复。此次保留原剧情。
- 未做真人跨机联机、图形编辑器导入或线上旧存档迁移。服务器换图后新开局生效。
