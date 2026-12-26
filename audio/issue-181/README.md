# 原子物态音效母带

这里保存 [#181](https://github.com/IliaryLS/AtomicStates/issues/181) 前两轮试听采纳的十条 WAV。03、05、06、08、10 采用第二轮重做版，其余沿用第一轮。文件均为 48 kHz、16 位单声道 PCM，来自 Sound 生成的原创音效，经过裁切、变调、分层和电平调整。原版音效仅供风格参考。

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

03、07、08 和 09 已处理循环接缝，导出时保留完整采样范围。各条音量用于独立试听，接入后需按触发频率和同屏设备数量校准。

母带放在内容包目录 `assets/` 之外，当前不会随地图分发。后续接入时再导出游戏支持的格式到 `assets/sounds/` 并验证引用。潮痕现有的 [sonar.mp3](../../assets/sounds/sonar.mp3) 与 `dp-sonar` 引用保持原样。
