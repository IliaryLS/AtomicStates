# 喻晓暮与旧热力站

[教学世处](../../scripts/tutorial-adjutant-wp.mlog) 改编自《蚀月沙洲》坐标 `(46,497)` 的副官主接口。它保留了五种头像、眨眼、拖动、逐字对白和指路，去掉了与原战役消息板、菜单、天气、过场和战斗事件的连接。地形与台词仅供试验，现有地图没有内嵌此脚本。

## 在编辑器中试用

1. 在装有原子物态 DP 的地图副本中放置一座世界处理器。用逻辑编辑器从剪贴板导入上面的脚本。
2. 将第一条链接连到一台声子传输机（`@dp-phonon-transmitter`）。若要先试指路，出生点与目标的距离要大于 8 格。没有链接或首个链接类型不符时，只显示界面操作提示。
3. 进入试玩。头像随镜头移动，蓝线指向金色菱形标记的设备。用当前控制的单位靠近，距离设备中心 8 格以内触发讲解。只移动镜头不会触发。
4. 在现场转动设备，未关闭的讲解会更新送热方向。离开再靠近不会重复弹窗。轻点头像可重看，按住头像拖动可挪位置。逐字播放时点正文会立即显示整句，显示完后再点可收起。对白及指引默认在 16 秒后收起。

![在水岸测试场标记旧热力站](guide.png)

![抵达后根据传输机方向讲解送热](lesson.png)

以上两张图来自 v160.8 桌面客户端中临时搭建的水岸测试场。世处只读取目标位置和朝向，不会判断热量是否接通，也不会控制设备或推进全队任务。

## 换对白与地点

- `events` 读取 `getlink target 0`。更换同类设备只需改链接。换成别的建筑时，同步修改类型判断和 `lesson` 的朝向逻辑。
- `dialogue` 是远处引导，`lesson` 和 `englishLesson` 按右、上、左、下匹配旋转值 0 到 3，`free` 是无目标提示。英文环境 `en`、`en_US`、`en_GB` 使用英文，其余用中文。
- 替换 `set line` 后的字符串。正文按纯文本处理，用 `\n` 手动分两行，每句最多读 80 个 UTF-16 代码单元。文字较长时请在游戏里检查宽度。
- 头像沿用 `dp-Yumu` 和它的 `-working`、`-gracias`、`-confused`、`-blinking` 变体。每座世处使用从 `5400000 + 8 × (y × 地图宽度 + x)` 开始的 8 个标记 ID。与其它标记脚本共用时请避开这段编号。

## 验证与限制

在仓库根目录用 JDK 17 和对应的 Mindustry 服务端 JAR 运行[双玩家输入测试](../../tools/WpAdjutantCheck.java)。下面的命令在 PowerShell 中执行，先将 `$jar` 改为实际文件路径。

```powershell
$jar = 'server-release.jar'
$out = 'dist/adjutant-check'
New-Item -ItemType Directory -Force -Path $out | Out-Null
javac -encoding UTF-8 -cp $jar -d $out tools/WpAdjutantCheck.java
if ($LASTEXITCODE) { throw 'compile failed' }
java "-Dfile.encoding=UTF-8" -cp "$out;$jar" WpAdjutantCheck 'maps/辐射病-原子物态4队PvP.msav' 'scripts/tutorial-adjutant-wp.mlog'
if ($LASTEXITCODE) { throw 'check failed' }
```

| 环境 | 已核对的行为 |
| --- | --- |
| v160.7 和 v160.8 服务端，分别载入《辐射病》和《蓝图实验室》的副本 | 原生逻辑执行器编译并运行同一份脚本。用两套独立输入和标记模拟出生先后、逐字显示、跳过、关闭、重看、拖动、缩放、死亡和复活、超时、8 格边界、中英文四个朝向及关闭后不重弹。 |
| v160.8 桌面客户端，内存测试场 | 检查中文头像、署名、两行正文、指引线、目标标记及靠近后的切换。 |

阅读位置和抵达状态只留在本机的运行时变量里。重连后可能重新引导。点击借用单位的射击输入，操作头像时也可能开火。尚未实测两台设备联网、中途重连、手机触控及编辑器导入后保存重开。
