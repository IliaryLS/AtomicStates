# 原子物态管理员热侧载

管理员在游戏聊天框中操作。后台任务只下载公开仓库 IliaryLS/AtomicStates 的资源，不从候选分支安装或运行工具。GitHub 的 develop 工作流与服务器更新是两个独立步骤。分支推进不会切换在线世界。

| 命令 | 效果 |
| --- | --- |
| `/asdp check develop` | 预检测试分支。省略分支时也选 develop。 |
| `/asdp check main` | 预检主线。 |
| `/asdp status` | 看进度，发起者可以重新查看确认码。 |
| `/asdp cancel` | 取消本次请求。 |
| `/asdp confirm <确认码>` | 同一在线管理员在预检完成后 180 秒内确认，保存当前世界，加载带新 DP 的副本并向在线玩家重新同步。 |

**确认会使所有玩家短暂中断，原来操纵的单位会解除控制。** 请在适合换图时操作。下载、预检、超时和取消都不会切图。只允许一个任务，管理员掉线、权限丢失或世界切换会使确认失效。切换不重启游戏进程，原地图文件保留。

## 版本与兼容性

1. 开发分支自动集成以 main 为目标的同仓库开放非草稿 PR。冲突和工作流改动会跳过并写入 Actions 摘要。PR 转回草稿或关闭后，后续快照会移除它。管理员命令按预检时的完整提交 SHA 下载快照，确认时不重新读取分支。
2. 只处理 assets 下的六类游戏数据。校验路径、大小、重复项、JSON 和资源格式。对 PR #31 已知的三组荒螽旧缓存，用 v160.8 原生生成的结果替换，来源、旧缓存和新缓存三者均核对 SHA-256。
3. 在 v13 存档的 format 2 数据区按类型和路径替换或新增，保留额外资源。分支删除文件不会自动清理地图里的同名历史内容。遇到不同的地图专用补丁、冲突的生成图集或内容类型变化时拒绝操作。机械推进保留独立打包流程，通用命令不会给它加回 E 星节点瞬拆补丁。
4. 内嵌世处、地形和对局规则来自确认时的当前世界。命令不替换地图上的逻辑程序。务必查看容量兼容性提醒。纠缠物流 v0.12 的发送条件是单项大于 30，若候选节点容量为 20，请取消并等待兼容的内容版本。辐射病手动调参期间，更新地图文件前先核对当前版本和独立改动。
5. 预检用独立服务端进程打开临时副本。无法加载、缺少资产、补丁或内容解析失败会阻止确认。非致命字段警告见 preflight.log。预检未覆盖真实客户端贴图、服务器扩展插件和战斗平衡。

## 运维

需要 Python 3.10 以上、JDK 17 以上编译环境、与在线版本一致的 Mindustry 服务端 JAR，以及已有世界服的 world_client 模块。后者需提供 handshake 和支持 hs 参数的 call。部署时使用受信任的独立目录，不要直接从 develop 执行。

- 编译 `javac -encoding UTF-8 -cp "$SERVER_JAR" -d "$APP" Preflight.java`。将生成的所有 Preflight 类、command.js、worker.py、source.py、assemble.py 和 generated 目录放在一起，设为游戏账号只读。Python 路径及运行参数见服务模板。
- 配置 WORLD_TOOLS、ASDP_HOME、ASDP_JAVA、ASDP_JAR。把模板中的账号和 ReadWritePaths 替换为实际值。ASDP_HOME 必须是游戏和后台服务都能读写的私有目录，建议权限 0700。不要放在公开地图目录中。服务只连接已启动的守护进程，不主动唤醒世界。
- 每次预检在 ASDP_HOME 下生成独立目录和 manifest.json。确认时生成 before.msav、updated.msav，重新校验原 DP 与候选哈希。加载候选失败时尝试从 before.msav 回退。两个存档都无法恢复时保留现场，由管理员使用服务器已有读档方式恢复 before.msav。
- 无确认备份的预检目录保留约 24 小时。已有 before.msav 的目录不会自动删除，请按空间和存档保留策略归档。不要把这些存档提交到 Git。
- 停用独立服务会注销命令。更换世界服的安装目录、Python、JAR 或命令插件后，核对配置并重启该服务重新注册命令。

## 回归

仓库根目录执行 `python -B -m unittest tools.atomic_dp.test_source tools.atomic_dp.test_assemble tools.atomic_dp.test_worker`。LocalRun.java 用两条模拟连接在独立目录里跑 v160.7 原生命令与读档流程，需要含原子嬗变器的四队 PvP 验收地图。它只在临时副本中改变生产时间，检查玩家队伍、权限、波次、重新同步、资源篡改拦截和异常回退。

```sh
src="$PWD/tools/atomic_dp"
work="$(mktemp -d)"
javac -encoding UTF-8 -cp "$SERVER_JAR" -d "$work" "$src/LocalRun.java" "$src/Preflight.java"
cd "$work"
java -Xmx112m -XX:+UseSerialGC -XX:ActiveProcessorCount=1 -cp ".:$SERVER_JAR" Preflight "$MAP"
java -Xmx384m -cp ".:$SERVER_JAR" LocalRun "$MAP" "$src/command.js"
```
