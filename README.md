# BLTH-Like

独立的 B站直播间点赞实验模块（Demo）。

- 与 `blth-danmaku` 完全分离，互不影响
- 注入 `tv.danmaku.bili`，读取 B站 自身登录态
- wbi 签名后调用 `/xlive/app-ucenter/v1/like_info_v3/like/likeReportV3`
- 界面只做「房间号 + 次数 → 点赞 → 显示返回」

## 使用

1. LSPosed 启用本模块，作用域勾选 B站
2. 重启 B站
3. 打开本 App，填房间号与次数，点「点赞」
4. 结果回显 `code / message`

`code=0` 即成功；`-101` 未登录、`-403` 签名或风控、`-352` 风控。
