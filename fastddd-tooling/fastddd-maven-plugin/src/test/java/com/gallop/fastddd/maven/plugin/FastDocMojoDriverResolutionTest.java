package com.gallop.fastddd.maven.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code generate-doc} 无需 {@code -Dfastdoc.driverClassName} 即可工作（Tooling 1.0.8，gallop/fastddd-framework#8）。
 *
 * <p>与 {@link CodeGenMojoDriverResolutionTest} 同形：{@code FastDocMojo} 旧实现同样把 null 写进
 * {@code HikariConfig}，自动检测发生在连接池创建之后，从未回写（Hikari 内部 {@code Class.forName(null)}
 * 抛 NullPointerException）。本测试断言最终组装出的连接池配置。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class FastDocMojoDriverResolutionTest {

    /**
     * 显式值取一个真实可加载、且与任何自动检测结果都不同的驱动类：
     * {@code HikariConfig#setDriverClassName} 会立即加载该类，不存在的类名会让 Hikari 自己抛异常。
     */
    private static final String EXPLICIT_DRIVER = CannedMetadataDriver.class.getName();

    /**
     * 只覆盖插件运行期自带驱动的数据库：{@code HikariConfig#setDriverClassName} 会立即加载驱动类，
     * 而插件没有随包分发 H2 驱动（既有现状，非本次修复范围），H2 URL 无法经连接池配置断言。
     */
    static Stream<Arguments> supportedUrls() {
        return CodeGenMojoDriverResolutionTest.supportedUrls()
                .filter(args -> !"org.h2.Driver".equals(args.get()[1]));
    }

    private static FastDocMojo mojo(String url, String driverClassName) throws Exception {
        FastDocMojo mojo = new FastDocMojo();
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
        FastDocMojo mojo = mojo(url, null);

        assertEquals(expectedDriver, mojo.buildHikariConfig().getDriverClassName(),
                "未指定 driverClassName 时，连接池配置必须写入按 URL 自动检测到的驱动");
    }

    @ParameterizedTest(name = "{0} -> explicit instead of {1}")
    @MethodSource("supportedUrls")
    void explicitDriverClassNameIsKept(String url, String detectedDriver) throws Exception {
        FastDocMojo mojo = mojo(url, EXPLICIT_DRIVER);

        assertEquals(EXPLICIT_DRIVER, mojo.buildHikariConfig().getDriverClassName(),
                "显式指定的 driverClassName 必须优先于自动检测");
    }

    @Test
    void blankDriverClassNameFallsBackToDetection() throws Exception {
        FastDocMojo mojo = mojo("jdbc:mysql://127.0.0.1:18497/fastdoc_ut", "   ");

        assertEquals("com.mysql.cj.jdbc.Driver", mojo.buildHikariConfig().getDriverClassName(),
                "空白 driverClassName 等同于未指定，不得把空白串写入连接池配置");
    }

    @Test
    void explicitDriverClassNameNeverOverwrittenByNullField() throws Exception {
        FastDocMojo mojo = mojo("jdbc:mysql://127.0.0.1:18497/fastdoc_ut", null);

        assertTrue(mojo.buildHikariConfig().getDriverClassName() != null
                        && !mojo.buildHikariConfig().getDriverClassName().isBlank(),
                "写入连接池配置的驱动类名恒非 null/空白");
    }
}
