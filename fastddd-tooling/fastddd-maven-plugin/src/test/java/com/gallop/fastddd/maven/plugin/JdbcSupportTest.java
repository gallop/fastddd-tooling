package com.gallop.fastddd.maven.plugin;

import org.apache.maven.plugin.MojoFailureException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 失败消息的定位信息与原因提取（{@link JdbcUrls} / {@link JdbcConnectionCheck}）。
 *
 * <p>消息只允许出现从 JDBC URL 解析出的 host / port / database 与底层原因：URL 原文
 * （SQL Server 形态可携带 password 参数）与密码串都不得进入消息。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class JdbcSupportTest {

    // ==================== JdbcUrls ====================

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource(delimiter = '|', value = {
            "jdbc:mysql://127.0.0.1:18497/codegen_e2e?useSSL=false | host=127.0.0.1, port=18497, database=codegen_e2e",
            "jdbc:mysql://db.internal/codegen | host=db.internal, port=3306, database=codegen",
            "jdbc:mysql://db.internal:3307/?useUnicode=true | host=db.internal, port=3307, database=?",
            "jdbc:postgresql://db:5432/app | host=db, port=5432, database=app",
            "jdbc:postgresql://db/app | host=db, port=5432, database=app",
            "jdbc:oracle:thin:@//db:1521/ORCL | host=db, port=1521, database=ORCL",
            "jdbc:oracle:thin:@db:1521:ORCL | host=db, port=1521, database=ORCL",
            "jdbc:oracle:thin:@//db/ORCL | host=db, port=1521, database=ORCL",
            "jdbc:sqlserver://db:1433;databaseName=app;encrypt=false | host=db, port=1433, database=app",
            "jdbc:sqlserver://db;databaseName=app | host=db, port=1433, database=app",
            "jdbc:h2:mem:testdb | host=(mem), port=?, database=testdb",
            "jdbc:h2:tcp://db:9092/~/app | host=db, port=9092, database=~/app"
    })
    void describeExtractsHostPortDatabase(String url, String expected) {
        assertEquals(expected, JdbcUrls.describe(url));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "not-a-jdbc-url", "jdbc:x", "jdbc:"})
    void describeUsesPlaceholdersWhenUrlCannotBeParsed(String url) {
        assertEquals("host=?, port=?, database=?", JdbcUrls.describe(url));
        assertEquals("host=?, port=?, database=?", JdbcUrls.describe(null));
    }

    @Test
    void describeNeverEchoesUrlParameters() {
        String url = "jdbc:sqlserver://db:1433;databaseName=app;user=sa;password=S3cret-PW";
        String description = JdbcUrls.describe(url);

        assertEquals("host=db, port=1433, database=app", description);
        assertFalse(description.contains("S3cret-PW"), "定位串不得带出 URL 参数");
        assertFalse(description.contains("user=sa"), "定位串不得带出 URL 参数");
    }

    @Test
    void noDatabaseNameHintOnlyForASqlServerUrlThatNamesNoDatabase() {
        String hint = JdbcUrls.missingDatabaseNameHint("jdbc:sqlserver://db.internal:1433;encrypt=false");

        assertTrue(hint.contains("databaseName") && hint.contains("master"),
                "提示要说出缺什么、连到了哪里: " + hint);
        assertFalse(hint.contains("db.internal") || hint.contains("1433"), "提示里不带主机和端口: " + hint);
        assertEquals("", JdbcUrls.missingDatabaseNameHint("jdbc:sqlserver://db;databaseName=app"), "写了 databaseName");
        assertEquals("", JdbcUrls.missingDatabaseNameHint("jdbc:sqlserver://db;DatabaseName=app"), "属性名不分大小写");
        assertEquals("", JdbcUrls.missingDatabaseNameHint("jdbc:mysql://db:3306/?useSSL=false"), "别的数据库");
        assertEquals("", JdbcUrls.missingDatabaseNameHint("jdbc:postgresql://db:5432/"), "别的数据库");
        assertEquals("", JdbcUrls.missingDatabaseNameHint("jdbc:h2:mem:testdb"), "别的数据库");
        assertEquals("", JdbcUrls.missingDatabaseNameHint(null), "没有 URL");
        assertEquals("", JdbcUrls.missingDatabaseNameHint("not-a-jdbc-url"), "解析不了的 URL");
    }

    // ==================== JdbcConnectionCheck ====================

    @Test
    void describeCauseTakesTheDeepestSqlExceptionAndCollapsesLines() {
        SQLException root = new SQLNonTransientConnectionException(
                "Could not connect to address=(host=127.0.0.1)(port=18497) : \n  Connection refused");
        SQLException outer = new SQLException("Communications link failure\n\nThe last packet ...", root);
        RuntimeException wrapped = new RuntimeException("获取表元数据失败: t_user", outer);

        assertEquals("Could not connect to address=(host=127.0.0.1)(port=18497) : Connection refused",
                JdbcConnectionCheck.describeCause(wrapped, ""));
    }

    @Test
    void describeCauseFallsBackToRootMessageWithoutSqlException() {
        assertEquals("boom", JdbcConnectionCheck.describeCause(
                new RuntimeException("wrapper", new IllegalStateException("boom")), null));
    }

    @Test
    void describeCauseMasksThePassword() {
        SQLException e = new SQLException("Login failed. Hint: the value is 'ut-secret-7f3a9c' (rejected)");

        String reason = JdbcConnectionCheck.describeCause(e, "ut-secret-7f3a9c");

        assertFalse(reason.contains("ut-secret-7f3a9c"), "原因文本中的密码串必须打码: " + reason);
        assertTrue(reason.contains(JdbcConnectionCheck.MASK), reason);
        assertEquals("Login failed. Hint: the value is 'ut-secret-7f3a9c' (rejected)",
                JdbcConnectionCheck.describeCause(e, ""), "无密码时原样保留");
    }

    @Test
    void cannotConnectMessageCarriesLocationReasonAndNoPassword() {
        MojoFailureException failure = JdbcConnectionCheck.cannotConnect(
                "jdbc:mysql://127.0.0.1:18497/codegen_e2e",
                new SQLException("Access denied for user 'root'@'localhost' (using password: YES)"),
                "whatever");

        assertEquals("无法连接数据库 (host=127.0.0.1, port=18497, database=codegen_e2e): "
                + "Access denied for user 'root'@'localhost' (using password: YES)", failure.getMessage());
    }

    @Test
    void verifyReachableReportsMissingDriverClassAsConnectionFailure() {
        MojoFailureException failure = assertThrows(MojoFailureException.class, () ->
                JdbcConnectionCheck.verifyReachable("org.example.NoSuchDriver",
                        "jdbc:h2:mem:x", "sa", ""));

        assertEquals("无法连接数据库 (host=(mem), port=?, database=x): "
                + "数据库驱动类未找到: org.example.NoSuchDriver", failure.getMessage());
    }
}
