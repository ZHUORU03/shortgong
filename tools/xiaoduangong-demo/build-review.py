#!/usr/bin/env python3
"""Assemble a separate, offline-only WeChat project for visual review."""

import json
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

root = Path(__file__).resolve().parents[2]
demo = Path(__file__).resolve().parent
source = root / "miniprogram"
project = Path(tempfile.mkdtemp(prefix="xiaoduangong-wechat-review-"))
names = ("headphones", "books", "lamp", "guitar", "bike", "keyboard")

for entry in (
    "app.js", "app.json", "app.wxss", "sitemap.json", "assets",
    "custom-tab-bar", "i18n", "pages", "styles", "utils"
):
    path = source / entry
    if path.is_dir():
        shutil.copytree(path, project / entry)
    else:
        shutil.copy2(path, project / entry)

config = json.loads((source / "project.config.json").read_text())
config["projectname"] = "xiaoduangong-offline-review"
config["description"] = "小短弓 · 离线演示体验包"
config["projectArchitecture"] = "miniprogram"
config["setting"]["uploadWithSourceMap"] = False
(project / "project.config.json").write_text(json.dumps(config, ensure_ascii=False, indent=2) + "\n")

asset_dir = project / "assets" / "demo"
asset_dir.mkdir()
for name in names:
    original = root / "design" / "xiaoduangong" / "assets" / (name + ".webp")
    subprocess.run(
        ["sips", "-s", "format", "jpeg", "-s", "formatOptions", "85", str(original),
         "--out", str(asset_dir / (name + ".jpg"))],
        check=True,
        stdout=subprocess.DEVNULL,
    )

def commonjs(text):
    exports = re.findall(r"^export (?:const|function) (\w+)", text, re.M)
    body = re.sub(r"^export ", "", text, flags=re.M)
    return body + "\nmodule.exports = { " + ", ".join(exports) + " }\n"

(project / "utils" / "demo-fixtures.js").write_text(commonjs((demo / "fixtures.mjs").read_text()))
api = (demo / "api.mjs").read_text()
api = re.sub(r"^import (\{[\s\S]*?\}) from '\./fixtures\.mjs'\n",
             r"const \1 = require('./demo-fixtures')\n", api, count=1)
assert not api.startswith("import ")
(project / "utils" / "demo-api.js").write_text(commonjs(api))

def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError("Unexpected source shape: " + old)
    return text.replace(old, new, 1)

app = project / "app.js"
app.write_text(replace_once(app.read_text(), "if (config.IS_LOCAL_SIMULATOR && query.demo === '1')",
                            "if (config.OFFLINE_DEMO)"))

runtime = project / "utils" / "config.js"
text = replace_once(runtime.read_text(), "const config = {", "const config = {\n  OFFLINE_DEMO: true,")
text = re.sub(r"^const origin = .*?$", "const origin = ''", text, count=1, flags=re.M)
text = replace_once(text, "DEMO_ORIGIN: 'http://127.0.0.1:18083'", "DEMO_ORIGIN: ''")
runtime.write_text(text)

request = project / "utils" / "request.js"
text = replace_once(request.read_text(), "const config = require('./config')",
                    "const { resolveDemoRequest } = require('./demo-api')")
text = replace_once(text, "return config.IS_LOCAL_SIMULATOR && !!app().globalData.demoMode",
                    "return true")
start = text.index("function baseUrl() {")
end = text.index("let _loginPromise", start)
images = json.dumps(names)
text = text[:start] + """const demoImages = new Set(""" + images + """)
function imgUrl(url) {
  if (typeof url !== 'string') return ''
  const image = /^\\/mk\\/demo-images\\/([a-z]+)\\.webp$/.exec(url)
  if (image && demoImages.has(image[1])) return '/assets/demo/' + image[1] + '.jpg'
  if (/^\\/assets\\/[a-zA-Z0-9_./-]+$/.test(url) && !url.includes('..')) return url
  return ''
}

async function rawRequest(method, path, data, token) {
  try {
    const divider = path.indexOf('?')
    const route = divider < 0 ? path : path.slice(0, divider)
    const query = {}
    if (divider >= 0) {
      for (const pair of path.slice(divider + 1).split('&')) {
        const [key, value = ''] = pair.split('=')
        query[decodeURIComponent(key)] = decodeURIComponent(value)
      }
    }
    const result = resolveDemoRequest(method, route, query, token ? 'Bearer ' + token : '', data)
    return { statusCode: 200, data: { code: 0, data: result } }
  } catch (error) {
    return { statusCode: error.status || 400, data: { code: error.code || 1000, msg: error.message } }
  }
}

""" + text[end:]
start = text.index("  _loginPromise = new Promise((resolve, reject) => {", text.index("function doLogin()"))
end = text.index("\n/** 登录页专用", start)
text = text[:start] + "  throw new Error('隔离体验包只支持演示登录')\n}\n" + text[end:]
start = text.index("function upload(filePath) {")
end = text.index("\n/**", start)
text = text[:start] + """function upload() {
  return rawRequest('POST', '/upload/image', {}, app().globalData.token).then(handleBody)
}
""" + text[end:]
assert "wx.request(" not in text and "wx.uploadFile(" not in text and "wx.login(" not in text
request.write_text(text)
print(project)
