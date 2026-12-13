package com.gallop.fastddd.maven.plugin;

import com.gallop.fastddd.codegen.config.DatabaseConfig;
import com.gallop.fastddd.codegen.service.DatabaseMetadataService;
import com.gallop.fastddd.common.model.TableMetadata;
import com.gallop.fastddd.maven.plugin.CannedMetadataDriver.CannedTable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code generate-doc} 与 {@code generate-code} 对「哪些是系统表」的判断必须一致。
 *
 * <p>两个目标各有一份规则（{@code fastdoc-fastdoc-core} 与 {@code fastddd-code-generator} 之间没有依赖，
 * 规则不能共用一个类），这里用同一组预置表把两边钉在一起：一份改了、另一份没改，测试就失败。</p>
 *
 * @author gallop
 * @since 2026-12-13
 */
class SystemTablesAgreeBetweenGoalsTest {

    private static final String CURRENT = CannedMetadataDriver.DEFAULT_CATALOG;

    @TempDir
    Path tempDir;

    @AfterEach
    void resetCannedTables() {
        CannedMetadataDriver.reset();
    }

    @Test
    void bothGoalsTakeTheSameTablesForSystemTables() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "dbo", "t_order"),
                CannedTable.simple(CURRENT, "dbo", "sys_user"),
                CannedTable.simple(CURRENT, "sales", "order_item"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_action_map"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_event_map"),
                CannedTable.simple(CURRENT, "INFORMATION_SCHEMA", "TABLES"),
                CannedTable.simple("my_ddd", "dbo", "t_product"));

        assertEquals(List.of("order_item", "sys_user", "t_order"), codeTables(), "generate-code 读到的表");
        assertEquals(List.of("order_item", "sys_user", "t_order"), docTables(), "generate-doc 写出文档的表");
    }

    @Test
    void bothGoalsTakeSystemDatabasesOfSqlServerForSystemTablesEvenWhenConnectedToThem() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.connectsTo("master");
        CannedMetadataDriver.serve(
                CannedTable.simple("master", "dbo", "MSreplication_options"),
                CannedTable.simple("master", "dbo", "spt_monitor"));

        assertEquals(List.of(), codeTables(), "generate-code 读到的表");
        assertEquals(List.of(), docTables(), "generate-doc 写出文档的表");
    }

    private static List<String> codeTables() {
        DatabaseConfig databaseConfig = new DatabaseConfig();
        databaseConfig.setUrl(CannedMetadataDriver.URL);
        databaseConfig.setUsername("sa");
        databaseConfig.setPassword("");
        databaseConfig.setDriverClassName(CannedMetadataDriver.class.getName());
        return new DatabaseMetadataService(databaseConfig).getAllTables().stream()
                .map(TableMetadata::getTableName).sorted().toList();
    }

    private List<String> docTables() throws Exception {
        FastDocMojo mojo = new FastDocMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "url", CannedMetadataDriver.URL);
        MojoFields.set(mojo, "username", "sa");
        MojoFields.set(mojo, "password", "");
        MojoFields.set(mojo, "driverClassName", CannedMetadataDriver.class.getName());
        MojoFields.set(mojo, "outputDir", tempDir.resolve("fastdoc").toString());
        MojoFields.set(mojo, "format", "html");
        MojoFields.set(mojo, "title", "ut");
        MojoFields.set(mojo, "version", "1");
        MojoFields.set(mojo, "generateSeparateTableDocs", true);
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
