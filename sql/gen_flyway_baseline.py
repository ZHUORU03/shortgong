#!/usr/bin/env python3
"""从 sql/schema.sql + sql/data.sql 生成 Flyway 的 V1__baseline.sql。

为什么要生成而不是手写两份：
  schema.sql 是「人读的唯一真相」，Flyway 的 V1 是「机器校验的快照」。
  两份手工维护必然漂移——漂移后 Flyway 的 checksum 校验就形同虚设。
  所以 V1 由本脚本生成，**不要手改 V1**，改 schema 就重新跑一次。

用法：
    python3 sql/gen_flyway_baseline.py          # 生成并写入
    python3 sql/gen_flyway_baseline.py --check  # 只校验是否与当前 schema 一致（CI 用）
"""
from __future__ import annotations

import hashlib
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent
SCHEMA = ROOT / "schema.sql"
DATA = ROOT / "data.sql"
TARGET = ROOT.parent / "server" / "cm-app" / "src" / "main" / "resources" / "db" / "migration" / "V1__baseline.sql"

HEADER = """-- =====================================================================
-- Flyway V1：基线建表 + 初始数据
--
-- ⚠️ 本文件由 sql/gen_flyway_baseline.py 生成，**不要手改**。
--    改表结构请改 sql/schema.sql（或新增 sql/migrate/V2__xxx.sql），
--    然后重新运行生成脚本。
--
-- 执行策略：
--   · 空库（本地/新环境）：Flyway 执行本文件，建 23 表 + 初始数据
--   · 已有库（生产，23 表已存在）：baseline-on-migrate + baseline-version=1
--     → 只写一条 baseline 记录，跳过本文件，之后从 V2 开始增量
--
-- 源文件校验和（sha256，前 16 位）：
--   schema.sql %s
--   data.sql   %s
-- =====================================================================

"""


def sha(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()[:16]


def render() -> str:
    schema = SCHEMA.read_text(encoding="utf-8")
    data = DATA.read_text(encoding="utf-8")
    return HEADER % (sha(schema), sha(data)) + schema.rstrip() + "\n\n" + data.rstrip() + "\n"


def main() -> int:
    content = render()
    check_only = "--check" in sys.argv

    if check_only:
        if not TARGET.exists():
            print(f"[FAIL] 目标不存在：{TARGET}")
            return 1
        if TARGET.read_text(encoding="utf-8") != content:
            print("[FAIL] V1__baseline.sql 与 sql/schema.sql + sql/data.sql 不一致，请重新生成")
            return 1
        print("[OK] V1 baseline 与 schema 源文件一致")
        return 0

    TARGET.parent.mkdir(parents=True, exist_ok=True)
    TARGET.write_text(content, encoding="utf-8")
    print(f"[OK] 已生成 {TARGET.relative_to(ROOT.parent)}（{len(content.splitlines())} 行）")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
