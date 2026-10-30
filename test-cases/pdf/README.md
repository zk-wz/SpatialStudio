# PDF 阅读素材

`reader-audit.pdf`为本项目生成的三页测试文档，包含不同页码、可搜索的ASCII标记、中文与色块，用于翻页、搜索、缩放及批注保存验证。内容为CC0；使用librsvg/Cairo从SVG生成，并嵌入Noto Sans CJK SC字体子集，字体按SIL OFL 1.1分发，固定来源见[字体锁](../../scripts/fonts/noto-sans-cjk-sc.json)。`layout-sample.pdf`保留为单页基础样本。

`reader-unembedded.pdf`为CC0的三页无嵌入CID字体样本，使用STSong-Light、UniGB-UCS2-H及Adobe-GB1，专门检查中文字体替代；字体描述符与CID字体分别为对象11和12，资源引用须与实际对象一致。
