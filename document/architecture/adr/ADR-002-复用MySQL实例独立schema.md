# ADR-002：复用既有 MySQL 实例，独立 schema 隔离

## Status
Accepted（2026-10-25）

## Context

服务器上已有 `mysql:8.0.27` 容器（buffer_pool 128 MB，`max_connections=151`），承载 `magic_senior`(1.9 MB) 与 `campus_trade`(1.1 MB) 两个库。两者体量都极小，本机仍是测试规模。

选项：
1. 新建一个 MySQL 容器（独立 8.0 实例）
2. 复用现有实例，新建 `campus_market` schema
3. 复用现有实例并与 `campus_trade` 共用 schema

## Decision

**选 2**：复用容器，新建独立 schema `campus_market` + 独立账号 `mk`，只授予该 schema 权限。连接池上限 10。

不选 1 的理由：新容器常驻至少 350–450 MB，是当前**剩余内存的 20%+**，而收益只有"故障隔离"这一项。
不选 3 的理由：表名前缀区分（`ct_` vs `ms_`）看似省事，但备份、清库、权限、误删的爆炸半径全都变成"两个项目一起挂"。

## Consequences

**变容易的**：内存零增量；运维只需管一个 MySQL；备份脚本可统一。
**变难的**：
- **故障域共享**：一个慢查询或连接泄漏会拖垮另外两个项目。缓解：`mk` 账号限连接数、慢 SQL 阈值 1 s 告警、禁止在事务内做外部 HTTP 调用（微信接口一律事务外）。
- **版本升级耦合**：升级 MySQL 要三个项目一起验证。缓解：v1.0 不升级。
- **备份粒度**：单库 dump 需显式指定 schema，不能 `--all-databases` 图省事。

## 强制约束

- 只用 `mk` 账号，代码里不出现 root。
- 表名统一前缀 `ms_`（与其他项目的 `ct_` 区分，防止误操作时看错）。
- 禁止跨 schema JOIN，即使物理上允许。
- `max_connections` 保持 151，三应用池上限合计 ≤ 40（留余量给运维连接）。

---

## Amendment（2026-10-25 · 服务器独占改造）

**背景变化**：用户决定服务器只部署本项目，`magic-senior` 与 `campus_trade` 已连程序带数据清除。

**决策更新**：原决策"复用既有实例"升级为**"接管既有实例"**——MySQL 容器更名为 `mk-mysql`，数据目录从 `/opt/magicsenior/data/mysql` 迁至 `/opt/campus-market/data/mysql`，由本项目 `docker-compose.yml` 统一管理。

**影响的变化**：
- ✅ "故障域共享"这一代价**消失**（机器上已无第二个应用）。
- ✅ 可以放心收紧安全：`3306` 已从 `0.0.0.0` 改为 `127.0.0.1`。
- ⚠️ "独立 schema + 专用账号"仍保留。理由不再是"与别人隔离"，而是**应用不用 root**、且未来接第 2 个应用（如管理端独立服务）时零改造。
- ⚠️ 迁移风险已通过"先 `stop` → `mv` → 再 `rm` 容器"的顺序规避（bind mount 不是 volume，直接删目录等于删库）。
