# 原子物态音效母带

这里保存 [#181](https://github.com/IliaryLS/AtomicStates/issues/181) 前三轮试听采纳的 14 条 WAV。01、02、04、07、09 沿用第一轮，03、05、06、08、10 为第二轮重做版，13 至 16 来自第三轮。文件均为 48 kHz、16 位单声道 PCM，来自 Sound 生成的原创音效，经过裁切、变调、分层和电平调整。原版音效仅供风格参考。

| 编号 | 试听文件 | 预定用途 | 时长 | 播放方式 |
| --- | --- | --- | ---: | --- |
| 01 | [织星](01-starweave.wav) | `dp-starweave` 光子发射 | 0.40 秒 | 单次 |
| 02 | [神曲](02-canticle.wav) | `dp-canticle` 主炮发射 | 1.56 秒 | 单次 |
| 03 | [退火](03-annealing.wav) | `dp-annealing` 持续光束 | 1.70 秒 | 整段循环 |
| 04 | [潮痕](04-wake.wav) | `dp-wake` 声呐扫描 | 1.48 秒 | 单次 |
| 05 | [跃迁门](05-gate-out.wav) | `dp-warp-gate` 发送 | 0.79 秒 | 单次 |
| 06 | [跃迁门](06-gate-in.wav) | `dp-warp-gate` 接收 | 0.42 秒 | 单次 |
| 07 | [地幔钻机](07-mantle-drill.wav) | `dp-mantle-drill` 机械运转 | 4.24 秒 | 整段循环 |
| 08 | [淬相冶金炉](08-quench.wav) | `dp-phase-quench-smelter` 熔炉运转 | 2.46 秒 | 整段循环 |
| 09 | [悖论反应堆](09-reactor.wav) | `dp-paradox-reactor` 稳态脉冲 | 4.16 秒 | 整段循环 |
| 10 | [悖论反应堆](10-collapse.wav) | `dp-paradox-reactor` 坍缩爆炸 | 3.52 秒 | 单次 |
| 13 | [掠影](13-skim-release.wav) | `dp-skim` 重弹脱架 | 0.72 秒 | 单次 |
| 14 | [切流](14-cutstream.wav) | `dp-cutstream` 高压射流 | 1.72 秒 | 整段循环 |
| 15 | [斯特林热机](15-stirling.wav) | `dp-stirling-generator` 飞轮运转 | 3.53 秒 | 整段循环 |
| 16 | [彼岸花](16-lycoris-break.wav) | `dp-lycoris` 力场破裂 | 1.67 秒 | 单次 |

03、07、08、09、14 和 15 已处理循环接缝，导出时保留完整采样范围。各条音量用于独立试听，接入后需按触发频率和同屏设备数量校准。

母带放在内容包目录 `assets/` 之外，当前不会随地图分发。后续接入时再导出游戏支持的格式到 `assets/sounds/` 并验证引用。潮痕现有的 [sonar.mp3](../../assets/sounds/sonar.mp3) 与 `dp-sonar` 引用保持原样。
