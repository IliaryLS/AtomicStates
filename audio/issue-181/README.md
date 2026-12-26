# 原子物态音效母带

这里保存 [#181](https://github.com/IliaryLS/AtomicStates/issues/181) 第一轮试听采纳的五条 WAV。编号沿用试听顺序，方便在后续调音时对照。文件均为 48 kHz、16 位单声道 PCM，来自 Sound 生成的原创音效，经过裁切、变调、分层和电平调整。原版音效仅供风格参考。

| 编号 | 试听文件 | 预定用途 | 时长 | 播放方式 |
| --- | --- | --- | ---: | --- |
| 01 | [织星](01-starweave.wav) | `dp-starweave` 光子发射 | 0.40 秒 | 单次 |
| 02 | [神曲](02-canticle.wav) | `dp-canticle` 主炮发射 | 1.56 秒 | 单次 |
| 04 | [潮痕](04-wake.wav) | `dp-wake` 声呐扫描 | 1.48 秒 | 单次 |
| 07 | [地幔钻机](07-mantle-drill.wav) | `dp-mantle-drill` 机械运转 | 4.24 秒 | 整段循环 |
| 09 | [悖论反应堆](09-reactor.wav) | `dp-paradox-reactor` 稳态脉冲 | 4.16 秒 | 整段循环 |

07 和 09 已处理循环接缝，导出时保留完整采样范围。各条音量用于独立试听，接入后需按触发频率和同屏设备数量校准。

母带放在内容包目录 `assets/` 之外，当前不会随地图分发。后续接入时再导出游戏支持的格式到 `assets/sounds/` 并验证引用。潮痕现有的 [sonar.mp3](../../assets/sounds/sonar.mp3) 与 `dp-sonar` 引用保持原样。
