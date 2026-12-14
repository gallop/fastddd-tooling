package com.gallop.fastddd.maven.plugin;

import com.gallop.fastddd.maven.plugin.CannedMetadataDriver.CannedTable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code generate-doc} 在 SQL Server 上的行为。
 *
 * <p>历史缺陷有两个。一、读表清单时边遍历边提取，提取单表又要读一次表清单；SQL Server 驱动复用读表清单的语句，
 * 再读一次就把前一个结果集关掉了，整个目标以「结果集已关闭」失败。从 1.0.8 起就是这样，MySQL、PostgreSQL
 * 驱动不复用语句，所以只在 SQL Server 上暴露。二、URL 里不写 {@code databaseName} 时连接落在系统库 {@code master}
 * 里，master 里的系统表被当成业务表写进了文档。</p>
 *
 * @author gallop
 * @since 2026-12-13
 */
class FastDocMojoSqlServerTest {

    private static final String CURRENT = CannedMetadataDriver.DEFAULT_CATALOG;

    @TempDir
    Path tempDir;

    @AfterEach
    void resetCannedTables() {
        CannedMetadataDriver.reset();
    }

    // ==================== 读表清单：先读完，再逐表提取 ====================

    @Test
    void everyTableIsDocumentedWhenTheDriverReusesTheTableListStatement() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "dbo", "t_order"),
                CannedTable.simple(CURRENT, "dbo", "sys_user"),
                CannedTable.simple(CURRENT, "sales", "order_item"));
        assertEquals(List.of("order_item", "sys_user", "t_order"), documentedTables(mojo(CannedMetadataDriver.URL, false)),
                "表清单要先读完再逐表提取：遍历途中再读一次表清单，SQL Server 驱动会关掉正在遍历的结果集");
    }

    @Test
    void aSingleTableIsDocumentedWhenTheDriverReusesTheTableListStatement() throws Exception {
        CannedMetadataDriver.serve(CannedTable.simple(CURRENT, "dbo", "t_order"));
        assertEquals(List.of("t_order"), documentedTables(mojo(CannedMetadataDriver.URL, false)));
    }

    // ==================== 用户库自带的系统表 ====================

    @Test
    void systemTablesThatSqlServerKeepsInsideAUserDatabaseAreLeftOut() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "dbo", "t_order"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_action_map"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_event_map"));
        assertEquals(List.of("t_order"), documentedTables(mojo(CannedMetadataDriver.URL, false)),
                "每个用户库的 sys schema 里都有系统表，按所在的 schema 判断，不写进文档");
    }

    // ==================== 不写 databaseName：连接落在 master 里 ====================

    @Test
    void systemDatabasesAreLeftOutEvenWhenTheConnectionLandsInThem() throws Exception {
        // SQL Server 的 URL 不写 databaseName 时，连接落在 master 里
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.connectsTo("master");
        CannedMetadataDriver.serve(
                CannedTable.simple("master", "dbo", "MSreplication_options"),
                CannedTable.simple("master", "dbo", "spt_monitor"));
        assertEquals(List.of(), documentedTables(mojo(CannedMetadataDriver.SQL_SERVER_URL, false)),
                "master 里的表都是系统表，不能写进文档");
    }

    @Test
    void warningTellsToAddDatabaseNameWhenTheSqlServerUrlNamesNoDatabase() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.connectsTo("master");
        CannedMetadataDriver.serve(CannedTable.simple("master", "dbo", "spt_monitor"));
        FastDocMojo mojo = mojo(CannedMetadataDriver.SQL_SERVER_URL, false);

        mojo.execute();

        assertTrue(warnings(mojo).stream().anyMatch(line -> line.contains("没有可生成文档的表")
                && line.contains("databaseName")), "要提示在 URL 里写 databaseName: " + warnings(mojo));
    }

    @Test
    void noDatabaseNameHintWhenTheSqlServerUrlNamesItsDatabase() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.connectsTo("shop");
        CannedMetadataDriver.serve(CannedTable.simple("shop", "sys", "trace_xe_action_map"));
        FastDocMojo mojo = mojo(CannedMetadataDriver.SQL_SERVER_URL.replace(";encrypt=false",
                ";databaseName=shop;encrypt=false"), false);

        mojo.execute();

        assertTrue(warnings(mojo).stream().anyMatch(line -> line.contains("没有可生成文档的表")),
                "库里只有系统表时照常告警: " + warnings(mojo));
        assertTrue(warnings(mojo).stream().noneMatch(line -> line.contains("databaseName")),
                "URL 里写了库名就不带这条提示: " + warnings(mojo));
    }

    @Test
    void noDatabaseNameHintOnOtherDatabases() throws Exception {
        CannedMetadataDriver.serve(CannedTable.simple(CURRENT, "sys", "sysrowsets"));
        FastDocMojo mojo = mojo(CannedMetadataDriver.URL, false);

        mojo.execute();

        assertTrue(warnings(mojo).stream().anyMatch(line -> line.contains("没有可生成文档的表")),
                "库里只有系统表时照常告警: " + warnings(mojo));
        assertTrue(warnings(mojo).stream().noneMatch(line -> line.contains("databaseName")),
                "SQL Server 之外的数据库不带这条提示: " + warnings(mojo));
    }

    @Test
    void systemDatabasesAreWrittenWhenIncludeSystemTablesIsSet() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.connectsTo("master");
        CannedMetadataDriver.serve(CannedTable.simple("master", "dbo", "spt_monitor"));
        assertEquals(List.of("spt_monitor"), documentedTables(mojo(CannedMetadataDriver.SQL_SERVER_URL, true)),
                "fastdoc.includeSystemTables=true 时照常写");
    }

    @Test
    void aDatabaseCalledMasterIsStillDocumentedOnOtherProducts() throws Exception {
        // master、model 是常见的库名，只有 SQL Server 的才是系统库
        CannedMetadataDriver.connectsTo("master");
        CannedMetadataDriver.serve(CannedTable.simple("master", null, "t_order"));
        assertEquals(List.of("t_order"), documentedTables(mojo(CannedMetadataDriver.URL, false)),
                "别的数据库里叫 master 的库照常写文档");
    }

    // ==================== helpers ====================

    private FastDocMojo mojo(String url, boolean includeSystemTables) throws Exception {
        FastDocMojo mojo = new FastDocMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "url", url);
        MojoFields.set(mojo, "username", "sa");
        MojoFields.set(mojo, "password", "");
        MojoFields.set(mojo, "driverClassName", CannedMetadataDriver.class.getName());
        MojoFields.set(mojo, "outputDir", tempDir.resolve("fastdoc").toString());
        MojoFields.set(mojo, "format", "html");
        MojoFields.set(mojo, "title", "ut");
        MojoFields.set(mojo, "version", "1");
        MojoFields.set(mojo, "generateSeparateTableDocs", true);
        MojoFields.set(mojo, "includeSystemTables", includeSystemTables);
        return mojo;
    }

    private static List<String> warnings(FastDocMojo mojo) {
        return ((RecordingLog) mojo.getLog()).warnings;
    }

    /** 执行 mojo，返回写出了表文档的表名（按字母序）。 */
    private List<String> documentedTables(FastDocMojo mojo) throws Exception {
        mojo.execute();
        Path dir = tempDir.resolve("fastdoc");
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(path -> path.getFileName().toString())
                    .filter(name -> name.startsWith("table_") && name.endsWith(".html"))
                    .map(name -> name.replaceFirst("^table_(.*)_\\d{8}_\\d{6}\\.html$", "$1"))
                    .sorted()
                    .toList();
        }
    }
}
