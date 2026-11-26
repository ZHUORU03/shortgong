# ADR-007：运行时定为 JDK 17 + Spring Boot 3.5.16，不升 4.x

## Status

Accepted（2026-10-25，取代初版"Java 8 + Spring Boot 2.7.18"）

## Context

初版架构按用户最初要求写成 **Java 8 + Spring Boot 2.7.18**。2026-10-25 用户改口："那就改成 JDK 17"。这一个版本号的变更牵动整条依赖链，必须重新核实事实，不能只改 pom。

**2026-10-25 实测/查证到的事实**：

| 项 | 事实 |
| --- | --- |
| 服务器 JDK | 仅 `OpenJDK 17.0.20.1`，**没有 JDK 8**（`/usr/lib/jvm/` 下只有 java-17-openjdk） |
| 本机 JDK | `17.0.19`（Homebrew，默认）+ `1.8.0_451`（Oracle，副装） |
| Spring Boot 支持窗口 | 2.7 OSS 已于 **2023-06-30** 结束；3.5 于 **2026-06-30** 结束；**4.1 是当前活跃版**（2026-06-30 发布，OSS 至 2027-07-31），最新 4.1.1 |
| `mybatis-spring-boot-starter` | Maven Central 最新发布版 **3.0.4**（2024-11-27）。官方 README：`3.0.x` 支持 **Spring Boot 3.2–3.5**；支持 4.x 的 4.0/4.1 代码**只在 master 分支，未发布** |
| `druid-spring-boot-4-starter` | Maven Central **查无此 artifact**（`numFound=0`），SB4 适配版尚未发布 |
| `springdoc-openapi` | 3.1.1 已适配 SB 4.1；2.x 对应 SB 3.x |

**核心矛盾**：Java 17 想配最新框架就得用 SB 4.x，但 SB 4.x 上 MyBatis 没有可用的发布版 starter。硬上的代价是手写 `SqlSessionFactory` 装配（抛弃 `mybatis-spring-boot-starter` 全部自动配置），等于把一个成熟依赖变成自研代码，在只有 2 vCPU / 3.5 GB 的生产机上不值得。

## Decision

**Java 17（LTS）+ Spring Boot 3.5.16 + mybatis-spring-boot-starter 3.0.4 + HikariCP。**

- 编译：`<maven.compiler.release>17</maven.compiler.release>`（**不用** `source/target`，`release` 才会真正按 17 的 API 面校验，避免误用运行时不存在的方法）
- 运行镜像：`eclipse-temurin:17-jre-jammy`（不用 alpine：musl + 字体/时区/中文 locale 的坑不值那 100 MB）
- 数据源：**HikariCP**（Spring Boot 默认），不引 Druid —— 少一个依赖、少一份 GC 压力，慢 SQL 用 MySQL `slow_query_log` + MyBatis 拦截器覆盖
- 接口文档：`springdoc-openapi-starter-webmvc-ui` 2.x，**只在 `dev` profile 开**，生产关闭（`/v3/api-docs` 不该对外）

## 备选分析

| 方案 | 可行性 | 优点 | 缺点 |
| --- | --- | --- | --- |
| **JDK 17 + SB 3.5.16** | ✅ 选它 | 依赖链完整（MyBatis / springdoc / 微信 SDK 全部 GA 版本）；jakarta 命名空间已就位，将来升 SB4 只改版本号；服务器 JDK 直接可用 | SB 3.5 的 **OSS 支持已于 2026-06-30 结束**，后续无安全补丁；内存比 JDK 8 高约 100 MB |
| JDK 17 + SB 4.1.1 | ❌ 否 | 当前活跃版，支持到 2027-07 | **MyBatis 无发布版 starter**；`druid-spring-boot-4-starter` 不存在；`spring-boot-starter-web` 已弃用改 `-webmvc`，生态整体还在迁移中 |
| JDK 8 + SB 2.7.18 | ❌ 否 | 零迁移成本，与原 magic-senior 经验一致 | OSS EOL 3 年，Spring Framework 5.3 也已 EOL（2024-08），框架层已知漏洞只能靠商业订阅修；服务器还得额外装 JDK 8 |
| JDK 21 + SB 3.5 | 可选 | 虚拟线程 GA，GC 更强 | 本项目并发只有 40 QPS，虚拟线程无收益；JDK 21 内存基线再高 50 MB；多一个版本要对齐 |

## Consequences

**变容易的**：
- 文本块写多行 SQL 断言、`record` 写 DTO/VO、`sealed interface` 表达支付/订单结果的有限分支、`instanceof` 模式匹配处理回调分支 → 少写大量样板
- G1 在 17 上比 8 成熟（JDK 8 的 G1 还是"能用但不推荐"的阶段），512 M 堆的停顿更可控
- `jakarta.*` 一次性到位：未来升 SB 4.x 只需要动 `<version>` 与少量配置键，不用再改 import
- 服务器零额外安装，`java -version` 已是 17

**变难的 / 要注意的**：
- **`switch` 模式匹配在 JDK 17 仍是预览特性**（JDK 21 才转正，JEP 441）。`case Ok ok ->` 这种写法编译直接报"是预览功能，默认情况下禁用"。**不要靠 `--enable-preview` 绕过**：开了之后 class 文件带预览标记，运行时必须带同样参数，docker 里 `ENTRYPOINT` 漏一个参数就是 `UnsupportedClassVersionError`，而这错误要到部署才暴露。JDK 17 下用 `instanceof` 模式匹配 + 三元/if 替代（已实测通过）
- 同理，`record patterns`、虚拟线程、字符串模板在 17 都还是预览/不存在 —— 不要照抄网上 JDK 21 的示例代码
- **Metaspace 从 192 M 提到 256 M**：SB 3.5 + jakarta + 反射元数据比 SB 2.7 多，192 M 会 `OutOfMemoryError: Metaspace`。JVM 单进程预算从 768 M 调到 **880 MB**
- **不能用 `javax.servlet.*`、`javax.validation.*`**：写码时 IDE 自动补全最容易踩，全部是 `jakarta.*`
- **SB 3.5 无安全补丁**：接受，但要在 §17 挂一条"框架升级跟踪"，且**不引入任何非必要第三方依赖**（依赖越少，无补丁期的暴露面越小）
- `springdoc` 2.x 的注解包仍是 `io.swagger.v3.oas.annotations`，与旧版一致，不用改

## 实测验证（2026-10-25，本机 JDK 17.0.19 / Maven 3.9.9）

**不是推断，是跑过的**。用一个最小工程（`spring-boot-starter-web` + `-validation` + `-data-redis` + `-actuator` + `mybatis-spring-boot-starter:3.0.4` + `mysql-connector-j` + `springdoc:2.8.6` + lombok）验证：

| 验证项 | 结果 |
| --- | --- |
| `mvn package` 依赖解析 + 编译 | ✅ 通过，产出 45 MB 可执行 jar，**无版本冲突告警** |
| `mvn package` 用 `release=17` | ✅ 通过（首次失败是因为代码用了预览特性，见下条） |
| records / sealed interface / 文本块 / `instanceof` 模式匹配 | ✅ 编译 + 运行都正常 |
| **`switch` 模式匹配** | ❌ **编译失败**："patterns in switch statements 是预览功能，默认情况下禁用" |
| 启动耗时 | **1.97 s**（空应用，无 DB/Redis 连接） |
| Tomcat 版本 | 10.1.55（jakarta 命名空间） |
| `jakarta.validation` | ✅ 生效，`name` 为空与金额格式错均返回 400 |
| 内存（`-Xms512m -Xmx512m`，NMT committed） | **743 MB**；其中堆 512 M、Thread 49 M、GC 70 M、Code 15 M；堆实际 used 仅 **163 MB**，Metaspace used **49 MB** |
| `/actuator/health` | ⚠️ **DOWN**（DB/Redis 不通时） |
| `/actuator/health/liveness` | ✅ UP |

**两条由此产生的硬要求**：

1. **docker healthcheck 必须用 `/actuator/health/liveness`，绝对不能用 `/actuator/health`**。后者把 DataSource、Redis 都算进健康度：上线后 Redis 重启 3 秒，容器就被判 unhealthy 并重启，形成"Redis 抖一下 → 应用连环重启"的雪崩。liveness 只看进程自身。
2. **JVM 参数用 `-Xms256m -Xmx512m`，不要 `-Xms512m`**。实测堆里只用了 163 MB，固定提交 512 M 纯属占用内存不干活；`-Xms256m` 让 G1 按需伸缩，空闲时能把内存还给 OS（对 3.5 GB 的机器，这 256 MB 是 MySQL 的 buffer_pool 空间）。

**验证工程快照**：`document/architecture/reference/pom-verified-jdk17.xml`（可直接作为 `cm-parent` 的 parent 依赖基线）+ `VerifyApplication.java.sample`（含 records/sealed/文本块/`instanceof` 模式匹配/jakarta 校验的写法样例）。阶段 6 建骨架时照抄 pom，不要重新摸索版本号。

## 触发升级到 Spring Boot 4.x 的条件

1. `mybatis-spring-boot-starter` 发布 **4.x 正式版**（非 SNAPSHOT/master）并声明支持 SB 4.1+，且
2. `druid-spring-boot-4-starter` 或确认已彻底不用 Druid，且
3. 本地跑通全量单测 + 存量的微信支付 SDK 无 `javax` 残留。

三条同时满足才动。升级动作预计：改 parent 版本 → 依赖坐标 `spring-boot-starter-web` → `-webmvc` → 跑测试。因为 jakarta 已经就位，**不需要动业务代码**。
