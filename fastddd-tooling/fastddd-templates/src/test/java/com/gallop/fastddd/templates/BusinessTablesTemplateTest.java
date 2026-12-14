package com.gallop.fastddd.templates;

import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code init-project} 为 {@code init.contexts} 里的每个上下文生成一张示例业务表：
 * {@code init-data.sql} 里有它的建表语句（按数据库方言）；开发环境连内存数据库 H2 时再生成
 * {@code schema.sql}，由 Spring Boot 启动时执行；README 的快速开始多一步「建业务表」。
 *
 * <p>历史缺陷：生成的项目里没有业务表的建表语句，README 也没有建表这一步。用
 * {@code -Dinit.databaseType=h2} 生成后直接启动，调业务接口返回 500（{@code Table "T_PRODUCT" not found}）。</p>
 *
 * @author gallop
 * @since 2026-12-11
 */
class BusinessTablesTemplateTest {

    private static final List<String> TABLES = List.of("t_product", "t_order");

    @Test
    void initDataSqlCreatesOneSampleTablePerContextWithTheColumnsTheEntityMaps() throws IOException {
        String sql = render("init-data.sql.ftl", "zh", TemplateContext.DatabaseType.MYSQL, TABLES, false);

        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS t_product (")
                .contains("CREATE TABLE IF NOT EXISTS t_order (")
                .as("RBAC 表照常生成")
                .contains("CREATE TABLE IF NOT EXISTS sys_user (");
        assertThat(blockOf(sql, "t_product"))
                .contains("id BIGINT PRIMARY KEY AUTO_INCREMENT,")
                .contains("name VARCHAR(100) NOT NULL,")
                .contains("status VARCHAR(20) NOT NULL DEFAULT 'created',")
                .contains("deleted TINYINT NOT NULL DEFAULT 0,")
                .contains("create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,")
                .contains("update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,")
                .contains("create_user VARCHAR(50),")
                .contains("update_user VARCHAR(50)");
        assertThat(sql).doesNotContain("${");
    }

    @Test
    void businessTableDefinitionFollowsTheDatabaseDialect() throws IOException {
        String postgres = blockOf(render("init-data.sql.ftl", "zh", TemplateContext.DatabaseType.POSTGRESQL, TABLES, false),
                "t_order");
        assertThat(postgres).contains("id BIGSERIAL PRIMARY KEY,")
                .contains("deleted SMALLINT NOT NULL DEFAULT 0,")
                .doesNotContain("ENGINE=")
                .doesNotContain("ON UPDATE");
    }

    @Test
    void initDataSqlHasNoBusinessTableSectionWithoutContexts() throws IOException {
        String sql = render("init-data.sql.ftl", "zh", TemplateContext.DatabaseType.MYSQL, List.of(), true);

        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS sys_user (")
                .doesNotContain("CREATE TABLE IF NOT EXISTS t_");
    }

    @Test
    void schemaSqlIsH2DialectWithOneTablePerContext() throws IOException {
        String sql = render("schema.sql.ftl", "zh", TemplateContext.DatabaseType.H2, TABLES, true);

        assertThat(sql).contains("CREATE TABLE IF NOT EXISTS t_product (")
                .contains("CREATE TABLE IF NOT EXISTS t_order (")
                .doesNotContain("ENGINE=")
                .doesNotContain("ON UPDATE")
                .doesNotContain("${");
        assertThat(blockOf(sql, "t_product"))
                .contains("id BIGINT AUTO_INCREMENT PRIMARY KEY,")
                .contains("name VARCHAR(100) NOT NULL,")
                .contains("status VARCHAR(20) NOT NULL DEFAULT 'created',")
                .contains("deleted TINYINT DEFAULT 0 NOT NULL,")
                .contains("create_time TIMESTAMP,")
                .contains("update_time TIMESTAMP,")
                .contains("create_user VARCHAR(50),")
                .contains("update_user VARCHAR(50)");
    }

    @Test
    void readmeExplainsTheTablesBetweenBuildAndRunWhenTheDevDatabaseIsEmbedded() throws IOException {
        String readme = render("README.md.ftl", "zh", TemplateContext.DatabaseType.H2, TABLES, true);
        String step = "### " + message("zh", "proj.readme.createTables");

        assertThat(readme).contains(step);
        assertThat(readme).contains("src/main/resources/schema.sql");
        assertThat(readme).contains("`t_product`、`t_order`");
        // README 的 JWT 一节本来就写着 ${JWT_SECRET}，所以只检查本步骤用到的变量都已求值
        assertThat(readme).doesNotContain("${msg.").doesNotContain("${businessTableList}");

        int build = readme.indexOf("### " + message("zh", "proj.readme.compile"));
        int tables = readme.indexOf(step);
        int run = readme.indexOf("### " + message("zh", "proj.readme.run"));
        assertThat(build).isPositive();
        assertThat(tables).as("「建业务表」位于「编译」之后").isGreaterThan(build);
        assertThat(run).as("「建业务表」位于「运行」之前").isGreaterThan(tables);
        assertThat(readme.split(java.util.regex.Pattern.quote(step), -1)).as("步骤只出现一次").hasSize(2);
    }

    @Test
    void readmePointsToTheInitScriptWhenTheDevDatabaseIsManaged() throws IOException {
        String readme = render("README.md.ftl", "zh", TemplateContext.DatabaseType.MYSQL, TABLES, false);
        String step = "### " + message("zh", "proj.readme.createTables");

        assertThat(readme).contains(step);
        assertThat(readme).contains("src/main/resources/init-data.sql");
        assertThat(readme).as("MySQL 项目没有 schema.sql").doesNotContain("schema.sql");
    }

    @Test
    void readmeRendersTheStepInEnglish() throws IOException {
        String readme = render("README.md.ftl", "en", TemplateContext.DatabaseType.H2, TABLES, true);

        assertThat(readme).contains("### " + message("en", "proj.readme.createTables"));
        assertThat(readme).doesNotContain("### " + message("zh", "proj.readme.createTables"));
        assertThat(readme).contains("`t_product`, `t_order`");
        assertThat(readme).contains("src/main/resources/schema.sql");
    }

    @Test
    void readmeNamesBothStartupScriptsWhenTheDevDatabaseIsEmbedded() throws IOException {
        // 开发环境连 H2 时启动时执行的是两个脚本：示例业务表（schema.sql）和登录用的 sys_* 表（init-data.sql）。
        // 两个文件名各自出现还不够：以前 README 也提到 init-data.sql，说的是换成自己管理的数据库后再执行它
        for (String language : new String[] {"zh", "en"}) {
            String readme = render("README.md.ftl", language, TemplateContext.DatabaseType.H2, TABLES, true);

            assertThat(readme).as("%s 的 README", language)
                    .containsPattern("启动时自动执行 `[^`]*schema\\.sql` 和 `[^`]*init-data\\.sql`"
                            + "|runs `[^`]*schema\\.sql` and `[^`]*init-data\\.sql` on startup");
        }
    }

    @Test
    void readmeHasNoTableStepWithoutContexts() throws IOException {
        for (TemplateContext.DatabaseType databaseType : TemplateContext.DatabaseType.values()) {
            String readme = render("README.md.ftl", "zh", databaseType, List.of(), true);

            assertThat(readme).as("数据库类型 %s", databaseType)
                    .doesNotContain("### " + message("zh", "proj.readme.createTables"))
                    .doesNotContain("### " + message("en", "proj.readme.createTables"));
        }
    }

    // ==================== 辅助 ====================

    /** 从 {@code CREATE TABLE IF NOT EXISTS <table> (} 到第一个分号的建表语句。 */
    private static String blockOf(String sql, String table) {
        int start = sql.indexOf("CREATE TABLE IF NOT EXISTS " + table + " (");
        assertThat(start).as("缺少 %s 的建表语句", table).isNotNegative();
        return sql.substring(start, sql.indexOf(';', start));
    }

    private static String render(String template, String language, TemplateContext.DatabaseType databaseType,
                                 List<String> businessTables, boolean devDatabaseEmbedded) throws IOException {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        TemplateMessages.apply(configuration, language);

        TemplateContext context = TemplateContext.builder()
                .groupId("com.test")
                .artifactId("shop")
                .version("1.0.0")
                .packageName("com.test.shop")
                .modelType(TemplateContext.ModelType.RICH)
                .databaseType(databaseType)
                .modules(Set.of("security"))
                .fastdddVersion("1.1.4")
                .fastdddToolingVersion("1.0.8")
                .javaVersion("21")
                .springBootVersion("3.5.16")
                .build()
                .calculatePackages();
        context.addCustomProperty("businessTables", businessTables);
        context.addCustomProperty("devDatabaseEmbedded", devDatabaseEmbedded);
        return new TemplateRenderer(configuration).renderProjectTemplate(template, context);
    }

    /** 指定语言字典里的点分键取值（如 proj.readme.createTables）。 */
    private static String message(String language, String dottedKey) {
        Object current = TemplateMessages.load(language);
        for (String part : dottedKey.split("\\.")) {
            current = ((Map<?, ?>) current).get(part);
        }
        return String.valueOf(current);
    }
}
