# Changelog

**English** | [简体中文](CHANGELOG.zh-CN.md)

This file records all notable changes to FastDDD, following the [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) format;
versioning follows [Semantic Versioning](https://semver.org/).

For the full version baselines and compatibility lines see [docs/COMPATIBILITY_MATRIX.md](docs/COMPATIBILITY_MATRIX.md);
for business-system upgrade steps, follow the upgrade guide of the Framework Community version in use.

---

## [Unreleased]

## [1.0.9] - unreleased

Release candidate, pairing Framework 1.1.4 (on Maven Central). This entry moves to the release
date once 1.0.9 is published to Maven Central, together with the release chain and the
certification evidence.

### Upgrade notes

- **Controller paths of contexts changed.** A context whose name ends in `s` used to get a second `s`
  (the controller of `after_sales` was `/api/afterSaless`); it is `/api/afterSales` now. Names that do
  not end in `s` are unchanged (`order_item` is still `/api/orderItems`). After a project is
  generated again, paths of this kind that are hard-coded in front ends or gateways have to follow.
- **Three inputs fail the build now.** They used to generate and compile, and went wrong at startup or
  in use: `init.idStrategy` accepts `AUTO`, `ASSIGN_ID`, `INPUT` and `NONE` only; the startup class must
  not have the same name as any class a context generates; two names in `init.contexts` that differ
  only in case count as duplicates.
- **H2 projects run one more script at startup.** In a project generated with `-Dinit.databaseType=h2`,
  the development profile runs `init-data.sql` besides `schema.sql` (the `sys_*` tables used for
  sign-in and permissions, and the sample seed rows). When the name or the location of that script is
  changed, `spring.sql.init.schema-locations` in `application.yml` has to be changed with it.
- **`generate-doc` and `generate-code` read the tables of the database named in the JDBC URL only.**
  Tables of other databases on the same server no longer show up in a document; system tables are
  recognised by the database and schema they live in, no longer by a name prefix (business tables
  such as `sys_user` are documented and generated now).
- **A SQL Server JDBC URL has to name the database** and to carry `encrypt=false` or
  `trustServerCertificate=true`. Without `databaseName` the connection lands in the system database
  `master`, which has no business tables.

### Fixed

- The `init-data.sql` that `init-project` generates could only run on MySQL. `sys_user_role`, `sys_role_permission`
  and `sys_audit_log` declared their indexes with MySQL's inline syntax (`INDEX idx_user_id (user_id)`), so creating
  the tables failed on PostgreSQL and H2 (`type "idx_user_id" does not exist`, `Unknown data type: "IDX_USER_ID"`)
  and the README's "create the business tables" step did not work on either database; H2 also rejects `TINYINT(1)`.
  The script is now written per database: unchanged for MySQL; on PostgreSQL and H2 the indexes are created after the
  tables and their names include the table name (index names are unique per schema on both).
- The roles, permissions and menus in `init-data.sql` could be inserted only once: deduplication relied on
  `ON DUPLICATE KEY`, which only MySQL has. On PostgreSQL and H2 an existing row is now left alone, so the script
  can be run again.
- `sys_audit_log.method` in `init-data.sql` was 10 characters wide, too short for the method names the framework
  writes (such as `AuthController.login`). Measured on H2: the audit insert failed and the entry fell back to the
  log. The column is now 200 characters, as in the DDL the framework uses when it creates the table itself.
- A project generated with `-Dinit.databaseType=h2` created only the sample business tables at startup. No script
  ever created the `sys_*` tables used for sign-in and permissions: `init-data.sql` is not one of the file names
  Spring Boot runs by default. `application.yml` now has Spring Boot run `init-data.sql` at startup, and the
  generated README says so.
- Two names in `init.contexts` that differ only in case (`OrderItem`, `Orderitem`) now fail the build. They used to
  pass the duplicate check, and the two packages then differed only in case as well (`orderItem`, `orderitem`); on
  a case-insensitive file system (Windows, macOS) they ended up in one directory, the one generated later
  overwriting the earlier one.
- The generated README called `AUTO` the default id strategy; the default is `ASSIGN_ID`. The table no longer
  marks it as the default.
- The type mapping of `generate-code` was incomplete. On SQL Server, `nvarchar`, `nchar`, `nvarchar(max)`, `ntext` and
  `xml` columns became `Object` fields, and so did `datetimeoffset`, which carries a time zone (measured on SQL Server
  2019). The first five are `String` now and `datetimeoffset` is `OffsetDateTime`. The table gained the JDBC type
  codes for national character and zoned date-time types and the two codes the SQL Server driver reports on its own
  (`datetimeoffset` is not reported as `TIMESTAMP_WITH_TIMEZONE`). `sql_variant` columns are still `Object`.
- The ANEMIC entity template imported `java.time.LocalDateTime` only: with a `date` or `time` column the generated
  `LocalDate` / `LocalTime` field had no import and the code did not compile. Every java.time type in use is imported now.
- `generate-doc` failed on every SQL Server connection with
  `FastDoc文档生成失败: 提取数据库文档元数据失败: The result set is closed.`. The table list was read
  table by table while each table was extracted, and extracting a table reads the table list again; the SQL
  Server driver reuses that statement, so the outer table list was closed. The table list is now read
  completely before the tables are extracted one by one.
- `generate-code` generated code for system tables on SQL Server. Every user database keeps system tables in
  its `sys` schema (`trace_xe_action_map`, `trace_xe_event_map`); without `codegen.tables` each of them got
  a set of `TraceXeActionMap…` files, and the message about a missing table counted them in
  "N tables in this database". `generate-doc` and `generate-code` now recognise system tables by the same
  rule: tables in the `sys` schema are system tables; a table named in `-Dcodegen.tables=` is still generated.
- When a SQL Server URL names no `databaseName`, the connection lands in the system database `master`.
  Tables in `master`, `model`, `msdb` and `tempdb` are now treated as system tables. When both goals find no
  business table and the URL names no `databaseName`, the WARNING says to add `databaseName=<database>`.
  A database called `master` on another database product is not affected.
- `init-project` fails the build before generating anything when the startup class would have the same name as a
  class that a context generates. With `-Dinit.artifactId=return-request-service -Dinit.contexts=return_request`
  such a project built fine and failed at startup with `ConflictingBeanDefinitionException`: the startup class and
  the context's `ReturnRequestService` became two beans with one name. The check covers every class a context
  generates, the value types included (a project whose startup class only shares its name with the aggregate root
  does start). The naming rules are unchanged; the message names the artifactId, the context and the class, and
  says to change the artifactId or the context name.
- `init.idStrategy` is validated: `AUTO`, `ASSIGN_ID`, `INPUT` and `NONE` are accepted (case-insensitive), any
  other value fails the build with the accepted values listed. Any value used to be written into the generated
  `application.yml` as it was (`SEQUENCE` became `id-type: sequence`).
- The POM of a project generated with `-Dinit.language=en` has an English description
  (`FastDDD Application - Rich Model`); it mixed Chinese and English before
  (`FastDDD Application - 充血模型 Model`). The Chinese description is unchanged.
- The POM template of `init-project` no longer carries a `rocketmq.version` property for the event module. The
  branch never took effect (the variable it tested is not visible where the POM is rendered), and it was wrong
  anyway: `5.1.4` is the version of the RocketMQ client, while `fastddd-bom` uses the same property name for
  `rocketmq-spring-boot-starter` (2.2.3). The same lines are removed from the `fastddd-project-archetype` POM,
  where the branch did take effect: a project generated from the archetype with `enableEvent=true` had a
  `rocketmq.version` property that took part in no managed version.
- `generate-doc` documents the tables of the database named in the JDBC URL only. Tables were read without
  naming the database, so on a MySQL server the tables of every other database ended up in this database's
  documentation, and two tables with the same name had their columns mixed.
- `generate-doc` treated every table whose name starts with `sys`, `system`, `user_`, `all_`, `dba_`, `mysql`
  or `pg_` as a system table and left it out (for example `sys_user`) while the build still succeeded. This
  was a known issue of 1.0.8; a system table is now recognised by the database and schema it lives in, not
  by its name.
- `fastdoc.includeSystemTables` and `fastdoc.tablePattern` were declared but never read (also a known issue
  of 1.0.8); both take effect now. `generate-doc` prints one WARNING when there is no table to document.
- `generate-code` read tables without naming the database as well: when a requested table was missing, the
  table count in the message ("N tables in this database") included the tables of every other database on
  the server, and without `codegen.tables` it generated code for those tables too. It now handles the
  tables of the database named in the URL only.
- `init-project` generated a project without business tables: `init-data.sql` only held the RBAC `sys_*` tables,
  the README's quick start had no step for creating tables, and a project generated with `-Dinit.databaseType=h2`
  answered 500 on its business endpoints right after startup (`Table "T_PRODUCT" not found`). `init-data.sql`
  now creates one sample business table per context, an H2 project also gets a `schema.sql` that runs on startup,
  and the README has a step for creating the business tables.

### Changed

- `init-project`: a context whose name ends with `s` gets a controller path without a second `s`. `after_sales`
  maps to `/api/afterSales` (it was `/api/afterSaless`); the Swagger tag and the "List all" summary follow the same
  rule. Nothing changes for other names (`order_item` is still `/api/orderItems`). Clients of a project generated
  from a context name ending in `s` have to call the new path.
- `generate-doc` documents the database named in the JDBC URL only. To document every database of a
  server, run it once per database. When the URL names no database, every table the connection can see
  is still documented, except those kept in system databases and system schemas.
- The fastdoc web starter (`fastddd-fastdoc-spring-boot-starter`) reads tables the same way as
  `generate-doc`, so the documentation served by its endpoints changes with it: the tables of the
  connected database only, and business tables with a name such as `sys_user` appear.
- `fastdoc.tablePattern` takes JDBC wildcards (`%` any number of characters, `_` one character), several
  patterns separated by commas, for example `t_order%,sys_user`.
- A project generated by `init-project` for H2 has a `schema.sql` now, which creates the sample business tables on
  startup; `init-data.sql` creates the business tables too (with `IF NOT EXISTS`). The sample tables only have
  `id`, `name`, `status` and a few audit columns so that the generated project runs; replace them with your own.

### Security

- The SQL Server driver bundled with the plugins, `mssql-jdbc`, is upgraded from 12.10.2.jre11 to 13.6.3.jre11,
  which fixes CVE-2026-70003 (CVSS 8.7). The version used to be managed by Spring Boot's BOM; the root POM
  manages it explicitly now.
- Projects generated by `init-project` (and by the `fastddd-project-archetype` archetype) pin Jackson 2.21.5 and Log4j2 2.25.5
  through Boot's `jackson-bom.version` and `log4j2.version` properties, the versions managed by `fastddd-bom`. The comment in
  the generated POM said these libraries came in through the imported `fastddd-bom` and needed no property, but the generated
  POM inherits from `spring-boot-starter-parent` and imports no BOM, so such projects resolved Boot 3.5.16's Jackson 2.21.4
  and Log4j2 2.24.3, which carry known high-severity vulnerabilities. Netty is not pinned: no dependency of a generated
  project brings it in.

### Known issues

- On SQL Server, table and column comments cannot be read: they are empty in `generate-doc` documents and in
  the `@Schema(description = …)` of generated code. The way types are shown in documents is unchanged
  (`nvarchar(2147483647)`, `timestamp(8)`).
- `generate-code`: a SQL Server `sql_variant` column becomes an `Object` field. Spatial types (`GEOMETRY`,
  `GEOGRAPHY`) and Oracle were not tested.
- The framework's statement that creates `sys_audit_log` automatically is MySQL dialect and fails on H2
  (a DEBUG line `sys_audit_log 表已存在或自动创建失败`). The `init-data.sql` written by `init-project`
  creates the table, so nothing is lost.

## [1.0.8] - 2026-12-10

Published to Maven Central on 2026-12-10 (git anchor tag `v1.0.8`), pairing Framework 1.1.4.
Release chain: GitHub Actions Central Release (run 48432209443 on `main` = `8c3afff`; gate: full
test suite on Linux, 236 tests, 0 failures, 4 skipped by environment) → GPG-signed bundle →
Central Portal staging (manually reviewed: 11 GAVs — 26 jars, 11 POMs, 37 signatures) → Publish;
the repo1 sync was verified: served since 2026-12-10 00:17 UTC, 11 POMs and 26 jars downloaded from Maven
Central with every sha1 checked; the README's project scaffolded with the 1.0.8 plugin resolved from Central
pins Framework 1.1.4 and compiles; `generate-code` and `generate-doc` connected to MySQL and ran to
completion without `driverClassName`.

### Fixed
- `generate-code` and `generate-doc` did not work without `-D…driverClassName`: the result of the
  driver auto-detection was never written back into the configuration, so with `tables` the build
  reported BUILD SUCCESS without generating a single file, and without `tables` it failed with
  `代码生成时发生错误: null`. The driver is now resolved from the JDBC URL before the
  configuration is built (gallop/fastddd-framework#8).
- A database that could not be reached, or a requested table that did not exist, only logged a
  WARNING and the build still succeeded. Both now fail the build with the reason; a missing table
  lists the real table names in the database.
- With the security module enabled (`-Dinit.enableSecurity=true`), `init-project` generated only
  `AppIdentityService` and no `AppPermissionService`, so login always answered "authentication
  failed". Both SPI skeletons are generated now, and the generated README says that both must be
  implemented.
- The generated project README had no `JWT_SECRET` step, so the project failed to start.
- The permit-all list of the multi-channel template used `/api/auth/**` and had no document
  paths, so `doc.html` returned 401. It now follows the framework defaults: the exact
  authentication paths plus the document paths.
- With no optional module selected, `application.yml` contained an empty `fastddd:` key. It is no
  longer written when there is nothing under it.
- In the generated `pom.xml` the `fastddd.version` property was declared but never referenced,
  and dependencies carried literal versions. They now reference `${fastddd.version}`, so a
  Framework upgrade is a one-line change.
- `init-project` warned `目标 Framework 版本 … 未在兼容矩阵登记` for certified Framework versions
  such as 1.1.3: the check consulted `framework-lines` only, while the certified pairings live in
  `compatible-tuples`. A version registered in either place no longer warns; an unregistered one
  still does.

### Changed
- Newly generated projects use Framework 1.1.4 by default: the compatibility matrix registers the
  tuple (1.0.8, 1.1.4), promoted to current with this publication; (1.0.7, 1.1.3) is released now.
- README versions aligned with the release: plugin versions, `archetypeVersion`, and the
  source-build tip (both version properties, because the version-governance contract test only
  accepts registered pairs). The plugin README now carries the current version and explains that
  `tables` takes real table names and which database drivers ship with the plugin.
- CI: PR validation builds with the registered release pair. The dependency vulnerability scan
  left the `continue-on-error` step inside `validate-pr` and became its own check,
  `Dependency Vulnerability Scan`, required on `main`: a red scan now blocks the merge. It runs
  `install` and then `dependency-check:aggregate` with `failBuildOnCVSS=7`; the NVD API key comes
  from the runner's environment (`nvdApiKeyEnvironmentVariable`). The suppression list
  `dependency-check-suppressions.xml` holds 14 family-based rules with expiry dates: 12 for
  Spring Framework 6.2.19 (2027-06-30) and 2 for mysql-connector-j 9.7.0 (2027-01-31), the same
  rules and dates as the framework repository's list for those families. The JavaScript analyzers
  (retire.js, node) stay off, as in the framework repository, so the DOMPurify embedded in
  `swagger-ui` is not evaluated here either; tracked separately.

### Security
- The root POM explicitly manages the fixed versions of four third-party libraries with known
  vulnerabilities: FreeMarker 2.3.35, plexus-utils 3.6.1, PostgreSQL 42.7.12, and Guava
  32.0.1-jre. A contract test pins them.
- Generated projects declare `commons-lang3.version` (3.18.0): with `spring-boot-starter-parent`
  as the parent, a BOM import cannot override the entries Boot manages directly.

### Known issues
- `generate-doc` treats every table whose name starts with `sys`, `system`, `user_`, `all_`, `dba_`, `mysql` or
  `pg_` as a system table and leaves it out (for example `sys_user`), while the build still succeeds. Present
  since 1.0.7 and not fixed in this release; the `fastdoc.includeSystemTables` and `fastdoc.tablePattern`
  parameters currently have no effect, so the behaviour cannot be switched off.

## [1.0.7] - 2026-11-15

Published to Maven Central on 2026-11-15 — the first public release of this repository
(git anchor tag `v1.0.7`), pairing Framework 1.1.3, the only Framework line currently
published on Central. Release chain: GitHub Actions Central Release (gate: full test
suite green on Linux) → GPG-signed bundle → Central Portal staging (manually reviewed:
11 GAVs / 216 files) → Publish; repo1 sync verified via the Aliyun mirror (pom/sources/
javadoc 200s with content-level checks). Certification evidence: full reactor built
against framework 1.1.3 resolved straight from Maven Central (12/12 modules BUILD SUCCESS,
148/0/0/2 tests), generated projects auto-pin 1.1.3 and compile Central-only.

### Added
- Public release metadata: project `<url>` + `<scm>` on the root POM (ECO-004 placeholder
  honored; Sonatype Central validation prerequisite) — flattened POMs carry both across
  the whole reactor.
- Compatibility-matrix candidate tuple `(tooling 1.0.7, framework 1.1.3)`.

### Changed
- README (bilingual) aligned with release reality: version/status, quick start rewritten
  for the Central publication facts, new Features section, "What you get" generated-project
  structure sample, and demos for the `generate-code` / `generate-doc` goals.

### Security
- `CredentialScanTest` AI-key canary split into constant-folded segments (detection
  semantics unchanged — mutation-verified); internal repository addresses redacted from
  CHANGELOG and compatibility-matrix narratives ahead of open-sourcing.

## [1.0.6] - 2026-10-20

Internal release (2026-10-20, T8.83 broken-chain fix batch, tag v1.0.6; acceptance chain: 162 live-stack S3 rerun exit 0 / 56 classes zero errors — the F2' ten-error chain closed — and S6 rerun exit 0 / 46 classes, full 7-module reactor green — the F3' seventeen-error chain closed; pre-release adversarial review passed).

### Fixed

- **Security SPI signature drift** (F2', six templates; T8.81 S3 ten-error compile-smoke chain):
  the framework security-starter SPI is String-typed (`getUserInfo(String)`,
  `getPermissionsByUserId(String)`, `getRolesByUserId(String)`, `SecurityUserDetails.userId`,
  `SecurityUserInfo.id`), but six templates shipped Long signatures/direct passes/explicit casts —
  rendering fine while every generated project failed to compile. Fixed in the Demo-canonical shape
  (String signatures, `Long.valueOf(userId)` adapters at mapper calls with mappers kept Long,
  `String.valueOf(...)` builder values) across `RbacIdentityServiceImpl`, `RbacPermissionServiceImpl`,
  `UserDetailsServiceImpl` (`getUserAuthorities(String)`), `CustomIdentityServiceImpl`,
  `CustomPermissionServiceImpl`, and multi-channel `AppIdentityService` (also strips the two
  `(Long)` casts into String builders; the `@Override` compile error on every MCB sub-app is the
  T8.82R linkage-blind-spot closure). `SecurityQueryMapper` and the `Sys*Mapper` templates stay
  Long (template-owned interfaces, out of scope by declaration).
- **MCB library-module dependency gap** (F3', dual pom; T8.81 S6 seventeen-error chain): anemic
  five-piece artifacts (Controller/Entity/…) are always routed into library modules by the studio
  MCB dead config, but `common-shared-pom` carried only common+model+lombok and `common-domain-pom`
  lacked web — so `fast-ddd-web`/`fast-ddd-crud` types (spring-web, validation, springdoc) never
  resolved. Both poms now declare fast-ddd-web (+crud in shared) versionless under the parent
  dependencyManagement.

### Added

- `SecuritySpiSignatureTemplatesRenderTest` (eight arms): direct-render regression for the six
  templates + both poms — positive anchors (String signatures, `Long.valueOf` adapters,
  `String.valueOf` builders, pom dependency blocks) and negative anchors (`(Long userId)`,
  unadapted `ByUserId(userId)` passes, `(Long) user.getId()` casts, `<version>` leakage,
  FreeMarker residue).

## [1.0.5] - 2026-10-15

Internal official release (2026-10-15, owner-approved 「请发布，并push」; GA artifacts plus the
framework 1.0.2 resolution closure deployed to the internal GA Maven repository
(address withheld); git anchor `v1.0.5`). The current certified tuple is
now `tooling 1.0.5 / framework 1.0.2` — the 1.0.2 tuple demoted to released. Carries the
unreleased 1.0.3 and 1.0.4 candidates in full (absorbed at release; their candidate matrix
rows removed).

### Fixed

- **SecurityQueryMapper escape inversion** (F-⑥, T8.64): on the custom-security five-table
  path (studio `SecuritySpiRenderer`; all of USER/ROLE/PERMISSION/USER_ROLE/ROLE_PERMISSION
  tables present), the generator renders `project/security/SecurityQueryMapper.java.ftl` with a
  12-key queryVars Map — and the template's two `WHERE u.id = …` sites carried the *inverted*
  escape `#${r"${userId}"}` (`#` left outside the raw string). It renders fine, ships the broken
  mapper into generated projects, and only detonates at runtime: `#${userId}` is not a MyBatis
  `#{}` binding, `${userId}` runs as string substitution, and the leftover bare `#` (MySQL line
  comment) truncates the auth SQL on the first query. Pre-existing since the initial commit
  (bf7eb2b); found by the T8.63 pre-push adversarial review (finding ①). Both sites now use the
  full raw-string form `${r"#{userId}"}` (same shape as the F-⑤ fix).

### Added

- **Tests**: `SecurityQueryMapperTemplatesRenderTest` — renders the template with the exact
  12-key queryVars Map `SecuritySpiRenderer` passes, asserting the MyBatis binding placeholder
  comes out literally (×2), the inverted `#${` form is absent, and all twelve variables
  substitute into the SQL.

### Changed

- `fastddd-compatibility-matrix.yaml` + `docs/COMPATIBILITY_MATRIX(.zh-CN).md`: appended the
  `(tooling 1.0.5, framework 1.0.2)` candidate tuple; historical rows untouched; the current
  certified tuple `(1.0.2, 1.0.0)` unchanged.

## [1.0.4] - 2026-10-14

Candidate build (NOT released — local install / test state only, registered in the
compatibility matrix as a `candidate` tuple; the current certified tuple stays
`tooling 1.0.2 / framework 1.0.0`; promotion requires the acceptance chain and owner
approval). Carries the unreleased 1.0.3 candidate in full.

### Fixed

- **Security mapper template render crash** (F-⑤, T8.63): with Security enabled and *no* RBAC
  tables in the design, the generator renders `project/security/Sys*Mapper.java.ftl` for real for
  the first time (the existing-contains skip never fired) — and FreeMarker 2.3.32 parsed the
  MyBatis `#{param}` placeholders in the `@Select` SQL as numerical interpolation, throwing
  `InvalidReferenceException` (`Failed at: #{username}`) and failing the generation task
  (live evidence: 162 task 2110182776456187906). All 15 placeholder sites across the three
  templates (`SysUserMapper` 6 / `SysRoleMapper` 4 / `SysPermissionMapper` 5) now use the
  raw-string interpolation form `${r"#{param}"}` so the placeholders render literally.

### Added

- **Tests**: `SecurityMapperTemplatesRenderTest` — renders all three Sys* mapper templates with a
  table-metadata-free context (= the no-RBAC-tables shape) and asserts the MyBatis placeholders
  come out literally with per-file multiplicity. Historical ITs always seeded the five RBAC
  tables and walked the skip arm, so these templates had never actually been rendered.

### Changed

- `fastddd-compatibility-matrix.yaml` + `docs/COMPATIBILITY_MATRIX(.zh-CN).md`: appended the
  candidate tuple `(tooling 1.0.4, framework 1.0.2)` (status `candidate`, unreleased — for the
  candidate acceptance chain only, per the 2026-09-13 precedent); the unreleased 1.0.3 candidate
  is carried in full. The current certified tuple is unchanged.

## [1.0.3] - 2026-10-12

Candidate build (NOT released — local install / test state only, registered in the
compatibility matrix as a `candidate` tuple; the current certified tuple stays
`tooling 1.0.2 / framework 1.0.0`; promotion requires the acceptance chain and owner approval).

### Added

- **Semantic-expansion template annotations** (P2-2): `rich/AggregateRoot.ftl` class javadoc now injects
  the aggregate name and relations summary, and `anemic/Entity.ftl` injects the DDD role, consuming the three
  nullable `TableMetadata` columns added by Framework 1.0.2 (`aggregateName`/`dddRole`/`relationsSummary`).
  Injection uses the truthy guard form `<#if x?? && x?has_content>` (FreeMarker has no bare-string truthiness — the `&&` right operand must be boolean) — absent/null/blank columns degrade to no annotation
  and render fine against pre-1.0.2 framework jars (missing property); unguarded interpolation would throw.
  Labels go through the i18n message dictionary (new keys in `messages_zh.properties` / `messages_en.properties`:
  `rich.aggregate.root.aggregateNamePrefix`, `rich.aggregate.root.relationsSummaryPrefix`,
  `anemic.entity.dddRolePrefix`).
- **Tests**: value-arm and absent-arm gates on both compile hosts (`GeneratedRichCodeCompileTest`,
  `GeneratedAnemicCodeCompileTest` — fixture-value anchors plus guard-degradation arms) and a missing-property
  window gate on `TemplateRendererTest` (LinkedHashMap table without the new keys — new-template×old-framework).

### Changed

- Root POM `fastddd-framework.version` 1.0.0 → 1.0.2 (Framework 1.0.2 local-install test state; Tooling's own
  `revision` untouched — 1.0.3 is built via `-Drevision=1.0.3`).
- `fastddd-compatibility-matrix.yaml`: appended the candidate tuple `(tooling 1.0.3, framework 1.0.2)`
  (status `candidate`, unreleased — for the candidate acceptance chain only, per the 2026-09-13 precedent);
  the development-line tuple's framework axis moved to 1.0.2 alongside the POM; a staged `1.0.2` framework-line
  manifest entry was added (current-stable stays on 1.0.0). The current certified tuple is unchanged.

## [1.0.2] - 2026-09-14

Patch release of Tooling only, internally released 2026-09-14 (registered in the
compatibility matrix as the current certified tuple
`studio 1.0.0-jdk21-SNAPSHOT / tooling 1.0.2 / framework 1.0.0`, status `current`;
Framework stays at 1.0.0 and the 1.0.1 tuple is demoted to `released` as a published
historical record).

Fix scope: per-table code generation compilability defects (D-2) exposed by the first
real Studio export (`mvn clean verify` on the exported repo), plus the runtime-assembly
defects (D-3/D-4) and the executable-packaging contract gap exposed by the first real
`java -jar` boot of an exported project (acceptance includes boot/health and a
create–query roundtrip, not compilation alone; update/delete and the symlink-specific
scenario are outside this release's acceptance scope). The H2 metadata catalog
defect (D-1) found in the same
investigation is fixed Studio-side (connection catalog/schema resolution), not in
Tooling artifacts. Corrected impact assessment: the
rich-model channel was broken
unconditionally by the Swagger annotation defect, plus the BigDecimal import defect on
DECIMAL columns and the missing application/MapStruct dependencies when the pom was
rendered ANEMIC; the anemic channel was broken only by the missing BigDecimal import on
DECIMAL columns. Not "every combination fails".

### Fixed

- **Missing `java.math.BigDecimal` imports (D-2a)**: templates had no BigDecimal import
  branch anywhere, so any DECIMAL column (`BigDecimal` field) produced non-compiling
  code in both channels. Detection loops now derive `useBigDecimal` from the actual
  column types alongside `useJavaTime` (rich `AggregateRoot`/`po` previously had no
  `java.time` detection either — same-class latent defect on DATETIME columns, fixed
  with the same mechanism) across rich `AggregateRoot`/`po`/`Command` and anemic
  `Entity`/`DTO`/`CreateRequest`/`UpdateRequest`.
- **Swagger v2/v3 annotation inconsistency (D-2b)**: `AggregateRoot.ftl` used
  springfox-era v2 `@ApiModel`/`@ApiModelProperty` (neither dependency nor import
  present — springdoc migration was left half-done) while every other template used v3
  `@Schema`. The rich channel therefore failed to compile unconditionally under
  `useSwagger=true`. Unified to v3 `@Schema`.
- **Rich artifacts from ANEMIC projects missing dependencies (D-2c)**: per-table
  generation resolves `modelType` per table (manual override > persisted AI >
  analyzer > request default), so an ANEMIC project can legitimately contain RICH
  artifacts — but `pom.xml.ftl` gated `fast-ddd-application`, MapStruct and the
  annotation-processor path on the project-level `modelType == "RICH"` only, leaving
  those artifacts without dependencies or the MapStruct processor they call
  (`*Mapper.toPo(entity)` is invoked in the generated RepositoryImpl). The pom gate
  now also honors a `richDependencies` custom property set by the generation channel
  when any table resolved RICH; the plugin `<configuration>` block keeps gating on the
  project-level modelType so re-run semantics do not drift. Studio single-module flows
  force `enableCQRS=true` for RICH tables, so `Command`/`Query` artifacts and their
  controllers are consistent there; the plugin/raw-API path with `enableCQRS=false`
  is fixed below.
- **Rich controllers generated with CQRS disabled (same root as D-2c)**:
  `CommandController`/`QueryController` were emitted unconditionally while the
  `Command`/`Query`/`Handler` classes they reference are only generated under
  `enableCQRS=true` — closing CQRS produced controllers referencing missing classes.
  Both controllers are now gated on `enableCQRS` together with their inputs.
- **Generated RICH app cannot start — duplicate mapper beans (D-3, runtime batch
  2026-09-13)**: the RICH branch of `Application.java.ftl` used a bare root-package
  `@MapperScan`, so `ClassPathMapperScanner` registered every interface under the root
  package as a MyBatis proxy — repository interfaces (backed by `@Repository` impls)
  and MapStruct converters included — producing two beans of the same type
  (`expected single matching bean but found 2`) and `APPLICATION FAILED TO START`.
  The RICH branch now scans the root package with
  `annotationClass = org.apache.ibatis.annotations.Mapper.class` (the FQN filter also
  excludes `org.mapstruct.Mapper` converters); the anemic branch must stay unfiltered
  (anemic mappers are `BaseRepository` sub-interfaces without `@Mapper` and rely on
  the dedicated `mapperPackage` scan).
- **Mixed-model app cannot start — rich `*BaseMapper` never registered (D-4, same
  batch)**: when per-table resolution yields RICH artifacts in an ANEMIC project
  (`richDependencies`), the `*BaseMapper` interfaces carry `@Mapper` but live in
  `<root>.infrastructure.persistence`, outside the anemic `mapperPackage` scan — the
  generated `*RepositoryImpl` then fails injection (`No qualifying bean of type
  '…*BaseMapper'`; reproduced before fixing, evidence in the batch result doc). The
  Application template now renders a double `@MapperScan` (`@Repeatable` since
  mybatis-spring 2.0.2) for this shape: the `mapperPackage` package scan for anemic
  mappers plus the annotation-filtered root scan for RICH base mappers; the two scans
  are disjoint by construction.
- **Executable packaging contract gap (same batch)**: the generated Dockerfile runs
  `java -jar target/*.jar` and the README offers `mvn spring-boot:run`, but the pom
  never declared `spring-boot-maven-plugin` — `package` produced a plain jar with no
  Main-Class ("no main manifest attributes" on `java -jar`). The pom now declares the
  plugin with a `repackage` execution and no version (inherited from the
  `spring-boot-starter-parent` pluginManagement — no third-party upgrade); the plain
  jar is kept as `*.jar.original`.

### Added

- **Real-generation compile gates (in-repo)**: `GeneratedRichCodeCompileTest` /
  `GeneratedAnemicCodeCompileTest` extend the real-javac gates to the failing shapes —
  DECIMAL/DATETIME tables with `useSwagger(true)` in both channels, and RICH with
  `enableCQRS(false)`; `ProjectPomRichDependenciesTest` pins the pom gating contract
  (ANEMIC omits the rich dependencies; ANEMIC + `richDependencies` carries them while
  the plugin configuration stays project-level; RICH keeps the legacy behavior) and
  the executable-packaging contract (Boot plugin + `repackage`, version undeclared,
  both channels). Existing gates were blind to all three defects (no Swagger axis, no
  DECIMAL columns, compilation against the test classpath rather than the generated
  pom).
- **MapperScan boundary contract gate**: `ApplicationTemplateMapperScanBoundaryTest`
  pins the three-branch scanning contract — anemic (dedicated package, no annotation
  filter), RICH (root package with the ibatis `@Mapper` FQN filter), mixed (double
  `@MapperScan`) — locking both D-3 (no unfiltered root scan) and D-4 (the mixed
  shape must scan both boundaries) against regression. The runtime proof
  (boot/health/create–query roundtrip on real exported projects; update/delete and the
  symlink-specific scenario not covered) lives in the Studio-side export gate
  (`ExportMavenVerifyGateTest`).

[Unreleased]: https://github.com/gallop/fastddd-tooling/compare/v1.0.2...HEAD
[1.0.2]: https://github.com/gallop/fastddd-tooling/compare/v1.0.1...v1.0.2

---

## [1.0.1] - 2026-09-13

Patch release of Tooling only; Framework stays at 1.0.0 (registered in the compatibility
matrix as the current certified tuple `studio 1.0.0-jdk21-SNAPSHOT / tooling 1.0.1 / framework 1.0.0`;
the 1.0.0 GA tuple is retained as a released historical record).
Fix review and verification scope: `docs/TOOLING_1_0_1_FIX_REVIEW.md`.

### Fixed

- **`doc-maven-plugin` source scanning found 0 controllers**: `AnnotationParser.parseFile`
  parsed via `JavaParser.parse(String)`, so the `CompilationUnit` carried no file storage and
  `getPrimaryType()` was always empty — `isRestController()` always returned false and the
  `generate` goal produced an empty shell document for any input (inherited from 1.0.0; it
  invalidated the single-file API documentation added in this release). Parsing now goes
  through `parse(Path)` (explicit UTF-8); a source-scan contract test
  (`SourceScanContractTest`) pins the source-file → scanner → model chain, which is the layer
  the previous model-level tests missed.
- **`TemplateRenderer` legacy call convention**: calling
  `new TemplateRenderer(configuration).render(template, variables)` without a dictionary
  injection failed with `InvalidReferenceException: msg` on 1.0.0 artifacts. Rendering now
  falls back to the default Chinese dictionary in a per-render local copy — it never
  overrides a caller-supplied or entry-layer injected (`zh`/`en`/custom) `msg`, and never
  writes back to the shared `Configuration`.
- **`init-data.sql` menu seeding on MySQL 8**: the multi-row `sys_menu` INSERT embedded a
  same-table SELECT subquery, which MySQL rejects (ERROR 1093). The parent menu is now
  inserted first and the four child menus reference the real parent id via
  `INSERT ... SELECT`; the `ON DUPLICATE KEY` re-execution semantics for MySQL are kept.
- **Documentation boolean flags**: `deprecated`/`required` flags with value `false` were
  rendered as deprecated/required markers (`??` null-check treated `false` as present).
  Templates now test the boolean value; empty `summary`/optional-field conditions and
  `generatedAt` (LocalDateTime) rendering fixed in the same pass.

### Added

- **Single-file API documentation**: the missing `api-doc-all.md.ftl` aggregate template
  is provided; with `singleFile=true` the generator writes `API-Documentation.md` and the
  index links to the actual file instead of per-controller files.

### Changed

- **Output encoding is explicit UTF-8** in `DocGenerator` and `CodeGenMojo` file writes
  (previously platform default charset).
- **HTML/JSON output formats now fail fast** with a clear error before the output
  directory is created, instead of silently writing Markdown (behavior documented in both
  plugin READMEs; no new format implementations added).
- **Language identifiers are validated strictly**: only `zh`/`en` and hyphenated locale
  variants (`zh-CN`, `en_US`, …) are accepted; garbage such as `english`/`zhgarbage` is
  rejected. A raw zh/en dictionary key-parity check was added to the test suite.

---

## [1.0.0] - 2026-09-13

First official release baseline: **JDK 21 + Spring Boot 3.5.16**.
This version was driven by UPG-000 through UPG-010 of `JDK21_SPRING_BOOT_3_5_UPGRADE_PLAN.md`,
as a deterministic upgrade from the JDK 17 / Boot 3.4.5 development snapshot.

> **Re-issue note (2026-09-13, Owner decision).** The internal tooling 1.0.0 delivery (tag re-cut
> 2026-09-11) was withdrawn and re-issued in the same version slot alongside Framework 1.0.0:
> pre-verification confirmed the old artifacts had no consumers (both pilot projects consume
> `com.gallop.fastddd:1.0.0-jdk21-rc1`, not this GA) and were never deployed or delivered
> externally. The old tag objects and artifact bytes are archived with SHA-256 fingerprints under
> `.fastddd-releases/internal-v1.0.0-r2/evidence/withdrawn-internal-v1.0.0/`; the old internal
> release repo is isolated and marked withdrawn. The unpublished `1.0.0-jdk21` version plan is
> abandoned — the formal version line is unified on `1.0.0` (Tooling and Framework version axes
> remain independent); historical rc1 records unchanged.

### Added

- **CI-friendly version governance**: the `${revision}` property is the single version entry of the reactor, driving all 27 module versions uniformly; combined with `flatten-maven-plugin` (`resolveCiFriendliesOnly`), `${revision}` is resolved to a literal in published POMs — satisfying both "versions enter the reactor through one property only" and "published POM versions are already resolved".
- **`fastddd-bom` unified dependency-contract module**: business projects simply `import` this BOM to get consistent versions of all FastDDD modules and the recommended third-party dependencies, without declaring versions themselves. The BOM is a standalone POM; its published artifact is self-contained (no environment-property leakage).
- **Maven Enforcer build gates**: `requireJavaVersion[21,)`, `requireMavenVersion[3.9.0,4.0.0)`, `requirePluginVersions` (all plugin versions explicit), `banDuplicatePomDependencyVersions`.
- **JDK 21 compile baseline**: root pom `java.version=21` + `maven.compiler.release`; artifacts are class major version 65.
- **Spring Boot 3.5.16 + deterministic dependency alignment**: Spring AI 1.1.8, SpringDoc 2.8.17, Knife4j 4.5.0, MyBatis-Plus 3.5.12, MyBatis-Spring 3.0.4, Druid `druid-spring-boot-3-starter` 1.2.28, mysql-connector-j 9.7.0, Micrometer 1.15.12 (eliminating legacy version splits), Jackson 2.21.x (Boot-managed).
- **PMD 7**: `maven-pmd-plugin` upgraded to 3.24.0 (PMD 7.3.0), supporting `targetJdk=21`.
- **Maven Wrapper**: `./mvnw` pins Maven 3.9.5, unifying CI and local Maven versions.
- **Docker JDK 21**: build stage `maven:3.9.9-eclipse-temurin-21`, runtime stage `eclipse-temurin:21-jre-alpine`.
- **Version-governance documentation**: added `docs/COMPATIBILITY_MATRIX.md`, `docs/UPGRADE_GUIDE.md`, `docs/RELEASE_CHECKLIST.md`.
- **Template copy internationalization (L4)**: generated-code and document copy moved into a message dictionary (`fastddd-templates`: `messages/messages_{zh,en}.properties`, 538 keys; `zh` output byte-identical with historical results) injected into FreeMarker as the shared variable `msg`, referenced from templates via `${msg.*}`. New language parameters: `init.language` (`init-project`), `codegen.language` (`generate-code`), `fastdoc.language` (doc plugin `generate` goal) — all default `zh`; `en` switches generated comments, validation messages, seed data and UI copy to English without changing code structure.

### Changed

- Spring Boot 3.4.5 → **3.5.16**; JDK 17 → **JDK 21** (compile and runtime).
- Druid coordinate migration: `druid-spring-boot-starter` (Boot 2 coordinate) → **`druid-spring-boot-3-starter`** (4 references).
- MySQL driver migration: `mysql:mysql-connector-java` → **`com.mysql:mysql-connector-j`** 9.7.0 (6 references).
- Removed hand-managed version properties (mysql-connector / micrometer / lombok / freemarker / junit / testcontainers), delegating uniformly to Spring Boot BOM management and eliminating version splits.
- `application-dev.yml`: fixed a duplicated top-level `fastddd:` key (Boot 3.5 SnakeYAML strict parsing rejects duplicate keys).
- Compatibility matrix: withdrew the unpublished `1.0.0-jdk21` registrations — the pre-release certification tuple and the `1.0.0-jdk21-SNAPSHOT` development line are removed along with the abandoned version plan; the POM default combination returns to Tooling `1.0.0-SNAPSHOT` consuming the published Framework `1.0.0` GA.

### Fixed

- **B-01**: `PerformanceIntegrationTest.testBatchInsertPerformance` failed because "logical delete → re-insert of the same username" hit the `username` UNIQUE constraint; switched to a physical `DELETE` via an injected `JdbcTemplate`. Full gate: 356 tests / 0 failures.
- Pre-existing `<relativePath>` error in `fast-ddd-examples/pom.xml` (`../../pom.xml` → `../pom.xml`).
- Cleaned up two invalid `<includeStackTrace>` attributes in `fast-ddd-web/logback-spring.xml` that were ignored by logstash-encoder.
- `project/README.md.ftl`: escaped-backtick code fences rendered literal backslashes into generated READMEs; now real Markdown fences (visible behavior change: 4 fence lines differ from previously generated projects).
- **Generated-project information-leak fix**: `project/AuthController.java.ftl` (token-refresh catch block) and `project/GlobalExceptionHandler.java.ftl` (`RuntimeException` 500 handler) concatenated raw `e.getMessage()` into client responses. Re-issue re-verification confirmed that none of the current generation chains (init-project / generate-code / archetype) render these two templates — no active consumer exists; the defect sat at the template source and was inherited by any project created through a path using or copying from these templates (e.g. the pilots' manual project setup). Both templates now return fixed dictionary messages while full exception details stay in the log; the 400 handlers for `IllegalArgumentException` / `ConstraintViolationException` keep passing their messages through by design — those are intentional caller-facing validation-style messages.

### Known Limitations / carried over (not blocking 1.0.0)

- **CI runner not deployed**: the remote is an internal Gitea instance; `.github/workflows/*.yml` are declarative files with no runner executing them; the JDK 21 / wrapper / `./mvnw` / PMD 7 changes form an "effective once CI is ready" baseline, to be verified after a runner is deployed.
- **`checkstyle.xml` rules file missing**: `configLocation=checkstyle.xml` but the repository has no such file; the code-quality step runs with `continue-on-error` tolerance; adding the rules file is a separate task.
- **External-infrastructure runtime smoke tests pending**: Redis, Elasticsearch, RocketMQ distributed chains, and Docker build/startup health checks had no corresponding runtimes on the dev machine — only compile/context-level verification; smoke tests to be added once the deployment environment or Docker is ready.
- **`SecurityIntegrationTest` class-level `@Disabled`**: self-referencing `@SpringBootTest(classes=itself)` context-loading problem; pre-existing test debt (not introduced by this upgrade, not added to pass the gate).
- **Mockito self-attach warning**: inline mock self-attachment under JDK 21 (all green, coverage normal); coexistence of an explicit mockito agent with the JaCoCo argLine is deferred to the JDK 25+ migration.
- **BOM and root pom dependency lists duplicated**: to reduce reactor-resolution risk this time, the root pom's `<dependencyManagement>` stayed unchanged and the BOM mirrors the list independently. Registered as known technical debt; from 1.0.1 the root pom converges by importing the BOM (with separate reactor-resolution verification).

### 1.0.1 roadmap (registered must-do items)

- **Binary-compatibility checks (japicmp / Revapi)**: 1.0.0 has no GA baseline jar, so japicmp has no baseline to compare against; after the first GA baseline is established, every release from 1.0.1 on gets an API-compatibility check.
- **Root pom delegates to the BOM**: the root pom's `<dependencyManagement>` switches to `import` `fastddd-bom`, achieving a single source of dependency versions.
- **Generation templates switch to the BOM**: archetype-resources / FreeMarker generation templates import `fastddd-bom` by default, giving generated business projects the unified dependency contract out of the box.

---

## Pre-upgrade development snapshot (archived, unmaintained)

| Item | Value |
|----|----|
| Java | 17 |
| Spring Boot | 3.4.5 |
| FastDDD version string | `1.0.0-SNAPSHOT` |
| Status | archived as Git tag `baseline/jdk17-boot3.4.5` only, no longer maintained |

> This snapshot carries no external compatibility-line commitment. All business systems in development should upgrade to the JDK 21 / Boot 3.5.16 baseline together with 1.0.0
> (for business upgrade steps see the upgrade guide of the corresponding Framework Community version and the UPG-011 historical record).
