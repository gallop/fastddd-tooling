package com.gallop.fastddd.maven.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code init-project} 生成的项目带上业务表：{@code init.contexts} 里每个上下文一张示例表。
 *
 * <p>历史缺陷：{@code init-data.sql} 只有 RBAC 的 {@code sys_*} 表，README 的快速开始里也没有建表这一步；
 * {@code -Dinit.databaseType=h2} 生成后直接启动，业务接口因表不存在返回 500。</p>
 *
 * <p>修复后：{@code init-data.sql} 里有业务表的建表语句；开发环境连内存数据库 H2 时，再生成
 * {@code src/main/resources/schema.sql}（Spring Boot 对内存数据库自动执行）；README 快速开始多一步「建业务表」。</p>
 *
 * @author gallop
 * @since 2026-12-11
 */
class InitProjectMojoBusinessTablesTest {

    @TempDir
    Path tempDir;

    @Test
    void h2ProjectCarriesTheBusinessTablesInInitDataSqlSchemaSqlAndReadme() throws Exception {
        Path project = generate("H2", "product, order", "t_");

        String initData = Files.readString(project.resolve("src/main/resources/init-data.sql"));
        assertTrue(initData.contains("CREATE TABLE IF NOT EXISTS t_product (")
                && initData.contains("CREATE TABLE IF NOT EXISTS t_order ("), "init-data.sql 须含业务表: " + initData);
        assertTrue(initData.contains("CREATE TABLE IF NOT EXISTS sys_user ("), "RBAC 表不能少: " + initData);

        Path schema = project.resolve("src/main/resources/schema.sql");
        assertTrue(Files.isRegularFile(schema), "开发环境连 H2 时须生成 schema.sql");
        String schemaSql = Files.readString(schema);
        assertTrue(schemaSql.contains("CREATE TABLE IF NOT EXISTS t_product (")
                && schemaSql.contains("CREATE TABLE IF NOT EXISTS t_order ("), schemaSql);
        assertFalse(schemaSql.contains("sys_user"), "schema.sql 只建业务表: " + schemaSql);

        String readme = Files.readString(project.resolve("README.md"));
        assertTrue(readme.contains("建业务表"), "README 快速开始须有「建业务表」一步: " + readme);
        assertTrue(readme.contains("schema.sql") && readme.contains("`t_product`") && readme.contains("`t_order`"),
                readme);
    }

    @Test
    void mysqlProjectCarriesTheTablesInInitDataSqlAndReadmeButNoSchemaSql() throws Exception {
        Path project = generate("MYSQL", "product,order", "t_");

        String initData = Files.readString(project.resolve("src/main/resources/init-data.sql"));
        assertTrue(initData.contains("CREATE TABLE IF NOT EXISTS t_product (")
                && initData.contains("CREATE TABLE IF NOT EXISTS t_order ("), initData);
        assertFalse(Files.exists(project.resolve("src/main/resources/schema.sql")),
                "开发环境连 MySQL 时不生成 schema.sql");
        String readme = Files.readString(project.resolve("README.md"));
        assertTrue(readme.contains("建业务表") && readme.contains("init-data.sql"), readme);
        assertFalse(readme.contains("schema.sql"), "MySQL 项目的 README 不提 schema.sql: " + readme);
    }

    @Test
    void h2ProjectRunsTheInitScriptAtStartupSoThePermissionTablesExist() throws Exception {
        Path h2 = generate("H2", "product", "t_", "h2");
        assertTrue(Files.readString(h2.resolve("src/main/resources/application.yml"))
                        .contains("schema-locations: classpath:schema.sql,classpath:init-data.sql"),
                "开发环境连 H2 时，Spring Boot 启动时要执行 schema.sql 和 init-data.sql（登录用的 sys_* 表在后者里）");

        Path noContexts = generate("H2", "", "t_", "h2-no-contexts");
        assertFalse(Files.exists(noContexts.resolve("src/main/resources/schema.sql")), "没有上下文时没有 schema.sql");
        assertTrue(Files.readString(noContexts.resolve("src/main/resources/application.yml"))
                        .contains("schema-locations: classpath:init-data.sql"),
                "没有 schema.sql 时只执行 init-data.sql，不能引用一个不存在的脚本");

        for (String managed : new String[] {"MYSQL", "POSTGRESQL"}) {
            String yml = Files.readString(
                    generate(managed, "product", "t_", managed.toLowerCase(Locale.ROOT))
                            .resolve("src/main/resources/application.yml"));
            assertFalse(yml.contains("schema-locations"), "自己管理的数据库不在启动时建表: " + yml);
        }
    }

    @Test
    void tablePrefixParameterIsAppliedToTheBusinessTables() throws Exception {
        Path project = generate("H2", "product", "app_");

        String schemaSql = Files.readString(project.resolve("src/main/resources/schema.sql"));
        assertTrue(schemaSql.contains("CREATE TABLE IF NOT EXISTS app_product ("), schemaSql);
        Path poFile;
        try (Stream<Path> sources = Files.walk(project.resolve("src/main/java"))) {
            poFile = sources.filter(path -> path.getFileName().toString().equals("ProductPO.java"))
                    .findFirst().orElseThrow();
        }
        String po = Files.readString(poFile);
        assertTrue(po.contains("@TableName(\"app_product\")"), "业务表名须与 PO 映射的表名一致: " + po);
    }

    @Test
    void withoutContextsThereAreNoBusinessTablesAndNoReadmeStep() throws Exception {
        Path project = generate("H2", null, "t_");

        assertFalse(Files.exists(project.resolve("src/main/resources/schema.sql")), "没有上下文时不生成 schema.sql");
        String initData = Files.readString(project.resolve("src/main/resources/init-data.sql"));
        assertFalse(initData.contains("CREATE TABLE IF NOT EXISTS t_"), initData);
        String readme = Files.readString(project.resolve("README.md"));
        assertFalse(readme.contains("建业务表"), readme);
    }

    private Path generate(String databaseType, String contexts, String tablePrefix) throws Exception {
        return generate(databaseType, contexts, tablePrefix, "out");
    }

    /** 一个测试里生成几个项目时，各用各的输出目录（目标目录已存在时构建失败）。 */
    private Path generate(String databaseType, String contexts, String tablePrefix, String outputDirName)
            throws Exception {
        Path outputDir = Files.createDirectories(tempDir.resolve(outputDirName));
        InitProjectMojo mojo = new InitProjectMojo();
        RecordingLog log = new RecordingLog();
        mojo.setLog(log);
        MojoFields.set(mojo, "groupId", "com.example");
        MojoFields.set(mojo, "artifactId", "biz-app");
        MojoFields.set(mojo, "version", "1.0.0");
        MojoFields.set(mojo, "packageName", "com.example.biz");
        // 限界上下文只在 RICH 模型下生成
        MojoFields.set(mojo, "modelType", "RICH");
        MojoFields.set(mojo, "databaseType", databaseType);
        MojoFields.set(mojo, "contexts", contexts);
        MojoFields.set(mojo, "tablePrefix", tablePrefix);
        MojoFields.set(mojo, "outputDir", outputDir.toFile());
        mojo.execute();
        return outputDir.resolve("biz-app");
    }
}
