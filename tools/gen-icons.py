#!/usr/bin/env python3
"""生成小程序图标体系：内联 SVG → base64 data-uri + CSS mask
WXML 不支持 <svg> 标签，用 -webkit-mask + background:currentColor 等效实现（颜色跟随文字色）。
输出：miniprogram/styles/icons.wxss
"""
import base64, os

# 统一规格：24x24 viewBox，stroke 1.7，round cap/join，fill none
ICONS = {
    'home':      ['<path d="M3 10.5 12 3l9 7.5V20a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>'],
    'search':    ['<circle cx="11" cy="11" r="7"/>', '<path d="M16.5 16.5 21 21"/>'],
    'bell':      ['<path d="M6 16v-5a6 6 0 1 1 12 0v5l2 2H4l2-2z"/>', '<path d="M10 21h4"/>'],
    'wanted':    ['<rect x="5" y="3" width="14" height="18" rx="2.5"/>', '<path d="M9 8h6"/>', '<path d="M9 12h6"/>', '<path d="M9 16h3"/>'],
    'user':      ['<circle cx="12" cy="8" r="4"/>', '<path d="M4 21c0-4 3.6-6 8-6s8 2 8 6"/>'],
    'plus':      ['<path d="M12 5v14"/>', '<path d="M5 12h14"/>'],
    'minus':     ['<path d="M5 12h14"/>'],
    'down':      ['<path d="M7 10l5 5 5-5"/>'],
    'up':        ['<path d="M7 14l5-5 5 5"/>'],
    'right':     ['<path d="M9 6l6 6-6 6"/>'],
    'left':      ['<path d="M15 6l-6 6 6 6"/>'],
    'heart':     ['<path d="M12 20s-7-4.4-7-9a4 4 0 0 1 7-2.6A4 4 0 0 1 19 11c0 4.6-7 9-7 9z"/>'],
    'share':     ['<circle cx="18" cy="5" r="2.6"/>', '<circle cx="6" cy="12" r="2.6"/>', '<circle cx="18" cy="19" r="2.6"/>',
                  '<path d="M8.4 13.4l7.2 4.2"/>', '<path d="M15.6 6.4L8.4 10.6"/>'],
    'location':  ['<path d="M12 21s7-6.3 7-11a7 7 0 1 0-14 0c0 4.7 7 11 7 11z"/>', '<circle cx="12" cy="10" r="2.5"/>'],
    'clock':     ['<circle cx="12" cy="12" r="9"/>', '<path d="M12 7v5.5l3.5 2"/>'],
    'check':     ['<path d="M5 12.5l4.5 4.5L19 7"/>'],
    'close':     ['<path d="M6 6l12 12"/>', '<path d="M18 6L6 18"/>'],
    'camera':    ['<path d="M4 8h3l1.5-2h7L17 8h3v11H4z"/>', '<circle cx="12" cy="13" r="3.5"/>'],
    'trash':     ['<path d="M4 7h16"/>', '<path d="M9 7V4.5h6V7"/>', '<path d="M6 7l1 13h10l1-13"/>'],
    'wallet':    ['<path d="M3 8h18v11H3z"/>', '<path d="M5.5 8L7 5h10l1.5 3"/>', '<circle cx="16" cy="13.5" r="1.1"/>'],
    'shield':    ['<path d="M12 3l8 3v6c0 4.5-3.4 7.8-8 9-4.6-1.2-8-4.5-8-9V6z"/>', '<path d="M9 12l2 2 4-4"/>'],
    'edit':      ['<path d="M4 20h4L20 8l-4-4L4 16z"/>', '<path d="M14 6l4 4"/>'],
    'image':     ['<rect x="3" y="5" width="18" height="14" rx="2"/>', '<circle cx="8.5" cy="10" r="1.4"/>', '<path d="M3 16l5-4 4 3 3-2 6 4"/>'],
    'star':      ['<path d="M12 3l1.8 4.7L18.5 9.5l-4.7 1.8L12 16l-1.8-4.7L5.5 9.5l4.7-1.8z"/>'],
    'more':      ['<circle cx="6" cy="12" r="1.4"/>', '<circle cx="12" cy="12" r="1.4"/>', '<circle cx="18" cy="12" r="1.4"/>'],
    'filter':    ['<path d="M4 6h16"/>', '<path d="M7 12h10"/>', '<path d="M10 18h4"/>'],
    'sort':      ['<path d="M8 9l4-4 4 4"/>', '<path d="M8 15l4 4 4-4"/>'],
    'copy':      ['<rect x="9" y="9" width="11" height="11" rx="2"/>', '<path d="M5 15V5h10"/>'],
    'phone':     ['<path d="M6 3.5h4l1.5 4-2 1.5a11 11 0 0 0 5.5 5.5l1.5-2 4 1.5v4a2 2 0 0 1-2 2C10.5 20 4 13.5 4 5.5a2 2 0 0 1 2-2z"/>'],
    'box':       ['<path d="M3 8l9-4 9 4-9 4z"/>', '<path d="M3 8v8l9 4 9-4V8"/>', '<path d="M12 12v8"/>'],
    'refresh':   ['<path d="M20 12a8 8 0 1 1-2.3-5.6"/>', '<path d="M20 4v5h-5"/>'],
    'tag':       ['<path d="M20.5 12.5 12 21l-9-9V4h8z"/>', '<circle cx="8" cy="8" r="1.4"/>'],
    'flag':      ['<path d="M5 21V4"/>', '<path d="M5 4h12l-2 4 2 4H5"/>'],
    'empty-box': ['<path d="M4 9l8-5 8 5v7l-8 5-8-5z"/>', '<path d="M4 9l8 5 8-5"/>', '<path d="M12 14v7"/>'],
}

OUT_DIR = 'miniprogram/styles'
os.makedirs(OUT_DIR, exist_ok=True)

def to_data_uri(body):
    svg = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24" fill="none" '
           f'stroke="#000" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">'
           + ''.join(body) + '</svg>')
    return 'data:image/svg+xml;base64,' + base64.b64encode(svg.encode()).decode()

lines = [
    '/**',
    ' * 图标体系（自动生成，勿手改；改图标请改 tools/gen-icons.py 后重跑）。',
    ' *',
    ' * 原理：WXML 不支持内联 <svg>，改用 CSS mask + background:currentColor：',
    ' *   · 图标颜色自动跟随父级 color（等价设计稿的 stroke:currentColor）',
    ' *   · 一套图标可任意换色，无需准备多套图',
    ' * 用法：<view class="mk-icon icon-home" />',
    ' * 尺寸：默认 42rpx；需要别的尺寸加 mk-icon-lg / mk-icon-sm 或自定义 width/height',
    ' */',
    '',
    '.mk-icon {',
    '  display: inline-block;',
    '  width: 42rpx;',
    '  height: 42rpx;',
    '  flex: none;',
    '  background-color: currentColor;',
    '  -webkit-mask-repeat: no-repeat;',
    '  -webkit-mask-position: center;',
    '  -webkit-mask-size: contain;',
    '  mask-repeat: no-repeat;',
    '  mask-position: center;',
    '  mask-size: contain;',
    '}',
    '.mk-icon-lg { width: 56rpx; height: 56rpx; }',
    '.mk-icon-sm { width: 32rpx; height: 32rpx; }',
    '.mk-icon-xs { width: 26rpx; height: 26rpx; }',
    '',
]

for name, body in ICONS.items():
    uri = to_data_uri(body)
    lines.append(f'.icon-{name} {{')
    lines.append(f'  -webkit-mask-image: url("{uri}");')
    lines.append(f'  mask-image: url("{uri}");')
    lines.append('}')

wxss = '\n'.join(lines) + '\n'
open(f'{OUT_DIR}/icons.wxss', 'w').write(wxss)

print(f'生成 {len(ICONS)} 个图标 → {OUT_DIR}/icons.wxss')
print(f'文件大小 {len(wxss) / 1024:.1f} KB')
