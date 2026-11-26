# tools

## check-wxml-fields.js — 字段契约门禁

扫描 miniprogram/pages 下 wxml 的 `{{}}` 绑定字段，对照后端 VO 白名单做 diff。
错配（如 `summary.totalSettled` 这种后端不存在的字段）会让页面渲染成空白或假数据，
肉眼审不出来——2026-10-27 S0 批次曾人工抓出 23 处，本脚本让同类问题在 CI 直接拦截。

```bash
node tools/check-wxml-fields.js        # 全量（8 页已覆盖）
node tools/check-wxml-fields.js my-income   # 只查某页
```

- 报错退出码 1，可直接挂 CI / pre-commit。
- 新页面接入：在脚本 `PAGES` 里登记「循环变量 → VO 字段全集 + js 派生字段」。
- 改后端 VO 时顺手同步白名单（刻意不解析 Java，维护成本低于解析器）。
- 页面本地数组复用 `item` 变量名（filters/categories 等）的字段也要登记。
