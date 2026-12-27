# 原子物态音效母带

这里保存 [#181](https://github.com/IliaryLS/AtomicStates/issues/181) 前三轮试听采纳的 14 条 WAV。01、02、04、07、09 沿用第一轮，03、05、06、08、10 为第二轮重做版，13 至 16 来自第三轮。文件均为 48 kHz、16 位单声道 PCM，来自 Sound 生成的原创音效，经过裁切、变调、分层和电平调整。原版音效仅供风格参考。

| 编号 | 试听文件 | 游戏内触发 | 时长 | 播放方式 | 音效字段 | 游戏文件 |
| --- | --- | --- | ---: | --- | --- | --- |
| 01 | [织星](01-starweave.wav) | `dp-starweave` 光子发射 | 0.40 秒 | 单次 | `shootSound` | [as-starweave.ogg](../../assets/sounds/as-starweave.ogg) |
| 02 | [神曲](02-canticle.wav) | `dp-canticle` 主炮发射 | 1.56 秒 | 单次 | `shootSound` | [as-canticle.ogg](../../assets/sounds/as-canticle.ogg) |
| 03 | [退火](03-annealing.wav) | `dp-annealing` 持续光束 | 1.70 秒 | 整段循环 | `loopSound` | [as-annealing.ogg](../../assets/sounds/as-annealing.ogg) |
| 04 | [潮痕](04-wake.wav) | `dp-wake` 声呐扫描 | 1.48 秒 | 单次 | `weapons[0].shootSound` | [sonar.mp3](../../assets/sounds/sonar.mp3) |
| 05 | [跃迁门](05-gate-out.wav) | `dp-warp-gate` 发送 | 0.79 秒 | 单次 | `shootSound` | [as-gate-out.ogg](../../assets/sounds/as-gate-out.ogg) |
| 06 | [跃迁门](06-gate-in.wav) | `dp-warp-gate` 接收 | 0.42 秒 | 单次 | `receiveSound` | [as-gate-in.ogg](../../assets/sounds/as-gate-in.ogg) |
| 07 | [地幔钻机](07-mantle-drill.wav) | `dp-mantle-drill` 机械运转 | 4.24 秒 | 整段循环 | `ambientSound` | [as-mantle-drill.ogg](../../assets/sounds/as-mantle-drill.ogg) |
| 08 | [淬相冶金炉](08-quench.wav) | `dp-phase-quench-smelter` 熔炉运转 | 2.46 秒 | 整段循环 | `ambientSound` | [as-quench.ogg](../../assets/sounds/as-quench.ogg) |
| 09 | [悖论反应堆](09-reactor.wav) | `dp-paradox-reactor` 稳态脉冲 | 4.16 秒 | 整段循环 | `ambientSound` | [as-reactor.ogg](../../assets/sounds/as-reactor.ogg) |
| 10 | [悖论反应堆](10-collapse.wav) | `dp-paradox-reactor` 坍缩爆炸 | 3.52 秒 | 单次 | `destroyBullet.despawnSound` | [as-collapse.ogg](../../assets/sounds/as-collapse.ogg) |
| 13 | [掠影](13-skim-release.wav) | `dp-skim` 重弹脱架 | 0.72 秒 | 单次 | `weapons[0].shootSound` | [as-skim-release.ogg](../../assets/sounds/as-skim-release.ogg) |
| 14 | [切流](14-cutstream.wav) | `dp-cutstream` 高压射流 | 1.72 秒 | 整段循环 | `loopSound` | [as-cutstream.ogg](../../assets/sounds/as-cutstream.ogg) |
| 15 | [斯特林热机](15-stirling.wav) | `dp-stirling-generator` 飞轮运转 | 3.53 秒 | 整段循环 | `ambientSound` | [as-stirling.ogg](../../assets/sounds/as-stirling.ogg) |
| 16 | [彼岸花](16-lycoris-break.wav) | `dp-lycoris` 力场破裂 | 1.67 秒 | 单次 | `abilities[0].breakSound` | [as-lycoris-break.ogg](../../assets/sounds/as-lycoris-break.ogg) |

## 游戏资源与触发

- 母带仅供复听与导出，游戏包只收录 `assets/sounds/` 中的 32 kHz 单声道文件。游戏里的引用为 `dp-` 加文件名去掉扩展名。潮痕沿用 `dp-sonar` 和原路径，用 04 号更新音频。
- 03、07、08、09、14、15 使用整段循环。退火和切流只在持续开火时播放循环声，避免每发弹药重复叠音。地幔钻机、淬相冶金炉、悖论反应堆和斯特林热机使用各自的运转环境声。
- 悖论反应堆的 10 号跟随坍缩场消失触发，时机是受毁后第 120 刻。关闭反应堆受毁时的即时爆炸音，保留原有伤害和时序。
- 掠影仅在重弹脱架时播放 13 号，蓄力仍用 `chargeLancer`。彼岸花在力场破裂时播放 16 号。

从对应 WAV 导出时，FFmpeg 公共参数为 `-map_metadata -1 -ar 32000 -ac 1`。OGG 使用 `-c:a libvorbis -q:a 2`，潮痕的 MP3 使用 `-c:a libmp3lame -q:a 3`。

## 回归验证

用 JDK 17 编译 [SoundEditorCheck](../../tools/SoundEditorCheck.java) 和 [P1EditorRoundTrip](../../tools/P1EditorRoundTrip.java)，类路径使用 Mindustry v160.8 桌面 JAR。运行 `SoundEditorCheck` 时依次传入标准资源包 ZIP 和 PatchEditor v1.19 JAR 的绝对路径。测试机需要可初始化的音频设备，程序将测试客户端的声音与音乐总线静音。

检查覆盖导入、逐项应用 12 份内容、导出、清空和回导。导入与回导均核对 14 处游戏字段、音效对象、解码和播放状态。关闭音频后端会使 v160.8 跳过自定义音效注册，不能用于确认音效引用。多台设备同时运转的音量、循环接缝和战斗中的辨识度需在游戏内听评。
