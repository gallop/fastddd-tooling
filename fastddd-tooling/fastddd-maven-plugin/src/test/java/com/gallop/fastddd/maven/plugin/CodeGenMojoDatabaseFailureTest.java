package com.gallop.fastddd.maven.plugin;

import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code generate-code} / {@code generate-doc}：连不上数据库或指定的表不存在时必须构建失败（Tooling 1.0.8）。
 *
 * <p>历史缺陷：指定 {@code codegen.tables} 时，连接失败与缺表都只逐表 WARNING，
 * 随后以「没有找到任何表，跳过代码生成」收尾——BUILD SUCCESS 且零产物（gallop/fastddd-framework#8）。
 * 未指定 tables 时虽会失败，但消息只有「代码生成失败」。</p>
 *
 * <p>新规则：</p>
 * <ul>
 *   <li>连不上数据库 → {@link MojoFailureException}，消息含从 JDBC URL 解析的 host / port / database
 *       与底层原因，绝不含密码；</li>
 *   <li>指定 tables 且至少一张不存在 → {@link MojoFailureException}，列出缺失的表名与库内实际表名
 *       （最多 50 个，另给总数）；</li>
 *   <li>其余行为不变（例如未指定 tables = 全部表；指定表全部存在则正常生成）。</li>
 * </ul>
 *
 * <p>缺表用例经 {@link CannedMetadataDriver}（不连库的测试驱动）走完整的 Mojo 路径；
 * 连接失败用例用真实 MySQL 驱动连本机回环地址上一个关闭的端口。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class CodeGenMojoDatabaseFailureTest {

    /** 18499：本机回环地址上关闭的端口（约定 18497–18499 归本任务使用）。 */
    private static final String CLOSED_PORT_URL =
            "jdbc:mysql://127.0.0.1:18499/codegen_ut?connectTimeout=2000&socketTimeout=2000";

    /** 不得出现在任何失败消息里的密码。 */
    private static final String PASSWORD = "ut-secret-7f3a9c";

    @TempDir
    Path tempDir;

    @AfterEach
    void resetCannedTables() {
        CannedMetadataDriver.reset();
    }

    // ==================== 连接失败 ====================

    @Test
    void connectionFailureWithoutTablesFailsTheBuildWithHostPortAndWithoutPassword() throws Exception {
        CodeGenMojo mojo = codeGenMojo(CLOSED_PORT_URL, null, null);

        MojoFailureException failure = assertThrows(MojoFailureException.class, mojo::execute,
                "连不上数据库必须构建失败（历史：消息只有「代码生成失败」）");
        assertConnectionMessage(failure);
    }

    @Test
    void connectionFailureWithTablesFailsTheBuildInsteadOfWarningAndSuccess() throws Exception {
        // 历史缺陷原形：指定 tables → 逐表 WARNING「获取表 user 的元数据失败: null」→ BUILD SUCCESS 零产物
        CodeGenMojo mojo = codeGenMojo(CLOSED_PORT_URL, null, "t_user");

        MojoFailureException failure = assertThrows(MojoFailureException.class, mojo::execute,
                "指定 tables 时连不上数据库也必须构建失败，不得降级为 WARNING");
        assertConnectionMessage(failure);
    }

    @Test
    void generateDocConnectionFailureFailsTheBuildWithHostPortAndWithoutPassword() throws Exception {
        FastDocMojo mojo = new FastDocMojo();
        RecordingLog log = new RecordingLog();
        mojo.setLog(log);
        MojoFields.set(mojo, "url", CLOSED_PORT_URL);
        MojoFields.set(mojo, "username", "sa");
        MojoFields.set(mojo, "password", PASSWORD);
        MojoFields.set(mojo, "driverClassName", null);
        MojoFields.set(mojo, "outputDir", tempDir.resolve("fastdoc").toString());
        MojoFields.set(mojo, "title", "ut");
        MojoFields.set(mojo, "version", "1");

        MojoFailureException failure = assertThrows(MojoFailureException.class, mojo::execute,
                "generate-doc 连不上数据库必须构建失败");
        assertConnectionMessage(failure);
    }

    // ==================== 指定表不存在 ====================

    @Test
    void missingRequestedTableFailsTheBuildListingRealTables() throws Exception {
        CodeGenMojo mojo = cannedMojo("does_not_exist,t_missing");

        MojoFailureException failure = assertThrows(MojoFailureException.class, mojo::execute,
                "指定的表不存在必须构建失败（历史：WARNING + BUILD SUCCESS）");
        String message = failure.getMessage();
        assertTrue(message.contains("does_not_exist") && message.contains("t_missing"),
                "须列出全部缺失的表名: " + message);
        assertTrue(message.contains("t_order") && message.contains("t_user"),
                "须列出库内实际表名: " + message);
        assertTrue(message.contains("共 2 张"), "须给出实际表总数: " + message);
    }

    @Test
    void missingTableListingIsCappedAtFiftyNamesButKeepsTheTotal() throws Exception {
        String[] names = IntStream.range(0, 60).mapToObj(i -> String.format("t_%03d", i)).toArray(String[]::new);
        CannedMetadataDriver.serveSimpleTables(names);
        CodeGenMojo mojo = cannedMojo("nope");

        MojoFailureException failure = assertThrows(MojoFailureException.class, mojo::execute);
        String message = failure.getMessage();
        assertTrue(message.contains("共 60 张") && message.contains("前 50 张"),
                "超过 50 张时须给出总数并说明只列前 50 个: " + message);
        assertTrue(message.contains("t_000") && message.contains("t_049"), message);
        assertTrue(!message.contains("t_050") && !message.contains("t_059"),
                "第 51 个及之后的表名不得列出: " + message);
    }

    @Test
    void allRequestedTablesPresentProceedsWithGeneration() throws Exception {
        CodeGenMojo mojo = cannedMojo("t_user,t_order");

        mojo.execute();

        Path backend = tempDir.resolve("generated-sources/fastddd/backend/src/main/java/com/example/canned");
        assertTrue(Files.isRegularFile(backend.resolve("entity/User.java")), "t_user 的代码应已生成");
        assertTrue(Files.isRegularFile(backend.resolve("entity/Order.java")), "t_order 的代码应已生成");
        List<String> warnings = ((RecordingLog) mojo.getLog()).warnings;
        assertTrue(warnings.stream().noneMatch(w -> w.contains("不存在") || w.contains("没有找到任何表")),
                "全部表存在时不得出现缺表/无表告警: " + warnings);
    }

    // ==================== 辅助 ====================

    private CodeGenMojo codeGenMojo(String url, String driverClassName, String tables) throws Exception {
        CodeGenMojo mojo = new CodeGenMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "url", url);
        MojoFields.set(mojo, "username", "sa");
        MojoFields.set(mojo, "password", PASSWORD);
        MojoFields.set(mojo, "driverClassName", driverClassName);
        MojoFields.set(mojo, "basePackage", "com.example.canned");
        MojoFields.set(mojo, "outputDir", tempDir.resolve("generated-sources/fastddd").toString());
        MojoFields.set(mojo, "moduleName", "canned-app");
        MojoFields.set(mojo, "tablePrefix", "t_");
        MojoFields.set(mojo, "tables", tables);
        return mojo;
    }

    private CodeGenMojo cannedMojo(String tables) throws Exception {
        return codeGenMojo(CannedMetadataDriver.URL, CannedMetadataDriver.class.getName(), tables);
    }

    private static void assertConnectionMessage(MojoFailureException failure) {
        String message = failure.getMessage();
        assertTrue(message.contains("host=127.0.0.1") && message.contains("port=18499")
                && message.contains("database=codegen_ut"), "须含主机/端口/库名: " + message);
        assertTrue(!message.contains(PASSWORD), "失败消息不得含密码: " + message);
        assertTrue(!message.contains(CLOSED_PORT_URL), "失败消息不得回显 JDBC URL 原文: " + message);
        // 异常链上的任何消息也不得带出密码
        for (Throwable t = failure; t != null; t = t.getCause()) {
            assertTrue(t.getMessage() == null || !t.getMessage().contains(PASSWORD),
                    "异常链不得带出密码: " + t);
        }
    }
}
