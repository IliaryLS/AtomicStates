# Wayzer 与《先发制人（重置版）》

原版 PvP 和单机不需要服务器补丁。**开启 Wayzer 空队自动投降的服务器不能只换地图。** 这份 PR 随附[可选补丁](../../tools/first_strike/wayzer-autoGameover.patch)，没有安装到线上。

## 为什么世处不能独自保住空国

当前脚本 `wayzer/pvp/autoGameover.kts` 按 `Groups.player` 判断队伍里有没有真人。开图约 30 秒后开始检查，每秒一次。没有真人满 60 秒就把所有核心的最后伤害队改成中立，接着逐个调用 `kill()`。世处指挥的星辉、发射井和反导都不计作玩家。即使开局是单人游戏，约第 90 秒也可能只剩玩家一国。

- **事后重建无法保全原局。** 在开发中的夺核测试图上复现同一清理过程，2 队留下 4 核，其余 15 国合计失去 40 核。即使赶在下一帧前重建全部 40 核，抽查的 14 队库存总量也从 12,656 变成 0。周期性补核还会复活被正常击败的国家。
- **关闭结算只能争取时间。** 世处可以切换 `canGameOver`，无法拦截服务端的核心清理。另一份 `wayzer/map/betterTeam.kts` 在核心被毁后独立检查存活队伍，原脚本不读取这个开关。
- **禁选队会挡住接手。** `@banTeam` 也会把队伍从分配和判胜名单移除。`@pvpProtect=0` 只影响开局保护。

## 补丁只影响这张地图

两个条件必须同时成立。地图名以 `——先发制人（重置版）` 结尾，且规则标签 `as261-empty-teams` 为 `world-ai-v1`。地图改名或第三方重新生成规则后，需要重新核实匹配条件。

| 文件 | 精确匹配后的处理 | 保留的行为 |
| --- | --- | --- |
| `wayzer/pvp/autoGameover.kts` | 跳过这一局的空队倒计时 | 其他地图继续自动投降，换图仍重置计数 |
| `wayzer/map/betterTeam.kts` | 当地图暂时关闭 `canGameOver` 时，不提前宣布胜者 | 分队、玩家重连和管理命令照旧，地图重新开放判胜后交给原版结算 |

重置版在正常战斗中由世处等待最后一轮冲击波结算，剩一国持续 5 秒后开放原生判胜。共同裁军则等到所有存活玩家完成合队后再开放。其他地图的规则和计时不变。

## 在离线副本核对

按服务器现用文件制作的补丁基线如下，哈希为 SHA-256。

| 文件 | 基线 |
| --- | --- |
| `wayzer/pvp/autoGameover.kts` | `66c4e46747fe5d12404b73bd58ee19ad3f267db094bb42d301074b6ce10ffac7` |
| `wayzer/map/betterTeam.kts` | `a487bc6755b8c556bd57aa6675f51ddccd02b7fc74bc9b72789a4918a98bb240` |

在仓库根目录运行以下 PowerShell。示例路径指向独立复制的 `config/scripts`，其中应包含上表的两个文件。脚本版本有变时先检查差异。第二条 Git 命令会修改该离线副本。

```powershell
$copy = (Resolve-Path -LiteralPath './dist/offline/config/scripts').Path
$patch = (Resolve-Path -LiteralPath './tools/first_strike/wayzer-autoGameover.patch').Path
Get-FileHash -LiteralPath "$copy/wayzer/pvp/autoGameover.kts", "$copy/wayzer/map/betterTeam.kts"
$previous = $env:GIT_CEILING_DIRECTORIES
try {
    $env:GIT_CEILING_DIRECTORIES = Split-Path -Parent $copy
    git -C $copy -c core.autocrlf=false apply --no-index --check $patch
    if ($LASTEXITCODE) { throw '脚本基线不匹配' }
    git -C $copy -c core.autocrlf=false apply --no-index $patch
    if ($LASTEXITCODE) { throw '未能更新测试副本' }
    git -C $copy -c core.autocrlf=false apply --no-index --reverse --check $patch
    if ($LASTEXITCODE) { throw '补丁回读失败' }
} finally {
    $env:GIT_CEILING_DIRECTORIES = $previous
}
```

## 离线验收与待测项

两份服务器脚本副本在 SAScript 3.4.0 和 Kotlin 2.3.20 环境下编译、链接通过。另将补丁后的检查函数和毁核监听体接入 v160.8 加载的成品地图，用模拟时钟、消息记录和即时调度运行下列场景。

| 场景 | 第 90 秒的国家数 | 地图关闭判胜时，插件是否会抢先判胜 |
| --- | --- | --- |
| 重置版，开局和从其他图切回各一次 | 16 | 否 |
| 仅图名匹配 | 1 | 是 |
| 仅标签匹配 | 1 | 是 |
| 普通 PvP | 1 | 是 |
| 非 PvP 对照 | 16 | 否 |

各项判胜对照均另行构造只剩一国的局面。重置版重新开启 `canGameOver` 后，插件可以正常判胜。计时、广播和调度使用测试替身，未启动完整的 Wayzer 插件栈。正式采用前仍需在独立测试服核对单人开局超过 90 秒、第二人加入、掉线重连、两种结局，以及换回普通 PvP 后的自动投降。回到[玩法与验证记录](README.md)。
