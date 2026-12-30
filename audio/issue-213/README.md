# 巡弋喷气弹射声

[试听 WAV 母带](peregrine-eject.wav) · [游戏内 OGG](../../assets/sounds/as-peregrine-eject.ogg) · [三弹实射及点火时序](../../docs/issue-213/README.md#点火时序)

巡弋的休止符和光解共用一声短促的喷气。素材由 Sound 原创，选取三段气流，叠加阀门开启的瞬态和低频推力，削弱高频尖峰，收短尾音。声音持续 0.50 秒，点火前留出一段安静的滑行。两个冷发射弹种各自的 `shootSound` 引用 `dp-as-peregrine-eject`，一次发射只播一声。

引擎声仍由客户端的 `loopMissileTrail` 提供，随导弹移动。偏转保留原版 `shootScathe` 和原有飞行循环。母带只含弹射声。

| 格式 | 采样率 | 声道 | 文件大小 |
| --- | --- | --- | ---: |
| WAV / PCM 16 位 | 48 kHz | 单声道 | 48,044 字节 |
| OGG / Vorbis | 32 kHz | 单声道 | 6,981 字节 |

在仓库根目录从母带转成游戏资源。

```powershell
ffmpeg -i audio/issue-213/peregrine-eject.wav -map_metadata -1 -ar 32000 -ac 1 -c:a libvorbis -q:a 2 assets/sounds/as-peregrine-eject.ogg
```

用 [SoundEditorCheck](../../tools/SoundEditorCheck.java) 检查编辑器导入前后的音效绑定、实际解码与播放。用 [PeregrineBalanceCheck](../../tools/PeregrineBalanceCheck.java) 在无头场地检查一次弹射、减速、尾焰、引擎声启用条件和读档后不重复弹射。
