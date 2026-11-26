# 移动端 UI 审查基准表（送审尺）

> 用途：本次移动端 UI 与设计稿一致性审查的**度量基准**，供各批次审查引用。
> 换算：设计稿画布 375px 宽；小程序 375px 屏宽下 **1rpx = 0.5px**，即设计稿 1px = 2rpx。
> 左侧权威来源：`design/assets/app.css`（v2.0 活力珊瑚）+ `document/design/design-contract.md`（§4 形状间距 / §3 字阶 / §5 组件规格）。

## 0. 基准文件

| 角色 | 路径 |
| --- | --- |
| 设计稿样式 SSOT | `design/assets/app.css` |
| 小程序全局样式 | `miniprogram/app.wxss` |
| 自定义 tabBar | `miniprogram/custom-tab-bar/index.wxss` |
| 图标体系 | `miniprogram/styles/icons.wxss`（默认 42rpx = 21px） |
| 设计契约 | `document/design/design-contract.md` |

> 注：契约文档 §2 的色值表仍是 v1.1「清爽薄荷」绿系，已过期；**色值一律以 `app.css` v2.0 为准**，契约中「形状/字号/间距/禁用项」规则仍然有效。

## 1. Token 对照

| 项 | 设计稿 | 小程序 | 判定 |
| --- | --- | --- | --- |
| --primary | #FF5A2E | #FF5A2E | ✅ |
| --primary-deep | #DB4500 | #DB4500 | ✅ |
| --primary-bright | #FF7A52 | #FF7A52 | ✅ |
| --soft / --soft-2 | #FFEEE8 / #FFF5F1 | 同 | ✅ |
| --bg / --card / --ink / --sub / --hint | 见 app.css | 同 | ✅ |
| --line / --line-strong | #F2E9E4 / #E8DBD4 | 同 | ✅ |
| 语义四色 danger/warn/success/info | 见 app.css | 同 | ✅ |
| 圆角 --r / --r-sm / --r-xs | 16 / 12 / 8 px | 32 / 24 / 16 rpx = 16 / 12 / 8 px | ✅ |

结论：**色彩与圆角 token 层完全对齐**，差异集中在组件规格与字重。

## 2. 字号 / 字重对照

| 层级 | 设计稿 | 小程序 | 判定 |
| --- | --- | --- | --- |
| H1 | 22px / **500** | 44rpx = 22px / **600** | ⚠️ 字重偏粗 |
| H2 | 17px / **500** | 34rpx = 17px / **600** | ⚠️ 字重偏粗 |
| H3 | 15px / **500** | 30rpx = 15px / **600** | ⚠️ 字重偏粗 |
| 正文 | 14px / 400 / 1.6 | 28rpx = 14px / 400 / 1.6 | ✅ |
| 辅助 | 12px / --sub | 24rpx = 12px | ✅ |
| 说明 | 11px / --hint | 22rpx = 11px | ✅ |
| 金额 .price | 17px / **500** / **--ink** | 34rpx = 17px / **600** / **--primary-deep** | ❌ 字重 + 颜色 |
| 输入框 | **16px**（契约 §3 防 iOS 缩放硬规则） | 30rpx = **15px** | ❌ 违反硬规则 |
| placeholder | 15px / #C4B5AC | 28rpx = 14px / #C4B5AC | ⚠️ |

> 全局字重系统性由 500 提到 600，是本轮观感差异的主要来源之一（PingFang SC 下 500=Medium、600=Semibold）。

## 3. 组件规格对照

| 组件 | 设计稿 | 小程序 | 判定 |
| --- | --- | --- | --- |
| .btn 高度 | 48px | 88rpx = 44px | ❌ -4px |
| .btn 圆角 | 12px | 24rpx = 12px | ✅ |
| .btn.sm | 38px / radius 10px / 13px | 68rpx = 34px / radius 8px / 26rpx=13px | ❌ |
| .tag 形状 | **胶囊 999px** | **8rpx 方角** | ❌ 形状不同 |
| .tag 高度 / padding | 20px / 0 7px | 36rpx = 18px / 0 12rpx = 6px | ❌ |
| .tag 字重 | 400 | 500 | ⚠️ |
| .searchpill 高度 | 44px | 84rpx = 42px | ❌ |
| .searchpill 圆角 | **14px（圆角矩形）** | **999rpx 全胶囊** | ❌ 形状不同 |
| .searchpill 字号 | 14px | 27rpx = 13.5px | ⚠️ |
| .chip | 7px 14px padding / 13px | 60rpx = 30px 高 / 26rpx = 13px | ⚠️ 近似 |
| .card 内边距 | 14px | 28rpx = 14px | ✅ |
| 卡片阴影 | **无**（契约 §4 明令：卡片无阴影无描边） | `--shadow-card` 已用于 .pcard | ❌ 违反禁用项 |
| .cell 高 / 内边距 | 52px / 12px 14px | 108rpx = 54px / 0 32rpx = 16px | ❌ |
| .avatar | 44px | 96rpx = 48px | ❌ |
| .avatar.sm | 32px | 64rpx = 32px | ✅ |
| .empty 内边距 | 56px 20px | 140rpx 60rpx = 70px 30px | ❌ |
| .tabbar 高度 | **66px** | **100rpx = 50px** | ❌ -16px |
| .tabbar .pub | 46px / **--primary** / margin-top -16px | 92rpx = 46px / **--primary-bright** / -36rpx = -18px | ❌ 颜色 + 位移 |
| .tabbar 未选中色 | --sub #7A655C | --hint #A8968D | ❌ 偏浅 |
| .tabbar 选中字重 | 无变化（400） | 600 | ⚠️ |
| .sheet 顶部圆角 | **20px** | **16px** | ❌ |
| .field padding | 14px 0 | 24rpx = 12px 0 | ❌ |
| .flabel | 13px / 400 | 24rpx = 12px / **500** | ❌ |
| .kv | 13px | 26rpx = 13px | ✅ |
| .kv.total b | 19px / 500 | 38rpx = 19px / 500 | ✅ |
| .seg | 底 #F6F1EE / 圆角 12px / 选中白底 | 底 --card / 选中**实心主色** | ❌ 选中态样式不同 |
| 图标 | 21px / 1.6px 描边 | 42rpx = 21px | ✅ |
| 点击区 | ≥44×44（契约 §4） | 多处 72rpx = 36px | 需逐页核 |

## 4. 结构性差异（不计为缺陷，需在报告中单列）

| 项 | 说明 |
| --- | --- |
| 状态栏 | 设计稿用 `.sb` 44px 模拟；小程序由系统状态栏承载 |
| 导航栏 | 设计稿 `.nav` 44px 自绘；小程序多数页走原生导航（app.json window），少数页自绘 |
| 底部安全区 | 设计稿固定 812px 画布内含；小程序用 `env(safe-area-inset-bottom)` |
| 图片 | 设计稿用线性 glyph 占位（`.thumb.v1-v4` 渐变）；小程序用真实图片 + `--soft-2` 占位 |

## 5. 审查级别定义

| 级别 | 定义 |
| --- | --- |
| P0 | 一眼可见：区块缺失/多余、错色、结构顺序错、文案不符、明显错位或遮挡 |
| P1 | 尺寸/间距/字号/字重偏差 ≥2px，能感觉到但不刺眼 |
| P2 | 1–2px 微差、命名规范、代码可维护性问题 |
