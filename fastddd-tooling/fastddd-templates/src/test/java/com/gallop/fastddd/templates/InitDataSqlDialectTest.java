package com.gallop.fastddd.templates;

import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@code init-data.sql} 要能在生成的项目所用的数据库上执行：按 {@code init.databaseType} 用对应的方言，
 * 并且可以重复执行。
 *
 * <p>历史缺陷：只有 MySQL 的方言是对的。三张表的索引写成了 MySQL 独有的内联写法 {@code INDEX idx_xxx (col)}，
 * PostgreSQL 和 H2 上建表直接报错，角色、权限、菜单的种子数据随之中断；H2 不接受 {@code TINYINT(1)}；
 * 种子数据靠 {@code ON DUPLICATE KEY} 去重，这个子句只有 MySQL 有，脚本在别的数据库上不能执行第二次；
 * {@code sys_audit_log.method} 只有 10 个字符，框架写入的方法名（如 {@code AuthController.login}）放不下。</p>
 *
 * <p>这里钉住渲染出来的 SQL；在真实的 PostgreSQL、MySQL、H2 上执行由端到端检查来做。</p>
 *
 * @author gallop
 * @since 2026-12-14
 */
class InitDataSqlDialectTest {

    private static final List<TemplateContext.DatabaseType> OUTSIDE_MYSQL =
            List.of(TemplateContext.DatabaseType.POSTGRESQL, TemplateContext.DatabaseType.H2);

    /** 建表语句里的内联索引行，例如 {@code INDEX idx_user_id (user_id),}。 */
    private static final String INLINE_INDEX_LINE = "INDEX idx_";

    @Test
    void mysqlKeepsItsInlineIndexesAndItsSeedStatements() throws IOException {
        String sql = render(TemplateContext.DatabaseType.MYSQL);

        assertThat(sql).contains("    INDEX idx_user_id (user_id),")
                .contains("    INDEX idx_role_id (role_id)")
                .contains("    INDEX idx_permission_id (permission_id)")
                .contains("    INDEX idx_operation_type (operation_type)");
        assertThat(sql).doesNotContain("CREATE INDEX");
        // 种子语句保持原来的写法，分号还在同一行的末尾：和 1.0.8 之后生成的脚本相比，MySQL 这一份只变了 method 列的长度
        assertThat(sql).contains("ON DUPLICATE KEY UPDATE role_code = role_code;")
                .contains("ON DUPLICATE KEY UPDATE permission_code = permission_code;")
                .contains("ON DUPLICATE KEY UPDATE menu_code = menu_code;")
                .contains("ON DUPLICATE KEY UPDATE menu_code = sys_menu.menu_code;");
        assertThat(sql).doesNotContain("WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE")
                .doesNotContain("WHERE NOT EXISTS (SELECT 1 FROM sys_permission WHERE")
                .doesNotContain("WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE")
                .doesNotContain("AND NOT EXISTS (SELECT 1 FROM sys_menu child");
    }

    @ParameterizedTest
    @EnumSource(value = TemplateContext.DatabaseType.class, names = {"POSTGRESQL", "H2"})
    void createTableStatementsCarryNoIndexClauseOutsideMysql(TemplateContext.DatabaseType databaseType)
            throws IOException {
        for (String table : List.of("sys_user_role", "sys_role_permission", "sys_audit_log")) {
            assertThat(blockOf(render(databaseType), table)).as("%s 的建表语句（%s）", table, databaseType)
                    .doesNotContain(INLINE_INDEX_LINE);
        }
    }

    @ParameterizedTest
    @EnumSource(value = TemplateContext.DatabaseType.class, names = {"POSTGRESQL", "H2"})
    void indexesAreCreatedAfterTheTableWithANameOfTheirOwnOutsideMysql(TemplateContext.DatabaseType databaseType)
            throws IOException {
        String sql = render(databaseType);

        assertThat(sql).contains("CREATE INDEX IF NOT EXISTS idx_user_role_user_id ON sys_user_role (user_id);")
                .contains("CREATE INDEX IF NOT EXISTS idx_user_role_role_id ON sys_user_role (role_id);")
                .contains("CREATE INDEX IF NOT EXISTS idx_role_permission_role_id ON sys_role_permission (role_id);")
                .contains("CREATE INDEX IF NOT EXISTS idx_role_permission_permission_id ON sys_role_permission (permission_id);")
                .contains("CREATE INDEX IF NOT EXISTS idx_audit_log_username ON sys_audit_log (username);")
                .contains("CREATE INDEX IF NOT EXISTS idx_audit_log_create_time ON sys_audit_log (create_time);")
                .contains("CREATE INDEX IF NOT EXISTS idx_audit_log_operation_type ON sys_audit_log (operation_type);");
        // PostgreSQL、H2 的索引名在整个 schema 里唯一，重名的那一个会被跳过（PostgreSQL 只打一条 NOTICE）
        assertThat(sql.split("CREATE INDEX ", -1)).hasSize(8);
    }

    @Test
    void h2DoesNotGetMySqlsTypeSpellings() throws IOException {
        String sql = render(TemplateContext.DatabaseType.H2);

        assertThat(sql).doesNotContain("TINYINT(1)")
                .doesNotContain("ENGINE=")
                .doesNotContain("ON UPDATE CURRENT_TIMESTAMP");
        assertThat(blockOf(sql, "sys_audit_log")).contains("success TINYINT DEFAULT 1");
    }

    @ParameterizedTest
    @EnumSource(TemplateContext.DatabaseType.class)
    void auditLogMethodColumnIsWideEnoughForTheMethodNamesTheFrameworkWrites(TemplateContext.DatabaseType databaseType)
            throws IOException {
        assertThat(blockOf(render(databaseType), "sys_audit_log")).contains("method VARCHAR(200)");
    }

    @ParameterizedTest
    @EnumSource(value = TemplateContext.DatabaseType.class, names = {"POSTGRESQL", "H2"})
    void seedRowsAreSkippedWhenTheyExistAlreadyOutsideMysql(TemplateContext.DatabaseType databaseType)
            throws IOException {
        String sql = render(databaseType);

        assertThat(sql).doesNotContain("ON DUPLICATE KEY");
        assertThat(sql).contains("WHERE NOT EXISTS (SELECT 1 FROM sys_role WHERE role_code = 'ADMIN')")
                .contains("WHERE NOT EXISTS (SELECT 1 FROM sys_permission WHERE permission_code = 'system:user:view')")
                .contains("WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE menu_code = 'system')");
        for (String menu : List.of("user", "role", "permission", "menu")) {
            assertThat(sql).contains("AND NOT EXISTS (SELECT 1 FROM sys_menu child WHERE child.menu_code = 'system:"
                    + menu + "')");
        }
        // 种子数据的行只写一份，两种写法共用
        assertThat(sql).doesNotContain("${");
    }

    // ==================== 辅助 ====================

    /** 从 {@code CREATE TABLE IF NOT EXISTS <table> (} 到第一个分号的建表语句。 */
    private static String blockOf(String sql, String table) {
        int start = sql.indexOf("CREATE TABLE IF NOT EXISTS " + table + " (");
        assertThat(start).as("缺少 %s 的建表语句", table).isNotNegative();
        return sql.substring(start, sql.indexOf(';', start));
    }

    private static String render(TemplateContext.DatabaseType databaseType) throws IOException {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        TemplateMessages.apply(configuration, "zh");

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
        context.addCustomProperty("businessTables", List.of("t_product"));
        context.addCustomProperty("devDatabaseEmbedded", databaseType == TemplateContext.DatabaseType.H2);
        return new TemplateRenderer(configuration).renderProjectTemplate("init-data.sql.ftl", context);
    }
}
