# 小程序皮肤管理

- 修改小程序页面、主题图片、原生导航栏或自定义底栏前，读取 [皮肤清单](design/xiaoduangong/themes/skin-manifest.json) 和 [营地篝火方案](design/xiaoduangong/themes/campfire-ui-plan.md)。
- 增加、移除或改名 `miniprogram/app.json` 中的路由时，同步更新清单 `pages`。底栏有变化时，同步检查原生注册、自定义底栏和清单的 `tabBar`。分包页同样登记。
- `applied` 记录已经核对的主题。空数组表示待接入。登记完成前检查主题类、原生页头、列表和空状态。新增主题时登记徽章、样式和运行图目录，逐页核对后再加到 `applied`。
- `assets` 记录页面各主题共用的图片文件名。新图、删除或改名时一并更新页面引用和清单。图片母图保存在设计目录，小程序使用压缩后的运行图。
- 修改后从仓库根目录运行 `node tools/check-miniapp-skin.js`。交付整个主题时再运行 `node tools/check-miniapp-skin.js --theme <主题 ID> --complete`，并在微信模拟器核对页面、底栏及实际图片。
