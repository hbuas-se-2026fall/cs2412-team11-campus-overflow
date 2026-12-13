# Sprint 3 跨成员代码评审记录

评审周期：Lab 7（第 13 周）

评审依据：docs/team/review-checklist.md v1.0

评审方式：GitHub PR Files changed 行内评论

## 1. PR #29 · chore(ci): add checkstyle, jacoco threshold and sonar gate

- 评审人：林纹宇
- 作者：鲍欣宇
- 意见数：5

| # | 清单编号 | 位置 | 意见摘要 | 作者回应 | 状态 |
|---|---|---|---|---|---|
| 1 | E1 | backend/pom.xml | 根 pom 的 jacoco check 被所有模块继承 | 已删除，改由 Sonar 门禁保证 | 已解决 |
| 2 | C6 | backend/checkstyle.xml | ConstantName 不认 log 字段 | 已加 format 允许 log | 已解决 |
| 3 | S6 | backend/sonar-project.properties | 令牌不应写进仓库文件 | 已改为本地临时使用 | 已解决 |
| 4 | R4 | deploy/docker-compose.yml | sonarqube 服务缺卷说明注释 | 已补注释 | 已解决 |
| 5 | E4 | .github/workflows/ci.yml | 扫描步骤顺序不合理 | 已调整顺序 | 已解决 |

## 2. PR #25 · test(qa): raise domain aggregate coverage

- 评审人：向宇航
- 作者：曹文
- 意见数：5（涉及 8 个文件，+828 行）

| # | 清单编号 | 位置 | 意见摘要 | 作者回应 | 状态 |
|---|---|---|---|---|---|
| 1 | T2 | co-qa-domain/.../QuestionEdgeCaseTest.java | 用 `Instant.now()` 造数据，断言受时钟影响 | 改为固定 `Instant.parse("2026-09-01T00:00:00Z")` | 已解决 |
| 2 | T5 | co-qa-domain/.../VoteAndCommentEdgeCaseTest.java | 只测了"给自己投票被拒"，撤销投票（value=0）分支无测试 | 补一例撤销后票值归零的用例 | 已解决 |
| 3 | R5 | co-qa-application/.../QaTestFixtures.java | 保留了注释掉的旧构造方法 | 已删除注释代码块 | 已解决 |
| 4 | T3 | co-qa-application/.../QuestionQueryServiceTest.java | 只断言"不抛异常"，没有断言返回 DTO 字段 | 改为 `assertThat(...).extracting(...)` 断言字段 | 已解决 |
| 5 | C1 | co-qa-domain/.../AnswerEdgeCaseTest.java | 未覆盖正文超长（超过上限）边界 | 补一条越界抛异常的断言 | 已解决 |

## 3. PR #26 · docs(team): add code review checklist v1.0

- 评审人：杨杰
- 作者：向宇航
- 意见数：5（单文件 +61 行）

| # | 清单编号 | 位置 | 意见摘要 | 作者回应 | 状态 |
|---|---|---|---|---|---|
| 1 | R1 | docs/team/review-checklist.md 全篇 | 编号前缀 C/R/T/S/P/E 的含义没有说明 | 在第 1 节前加"编号说明"一句 | 已解决 |
| 2 | C1 | 第 1 节 C1 与第 3 节 T5 | 两条语义重叠，评审人不知道引用哪条 | C1 只判代码边界，T5 只判是否补了测试，正文写明区别 | 已解决 |
| 3 | E4 | 开头"适用范围" | 未说明是否覆盖 docs 与 deploy，实际评审已涉及 | 改为"后端 Java、前端 TypeScript、部署与文档" | 已解决 |
| 4 | R4 | 第 2 节 R4 | "注释解释为什么"在 Java 与 TS 上标准不同，无正反例 | 补一句本仓库示例约定 | 已解决 |
| 5 | E5 | 末尾"评审记录要求" | 混在勾选项后面，容易被当成要勾的条目 | 独立为一级小节并标注不参与勾选 | 已解决 |

## 4. PR #28 · style(backend): wrap lines over 120 chars for checkstyle

- 评审人：鲍欣宇
- 作者：曹文
- 意见数：5（涉及 12 个文件，+27/-14 行）

| # | 清单编号 | 位置 | 意见摘要 | 作者回应 | 状态 |
|---|---|---|---|---|---|
| 1 | R2 | co-qa-infrastructure/.../JdbcQaReadModel.java | 长 SQL 用逐行 `+` 拼接后可读性更差 | 改为 Java 文本块 `"""` 承载 SQL | 已解决 |
| 2 | E4 | 全 PR | 一次改 12 个文件、跨 4 个上下文，评审无法聚焦 | 本次保持格式化单一目的，后续按上下文拆 PR | 已解决 |
| 3 | R1 | co-identity-infrastructure/.../RedisLoginThrottle.java | 换行后实参名与形参错位，容易看错顺序 | 每个实参单独一行，并提取局部变量 | 已解决 |
| 4 | T2 | co-identity-domain/.../User.java | 换行时把时间字段一并移动，需确认无语义改动 | 确认为纯格式化，diff 中仅换行 | 已解决 |
| 5 | E1 | PR 描述 | 只写了"Checkstyle 通过"，未附 `mvn -B verify` 结果 | 补充 `mvn -B verify` 的 BUILD SUCCESS 输出 | 已解决 |

## 5. PR #27 · test(qa): add question api contract test

- 评审人：曹文
- 作者：杨杰
- 意见数：5（单文件 +60 行）

| # | 清单编号 | 位置 | 意见摘要 | 作者回应 | 状态 |
|---|---|---|---|---|---|
| 1 | C1 | co-qa-interfaces/.../QuestionApiContractTest.java | 只覆盖 200，缺 401（未登录）与 400（标题为空） | 各补一条失败路径用例 | 已解决 |
| 2 | T3 | 同上，`jsonPath("$.id").isNumber()` | 未与请求体字段比对，字段串位发现不了 | 改为取回 id 后再查详情断言标题一致 | 已解决 |
| 3 | S6 | 同上，错误路径断言 | 只断言状态码，未校验错误体 code/message | 增加错误体结构断言 | 已解决 |
| 4 | R3 | 同上，`"application/json"` 出现 3 次 | 应提取为常量 | 提取为 `private static final String JSON` | 已解决 |
| 5 | E3 | PR 描述 | 提交信息合规，但 PR 描述未写"验证命令 + 预期输出" | 按 Sprint 3 改进项 3 补上 | 已解决 |

## 小结

- 评审总数：5 个 PR，25 条意见
- 已解决：25 条；保留意见：0 条
- 评审人分布：林纹宇 5 条、向宇航 5 条、杨杰 5 条、鲍欣宇 5 条、曹文 5 条
- 意见类型分布：正确性 C 类 4 条、可读性 R 类 7 条、可测性 T 类 5 条、安全 S 类 2 条、工程规范 E 类 7 条
