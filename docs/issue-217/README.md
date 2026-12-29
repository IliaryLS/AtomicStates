# 世处联网回归 · #217

本轮覆盖 MCV v2.7、纠缠物流 v0.16、算子 v1.1 和《退潮以后》B 区。[部署说明](../../scripts/README.md)保留各程序的链接、队号和开关。[教程迁移](../issue-64/README.md)另有七格修改清单和原图回读步骤。

## MCV 逐格碾压

预览沿用每格半径 1、每秒 500 基础伤害和原有的空地、建筑、地面目标判定。对允许碾压的格子，先按半径加单位碰撞半径查询所有在场队伍。当前 tick 格子为空且查询结果为空或仅有一名友军时省去爆炸。非空格保留原尺寸限制。跨 tick 重新取格并查询一次，仍无法确认时发出原来的爆炸。预览调为 81 IPT，退出恢复 50，提交仍为 1000。

[WpMcvCrushCheck](../../tools/WpMcvCrushCheck.java) 在原生无头引擎里对比三份执行结果。前两份是旧版和新版的正常运行。第三份在每个被跳过的分支内执行原版爆炸指令，保持与新版相同的指令调度，逐 tick 比较目标实际掉血、击杀时刻和扫描轮次。计数对象是服务端发出的 `LogicExplosionCallPacket` 调用，不含网络封装、重传或接收人数。

| 每代车单独运行 600 tick | 初代 | 二代 | 三代 |
| --- | ---: | ---: | ---: |
| 空场静止，旧版 → 新版 | 432 → 0 | 615 → 0 | 750 → 0 |
| 空场往返，旧版 → 新版 | 432 → 0 | 615 → 0 | 750 → 0 |
| 单位击杀时刻，旧版 → 新版 | 43 → 44 | 52 → 52 | 68 → 67 |

- 每代 11 个场景，包括小单位和大单位边缘、重叠、友军、墙、相邻大建筑、移动经过单位或墙及中途击杀。600 tick 的 33 组逐 tick 回放均一致。将观察窗口延长至 1800 tick 再测一轮，结果同样一致。
- 与旧版自然运行相比，新增查询改变了采样时刻。此次 600 和 1800 tick 两轮中，非零累计伤害的最大相对差分别为 3.89% 和 4.44%。两者是样本结果，不能作为每场战斗的误差上界。另测三代车同队并行往返 1800 tick，均完成 54 轮扫描，空场调用 2659 → 0，三车持续接触时的累计伤害差均小于 1.6%。
- 原生建筑伤害会延后结算。若在空格检查后、原本的伤害结算前恰好新建建筑，被省掉的那次空地爆炸不再命中新建筑。
- 机推 A 图和恒存城保留 `keep.last 0`。避风港沿用 1–6 和 10–13 两份分队程序及各自的缓存偏移。教程保留西核、桥面移速、近处长按和救援逻辑。旧战役测试图《蚀月沙洲》的 MCV 是另一个 342 条指令的版本，未替换。

## 纠缠结算和迟加入

[WpEntangleAuthorityCheck](../../tools/WpEntangleAuthorityCheck.java) 在同一进程内切换服务端与客户端角色，使用原生处理器序列化、拆核消息和库存快照。两核装满 8520 铜，服务端先清仓后拆核，客户端先看到 60 铜和 200 铜分入脱离的端口。新版远端接收仓保持 0 铜和 200 算子，随后原生库存快照校正脱离仓。没有逐件同步库存。

- 正常效率、1000 IPT 下，提交前的等待为同 tick 的关键写入保留预算，唤醒时复查角色。试送记录、收发、扣费、出题与支付由主机或单机完成。13 个实测中途重载点通过。单台微处理器附着测试 360 tick 产出 43 算子。旧矿机协议、算力系数 40、每题 8、断供停产保持不变。
- 迟加入若恰好恢复到临时排序写入或禁用相邻处理器的指令，客户端仍可能写入本地排序暂存区或本地禁用一次处理器。单独构造这些边界时未观察到发包或库存结算。客户端显示菱形、信息板和抽样库存增长波纹，实际成交连线在主机和单机显示。
- 物流带链接和无链接分别通过 137 项和 133 项回归。四队各 96 仓满载测试每仓每秒 60 件，未出现账差。教程跨两核贴边收发 120 tick 保持 64 硅和 128 算子，改送普通仓后交付 64 硅，双方各扣 64 算子。

## 复查

从仓库根目录运行，`$jar` 指向 Mindustry 服务端 JAR。以下命令使用 JDK 17 和 PowerShell，`$out` 使用新的临时目录。

```powershell
$out = "dist/check-217-" + [guid]::NewGuid().ToString("N")
New-Item -ItemType Directory -Path $out | Out-Null
git archive --format=zip --output="$out/base.zip" b93ff80 -- scripts/mcv-core-wp.mlog
Expand-Archive -LiteralPath "$out/base.zip" -DestinationPath $out
$pvp = "maps/辐射病-原子物态4队PvP.msav"
javac -encoding UTF-8 -cp $jar -d $out tools/WpMcvCrushCheck.java tools/WpMapCheck.java tools/WpEntangleCheck.java tools/WpEntangleAuthorityCheck.java
java "-Dfile.encoding=UTF-8" -cp "$out;$jar" WpMcvCrushCheck $pvp "$out/scripts/mcv-core-wp.mlog" scripts/mcv-core-wp.mlog
java "-Dfile.encoding=UTF-8" -cp "$out;$jar" WpEntangleAuthorityCheck $pvp scripts
java "-Dfile.encoding=UTF-8" -cp "$out;$jar" WpEntangleCheck $pvp --cell
foreach ($mode in '--mcv', '--mcv-stock', '--mcv-deploy') {
    java "-Dfile.encoding=UTF-8" -cp "$out;$jar" WpMapCheck $pvp $mode
    if ($LASTEXITCODE) { throw $mode }
}
java "-Dfile.encoding=UTF-8" -cp "$out;$jar" WpMapCheck $pvp --full scripts
```

本轮对照使用 v160.7 服务端及 v160.8 核心类搭配 v160.7 运行库。未验证桌面编辑器导入、真人多端联机、弱网时的显示恢复时间或整场战役。既有存档保留原程序。
