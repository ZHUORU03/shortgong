#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
campus-market 接口契约自检
用途：改完 openapi.yaml 或 06_接口设计说明书 后跑一次，防止规范与文档漂移。

校验项：
  1. openapi.yaml 可解析、无重复键
  2. 所有 $ref 可解析（component 不缺失）
  3. operationId 唯一；tag 均已声明；**无未被引用的 schema**（防死组件）
  4. 说明书里提到的 `METHOD /path` 都在 openapi 中存在
  5. 说明书表格列数一致（防 `a|b` 这类裸管道把表格撑坏）
  6. 说明书代码围栏成对
  7. **配置键一致性**：文档/规范/迁移脚本里出现的 `mk.*` 键必须都在 `sql/data.sql` 中
     （反向不校验：说明书只摘录关键键。这条防的是"文档写了 data.sql 没有的键"——
     后台按文档建键、代码读不到，配置改了不生效，原项目踩过）

依赖：pyyaml
运行：python3 document/api/verify_api.py
"""
import collections
import glob
import os
import re
import sys

try:
    import yaml
except ImportError:
    sys.exit("缺少 pyyaml，请先 pip install pyyaml")

HERE = os.path.dirname(os.path.abspath(__file__))
YAML_PATH = os.path.join(HERE, "openapi.yaml")
MD_PATH = os.path.join(HERE, "06_接口设计说明书_campus-market_v1.0.md")
SQL_DIR = os.path.abspath(os.path.join(HERE, "..", "..", "sql"))
DATA_SQL = os.path.join(SQL_DIR, "data.sql")

METHODS = ("get", "post", "put", "delete", "patch")
fails = []


def fail(msg):
    fails.append(msg)
    print("  ✗ " + msg)


def ok(msg):
    print("  ✓ " + msg)


# ---------------------------------------------------------------- 1. 解析
class StrictLoader(yaml.SafeLoader):
    pass


def _no_dup(loader, node, deep=False):
    keys = [k.value for k, _ in node.value if isinstance(k, yaml.ScalarNode)]
    dups = [k for k, c in collections.Counter(keys).items() if c > 1]
    if dups:
        raise ValueError("YAML 重复键 %s（行 %d）" % (dups, node.start_mark.line + 1))
    return yaml.SafeLoader.construct_mapping(loader, node, deep)


StrictLoader.add_constructor(yaml.resolver.BaseResolver.DEFAULT_MAPPING_TAG, _no_dup)

print("[1] openapi.yaml 解析")
try:
    doc = yaml.load(open(YAML_PATH, encoding="utf-8"), Loader=StrictLoader)
except Exception as exc:  # noqa: BLE001
    sys.exit("  ✗ 解析失败：%s" % exc)
ok("YAML 结构合法，无重复键")

# ---------------------------------------------------------------- 2. $ref
print("[2] $ref 完整性")
refs = []


def walk(node):
    if isinstance(node, dict):
        for k, v in node.items():
            if k == "$ref" and isinstance(v, str):
                refs.append(v)
            else:
                walk(v)
    elif isinstance(node, list):
        for item in node:
            walk(item)


walk(doc)


def resolvable(ref):
    if not ref.startswith("#/"):
        return True  # 外部引用不校验
    cur = doc
    for part in ref[2:].split("/"):
        if not isinstance(cur, dict) or part not in cur:
            return False
        cur = cur[part]
    return True


bad_refs = sorted({r for r in refs if not resolvable(r)})
if bad_refs:
    for r in bad_refs:
        fail("无法解析的引用 %s" % r)
else:
    ok("%d 处引用（去重 %d）全部可解析" % (len(refs), len(set(refs))))

# ---------------------------------------------------------------- 3. 规范自身
print("[3] 规范自身一致性")
paths = doc.get("paths") or {}
op_ids, used_tags, ops = [], set(), 0
for path, item in paths.items():
    if not path.startswith("/"):
        fail("路径未以 / 开头：%s" % path)
    for method, op in item.items():
        if method not in METHODS:
            continue
        ops += 1
        op_ids.append(op.get("operationId"))
        used_tags.update(op.get("tags") or [])
        if not op.get("responses"):
            fail("%s %s 缺少 responses" % (method.upper(), path))
        if not op.get("summary"):
            fail("%s %s 缺少 summary" % (method.upper(), path))

dup_ids = [k for k, c in collections.Counter(op_ids).items() if c > 1]
if dup_ids:
    fail("operationId 重复：%s" % dup_ids)
else:
    ok("%d 条路径 / %d 个操作，operationId 唯一" % (len(paths), ops))

declared = {t["name"] for t in (doc.get("tags") or [])}
undeclared = sorted(used_tags - declared)
if undeclared:
    fail("未在顶层 tags 声明：%s" % undeclared)
else:
    ok("tag 均已声明")

schemas = set((doc.get("components") or {}).get("schemas") or {})
used = {r.split("/")[-1] for r in refs if r.startswith("#/components/schemas/")}
unused = sorted(schemas - used)
if unused:
    fail("未被引用的 schema（可能是残留）：%s" % unused)
else:
    ok("schema 无死组件")

# ---------------------------------------------------------------- 4. 文档与规范对齐
print("[4] 说明书 ↔ openapi 路径对齐")
md = open(MD_PATH, encoding="utf-8").read()
yaml_set = set()
for path, item in paths.items():
    for method in item:
        if method in METHODS:
            yaml_set.add((method.upper(), re.sub(r"\{[^}]+\}", "{}", path)))

declared_pairs = {
    (m, re.sub(r"\{[^}]+\}", "{}", p))
    for m, p in re.findall(r"`(GET|POST|PUT|DELETE|PATCH) (/[A-Za-z0-9_\-/{}.]*)`", md)
}
# `PUT /orders/...` 这类是文档里的"反例说明"，不是真实接口，跳过
declared_pairs = {pair for pair in declared_pairs if "..." not in pair[1]}
missing = sorted(declared_pairs - yaml_set)
if missing:
    for m in missing:
        fail("文档提到但 openapi 缺失：%s %s" % m)
else:
    ok("文档声明的接口全部存在于 openapi（共 %d 个）" % len(declared_pairs))

# ---------------------------------------------------------------- 5. 表格与围栏
print("[5] 说明书排版")
bad_tables, cur = [], []
for idx, line in enumerate(md.split("\n")):
    if line.strip().startswith("|"):
        cur.append((idx + 1, line.count("|")))
    else:
        if len(cur) > 1:
            counts = {c for _, c in cur}
            if len(counts) > 1:
                bad_tables.append((cur[0][0], sorted(counts)))
        cur = []
if bad_tables:
    for line_no, counts in bad_tables:
        fail("表格列数不一致（起始行 %d，管道数 %s）：单元格里可能有裸 `|`" % (line_no, counts))
else:
    ok("表格列数一致")

if md.count("```") % 2:
    fail("代码围栏数为奇数，可能有未闭合的 ```")
else:
    ok("代码围栏成对（%d 个）" % md.count("```"))

# ---------------------------------------------------------------- 6. 配置键
print("[6] 配置键一致性（文档 / 规范 / 迁移脚本 ↔ data.sql）")
KEY_RE = re.compile(r"mk\.[a-z][a-z0-9.]*[a-z0-9]")


def extract_keys(text):
    """提取 mk.* 键，跳过 `mk.alert.quiet.*` 这类通配写法。"""
    found = set()
    for m in KEY_RE.finditer(text):
        if text[m.end():m.end() + 2] == ".*":
            continue
        found.add(m.group(0))
    return found


data_sql_text = open(DATA_SQL, encoding="utf-8").read()
data_keys = set(re.findall(r"^\('(mk\.[a-z0-9.]+)'", data_sql_text, re.M))

if not data_keys:
    fail("未能从 data.sql 解析出任何 mk.* 键（格式变了？请检查正则）")
else:
    yaml_text = open(YAML_PATH, encoding="utf-8").read()
    sources = {
        "说明书": extract_keys(md),
        "openapi": extract_keys(yaml_text),
    }
    for mig in glob.glob(os.path.join(SQL_DIR, "migrate", "*.sql")):
        sources["迁移脚本 " + os.path.basename(mig)] = extract_keys(open(mig, encoding="utf-8").read())

    ghost_total = 0
    for label, keys in sources.items():
        ghost = sorted(keys - data_keys)
        ghost_total += len(ghost)
        for key in ghost:
            fail("%s 引用了 data.sql 中不存在的配置键：%s" % (label, key))
    if ghost_total == 0:
        ok("data.sql 共 %d 个键；文档/规范/迁移脚本引用的键全部存在" % len(data_keys))

# ---------------------------------------------------------------- 结果
print("")
if fails:
    print("FAIL：%d 项" % len(fails))
    sys.exit(1)
print("PASS：全部校验通过")
