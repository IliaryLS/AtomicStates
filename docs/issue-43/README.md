# 潮痕系 · 水面舰队与舰载航空

![v160.8 客户端按同一倍率渲染。左起潮痕、潮汐、潮涌、潮极、潮界。](fleet.png)

[设计讨论 #43](https://github.com/IliaryLS/AtomicStates/issues/43) · [普通天衡的生产 #42](../issue-42/README.md) · [潜艇与反潜 #46](https://github.com/IliaryLS/AtomicStates/issues/46)

## 单人试航湾

在地图编辑器导入 [试航湾](../../maps/试航湾-原子物态海战测试.msav)，或将文件放进游戏的 `maps` 目录。打开「自定义游戏」，选「原子物态 · 试航湾」和「沙盒」。图内已有整套内容和五艘船，无需另装资源包或造船。

西港由北到南停放潮痕、潮汐、潮涌、潮极、潮界。默认按住左 Ctrl 再左键点船接管，V 回核心。离舰后自动归港修复，沉没约 4 秒补舰。向东穿过青色双箭头可直达中场。

核心左边的四个开关从上到下控制靶舰还击、中央换靶、重置归港、靶舰横移。中央靶按潮极 → 潮汐 → 潮涌循环，默认停火。重置会补齐试投场的建筑、恢复船只位置和生命，保留现有武器的装填进度。

| 试航地点 | 推荐试法 |
| --- | --- |
| 中央射击场 | 用潮汐对准静止的满血潮极，沿水平中线分别在 14 格和 17 格齐射。观察靶舰上方的距离和剩余生命，再开横移试一次 |
| 北侧潜艇水道 | 开启还击，用潮痕接近黑藻，观察声呐和深弹对潜伏状态的作用 |
| 南侧侧舷炮试区 | 用潮极在约 35 格处分别以舰首和侧舷对准潮涌，比较能开火的主炮数 |
| 东侧流云试投场 | 驾驶潮界，从西侧瞄准最后一排建筑。流云可以越过前排继续攻击，仍能被防空击落，续航为 30 秒 |

## 舰体装填灯

![潮汐与潮极从左到右依次为刚开火、装填一半、各座进度不同和全部就绪](reload.png)

每组小船和大船分别是潮汐与潮极。从左到右为刚开火、装填一半、各座进度不同和全部就绪。舰体两侧的三格青灯依次点亮，绿色菱形表示该座武器装填完毕。潮汐的两座雷管各需 20 秒，潮极的三座主炮各需 9 秒。灯跟随各自的实际装填进度，开火仍受转炮角度和射界约束。

## 造船与改线

海军工厂生产梭鱼（`risso`）。接入专精化重构厂后，可在以下任一级直接下水，或继续向下一级送载荷。数增级、倍乘级和多幂级重构厂通过追加配方保留原版和其他专精路线。潮痕系不占用无量级重构厂。

| 设施 | 舰体输入 | 出厂舰种 | 战术用途 |
| --- | --- | --- | --- |
| 专精化重构厂 | 梭鱼 | 潮痕 `dp-wake` · 护卫舰 | 32 格视野。声呐解除潜伏保护，深弹独立索敌 |
| 数增级重构厂 | 潮痕 | 潮汐 `dp-flux` · 驱逐舰 | 38 格视野。靠近后射出六枚直航鱼雷 |
| 倍乘级重构厂 | 潮汐 | 潮涌 `dp-momentum` · 巡洋舰 | 四座双联装主炮依次开火，四座防空炮独立跟踪 |
| 多幂级重构厂 | 潮涌 | 潮极 `dp-apex` · 战列舰 | 24 格视野，52 格主炮射程。借助前舰侦察，转向展开侧舷 |
| 未央单位组装厂 | 潮极与 24 架普通天衡 | 潮界 `dp-frontier` · 航空母舰 | 弹射流云，制造舰载天衡，维修友舰与建筑 |

**旧蓝图请将海神输入改接潮极。** 新配方拒收海神和舰载天衡。普通天衡仍用 `dp-equinox`。装配消耗 1200 浓缩钍和 120 石墨，液体、电力和 24000 帧装配时间保持原值。旧地图内嵌的内容包不会随仓库变更自动更新。

更新地图的内容包前，建议先让已装入海神的未央完成当前订单。模拟旧配方在制存档时，读入新配方后原进度和 24 架天衡保留，海神不能抵作潮极。补送一艘潮极后可继续装配，完工时未央内的旧海神计数归零。测试没有在玩家地图上做迁移。

## 交战距离和射界

![侧舷指向右方的武器挂点。客户端静态摆位，实际发射另用下表的对战场景验证。](broadside.png)

潮汐两座三联装发射器向左右各展开 12.5°，20 秒装填。鱼雷射程 40 格，碰到干地终止，对建筑的直接伤害为 10%。满血潮极有 15000 生命、18 护甲。在无增益且没有点防拦截时，单雷直接命中扣除 2782 点。

| v160.8 固定场景 | 结果 |
| --- | --- |
| 14 格，潮汐正对静止潮极，只用鱼雷 | 6 枚全中，击沉 |
| 17 格，同样隔离舰炮 | 5 枚命中，剩 1090 生命。放开舰炮同射则剩 1000 |
| 20 格，舰炮同射 | 4 枚命中，剩 3782 生命 |
| 35 格，静止 / 发射后横移 / 中间隔一格宽石岸 | 分别命中 2 / 1 / 0 枚 |
| 30 格，潮涌攻击潮汐，16 格处另有敌机 | 第一轮 8 发全中，潮汐剩 400 生命。防空炮同时命中敌机 |
| 35 格，潮极攻击静止潮涌，舰首 / 侧舷 / 舰尾对敌 | 分别发射 6 / 9 / 3 发。固定种子下仅侧舷齐射击沉潮涌 |
| 14 格，潮痕对刚开火潜伏的黑藻 | 生命倍率从 5 恢复到 1，仍为半速，炮击后剩 100 生命。未潜伏的对照艇不减速 |
| 5 格，潮痕没有手动开火指令 | 独立投射深弹并触发回响。14 格处手动开炮时不会浪费深弹 |

表中距离是两舰中心间距。实战命中数还受相对航向、转炮、瞄准与机动影响。战列舰每座主炮的射界为 240°，前两座朝前、后一座朝后，基础装填 9 秒。舰体不强制随主炮瞄准转向。

## 验证和复跑

- 静态检查覆盖 130 份 JSON、双语条目、武器与队色贴图。11 张新源图可由 `TideSprites.java` 重绘。按定义字节的 SHA-256 核对 7 个生成目录，共 18 张缓存与编辑器导出一致。
- 试航湾自带 944 个资源。v160.8 和 v160.9 桌面客户端分别载入游戏和地图编辑器。两版无头回读覆盖五舰接管、直航门、还击、横移、换靶、归港、补舰、存读档与试投场重置。另用潮界实际弹射流云，验证飞越前排和瞄准的建筑、火箭与投弹、续航结束及防空击落。流云保留导引，关闭导弹 AI 碰到建筑时的自毁判定，同时防止死亡爆炸武器响应普通开火指令。
- 桌面客户端逐帧检查潮汐 1200 帧和潮极 540 帧的装填灯。上图为取样摆位，各座武器另用实际开火验证完整装填周期。
- v160.8 无头实测覆盖以上场景、1200 帧雷管装填和 3 组默认指令 AI 对静止靶舰的攻击。五座海军工厂分别验证四级下水和潮极直送未央。测试提供原料、补液和电源，24 架天衡按载荷送入。另测流云弹射、舰载天衡生成、修复梭鱼和铜墙、残骸延迟爆炸及模拟旧载荷读档。浮光、车前草、装配无人机回归通过。
- 桌面客户端用源码和编辑器回读包分别渲染五舰。检查正向、侧舷、转向、三种队色，三艘新舰分别与同倍率的 `minke`、`bryde`、`sei` 对照。两份正向图与两份侧舷图分别逐字节一致。
- PatchEditor 1.19 导入整包，逐项应用五舰、流云及未央的定义，导出、清空、重新导入。两次缺失资源计数均为 0，772 个非生成文件逐字节一致。关闭音频的编辑器报告已有的 `dp-sonar` 提示，启用音频加载的桌面客户端无该提示。
- 尚未验证多人 PvP、大编队性能、从原矿到 24 架天衡的连续供给和旧玩家地图实迁。数值仅代表上述受控场景。

在仓库根目录用 JDK 17 运行。将 `$client`、`$server`、`$editor` 分别指向桌面版 JAR、提供无头后端的服务端 JAR 和 PatchEditor 1.19 JAR。本轮桌面 v160.8 在类路径首位，build 160 服务端补充无头后端。

```powershell
$qa = (New-Item -ItemType Directory -Force dist/qa43).FullName
$cp = "$qa;$client;$server"
javac -encoding UTF-8 -cp $cp -d $qa tools/GlintGameplay.java tools/PlantagoGameplay.java tools/AssemblyDroneCheck.java tools/TideProductionCheck.java tools/TideCombatCheck.java tools/TideSprites.java tools/PlantagoRender.java tools/TideRender.java tools/P1EditorRoundTrip.java
javac -encoding UTF-8 -cp $cp -d $qa tools/TideBay.java tools/TideBayTerrain.java tools/TideBayCheck.java tools/SaiunCheck.java tools/TideLights.java
java -cp $cp TideSprites --check
java -cp $cp TideBayCheck "maps/试航湾-原子物态海战测试.msav"
foreach ($test in 'TideCombatCheck','TideProductionCheck','SaiunCheck','GlintGameplay','PlantagoGameplay','AssemblyDroneCheck') {
    java -cp $cp $test
    if ($LASTEXITCODE -ne 0) { throw $test }
}
$source = (Resolve-Path assets).Path
$repo = (Get-Location).Path
Push-Location $qa
try {
    java "-Dtide.audio=true" -cp "$qa;$client" TideRender $source
    java -cp "$qa;$client" TideLights $source
    # 从 assets 与 scripts/tide-bay-wp.mlog 重建到临时目录。追加 --verify 可只回读已有地图。
    java -cp "$qa;$client" TideBay $repo "$qa/TideBay.msav" "$qa/bay"
    # $testZip 为验证用的资源 ZIP 的绝对路径，顶层为 bundles、content、patches、sprites、sounds。
    java "-Dtest.output=$qa" -cp "$qa;$client" P1EditorRoundTrip $testZip $editor wake flux momentum apex frontier frontier-saiun unlimited-assembler
} finally {
    Pop-Location
}
```
