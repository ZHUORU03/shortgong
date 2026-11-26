# ADR-008 数据库变更采用 Flyway，不再手工执行 SQL

- 状态：已采纳（2026-10-25）
- 决策人：用户（选定「引入 Flyway」）
- 影响范围：`server/cm-app`（依赖 + 配置）、`sql/`（脚本组织方式）、部署流程

## 背景

上一代项目（magic-senior）出现过的真实事故：`Document/sql/` 里提交了迁移脚本，代码也发版了，
但**生产库从未执行**。表现不是报错，而是「后台改了配置不生效」「订单卡在某个状态不动」，
最严重的一次漏扫导致订单卡单 29 天。

根因不是谁忘了执行，而是**没有任何机制能发现「没执行」**：脚本在仓库里、代码假设字段存在，
两边谁都不校验。手工核对清单靠人，人在发版高峰期必然漏。

## 决策

引入 **Flyway**，版本表 `mk_schema_history`，迁移文件放在
`server/cm-app/src/main/resources/db/migration/`。

关键约定：

| 项 | 约定 |
| --- | --- |
| 基线 | `V1__baseline.sql` = `sql/schema.sql` + `sql/data.sql` 的**生成物**（脚本 `sql/gen_flyway_baseline.py`） |
| 生产已有库 | `baseline-on-migrate=true` + `baseline-version=1` → 只写一条 baseline 记录，跳过 V1，从 V2 开始增量 |
| 空库（本地/新环境） | 真实执行 V1，一次建出 23 表 + 初始数据，保证空库与生产结构一致 |
| 后续变更 | 新增 `V2__xxx.sql`、`V3__xxx.sql`，**禁止修改已执行过的文件**（checksum 会失败） |
| 生产 clean | `clean-disabled=true`，任何情况不允许清库 |
| 校验 | `validate-on-migrate=true`，本地启动发现漂移立即失败 |

## 为什么 V1 用「生成」而不是手写

`schema.sql` 是给人读的唯一真相，Flyway 的 V1 是给机器校验的快照。两份手工维护必然漂移，
一旦漂移，checksum 校验就形同虚设（因为校验的是错误的那份）。所以：

```
sql/schema.sql + sql/data.sql  --(gen_flyway_baseline.py)-->  V1__baseline.sql
```

脚本带 `--check` 模式，可在 CI / 发版前验证两者一致。

## 代价

1. **启动多一次数据库查询**：Flyway 启动时查 `mk_schema_history`，约 10~20 ms，可忽略。
2. **`sql/migrate/` 里的历史脚本要重新组织**：v1.1 的三列变更已并入 `schema.sql`，
   因此 V1 已包含它；**生产环境已经有这三列**，baseline 跳过 V1 后不会重复执行，
   不会报 `Duplicate column`。
3. **不能再"改一下生产库顺手记一笔"**：所有变更必须落成迁移文件，否则下次启动 validate 失败。
   这是刻意的不便——它换来的正是"改动可追溯"。

## 与既有脚本的关系

| 文件 | 定位 | 还会用吗 |
| --- | --- | --- |
| `sql/schema.sql` | 表结构唯一真相（人读） | 会，改结构改这里 |
| `sql/data.sql` | 初始数据（人读，幂等） | 会 |
| `sql/gen_flyway_baseline.py` | 生成 V1 | 会 |
| `V1__baseline.sql` | 生成物，勿手改 | 不直接编辑 |
| `sql/migrate/*.sql` | v1.1 历史增量，已并入 schema.sql | 仅作历史记录，不再执行 |

## 上线顺序（写入部署清单）

1. 备份数据库
2. 打镜像 / 传 jar
3. 启动新版本 → Flyway 自动执行未应用的 V2+
4. 校验：`SELECT version, description, success FROM mk_schema_history ORDER BY installed_rank`
5. `curl /api/health` 确认 `db.ok=true`

> 因为 Flyway 在**应用启动时**执行，所以「先跑脚本再发代码」这条老规矩不再需要；
> 但也意味着**启动失败会挡住发版**——这正是我们想要的：宁可发版失败，也不要带着旧结构跑新代码。
