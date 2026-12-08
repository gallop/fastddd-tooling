package com.gallop.fastddd.maven.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code generate-code} 无需 {@code -Dcodegen.driverClassName} 即可工作（Tooling 1.0.8，gallop/fastddd-framework#8）。
 *
 * <p>历史缺陷：{@code initializeServices()} 先把 {@code driverClassName} 字段（参数缺省时为 null）
 * 写进 {@code DatabaseConfig}，覆盖了配置类自带的默认值；随后的自动检测发生在
 * {@code validateParameters()} 里，结果从未回写——最终 {@code Class.forName(null)} 抛
 * NullPointerException（指定 {@code codegen.tables} 时降级为 WARNING + BUILD SUCCESS 零产物）。</p>
 *
 * <p>本测试直接断言最终组装出的数据库配置：未指定驱动时写入自动检测结果（覆盖全部已支持前缀），
 * 显式指定时保留显式值，空白值视为未指定。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class CodeGenMojoDriverResolutionTest {

    /** 现有自动检测支持的全部 URL 前缀及期望驱动。 */
    static Stream<Arguments> supportedUrls() {
        return Stream.of(
                Arguments.of("jdbc:mysql://127.0.0.1:18497/codegen_ut", "com.mysql.cj.jdbc.Driver"),
                Arguments.of("jdbc:postgresql://127.0.0.1:18497/codegen_ut", "org.postgresql.Driver"),
                Arguments.of("jdbc:oracle:thin:@//127.0.0.1:18497/ORCL", "oracle.jdbc.OracleDriver"),
                Arguments.of("jdbc:sqlserver://127.0.0.1:18497;databaseName=codegen_ut",
                        "com.microsoft.sqlserver.jdbc.SQLServerDriver"),
                Arguments.of("jdbc:h2:mem:codegen_ut", "org.h2.Driver"));
    }

    private static CodeGenMojo mojo(String url, String driverClassName) throws Exception {
        CodeGenMojo mojo = new CodeGenMojo();
        RecordingLog log = new RecordingLog();
        mojo.setLog(log);
        MojoFields.set(mojo, "url", url);
        MojoFields.set(mojo, "username", "sa");
        MojoFields.set(mojo, "password", "");
        MojoFields.set(mojo, "driverClassName", driverClassName);
        return mojo;
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("supportedUrls")
    void withoutDriverClassNameConfigurationEndsWithDetectedDriver(String url, String expectedDriver)
            throws Exception {
        CodeGenMojo mojo = mojo(url, null);

        assertEquals(expectedDriver, mojo.buildDatabaseConfig().getDriverClassName(),
                "未指定 driverClassName 时，数据库配置必须写入按 URL 自动检测到的驱动");
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("supportedUrls")
    void explicitDriverClassNameIsKept(String url, String detectedDriver) throws Exception {
        CodeGenMojo mojo = mojo(url, "org.example.CustomDriver");

        assertEquals("org.example.CustomDriver", mojo.buildDatabaseConfig().getDriverClassName(),
                "显式指定的 driverClassName 必须优先于自动检测");
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("supportedUrls")
    void blankDriverClassNameFallsBackToDetection(String url, String expectedDriver) throws Exception {
        CodeGenMojo mojo = mojo(url, "   ");

        assertEquals(expectedDriver, mojo.buildDatabaseConfig().getDriverClassName(),
                "空白 driverClassName 等同于未指定，不得把空白串写入配置");
    }

    @Test
    void unknownUrlPrefixFallsBackToMysqlDriverWithWarning() throws Exception {
        CodeGenMojo mojo = mojo("jdbc:unknown://127.0.0.1:18497/x", null);

        assertEquals(JdbcDriverResolver.FALLBACK_DRIVER, mojo.buildDatabaseConfig().getDriverClassName(),
                "无法识别的前缀回退 MySQL 驱动（保持既有行为）");
        assertTrue(((RecordingLog) mojo.getLog()).warnings.contains(JdbcDriverResolver.UNDETECTED_WARNING),
                "无法识别前缀时必须给出告警");
    }

    @Test
    void explicitDriverClassNameNeverOverwrittenByBlankDefault() throws Exception {
        // 参数字段缺省为 null：组装配置不得把 null 写回配置（历史缺陷的直接形）
        CodeGenMojo mojo = mojo("jdbc:mysql://127.0.0.1:18497/codegen_ut", null);

        assertTrue(mojo.buildDatabaseConfig().getDriverClassName() != null
                        && !mojo.buildDatabaseConfig().getDriverClassName().isBlank(),
                "写入配置的驱动类名恒非 null/空白");
    }
}
