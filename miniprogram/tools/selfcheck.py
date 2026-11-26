#!/usr/bin/env python3
"""小程序结构自检（六项）：页面注册 / WXML 闭合 / 方法引用 / require 路径 / 跳转目标 / JS 语法。
0 错误才允许提审。用法：python3 tools/selfcheck.py（需要本机有 node 可执行）"""
import json, os, re, subprocess, sys

errors = []
app = json.load(open('app.json'))
pages = app['pages']
page_set = {p.lstrip('/') for p in pages}
tab_paths = {t['pagePath'].lstrip('/') for t in app['tabBar']['list']}
def norm(p): return p.split('?')[0].lstrip('/').rstrip('/')

for p in pages:
    for ext in ('js','wxml','json'):
        if not os.path.exists(f"{p}.{ext}"):
            errors.append(f"缺 {p}.{ext}")
    wxml, js = p+'.wxml', p+'.js'
    if os.path.exists(wxml):
        src = open(wxml).read()
        if src.count('{{') != src.count('}}'):
            errors.append(f"{wxml}: {{}} 不配对")
        stack, bad = [], False
        for m in re.finditer(r'<(/?)([a-zA-Z][\w-]*)((?:"[^"]*"|\'[^\']*\'|[^>"\'])*?)(/?)>', src):
            closing, tag, sc = m.group(1), m.group(2), m.group(4)
            if sc: continue
            if closing:
                if not stack or stack[-1] != tag:
                    errors.append(f"{wxml}: </{tag}> 不匹配"); bad=True; break
                stack.pop()
            else: stack.append(tag)
        if stack and not bad: errors.append(f"{wxml}: 未闭合 {stack}")
        js_src = open(js).read() if os.path.exists(js) else ''
        for h in set(re.findall(r'(?:bind|catch)\w*="(\w+)"', src)):
            if h and h not in js_src: errors.append(f"{js}: 缺方法 {h}")
    if os.path.exists(js):
        src = open(js).read()
        for m in re.finditer(r"require\('([^']+)'\)", src):
            t = os.path.normpath(os.path.join(os.path.dirname(js), m.group(1)))
            if not (os.path.exists(t) or os.path.exists(t+'.js')):
                errors.append(f"{js}: require('{m.group(1)}') 不存在")
        for m in re.finditer(r"wx\.(navigateTo|redirectTo|reLaunch|switchTab)\(\{[^}]*?url:\s*[`'\"](/[^`'\"]+)[`'\"]", src):
            api, path = m.group(1), norm(m.group(2))
            if api == 'switchTab' and path not in tab_paths:
                errors.append(f"{js}: switchTab 目标非 tab 页: {path}")
            if api != 'switchTab' and path in tab_paths:
                errors.append(f"{js}: {api} 去了 tab 页（真机 fail，应 switchTab）: {path}")
            if path not in page_set and path not in tab_paths:
                errors.append(f"{js}: 跳转目标未注册: {path}")
    try: json.load(open(p+'.json'))
    except Exception as e: errors.append(f"{p}.json: {e}")

for m in re.finditer(r"['\"`](/pages/[\w-]+/index)", open('utils/order-route.js').read()):
    if norm(m.group(1)) not in page_set:
        errors.append(f"order-route.js: 目标未注册: {m.group(1)}")

# ---------------------------------------------------------------- 六、JS 语法
# 事故背景（2026-10-27）：粘贴事故让 utils/request.js 尾巴多出
# `... imgUrl }healExplicitFlag, imgUrl, AUTH_STORAGE_KEYS }`，整个小程序加载失败**白屏**，
# 而本脚本前五项全绿、报「错误 0」——语法错误必须交给 node --check，不自己写解析器。
# 该模块被 app.js 与所有页面 require，任何一个 .js 语法错都是提审即白屏。
SKIP_DIRS = {'node_modules', '.git', 'miniapp', 'dist', 'coverage'}
js_files = []
for root, dirs, files in os.walk('.'):
    dirs[:] = sorted(d for d in dirs if d not in SKIP_DIRS)
    for name in sorted(files):
        if name.endswith('.js'):
            js_files.append(os.path.relpath(os.path.join(root, name), '.'))
js_checked = 0
if not js_files:
    errors.append("JS 语法检查未运行：当前目录下没找到 .js（是不是在 miniprogram/ 下执行？）")
else:
    for f in js_files:
        try:
            cp = subprocess.run(['node', '--check', f], capture_output=True, text=True)
        except FileNotFoundError:
            errors.append("JS 语法检查未运行：未找到 node 可执行文件（自检依赖 node）")
            break
        js_checked += 1
        if cp.returncode != 0:
            lines = [l.strip() for l in cp.stderr.splitlines() if l.strip()]
            first = next((l for l in lines if 'Error' in l), lines[0] if lines else '未知错误')
            errors.append(f"{f}: JS 语法错误 -> {first}")

print(f"页面 {len(pages)} · tabBar {len(tab_paths)} · JS 语法 {js_checked} · 错误 {len(errors)}")
for e in errors: print("  ✗", e)
sys.exit(1 if errors else 0)
