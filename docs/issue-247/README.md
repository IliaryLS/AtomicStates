# MCV 投影与碾压验证 · #247

[部署说明和地图配置](../../scripts/README.md#碾压与展开) · [主世处](../../scripts/mcv-core-wp.mlog) · [显示世处](../../scripts/mcv-display-wp.mlog)

## 操作与判定

- 主世处 v2.8 负责碾压、收放、库存和判负。标准版 590 条指令，保留 v2.7 的预览执行节奏。直接删去特效指令会提前采样，影响移动目标的接触伤害，因此用等长的诊断取样记录上一次收放和地块探测。越界时先清零可用标记。3、4、5 格核心的整数锚点分别向左下扩展 1、1、2 格。
- 显示世处 v1.0 共 481 条指令。用 `@clientUnit` 判断本机操作者。全图复用 47 个标记 ID，关闭小地图显示。依据车身中心和落点分别计算光源与边框。四条光束、四块渐变扇面跟随移动的定位角，内层扫描框和填充从中心同步向四边扩散，收起时反向运动。
- 黄色非实心格允许直接覆盖。黄色敌方实心格必须先压掉，超限或友方实心格仍标红。混合时保留各格颜色，红色优先。地形和边界独立否决。受本机画面更新、队内同时操作和网络延迟影响，进度为估计值。显示器仅在读回落点、所属队伍和类型都匹配的核心后播放确认。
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
foreach ($mode in "--corners", "--mcv", "--mcv-mobile", "--mcv-deploy", "--mcv-stock") {
    java "-Dfile.encoding=UTF-8" -cp $cp WpMapCheck $map $mode
    if ($LASTEXITCODE) { throw $mode }
}
```

| 检查 | 结果 |
| --- | --- |
| [显示回归](../../tools/WpMcvDisplayCheck.java) | v160.7 和 v160.8 验证三代占地、半格中心、偏置投影、47 个标记清理、低帧、换车、快照导入、末核和教程分支。未观察到显示器发送网络包 |
| [碾压回归](../../tools/WpMcvCrushCheck.java) | v160.8 每场 1,800 刻，33 个原场景的逐刻伤害、扫描次数、击杀刻和发包统计与 v2.7 相同。另测 12 个建筑和阵营组合。上限为 1、2、3 格，超限零脉冲，友方零伤害 |
| 收放与存档 | 蓝图实验室主回归 198 项，贴核接口 39 项。四队 25 种物品隔离、读档、余量补仓、贴车长按、末核规则与教程双人救援通过 |
| OpenGL 实机 | v160.8 隐藏窗口加载新《辐射病》地图。测试程序关闭其他世处，布置二代车、传送带与两方墙体。实际主程序压毁敌墙、展开并移除车辆，显示器播放确认后清理标记 |

## 地图升级

[嵌入工具](../../tools/update_mcv_maps.py) 接受已识别的开局地图，核对旧程序、链接、坐标、空闲缓存格和显示器用地。输出到新文件。复查时按原压缩流还原世处和显示器位置，核对其余区段。不要把本工具用于正在进行的存档。

```powershell
python tools/update_mcv_maps.py $original $candidate
python tools/update_mcv_maps.py $original $candidate --check
```

- 《辐射病》在 (5,0) 用一格静态暗金属墙放置显示器，保留地板、覆盖层及原九处可建空位。其余地图利用空格。《避风港》两座主世处共用一个显示器。
- 《蚀月沙洲》保留 0–5 队和每队 23 项库存。缺少万象合金、算子时，直接使用标准物品表会卡在注册阶段。专版共 586 条指令，沿用 0–137 库存、150–209 读条、210–215 补仓唤醒、250–272 物品表、273–295 临时数据。只要还有基地车就暂停判负，空服也能完成过场。[原图三车近瞄修正](../../tools/sandbar_mcv_aim.py) 只给对应的三个单位定义补上 `aimDst=0`，保留其余内容和缓存路径。
- 《蚀月沙洲》原生无头实测，空服与单玩家各跑 3,600 刻，过场第 183 刻拆核、第 1,882 刻还原。另测末核收起，0.125 格贴车展开后 23 种物品共 10,051 件逐项守恒。撤走两台护送车后恢复判负。旧图已有内容补丁数组索引警告。剧情脚本只保存 13 种物品，过场前新增的砂未被该剧情恢复。此次保留原剧情。
- 未做真人跨机联机、图形编辑器导入或线上旧存档迁移。服务器换图后新开局生效。
