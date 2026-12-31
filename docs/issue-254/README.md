# V3.3 地图站补充导出

[任务 #254](https://github.com/IliaryLS/AtomicStates/issues/254) 处理原生 Compact、AudioLite、Lite 三档都超过 800,000 字节的地图。输入是 [V3.3](https://github.com/IliaryLS/AtomicStates/releases/tag/v3.3) 同批验收的四档目录和 `variants.json`。只下载 Release 的 ZIP 无法复现完整批次。

## 本地试压

需要与 `pack_variants.py` 相同的 Pillow、Zopfli 环境。第二个路径必须是验收目录外的新目录。需要尝试《退潮以后》的额外音频压缩时，安装带 libvorbis 的 FFmpeg 并加 `--tutorial-audio`。

```sh
python tools/fit_site_maps.py dist/batch dist/site-test --jobs 3 --tutorial-audio
python tools/fit_site_maps.py dist/batch dist/site-test --check
```

工具先复核输入，再从 Compact、AudioLite、Lite 依次尝试。通过体积检查的补充图写入 `dist/site-test/Publish/Maps/`。原批次、独立 DP 和服务器用的 Compact 保持原样。未达标的图不输出，命令返回非零。运行 `--check` 会复核原批次和补充地图的文件清单、字节数及 SHA-256。游戏加载和站点对应关系还需独立核验。

- 短世处保留可供外层压缩的重复代码，较长程序按共用行对齐压缩段。选择更小的布局后逆向还原，核对代码、链接及建筑数据。
- 只删内容 JSON 字符串外的排版空白，保留数字写法、转义、字段顺序和所有 CP，重算对应的生成贴图目录。
- 同组 PNG 比较不同调色板和压缩方式。逐张核对尺寸和 RGBA。相近的音频头排在一起，让外层压缩重复数据。同名资源保持先后顺序。
- `--tutorial-audio` 仅在《退潮以后》三档试压均超限后生效。对照原声和母带哈希，从 [原始 WAV](../../audio/issue-188/oblivion.wav) 导出 24 kHz 单声道 Vorbis q1。实测时长 5.1 秒，综合响度与 32 kHz 版同为 −18.3 LUFS。

## V3.3 成品实测

| 地图 | 原 Lite 字节 | 试压输入 | 成品字节 | 余量 |
| --- | ---: | --- | ---: | ---: |
| 避风港 | 835,937 | AudioLite | 798,055 | 1,945 |
| 避风港 · 世处替换版 | 833,964 | AudioLite | 794,200 | 5,800 |
| 蓝图实验室 | 827,861 | AudioLite | 761,092 | 38,908 |
| 恒存城 | 815,724 | AudioLite | 784,294 | 15,706 |
| 恒存城 · 世处替换版 | 831,395 | AudioLite | 796,036 | 3,964 |
| 恒存城 · 远海试验版 | 829,148 | AudioLite | 798,026 | 1,974 |
| 退潮以后 | 860,800 | Lite 加寂灭音效副本 | 799,625 | 375 |

前六张保留无损贴图和 AudioLite 的全部声音。最后一张保留 Lite 的贴图。七图的 684 座世处均通过代码与链接比对，405 组有变化的 PNG 编码通过游戏原生和 Java 解码器逐像素比对。Mindustry v160.8 无头及桌面客户端已逐图加载，每图 16 条声音均可解码，缺失资源为零。未做真人联机、移动端实测或地图站上传。

重新保存地图会改变压缩布局。修改后请从完整源图重新生成、检查并验收，保留原始素材。
