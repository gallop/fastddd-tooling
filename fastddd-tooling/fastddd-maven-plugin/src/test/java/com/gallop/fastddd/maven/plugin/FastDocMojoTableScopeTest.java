package com.gallop.fastddd.maven.plugin;

import com.gallop.fastddd.maven.plugin.CannedMetadataDriver.CannedColumn;
import com.gallop.fastddd.maven.plugin.CannedMetadataDriver.CannedTable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Types;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code generate-doc} 写哪些表：只写 JDBC URL 里那个库的表；是不是系统表只看表所在的库和 schema，
 * 不看表名；{@code fastdoc.tablePattern}、{@code fastdoc.includeSystemTables} 两个参数生效。
 *
 * <p>历史缺陷有三个：读表时不带库，同一台服务器上别的库的表会被写进这个库的文档，同名的表还会把
 * 两个库的列混在一起；按表名前缀（{@code sys}、{@code user_}、{@code all_} …）把业务表当成系统表跳过，
 * {@code sys_user} 这类表不出现在文档里，构建照样成功；两个参数声明了却没有地方读取。</p>
 *
 * @author gallop
 * @since 2026-12-11
 */
class FastDocMojoTableScopeTest {

    private static final String CURRENT = CannedMetadataDriver.DEFAULT_CATALOG;

    @TempDir
    Path tempDir;

    @AfterEach
    void resetCannedTables() {
        CannedMetadataDriver.reset();
    }

    // ==================== 只写 URL 里那个库的表 ====================

    @Test
    void tablesOfOtherDatabasesOnTheSameServerAreLeftOut() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, null, "t_user"),
                CannedTable.simple(CURRENT, null, "t_order"),
                CannedTable.simple("my_ddd", null, "t_invoice"),
                CannedTable.simple("my_ddd", null, "t_payment"));

        assertEquals(List.of("t_order", "t_user"), documentedTables(mojo(null, false)),
                "文档里只能有连接库里（canned_db）的表");
    }

    @Test
    void sameNamedTableInAnotherDatabaseDoesNotMixItsColumnsIn() throws Exception {
        CannedMetadataDriver.serve(
                new CannedTable(CURRENT, null, "t_user", "用户表",
                        List.of(column("id"), column("username"), column("password")), "id"),
                new CannedTable("other_db", null, "t_user", "用户表",
                        List.of(column("id"), column("username"), column("legacy_flag")), "id"));

        String tableDoc = tableDoc(mojo(null, false), "t_user");

        assertTrue(tableDoc.contains("password"), "当前库 t_user 的列要在文档里");
        assertFalse(tableDoc.contains("legacy_flag"), "别的库里同名表的列不能混进来");
    }

    @Test
    void singleTableLookupDoesNotFallBackToAnotherDatabase() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, null, "t_order"),
                CannedTable.simple("other_db", null, "t_invoice"));

        mojo(null, false).execute();
        // 文档总览里不能出现别的库的表名
        String overview = databaseDoc();
        assertFalse(overview.contains("t_invoice"), "别的库的表不能写进这个库的文档: " + overview);
    }

    // ==================== 系统表：只看库和 schema，不看表名 ====================

    @Test
    void tablesWhoseNameStartsLikeASystemTableAreDocumented() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, null, "sys_user"),
                CannedTable.simple(CURRENT, null, "system_config"),
                CannedTable.simple(CURRENT, null, "user_profile"),
                CannedTable.simple(CURRENT, null, "all_city"),
                CannedTable.simple(CURRENT, null, "t_order"));

        assertEquals(List.of("all_city", "sys_user", "system_config", "t_order", "user_profile"),
                documentedTables(mojo(null, false)), "表名像系统表的业务表也要写进文档");
    }

    @Test
    void tablesInSystemSchemasAreLeftOut() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "pg_catalog", "sql_packages"),
                CannedTable.simple(CURRENT, "sys", "sysrowsets"),
                CannedTable.simple(CURRENT, "public", "sys_user"),
                CannedTable.simple(CURRENT, "public", "t_order"));

        assertEquals(List.of("sys_user", "t_order"), documentedTables(mojo(null, false)),
                "系统 schema 里的表默认不写，业务 schema 里的表照常写");
    }

    @Test
    void tablesInSystemSchemasAreWrittenWhenIncludeSystemTablesIsSet() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "pg_catalog", "sql_packages"),
                CannedTable.simple(CURRENT, "sys", "sysrowsets"),
                CannedTable.simple(CURRENT, "public", "sys_user"),
                CannedTable.simple(CURRENT, "public", "t_order"));

        assertEquals(List.of("sql_packages", "sys_user", "sysrowsets", "t_order"),
                documentedTables(mojo(null, true)),
                "fastdoc.includeSystemTables=true 时系统 schema 里的表也写");
    }

    @Test
    void tablesInSystemCatalogsAreLeftOutWhenTheUrlNamesNoDatabase() throws Exception {
        CannedMetadataDriver.connectsTo(CannedMetadataDriver.NO_DATABASE);
        CannedMetadataDriver.serve(
                CannedTable.simple("mysql", null, "innodb_table_stats"),
                CannedTable.simple("information_schema", null, "files"),
                CannedTable.simple("other_db", null, "t_invoice"),
                CannedTable.simple(CURRENT, null, "t_order"));

        assertEquals(List.of("t_invoice", "t_order"), documentedTables(mojo(null, false)),
                "URL 里没有库名时读到全部库（和 1.0.8 一样），系统库里的表不写");
    }

    // ==================== fastdoc.tablePattern ====================

    @Test
    void tablePatternMatchesNamesWithJdbcWildcards() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, null, "t_order"),
                CannedTable.simple(CURRENT, null, "t_audit_log"),
                CannedTable.simple(CURRENT, null, "t_invoice"));

        assertEquals(List.of("t_audit_log"), documentedTables(mojo(" t_audit% ", false)),
                "带 JDBC 通配符的模式，两端的空白不算表名的一部分");
    }

    @Test
    void tablePatternAcceptsACommaSeparatedListOfExactNames() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, null, "t_order"),
                CannedTable.simple(CURRENT, null, "sys_user"),
                CannedTable.simple(CURRENT, null, "t_audit_log"));

        assertEquals(List.of("sys_user", "t_order"), documentedTables(mojo("t_order, sys_user", false)),
                "逗号分隔的多个模式，不带通配符时按表名匹配");
    }

    @Test
    void tablePatternStillAppliesWhenIncludeSystemTablesIsSet() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "pg_catalog", "sql_packages"),
                CannedTable.simple(CURRENT, "public", "t_order"));

        assertEquals(List.of("sql_packages"), documentedTables(mojo("sql%", true)));
    }

    // ==================== 一张表都没有 ====================

    @Test
    void warnsWhenNoTableIsLeftToDocument() throws Exception {
        RecordingLog log = new RecordingLog();
        FastDocMojo mojo = mojo("no_such_table", false);
        mojo.setLog(log);

        mojo.execute();

        assertTrue(log.warnings.stream().anyMatch(line -> line.contains("没有可生成文档的表")),
                "一张表都没写进文档时要告警: " + log.warnings);
    }

    @Test
    void noWarningWhileThereIsATableToDocument() throws Exception {
        RecordingLog log = new RecordingLog();
        FastDocMojo mojo = mojo(null, false);
        mojo.setLog(log);

        documentedTables(mojo);

        assertTrue(log.warnings.stream().noneMatch(line -> line.contains("没有可生成文档的表")),
                "有表可写时不告警: " + log.warnings);
    }

    // ==================== helpers ====================

    private static CannedColumn column(String name) {
        return CannedColumn.of(name, Types.VARCHAR, "VARCHAR", 64, 0, true, name, "NO");
    }

    private FastDocMojo mojo(String tablePattern, boolean includeSystemTables) throws Exception {
        FastDocMojo mojo = new FastDocMojo();
        RecordingLog log = new RecordingLog();
        mojo.setLog(log);
        MojoFields.set(mojo, "url", CannedMetadataDriver.URL);
        MojoFields.set(mojo, "username", "sa");
        MojoFields.set(mojo, "password", "");
        MojoFields.set(mojo, "driverClassName", CannedMetadataDriver.class.getName());
        MojoFields.set(mojo, "outputDir", tempDir.resolve("fastdoc").toString());
        MojoFields.set(mojo, "format", "html");
        MojoFields.set(mojo, "title", "ut");
        MojoFields.set(mojo, "version", "1");
        MojoFields.set(mojo, "generateSeparateTableDocs", true);
        MojoFields.set(mojo, "includeSystemTables", includeSystemTables);
        MojoFields.set(mojo, "tablePattern", tablePattern);
        return mojo;
    }

    /** 执行 mojo，返回写出了表文档的表名（按字母序）。 */
    private List<String> documentedTables(FastDocMojo mojo) throws Exception {
        mojo.execute();
        try (Stream<Path> files = Files.list(tempDir.resolve("fastdoc"))) {
            return files.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("table_") && name.endsWith(".html"))
                    .map(name -> name.replaceFirst("^table_(.*)_\\d{8}_\\d{6}\\.html$", "$1"))
                    .sorted()
                    .toList();
        }
    }

    private String tableDoc(FastDocMojo mojo, String tableName) throws Exception {
        documentedTables(mojo);
        try (Stream<Path> files = Files.list(tempDir.resolve("fastdoc"))) {
            return files.filter(path -> path.getFileName().toString().startsWith("table_" + tableName + "_"))
                    .map(FastDocMojoTableScopeTest::read)
                    .findFirst()
                    .orElseThrow();
        }
    }

    private String databaseDoc() throws Exception {
        try (Stream<Path> files = Files.list(tempDir.resolve("fastdoc"))) {
            return files.filter(path -> path.getFileName().toString().startsWith("database_"))
                    .map(FastDocMojoTableScopeTest::read)
                    .findFirst()
                    .orElseThrow();
        }
    }

    private static String read(Path path) {
        try {
            return Files.readString(path);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
