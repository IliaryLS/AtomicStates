# #14 P2 验收

P1 基线为 `59931bc`。P2 资源版为 `38bc567`，源目录仍为 `assets/`。测试使用 Windows、JDK 17、Mindustry v160.8 桌面客户端和 PatchEditor v1.19。

**兼容性变更**　删除两种铜质分路管，增加 `dp-copper-junction`。旧图、蓝图或脚本中的 `dp-copper-conduit` 与 `dp-inverted-copper-conduit` 不会自动变成新建筑。旧反向管的供热也已取消。切勿直接覆盖仍在用的地图或存档。

| 验收项 | 结果与证据 |
| --- | --- |
| 炮台 | [切流、织星的 0°、45°、90° 与最大后坐](turrets.md) 均未见裁切或液面越界，织星 178 个热区像素全部点亮。 |
| 蒸汽物流 | [新旧对照](#蒸汽物流)覆盖四向及空满状态。两种旧管仅作基线，交付一座双轴分路交叉器。 |
| 建筑风格 | [结构与色标](#结构与色标)对照 #2。新交叉器保留铜色和蓝白色带，底座固定受光。 |
| 配置维护 | [静态对照](#静态对照)覆盖保留的 75 份定义。旧包 18 项默认造价为铜，沿用其中 16 项，另外两项合并。 |
| 声子波导、分路 | [四向传热、排液、堵塞、恢复和守恒](waveguide.md)。交叉器两端均能接管，同轴双出口排向空管有先后偏差。 |
| 退火 | [自动取图与逐层禁用对照](turrets.md)确认保留顶盖、独立描边、完整图标及生成路径。 |
| 小尺寸回归 | [3 种物品、2 种液体、6 个状态、核冬天与弹道](icons.md)。雾层系数设为 0.55。 |

## 蒸汽物流

[分路交叉器定义](../../assets/content/blocks/copper-junction.json)沿用铜 2、钢化玻璃 1 的造价，每种介质容量 80。四面可进，白色箭头所在的轴双向排临界蒸汽，蓝色槽所在的轴双向排水。旋转 90° 交换两轴。中间的水窗和外圈的汽窗各自显示库存。满效率 60 tick/s 下每秒净凝结 0.06 单位水，不供热，不连接电网。

**两端均能出液，不保证等分。** 每轴一进一出时可对调两端，四向共 16 组均无串流。两边同时接持续排空的导管，按相对方向 0、1、2、3 顺序排液，同轴先排的一端约占三分之二。旋转 180° 会调换先后端。详见[同负载读数](waveguide.md#同一条轴有没有优先端)。

基线图从左到右为正向、反向两种旧管。每组依次朝右、上、左、下。各行依次为空、仅汽、仅水、两者都有。

![旧管的四向与空满对照](flow-before.png)

新图左右均为同一座交叉器。左组每种介质装至 40，右组装至 80。最下排中间是 UI 和完整图标，右侧为每格 16 px 的有液和空载画面。编辑器生成图标前使用 `dp-copper-junction`，生成后使用 `block-dp-copper-junction-full`。两次取图均正常。场内四排的像素完全相同。整张图有 18 个像素出现单通道至多 1 级差异。

![新交叉器的半满、满载、图标及低倍率](flow.png)

两张图左下方的高压气罐依次装 0、1750、3500 临界蒸汽。`LiquidBlock` 先画底座，再按当前液量着色，最后画顶盖。左窗边缘同一位置 RGB 依次为 (128,128,135)、(160,160,165)、(192,192,196)。主图和顶盖字节相同，顶盖有透空液窗，均予保留。

## 结构与色标

按[贴图风格契约](../art-style-contract.md)检查代表性建筑。[可编辑像素构造程序](../../tools/CopperJunction.java)从几何坐标生成 32×32 RGBA 的底座、外圈、内窗、旋转色带和空载主图。重新生成可运行 `java "-Djava.awt.headless=true" tools/CopperJunction.java`。外壳与螺栓使用水平、垂直和 45° 倒角，右上亮、左下暗。两层液窗采用四向对称形状，避免静态液层与旋转出口错位。白色尖口与蓝色凹槽可通过形状辨别。

| 样本 | 检查与处理 |
| --- | --- |
| ![交叉器](../../assets/sprites/copper-junction.png) 蒸汽 | 空载主图有 68 个纯白像素、88 个浅蓝像素。保留铜色外框，白色集中在汽口。 |
| ![锿墙](../../assets/sprites/ESalloy-wall-Iliary.png) 锿 | 96×96 墙体的右上亮面和左下暗面由 45° 折线相接。主色 `#8abcd1` 有 2734 个实色像素。 |
| ![密晶体墙](../../assets/sprites/crystal-thorium-wall5.png) 浓缩钍 | 第 5 变体 342 个 `#ffb6c1` 实色像素。四角倒角和矿物断面均保留。 |
| ![多诺晶](../../assets/sprites/doralia.png) 多诺莉安 | 结构金 `#eac34f` 用于物品识别和双语名称。修复两处五位色标。物品原图的近金色 `#eac34a` 作为晶面色保留。 |
| ![熔炉](../../assets/sprites/doralian-melter.png) 熔炉 | 64×64 主图含 921 个 `#4fb648` 实色像素，集中在液路和中心。沿用侵略绿，与结构金区分。 |

以上为结构抽查和一组改前改后实机对照。矿物、单位、天气、装饰和发光层按各自功能检查，未用建筑轮廓规则批量重绘。

## 静态对照

- `25b1ec9` 的 80 个定义中，2 个迁移由 #10 跟踪。#14 清单中另排除 #15 声子分流器，移除两种旧管，留下 75 个原路径与 1 座新交叉器。
- 93 份 JSON 解析通过。两份语言包各有 218 个键，集合相同且无重名。新 ID 的所有命名层在场内和回导后均能查到。删除的旧管定义、图层、图标缓存、Pixil 工程和语言键不再被源包引用。
- 对照 P1 的 75 份保留定义。允许的变化只有 16 个默认铜条目、波导的显式液体、核冬天雾层和 63 份定义中的 642 个字符串布尔值。逐项还原这些差异后，解析结果完全相同。没有转写其他字符串。
- 布尔值提交为 `947dab7`。之后仅展开 41 份方块、20 份单位、11 份其他资源，三批提交为 `a506dfa`、`d77201a` 和 `d8e2e72`。排版前后对比了 JSON 结构和所有非空白词元，保留数组顺序、数字写法和原字符串。
- v160.8 与编辑器导出包均验证了旧包所有 18 个默认项，切流首项确为 335 铜。按方块与物品 ID 汇总造价，43 个有造价的旧定义合并两管后变为 42 个，其他造价不变。

## v160.8 玩法回归

[P1Gameplay](../../tools/P1Gameplay.java) 在相同客户端中对照 P1 和本轮最终包。菜单和数据库检查通过。6,000 tick 生产记录同为钛 57、锿 19、蒸汽 1200 和 2400，堵塞后恢复。寂灭测试伤害同为 1,961,000，凋零 480 tick，单堆和四堆连锁伤害分别为 12,847.75 和 43,132.5。上轮的整局帧耗时数据仅对应 P1，本轮没有重新测整局性能。

## PatchEditor v1.19

[P1EditorRoundTrip](../../tools/P1EditorRoundTrip.java) 通过真实 Arc 按钮事件，向系统选文件回调传入路径。基线单独应用 27 项。交付包依次打开并应用 75 份旧定义和新交叉器，导出，清空并断言为空，再重新导入。两次读取均为 91 项内容，缺失资源数为 0。

[交叉器编辑页](editor.png) · [重导入结果](reimport.png)

| 资源包 | 非生成文件 | 自动生成文件 | 文件合计 |
| --- | ---: | ---: | ---: |
| P2 交付包 | 551 | 90 | 641 |
| 回导包 | 551 | 121 | 672 |

交付包 SHA-256 为 `C5A961C03050536FE86936832541F404F16B0A98B111B5727366DBECE4AE4259`。逐一核对文件名和内容，与 `assets/` 相同。回导包的 551 个非生成文件逐字节相同。生成文件不回写。回导包复跑了炮台、波导、交叉器、高压气罐、HUD 和核冬天测试。

已有 `wake` 的 `dp-sonar` 警告在静音测试中仍出现，包内有 `sounds/sonar.mp3`，没有验证实际播放。既有 `canticle` 字段和音效警告、#15 图标问题不在这一轮修改范围。没有新增缺失资源。

## 旧地图回读

直接调用 `state.data.load` 切换内容后，原地块仍指向旧对象。把这些地块和新数字编号表直接保存到一起，重载时曾在 `SaveVersion.readMap` 遇到数组越界。旧 ID 移除后，不能假设其他 DP 建筑的编号仍然相同。

[P2Logistics](../../tools/P2Logistics.java) 在独立目录中拆掉两种旧管，先用原包保存，再在副本中仅替换补丁区，保留原编号到内容名的映射。用 v160.8 重新读入后核对所有保留的 DP 方块。该步骤是针对本轮样本的测试，未为任意旧图提供自动迁移功能。

- 256×256 测试存档拆除两种旧管各 1 个，余下的气罐和波导共 5 个占地格，位置和类型不变。在原管位分别按 0°、90° 新建交叉器，再存读确认两者各保有 32 蒸汽、16 水。气罐和波导的朝向及 32 蒸汽也保留。
- 仓库 360×360 地图「辐射病-原子物态4队PvP」中没有已放置的 DP 方块。换包副本读回尺寸一致，原件 SHA-256 仍为 `DD818724C4C12A1E8FF8A1AE07A1CB37E627FD56A65F65B7402BB7EC32B75E39`。

## 复跑

在仓库根目录用 JDK 17 和桌面 OpenGL 运行，先指定 v160.8 客户端路径。Windows 上归档子树时关闭换行转换，避免改变 JSON 和语言包字节。

~~~powershell
$jar = 'D:\Mindustry\Mindustry-v160.8.jar'
$work = Join-Path $env:TEMP 'AtomicStates14-P2'
New-Item -ItemType Directory -Force -Path $work | Out-Null
git -c core.autocrlf=false archive --format=zip --output="$work/p1.zip" 59931bc:assets
git -c core.autocrlf=false archive --format=zip --output="$work/p2.zip" HEAD:assets
javac -encoding UTF-8 -cp $jar -d $work tools/P1Gameplay.java tools/P1EditorRoundTrip.java tools/P2Logistics.java tools/P2Waveguide.java tools/P2Turrets.java tools/P2Icons.java
$cp = "$jar;$work"
$ids = @('copper-junction') + @(git ls-tree -r --name-only 25b1ec9 assets/content |
    Where-Object { (Test-Path -LiteralPath $_) -and $_ -notmatch '/phonon-router.json$' } |
    ForEach-Object { [IO.Path]::GetFileNameWithoutExtension($_) })
java "-Dfile.encoding=UTF-8" "-Dtest.output=$work/ui" -cp $cp P1EditorRoundTrip "$work/p2.zip" PatchEditor-v1.19.jar @ids
if ($LASTEXITCODE) { throw 'PatchEditor failed' }
$export = (Get-ChildItem "$work/ui/run-*/roundtrip.zip" | Sort-Object LastWriteTime -Descending | Select-Object -First 1).FullName
java "-Dfile.encoding=UTF-8" "-Dtest.map=maps/辐射病-原子物态4队PvP.msav" -cp $cp P2Logistics "$work/flow" "$work/p1.zip" $export "$work/p2.zip"
java "-Dfile.encoding=UTF-8" "-Dmindustry.data.dir=$work/wave" -cp $cp P2Waveguide "$work/p1.zip" "$work/p2.zip" $export
java "-Dfile.encoding=UTF-8" "-Dp2.output=$work/turrets" -cp $cp P2Turrets "$work/p2.zip" $export
java "-Dfile.encoding=UTF-8" -cp $cp P2Icons "$work/p2.zip" "$work/hud"
~~~
