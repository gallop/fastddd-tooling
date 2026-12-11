package com.gallop.fastddd.maven.plugin;

import com.gallop.fastddd.codegen.config.DatabaseConfig;
import com.gallop.fastddd.codegen.service.DatabaseMetadataService;
import com.gallop.fastddd.common.model.TableMetadata;
import com.gallop.fastddd.maven.plugin.CannedMetadataDriver.CannedTable;
import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code generate-code} 只读 JDBC URL 里那个库的表。
 *
 * <p>历史缺陷：读表时不带库（catalog 为 null），MySQL、SQL Server 驱动会把同一台服务器上其他库的表
 * 一并返回。后果有两个：不指定 {@code codegen.tables} 时会替别的库的表生成代码；
 * 缺表提示里的「该数据库共 N 张表」把别的库的表也列出来。</p>
 *
 * @author gallop
 * @since 2026-12-11
 */
class CodeGenTableScopeTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void resetCannedTables() {
        CannedMetadataDriver.reset();
    }

    @Test
    void allTablesAreReadFromTheConnectedDatabaseOnly() {
        CannedMetadataDriver.serve(
                CannedTable.simple(CannedMetadataDriver.DEFAULT_CATALOG, null, "t_order"),
                CannedTable.simple("my_ddd", null, "sys_user"));

        List<String> tableNames = metadataService(null).getAllTables().stream()
                .map(TableMetadata::getTableName)
                .toList();

        assertEquals(List.of("t_order"), tableNames, "别的库的表不能当成当前库的表");
    }

    @Test
    void configuredCatalogStillWinsOverTheConnectedOne() {
        CannedMetadataDriver.serve(
                CannedTable.simple(CannedMetadataDriver.DEFAULT_CATALOG, null, "t_order"),
                CannedTable.simple("my_ddd", null, "sys_user"));

        List<String> tableNames = metadataService("my_ddd").getAllTables().stream()
                .map(TableMetadata::getTableName)
                .toList();

        assertEquals(List.of("sys_user"), tableNames, "显式配置的 catalog 优先于连接的当前库");
    }

    @Test
    void missingTableMessageCountsTablesOfTheConnectedDatabaseOnly() throws Exception {
        CannedMetadataDriver.serve(
                CannedTable.simple(CannedMetadataDriver.DEFAULT_CATALOG, null, "t_order"),
                CannedTable.simple(CannedMetadataDriver.DEFAULT_CATALOG, null, "t_user"),
                CannedTable.simple("my_ddd", null, "sys_user"),
                CannedTable.simple("my_ddd", null, "sys_role"));

        MojoFailureException failure = assertThrows(MojoFailureException.class,
                () -> codeGenMojo("t_missing").execute());

        String message = failure.getMessage();
        assertTrue(message.contains("共 2 张"), "缺表提示里的表总数只能算当前库: " + message);
        assertTrue(message.contains("t_order") && message.contains("t_user"), message);
        assertTrue(!message.contains("sys_user") && !message.contains("sys_role"),
                "别的库的表不能出现在当前库的表清单里: " + message);
    }

    @Test
    void tablesOfEveryDatabaseAreReadWhenTheUrlNamesNoDatabase() {
        // MySQL 驱动在 URL 里没有库名时，Connection#getCatalog() 返回空串
        CannedMetadataDriver.connectsTo(CannedMetadataDriver.NO_DATABASE);
        CannedMetadataDriver.serve(
                CannedTable.simple(CannedMetadataDriver.DEFAULT_CATALOG, null, "t_order"),
                CannedTable.simple("my_ddd", null, "t_invoice"));

        List<String> tableNames = metadataService(null).getAllTables().stream()
                .map(TableMetadata::getTableName)
                .toList();

        assertEquals(List.of("t_order", "t_invoice"), tableNames,
                "URL 里没有库名时不限库，和 1.0.8 一样；把空串当成库名会一张表都读不到");
    }

    @Test
    void configuredSchemaIsStillAppliedWhenReadingTables() {
        CannedMetadataDriver.serve(
                CannedTable.simple(CannedMetadataDriver.DEFAULT_CATALOG, "public", "t_order"),
                CannedTable.simple(CannedMetadataDriver.DEFAULT_CATALOG, "audit", "t_order"));

        List<String> tableNames = metadataService(null, "public").getAllTables().stream()
                .map(TableMetadata::getTableName)
                .toList();

        assertEquals(List.of("t_order"), tableNames, "显式配置的 schema 仍然生效");
    }

    private static DatabaseMetadataService metadataService(String catalog) {
        return metadataService(catalog, null);
    }

    private static DatabaseMetadataService metadataService(String catalog, String schema) {
        DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setUrl(CannedMetadataDriver.URL);
        databaseConfig.setUsername("sa");
        databaseConfig.setPassword("");
        databaseConfig.setDriverClassName(CannedMetadataDriver.class.getName());
        databaseConfig.setCatalog(catalog);
        databaseConfig.setSchema(schema);
        return new DatabaseMetadataService(databaseConfig);
    }

    private CodeGenMojo codeGenMojo(String tables) throws Exception {
        CodeGenMojo mojo = new CodeGenMojo();
        RecordingLog log = new RecordingLog();
        mojo.setLog(log);
        MojoFields.set(mojo, "url", CannedMetadataDriver.URL);
        MojoFields.set(mojo, "username", "sa");
        MojoFields.set(mojo, "password", "");
        MojoFields.set(mojo, "driverClassName", CannedMetadataDriver.class.getName());
        MojoFields.set(mojo, "basePackage", "com.example.canned");
        MojoFields.set(mojo, "outputDir", tempDir.resolve("generated-sources/fastddd").toString());
        MojoFields.set(mojo, "moduleName", "canned-app");
        MojoFields.set(mojo, "tablePrefix", "t_");
        MojoFields.set(mojo, "tables", tables);
        return mojo;
    }
}
