# 热量输送与存热实测

[无穷换热器](../../assets/content/blocks/infinite-heat-exchanger.json)在供水充分、排汽畅通时，每 tick 产汽量等于 `min(输入热量, 400) / 20`。400 热时，原版脉冲导管一进一出可达到 20 蒸汽/t。**排汽受阻但汽仓仍有少量空间时会浪费水**，请预留出口和储罐容量。

[HeatFlowCheck](../../tools/HeatFlowCheck.java) 分别在 Mindustry v160.8 无头服务端和隐藏窗口的桌面客户端运行。无头端直接加载 `assets/content` 与 `assets/patches`。桌面端加载[编辑器导出的 697 项 ZIP](README.md)。两端热流记录逐行一致。桌面端禁音运行，主线与候选包均报告 `Sound not found: dp-sonar`。本轮只测局部游戏逻辑，未覆盖联网、多帧率实战和音效。

## 传输与分配

在平坦地图放置建筑，设定相邻沙盒热源的热量。每步递增 `state.updateId`，以 1 tick 为步长，从上游到下游调用各建筑的 `update()`，读取建筑实际收到的热量。改变更新顺序时，读数可能滞后一帧。

- 直线串联 3 座[声子传输机](../../assets/content/blocks/phonon-transmitter.json)，让 170、180、250 热从后方及左右汇入首座。末端依次收到 600 热、拆掉首座后的 0 热、补回首座后的 600 热。显示参数 `visualMaxHeat` 未截断 600 热。
- 300 热经一座传输机送到[声子分流器](../../assets/content/blocks/phonon-router.json)背面。四个朝向各测下表 6 种接法。前、左、右各固定分得三分之一，后方未收到回流。将传输机转 90°，传输机自身仍可接收侧面的 300 热，分流器和三个出口均归零。转回恢复，拆热源后再归零。

| 接法 | 前 | 左 | 右 | 预期合计 | 实测合计 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 只接前方 | 100 | 空 | 空 | 100 | 100 |
| 增接左侧 | 100 | 100 | 空 | 200 | 200 |
| 三路全接 | 100 | 100 | 100 | 300 | 300 |
| 拆前方 | 空 | 100 | 100 | 200 | 200 |
| 全拆 | 空 | 空 | 空 | 0 | 0 |
| 全部接回 | 100 | 100 | 100 | 300 | 300 |

另用 3 座传输机把前口绕回分流器侧面。从另一侧取热 60 tick，每步仍为 100 热，分流器总输入保持 300 热。拆掉热源后继续运行 60 tick，环路和取热端均为 0 热。

## 产汽曲线

旧热交换器输入 8 热实测耗水、产汽各 0.4/t。新机从四边同时接收 40、80、120、160 热，第一步完成热采样，第二步把 20 水转成 20 蒸汽。另对每个热量点先采样，再测 600 tick，每步补满水并清空蒸汽，后 300 tick 施加三倍超速，`timeScale` 保持 1。单精度库存相减带来的每步误差小于 0.0001。

| 输入热量 | 耗水/t | 蒸汽/t | 蒸汽/s（60 tick/s） |
| ---: | ---: | ---: | ---: |
| 0 | 0 | 0 | 0 |
| 0.5 | 0.025024 | 0.025 | 1.5 |
| 1 | 0.049988 | 0.05 | 3 |
| 8 | 0.400024 | 0.4 | 24 |
| 40 | 2 | 2 | 120 |
| 100 | 5 | 5 | 300 |
| 200 | 10 | 10 | 600 |
| 400 | 20 | 20 | 1200 |
| 600 | 20 | 20 | 1200 |

- 额定值是 1 热，低于 1 热仍可按比例运行。断水时无产出，仅供 0.125 水时产 0.125 蒸汽。
- 水仓和汽仓各容纳 600。汽仓全满后连续 120 tick 无耗水，清空后首步恢复 20 蒸汽。拆热源后按前一帧热量再结算一次，热读数归零。之后 120 tick 不再耗水或产汽。
- `HeatCrafter` 先根据上一步热量结算耗水，`GenericCrafter` 再按剩余汽仓空间限制产出。汽仓仅余 0.25 时，满负荷实测耗水 20、产汽 0.25。关闭 `dumpExtraLiquid` 可让满仓停机，仍不能退回这一步多扣的水。

## 管路与背压

400 热下，原版液体容器通过一或两格并排脉冲导管给 2×2 换热器送水，另一侧以同样数量的脉冲导管接高压气罐。每步只把两端储罐重设为指定液位，导管与换热器自行输送。先稳定 600 tick，再按两端储罐库存变化计量 600 tick。

| 每侧导管数 | 水罐液位 | 气罐液位 | 水罐送水/t | 气罐收汽/t |
| ---: | ---: | ---: | ---: | ---: |
| 1 | 100% | 0% | 20 | 20 |
| 2 | 100% | 0% | 20 | 20 |
| 2 | 50% | 50% | 20 | 20 |
| 2 | 1% | 0% | 3.5 | 3.5 |
| 2 | 100% | 98% | 20 | 3.57959 |
| 2 | 100% | 100% | 0 | 0 |

气罐持续维持 98% 时，汽仓稳定于 596.4206，持续发生上述水损。完全堵塞时两仓均达 600，排空气罐后恢复工作。

## 断续供汽与回收效率

每台设备四面各放一座向外的传输机。冷机连续供汽 100 步，再交替供汽、断汽 1200 步，最后停供 100 步。每步计量实际净耗汽与凝结水，累加四面的热量乘以步长，除以净耗汽的 20 倍。额外施加三倍超速，两台设备的 `timeScale` 均保持 1。下表步长为 1 tick，旧值对照只在测试进程中临时恢复旧的 `warmupRate`。

| 设备 | 暖机速率 | 净耗汽 | 合计热量·tick | 回收率 |
| --- | ---: | ---: | ---: | ---: |
| 声子波导器，旧 | 0.15 | 358.4 | 12900.1505 | 179.97% |
| 声子波导器，现 | 1000000 | 358.4 | 7000 | 97.65625% |
| 蒸汽路由器，旧 | 0.1 | 280 | 10152.3999 | 181.29% |
| 蒸汽路由器，现 | 1000000 | 280 | 5600 | 100% |

旧配置会在断汽步继续供热。v160.8 的 `HeatProducer` 将暖机速率先乘建筑步长，再由 `Mathf.approachDelta` 乘全局步长。选大值让热量在短步长下也跟随供汽。新配置另外在固定步长 0.25 与 0.1 下复测，回收率一致。波导器只向前输出 10，蒸汽路由器四面各输出 2，单面回收 25%。旧反向管的两个侧口和现有交叉器另见[回收实测](recovery.md)。

用 [P2Waveguide](../../tools/P2Waveguide.java) 在桌面客户端对照 `e4e907e:assets` 和候选 ZIP。连续 600 tick，波导器均耗汽 307.2001、产水 307.2000。达到满热 10 从第 67 tick 提前到第 1 tick。水或蒸汽装满 307 后持续停机 80 tick，排空后首步产水 0.512，供热从旧配置的 0.15 提高到 10。

### 回路及时间步长限制

将波导器经一座传输机接到无穷换热器。用测试程序把所有凝结水送去换热，再把全部蒸汽送回波导器，模拟无损回流。初始仅有 0.512 蒸汽，无外部供热或补液。固定步长 1 下，120 步后剩 0.123388 蒸汽、0.388612 水，逐步核对总液量不变。

**步长随供汽交替变化时，仍可出现超额产汽。** 另给换热器预装 100 水，每次供汽的步长指定为 0.95，每次断汽指定为 1.05。200 步共消耗 48.64 蒸汽，下游产生 52.50005 蒸汽。原因是换热器使用上一步采样的热量乘以本步时长。这是人为构造的两种更新时长与供汽严格同步的测试，未在真实联机中复现。脚本将其单列为 `DIAGNOSTIC`，固定步长通过不能保证任意时序下都守恒。

## 复跑

在仓库根目录用 JDK 17 和 PowerShell。将 `$server` 和 `$desktop` 分别指向 v160.8 服务端和桌面 JAR，`$main` 与 `$candidate` 指向主线和待测资源 ZIP。

~~~powershell
$work = 'dist/flow'
New-Item -ItemType Directory -Force -Path $work | Out-Null
javac -encoding UTF-8 -cp $server -d $work tools/HeatFlowCheck.java
java "-Dfile.encoding=UTF-8" -cp "$server;$work" HeatFlowCheck
javac -encoding UTF-8 -cp $desktop -d $work tools/P1Gameplay.java tools/P2Waveguide.java
java "-Dfile.encoding=UTF-8" "-Dmindustry.data.dir=$work/home" -cp "$desktop;$work" P2Waveguide $main $candidate
~~~

在桌面端复跑完整热量测试时，使用以下启动器加载 ZIP 并调用相同断言。

~~~powershell
@'
import arc.backend.sdl.*;
import mindustry.ClientLauncher;
import static mindustry.Vars.*;
public class DesktopFlow extends ClientLauncher {
    static String path;
    public static void main(String[] args) {
        path = args[0];
        var config = new SdlConfig();
        config.initialVisible = false;
        config.disableAudio = true;
        config.vSyncEnabled = false;
        new SdlApplication(new DesktopFlow(), config);
    }
    @Override public void update() {
        if (!clientLoaded) { super.update(); return; }
        try {
            logic.reset();
            P1Gameplay.loadPack(path);
            HeatFlowCheck.checkFlow();
            System.exit(0);
        } catch(Throwable t) { t.printStackTrace(); System.exit(1); }
    }
}
'@ | Set-Content -Encoding Ascii "$work/DesktopFlow.java"
$cp = "$desktop;$server;$work"
javac -encoding UTF-8 -cp $cp -d $work "$work/DesktopFlow.java"
java "-Dfile.encoding=UTF-8" "-Dmindustry.data.dir=$work/home-check" -cp $cp DesktopFlow $candidate
~~~
