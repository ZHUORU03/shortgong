# 任务进度跟踪

| 状态 | 任务描述 | 涉及文档 | 最后更新时间 |
| :--- | :--- | :--- | :--- |
| ✅ | 微信商家支付全链路重构（MagicSenior 迁移）：免确认收款授权、授权回调、结算双模式、发布前强门槛 | `document/design/payment-migration-plan_2026-10-27.md`、`document/api/06_接口设计说明书_campus-market_v1.0.md`、`document/database/05_数据库设计说明书_campus-market_v1.0.md`、`Frontend.md` | 2026-10-27 |
| ✅ | 生产部署：新 jar + Flyway V8 + 支付开关/商家转账场景/授权回调 env（2026-10-28 00:09，容器 healthy，V8 success=1） | `deploy/.env`、`document/design/payment-migration-plan_2026-10-27.md` | 2026-10-28 |
| ⏳ | 生产联调：小程序上传体验版后，0.10~1 元订单串「授权→发布→支付→确认收货→免确认到账」全链路 | `deploy/.env` | 2026-10-28 |
