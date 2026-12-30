# 分形 · 多诺晶的回旋三叉

[设计 #219](https://github.com/IliaryLS/AtomicStates/issues/219) 为 [巡弋 #213](https://github.com/IliaryLS/AtomicStates/issues/213) 提供末段试件。[接入 PR #216](https://github.com/IliaryLS/AtomicStates/pull/216) 负责正式弹体、贴图、伤害、装填与反导。本文和试件放在 `docs/`，不随内容包加载，不改变原版创伤、存档或蓝图。

**巡弋（Peregrine）装填多诺晶（`dp-doralia`），发射分形（Fractal）。** 导弹到达目标区域后投下母晶。晶枝一路切过阵线，每次向前长出两枝，另一枝折回来。末梢的晶振（Crystal Oscillator）在同一刻解离，适合打击扎堆的部队和密集设施。

![同一瞄准点的三种分枝。右侧回旋三叉的折枝填补了中心空隙](coverage.svg)

## 从母晶到晶振

一枚母晶分成三枝，夹角 120°。此后每个枝尖沿自己的前进方向分别偏转 **−108°、−36°、+36°**，连续重复两次。每段长 4.8 格，每枝只生长一次。旋向固定，入射方向可以带动全图案旋转。折返的枝条能穿回瞄准点附近。三代共 39 段，最后 27 枚晶振同时驻留，之后停止增殖。

| 阶段 | 试件可见刻 | 数量 | 表现与作用 |
| --- | --- | ---: | --- |
| 母晶 | 1–7 | 1 | 一线銰蓝 `#8abcd1` 闪过晶核，金色外壳打开。銰只作视觉提示。 |
| 萌发 | 7–29 | 3 | 金色 `#eac34f` 主枝沿航路切割，留下短暂的细线。 |
| 增殖 | 29–43 | 9 | 金色过渡到黄绿，折枝开始补内圈。 |
| 成熟 | 43–51 | 27 | 末梢转为 `#4fb648`，切割随运动停止。 |
| 驻留 | 51–81 | 27 | 枝尖停下约半秒，光晕收窄，晶核一起变白，留出规避时间。 |
| 解离 | 82 | 0 | 存活晶振同时释放局部冲击。建议整轮只播一次主音效。 |

计时从末段试件生成后的第一次更新开始。交接刻可同时看到父、子两代。第 51 刻移动弹与驻留弹共存，峰值为 54 个弹体，不能按 27 个估算开销。表中第 82 刻是试件清空的时刻，正式共振伤害与演出由接入方实现。

### 实装参考

[纯 DP 试件](growth-proof.json) 中 `ammoTypes.titanium` 对应回旋三叉。铜、铅、钛、硅只是隔离测试选取四种布局的索引，依次对应上版、等半径、回旋、镜像。**正式巡弋的钛仍用于偏转，分形只占多诺晶槽。** 正式内容沿用 [#213](https://github.com/IliaryLS/AtomicStates/issues/213) 的 `dp-peregrine` 命名，图鉴保留分形与晶振两个名字。

| 当前弹体 | speed | lifetime | intervalDelay | intervalBullets | intervalSpread | intervalAngle |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 母晶 | 0 | 8 | 6 | 3 | 120 | 90 |
| 第一代 | 38.4 / 22 | 24 | 22 | 3 | 72 | −36 |
| 第二代 | 38.4 / 14 | 16 | 14 | 3 | 72 | −36 |
| 第三代 | 4.8 | 10 | 8 | 1 | 0 | 0 |
| 驻留晶振 | 0 | 32 | — | — | — | — |

- 每格 8 世界单位。前四层用 `intervalBullet`，`bulletInterval = 4`、`intervalRandomSpread = 0`、`keepVelocity = false`。最后一层没有子弹定义。每个父弹在分裂前被移除时，整支后代消失。避免让销毁事件再次派生同一支。
- 第三代只将自己的末梢转为一个驻留点。试件使用无伤、无碰撞弹体。正式切割需让弹体穿过目标后仍能抵达分裂点，防止命中第一堵墙就丢失整支。留痕只显示已切过的路径。
- 首轮平衡可从沿途切割约三成、末端共振约七成的总伤害占比开始。按相同靶阵统计两阶段实伤，分开检查建筑和单位。中心有三个爆圈重叠，先看中心单体承伤再调总伤。分形不施加同化，也不种矿。
- 将母弹实际被拦截和正常抵达分开处理。偏转能否识别、点防御能否剪枝、被击毁时是否误触发解离，都要在 #216 的实际弹体上复核。试件只测试直接移除。

## 覆盖与剪枝

在固定瞄准点周围半径 15 格内，按 0.05 格间距采样 282,697 个位置。每条直线段向两侧各扩 0.75 格，端点为圆头。每个晶振按半径 3 格计算。含切割一栏取整段飞行扫过的区域与末端爆圈的并集。重叠一栏只计至少被两个爆圈覆盖的位置，占整个采样圆的比例。各项均为几何估计，未模拟移动、护盾、目标尺寸或伤害衰减。

| 27 枚晶振 | 落点距中心（格） | 仅共振 | 含切割 | 爆圈重叠 |
| --- | ---: | ---: | ---: | ---: |
| 上版三叉 | 7.47–18.97 | 66.7% | 73.4% | 14.0% |
| 等比缩至相同最远落点 | 5.42–13.78 | 60.2% | 61.9% | 37.5% |
| 回旋三叉 | 1.83–13.78 | 85.9% | 90.9% | 13.7% |

回旋三叉缩短了约 5.2 格的最远落点距离。旧三叉等比缩小后，中心仍然留空，而且三个角挤得更密。固定旋向的折枝把一部分落点移到了空隙里。

| 测试程序在当刻记录后移除一枚 | 最终晶振 |
| --- | ---: |
| 无移除 | 27 |
| 第 3 刻移除母晶 | 0 |
| 第 19 刻移除一代枝尖 | 18 |
| 第 38 刻移除二代枝尖 | 24 |

## 图鉴候选稿

多诺晶的背景里，装銰的铅盒一夜间长满晶体。这里借同一只盒盖暗示枝尖会重复母晶的结构。晶振保留旧稿。

### 分形 · Fractal

**简介**　展开晶体网络，切割并摧毁大范围内的目标。

Deploys a crystalline network to cut through and destroy targets over a wide area.

**背景**

> 他们从那只铅盒的盖子上取下了一枚晶尖，单独放在玻片上。
>
> 第二天，它长得和原来那一整簇一模一样。
>
> 连那根向内弯折，差点扎进自己的枝杈都在。

> They took a single crystal tip from the lid of that lead box and put it on a slide by itself.
>
> By morning, it looked exactly like the whole cluster it came from.
>
> Even the branch that curled back and nearly pierced the crystal was there.

### 晶振 · Crystal Oscillator

**简介**　与其他晶振协同摧毁附近目标。

Resonates with nearby crystals to destroy surrounding targets.

**背景**

> 每一枚晶振都遵循完全相同的结构，如同整体的缩影。当所有节点同步震荡时，毁灭便会同时降临。

> Every oscillator shares the same structure, a miniature of the whole. When all the nodes vibrate in unison, destruction strikes everywhere at once.

## 复现与后续验收

已用 JDK 17、Mindustry v160.8 客户端 JAR、同版 Arc 无头后端和 Python 3 复核。把下面的 JAR 路径换成本机路径，在仓库根目录运行。试验使用临时场地，结果写入 `dist/`。

```powershell
$cp = "Mindustry.jar;backend-headless-7445105cd2.jar"
$dir = "docs/issue-219"
$out = "dist/fractal-219"
New-Item -ItemType Directory -Force $out | Out-Null
javac -encoding UTF-8 -cp $cp -d $out "$dir/FractalCheck.java"
java "-Dfile.encoding=UTF-8" -cp "$out;$cp" FractalCheck "$dir/growth-proof.json" "$out/flight.tsv"
python "$dir/coverage.py" "$out/flight.tsv" "$out/coverage.svg"
```

[FractalCheck.java](FractalCheck.java) 在每刻推进一次的条件下逐刻断言各层数量、寿命和清场。四种布局各做四次试验，镜像仅用于检查旋向。[coverage.py](coverage.py) 读取前三种完整展开的轨迹，打印覆盖率并输出对照图。

### [#216](https://github.com/IliaryLS/AtomicStates/pull/216) 接入后的验收重点

- [ ] 多诺晶装填和弹体图标正确，钛、浓缩钍、銰原有入口不串弹。
- [ ] 对空地、单墙、多排墙与单位群实射，记录各代通过情况、中心叠伤、分段伤害和实际开销。
- [ ] 分别在投放前后拦截，确认被剪掉的枝条不再派生。记录实际防御武器和反导世处的差异。
- [ ] 验证低帧与联机下的分裂数量、驻留同步、主音效和余弹回收，在客户端与编辑器中检查正式内容。
