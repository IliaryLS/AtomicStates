# 《退潮以后》服务器设施保护

这是服务端可选的隐藏模组。它在收到玩家操作时检查固定设施，地图内的维护世处负责补回缺件与实验复位。离线单机只有后者生效。

## 生效范围

只在 512 × 384 的《退潮以后》启用，需同时满足以下条件。

- (262,89) 与 (219,171) 是世界处理器。
- 地图或规则标签包含 `asMaintenance=1` 与 `asProtected`。优先读取规则标签，便于保存对局后继续保护。
- `asProtected` 每行按 `x,y,block.name` 记录固定建筑的中心格，偶数边长取中心偏西南一格。它由 [Maintenance.java](../Maintenance.java) 生成。只解析坐标与方块名。

过滤器拦截清单内位置、类型与队伍均匹配的建筑被玩家拆除、覆盖或作为载荷搬走。覆盖检查计算整个新建筑占地。被挡时仅给当事人提示，四秒内不重复。保留物品选择、开关、取放物资、转向与指挥单位的原有权限。清单外的教学位和自由堆场可返工。占据原位置的其他类型方块仍可清除，补回原型号时保护恢复。同位置同型号的新建筑视为恢复件。

本模组只处理玩家请求。世处复位、脚本改图、战斗损坏及单位逻辑不经过这条过滤规则。

## 安装与核验

已在 v160.7 和 v160.8 原版服务器验证。备份已安装的同名目录后，将仓库中的 [as-tutorial-guard](as-tutorial-guard) 复制为 `config/mods/as-tutorial-guard`。目录内应直接包含 `mod.json` 和 `scripts/main.js`。核对文件与仓库一致，在下次服务启动时模组自动安装。玩家无需另装模组。

对于已有 Mlogent 管理通道且正在运行的世界服，管理员可用以下命令让已核对的本地文件立即生效。命令不切图，不修改其他过滤器。

```sh
python tools/world_client.py js 'Vars.mods.getScripts().runConsole(Vars.modDirectory.child("as-tutorial-guard/scripts/main.js").readString("UTF-8")); sb.append(asTutorialGuard.status())'
python tools/world_client.py js 'sb.append(asTutorialGuard.status())'
```

维护版正常时显示 `active` 和固定设施数量，其他地图显示 `standby`。同版本重复加载不会追加过滤器。升级时先卸载旧过滤器再安装。临时停用执行下方命令，持久停用还需将同名模组目录移到 `mods` 外。

```sh
python tools/world_client.py js 'sb.append(asTutorialGuard.uninstall())'
```

## 本地复验

在仓库根目录使用 JDK 17 和 v160.8 的服务端 JAR。测试使用独立临时配置，不连接服务器。

```powershell
$jar = 'server-release.jar'
$out = 'dist/tutorial-guard'
New-Item -ItemType Directory -Force -Path $out | Out-Null
javac -encoding UTF-8 -cp $jar -d $out tools/tutorial/server/GuardCheck.java
java "-Dfile.encoding=UTF-8" -cp "$jar;$out" GuardCheck "maps/退潮以后.msav"
```

[GuardCheck](GuardCheck.java) 用真实的模组加载器、脚本引擎和操作过滤链，逐项检查保护表，另测读档、卸载、两次热装、多格覆盖、关卡任务位与其他地图。它使用模拟玩家，不覆盖真实客户端网络输入。
