package com.gallop.fastddd.maven.plugin;

import com.gallop.fastddd.codegen.config.DatabaseConfig;
import com.gallop.fastddd.codegen.service.DatabaseMetadataService;
import com.gallop.fastddd.common.model.TableMetadata;
import com.gallop.fastddd.maven.plugin.CannedMetadataDriver.CannedTable;
import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code generate-code} 跳过系统表，规则与 {@code generate-doc} 相同：只看表所在的库和 schema，不看表名。
 *
 * <p>历史缺陷：读表时没有这一步。SQL Server 的每个用户库都自带 {@code sys.trace_xe_action_map}、
 * {@code sys.trace_xe_event_map} 两张系统表，不指定 {@code codegen.tables} 时会替它们各生成一套代码，
 * 缺表提示里的「该数据库共 N 张表」也把它们算进去；MySQL 的 URL 不写库名时，{@code mysql} 等系统库里的表
 * 同样会被生成；SQL Server 的 URL 不写 {@code databaseName} 时连到的是 {@code master}，替 master 里的系统表生成代码。</p>
 *
 * @author gallop
 * @since 2026-12-13
 */
class CodeGenSystemTablesTest {

    private static final String CURRENT = CannedMetadataDriver.DEFAULT_CATALOG;

    @TempDir
    Path tempDir;

    @AfterEach
    void resetCannedTables() {
        CannedMetadataDriver.reset();
    }

    // ==================== 用户库自带的系统表 ====================

    @Test
    void tablesThatSqlServerKeepsInsideAUserDatabaseAreLeftOut() {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "dbo", "t_order"),
                CannedTable.simple(CURRENT, "dbo", "sys_user"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_action_map"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_event_map"));
        assertEquals(List.of("sys_user", "t_order"), tableNames(metadataService(null, null)),
                "sys schema 里的是系统表；dbo 里叫 sys_user 的是业务表");
    }

    @Test
    void noCodeIsGeneratedForTablesThatSqlServerKeepsInsideAUserDatabase() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "dbo", "t_order"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_action_map"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_event_map"));
        codeGenMojo(null, CannedMetadataDriver.URL).execute();

        List<String> generated = generatedFiles();
        assertTrue(generated.contains("OrderController.java"), "业务表的代码照常生成: " + generated);
        assertTrue(generated.stream().noneMatch(name -> name.startsWith("TraceXe")),
                "不能替 sys schema 里的系统表生成代码: " + generated);
    }

    @Test
    void missingTableMessageCountsBusinessTablesOnly() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "dbo", "t_order"),
                CannedTable.simple(CURRENT, "sys", "trace_xe_action_map"));
        MojoFailureException failure = assertThrows(MojoFailureException.class,
                () -> codeGenMojo("t_missing", CannedMetadataDriver.URL).execute());
        String message = failure.getMessage();
        assertTrue(message.contains("共 1 张") && message.contains("t_order"), message);
        assertTrue(!message.contains("trace_xe_action_map"), "系统表不能算进当前库的表清单: " + message);
    }

    @Test
    void aTableNamedInCodegenTablesIsGeneratedEvenWhenItIsASystemTable() throws Exception {
        // 点名要的表照常生成，和 fastdoc.includeSystemTables=true 是一个意思；跳过系统表只针对「生成全部表」
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "sys", "trace_xe_action_map"),
                CannedTable.simple(CURRENT, "dbo", "t_order"));
        codeGenMojo("trace_xe_action_map", CannedMetadataDriver.URL).execute();

        List<String> generated = generatedFiles();
        assertTrue(generated.contains("TraceXeActionMapController.java")
                && generated.stream().noneMatch(name -> name.startsWith("Order")), generated.toString());
    }

    // ==================== 系统库 ====================

    @Test
    void tablesInSystemCatalogsAreLeftOutWhenTheUrlNamesNoDatabase() {
        // MySQL 驱动在 URL 里没有库名时，Connection#getCatalog() 返回空串；这时读到的是全部库
        CannedMetadataDriver.connectsTo(CannedMetadataDriver.NO_DATABASE);
        CannedMetadataDriver.serve(
                CannedTable.simple("mysql", null, "innodb_table_stats"),
                CannedTable.simple("information_schema", null, "files"),
                CannedTable.simple(CURRENT, null, "t_order"),
                CannedTable.simple("my_ddd", null, "t_invoice"));
        assertEquals(List.of("t_invoice", "t_order"), tableNames(metadataService(null, null)),
                "系统库里的表不生成代码");
    }

    @Test
    void systemDatabasesAreLeftOutEvenWhenTheConnectionLandsInThem() {
        // SQL Server 的 URL 不写 databaseName 时，连接落在 master 里
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.connectsTo("master");
        CannedMetadataDriver.serve(
                CannedTable.simple("master", "dbo", "MSreplication_options"),
                CannedTable.simple("master", "dbo", "spt_monitor"));
        assertEquals(List.of(), tableNames(metadataService(null, null)), "master 里的表都是系统表");
    }

    @Test
    void warningTellsToAddDatabaseNameWhenNoTableIsLeft() throws Exception {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        CannedMetadataDriver.connectsTo("master");
        CannedMetadataDriver.serve(CannedTable.simple("master", "dbo", "spt_monitor"));
        CodeGenMojo mojo = codeGenMojo(null, CannedMetadataDriver.SQL_SERVER_URL);

        mojo.execute();

        assertEquals(List.of(), generatedFiles(), "不能替 master 里的系统表生成代码");
        List<String> warnings = ((RecordingLog) mojo.getLog()).warnings;
        assertTrue(warnings.stream().anyMatch(line -> line.contains("没有找到任何表") && line.contains("databaseName")),
                "要提示在 URL 里写 databaseName: " + warnings);
    }

    // ==================== 显式指定的库、schema 不算系统库；别的数据库里叫 master 的是普通库 ====================

    @Test
    void anExplicitlyConfiguredCatalogIsNotTreatedAsASystemCatalog() {
        CannedMetadataDriver.connectsTo(CannedMetadataDriver.NO_DATABASE);
        CannedMetadataDriver.serve(
                CannedTable.simple("sys", null, "sys_config"),
                CannedTable.simple("mysql", null, "innodb_table_stats"));
        assertEquals(List.of("sys_config"), tableNames(metadataService("sys", null)),
                "显式配置了 catalog=sys，就是要把这个库里的表生成出来");
    }

    @Test
    void anExplicitlyConfiguredSchemaIsNotTreatedAsASystemSchema() {
        CannedMetadataDriver.serve(
                CannedTable.simple(CURRENT, "sys", "trace_xe_action_map"),
                CannedTable.simple(CURRENT, "dbo", "t_order"));
        assertEquals(List.of("trace_xe_action_map"), tableNames(metadataService(null, "sys")));
    }

    @Test
    void aDatabaseCalledMasterIsStillReadOnOtherProducts() {
        // master、model 是常见的库名，只有 SQL Server 的才是系统库
        CannedMetadataDriver.connectsTo("master");
        CannedMetadataDriver.serve(CannedTable.simple("master", null, "t_order"));
        assertEquals(List.of("t_order"), tableNames(metadataService(null, null)), "别的数据库里叫 master 的库照常生成");
    }

    // ==================== helpers ====================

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

    private static List<String> tableNames(DatabaseMetadataService service) {
        return service.getAllTables().stream().map(TableMetadata::getTableName).sorted().toList();
    }

    private CodeGenMojo codeGenMojo(String tables, String url) throws Exception {
        CodeGenMojo mojo = new CodeGenMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "url", url);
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

    private List<String> generatedFiles() throws Exception {
        Path root = tempDir.resolve("generated-sources/fastddd");
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(root)) {
            return files.map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".java")).sorted().toList();
        }
    }
}
