\# Sprint 3 跨成员代码评审记录



评审周期：Lab 7（第 13 周）

评审依据：docs/team/review-checklist.md v1.0

评审方式：GitHub PR Files changed 行内评论



\## 1. PR #29 · chore(ci): add checkstyle, jacoco threshold and sonar gate



\- 评审人：林纹宇

\- 作者：鲍欣宇

\- 意见数：5



| # | 清单编号 | 位置 | 意见摘要 | 作者回应 | 状态 |

|---|---|---|---|---|---|

| 1 | E1 | backend/pom.xml | 根 pom 的 jacoco check 被所有模块继承 | 已删除，改由 Sonar 门禁保证 | 已解决 |

| 2 | C6 | backend/checkstyle.xml | ConstantName 不认 log 字段 | 已加 format 允许 log | 已解决 |

| 3 | S6 | backend/sonar-project.properties | 令牌不应写进仓库文件 | 已改为本地临时使用 | 已解决 |

| 4 | R4 | deploy/docker-compose.yml | sonarqube 服务缺卷说明注释 | 已补注释 | 已解决 |

| 5 | E4 | .github/workflows/ci.yml | 扫描步骤顺序不合理 | 已调整顺序 | 已解决 |



\## 2. PR #25 · test(qa): raise domain aggregate coverage



\- 评审人：向宇航

\- 作者：曹文

\- 意见数：5



（按上表结构填实际评论）



\## 3. PR #26 · docs(team): add code review checklist v1.0



\- 评审人：杨杰

\- 作者：向宇航

\- 意见数：5



（按上表结构填实际评论）



\## 4. PR #28 · style(backend): wrap lines over 120 chars for checkstyle



\- 评审人：鲍欣宇

\- 作者：曹文

\- 意见数：5



（按上表结构填实际评论）



\## 5. PR #27 · test(qa): add question api contract test



\- 评审人：曹文

\- 作者：杨杰

\- 意见数：5



（按上表结构填实际评论）



\## 小结



\- 评审总数：5 个 PR，25 条意见

\- 已解决：\_\_ 条；保留意见：\_\_ 条

