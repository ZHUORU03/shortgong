# 小短弓 · 小程序

> 微信原生小程序（WXML / WXSS / JS），与 `server/`（Spring Boot）和 `admin/`（Vue 管理端）配套。

## 用演示数据预览界面

在仓库根目录运行以下命令，然后在微信开发者工具「普通编译」旁的下拉菜单选「小短弓 · 演示首页」。

```bash
node tools/xiaoduangong-demo/server.mjs
```

- 「演示首页」以北京大学的演示账号进入。首页和搜索有闲置配图，「找同学」有 PPT 排版、视频剪辑和找物品的需求，「我的」里可以查看收藏、发布、通知和历史订单。
- 「演示游客」可预览选校、游客浏览和应用内登录。搜索空状态、订单确认和支付结果也可从编译菜单直接预览。
- 演示服务仅监听本机 `127.0.0.1:18083`。收藏、发帖、订阅和已读操作只写演示服务内存，重启服务即可恢复初始数据。演示订单是只读样例。
- 选「普通编译」回到本地 Java 联调，也可选「小短弓 · 真实微信登录（本地后端）」直达登录页。清除缓存不会切换编译模式。单独上传的离线隔离体验包始终使用样例账号。

## 快速开始（微信开发者工具）

1. 启动 Docker，用 JDK 17 和 Maven 在仓库根目录执行以下命令。Docker Compose 会启动独立的 MySQL、Redis、后端和网关，Flyway 会初始化学校、分类和北京大学演示数据。

   ```bash
   mvn -f server/pom.xml verify
   if [ ! -f deploy/.env.local ]; then
     (umask 077; printf 'LOCAL_JWT_SECRET=%s\n' "$(openssl rand -base64 48)" > deploy/.env.local)
   fi
   docker compose --env-file deploy/.env.local -f deploy/docker-compose.local.yml up -d
   curl --noproxy '*' -fsS http://127.0.0.1:18082/mk/api/health
   ```

   第一次启动时，等 Flyway 完成迁移再检查健康接口。可用相同的 Compose 参数执行 `logs -f backend` 查看日志。重新构建后执行 `up -d --force-recreate backend gateway` 加载新的 JAR。执行 `down` 停止服务并保留数据库。
2. 用有该 AppID 开发权限的微信账号登录开发者工具，导入 `miniprogram/`，AppID 由 `project.config.json` 自动读取。点「编译」。开发版模拟器的请求会发往本机 `http://127.0.0.1:18082/mk/api`，项目的「本地设置」已勾选「不校验合法域名、web-view（业务域名）、TLS 版本以及 HTTPS 证书」。
3. 在模拟器里勾选协议、搜索并选择「北京大学」，检查首页商品、商品详情和求购广场。在调试器的 Network 面板可确认请求指向 `127.0.0.1:18082`。样例商品图片使用公网图片地址。

游客浏览可直接测试。应用内微信登录需要在 `deploy/.env.local` 填写 `LOCAL_WX_APPID` 和 `LOCAL_WX_APP_SECRET` 并重建后端。真实手机号授权、微信支付和商家转账依赖微信侧配置，本地支付默认关闭。真机和体验/正式版使用线上接口。

在本地 Java 环境测试技能需求时，先等健康接口正常，再从仓库根目录为本地 Compose 数据库添加技能分类及样例：

```bash
docker compose --env-file deploy/.env.local -f deploy/docker-compose.local.yml exec -T mysql \
  sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql --default-character-set=utf8mb4 -u"$MYSQL_USER" "$MYSQL_DATABASE"' \
  < sql/local/skill-preview.sql
```

「视频剪辑」和「PPT 排版」分类对本地各学校可用。选北京大学或萍乡学院后，可以在「找同学 → 找技能」查看样例，使用自己的联调账号发布后可在「我的 → 找同学」查看。样例帖在首次导入后 15 天过期，重复运行不会生成重复帖子。

## 上线前必改（3 处）

| # | 位置 | 改什么 |
| --- | --- | --- |
| T1 | `utils/config.js` | `SUBSCRIBE_TMPL_PRICE_DROP` 替换为公众平台申请的订阅消息模板 ID |
| T2 | 微信公众平台 → 开发管理 → 服务器域名 | request/uploadFile 合法域名加 `https://hyfastservice.com` |
| T3 | 隐私保护指引 | 公众平台填写收集项（openid/昵称头像/相册/电话），与 `pages/agreement` 文案对齐 |

## 本地测试

从仓库根目录执行，需要 Node.js 和 Python 3。

```bash
node tools/check-wxml-fields.js
node tools/check-miniapp-skin.js
(
  cd miniprogram
  python3 tools/selfcheck.py
  node tools/check-cross-refs.js
  for test in tools/test-*.js; do node "$test" || exit; done
)
```

这些命令覆盖静态结构、跨文件引用、页面与后端字段契约，以及首页导航、选校、登录态和请求鉴权。

## 皮肤管理

[JSON 皮肤清单](../design/xiaoduangong/themes/skin-manifest.json)登记全部页面、四个主题、页面图片和底栏。每页的 `applied` 列出已接入并核对的主题，空数组表示待接入。`assets` 使用各主题共用的运行图文件名。

日常运行 `node tools/check-miniapp-skin.js`，新增页面漏登、删除页面后残留登记、营地篝火样式或图片不匹配会报错。用 `--theme lakeside` 等参数查看指定主题的待接入页。整个主题验收时加 `--complete`，有任何页面或底栏待接入就返回失败。

## 目录

```
app.js / app.json / app.wxss   # 全局登录态与选校缓存、页面注册、公共样式
pages/（24 页）                # 首页、选校、商品、求购、交易、消息、个人中心等页面
custom-tab-bar/                # 逛校园 / 找同学 / 发布 / 我的；通知从首页铃铛进入
utils/config.js                # BASE_URL / 模板 ID / 协议版本 —— 全局唯一配置点
utils/request.js               # fetch 封装（token / 401 静默重登录重放 / upload 统一走这里）
utils/fmt.js                   # 金额两位 / 手机号脱敏 / 时间人话 / 剩余时长（§10.5 禁无单位裸数字）
utils/order-route.js           # 订单路由 SSOT（新增业务类型只改这里）
assets/                        # tab 图标（python 超采样渲染的线性描边风格，1.6px）
tools/selfcheck.py             # 结构自检
```

## 合规硬规则（写码必守，出处：设计契约 §10）

- 买家侧服务费只写「由卖家承担」，禁止出现具体金额；卖家侧必须金额+算式+到手价
- 划线价只出现在收藏降价语境；详情页只写「卖家购入价」
- 手机号一律 `fmt.maskPhone` 脱敏展示，动作是「拨打」（`wx.makePhoneCall`），禁止明文/复制
- 确认收货 / 取消订单 / 删除商品 / 提交退款 / 注销 —— 必须 `wx.showModal` 二次确认（说清对象+后果+退路）
- 学籍一律「学生自选」，禁止「已认证」
- 提醒文案不得暗示「开了就推」（额度 + 站内消息兜底）
