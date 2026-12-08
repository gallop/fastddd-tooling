package com.gallop.fastddd.maven.plugin;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 插件 README（中英文）的配置说明契约（Tooling 1.0.8）。
 *
 * <p>README 里的片段与参数说明是使用者唯一的配置参考，四处漂移都在这里守住：</p>
 * <ul>
 *   <li>插件声明片段的版本字面量：中英文、所有片段同一个版本，且不是从未发布到 Maven Central
 *       的 {@code 1.0.0}（不锁定具体版本号——发版时的全量替换不必改这里）。</li>
 *   <li>{@code tables} 写的是真实表名，{@code tablePrefix} 不会被拼到前面
 *       （{@code tables=user} 找不到 {@code sys_user}）。</li>
 *   <li>插件自带 MySQL / PostgreSQL / Oracle / SQL Server 的 JDBC 驱动；其他数据库（如 H2）要把
 *       驱动加到插件的 {@code <dependencies>} 下。</li>
 *   <li>{@code driverClassName} 可选（按 JDBC URL 检测）；数据库连不上或 {@code tables} 指定了
 *       不存在的表时构建失败，而不是只打印警告。</li>
 * </ul>
 *
 * @author gallop
 * @since 1.0.8
 */
class PluginReadmeContractTest {

    private static final List<String> READMES = List.of("README.md", "README.zh-CN.md");

    /** README 片段里 fastddd-maven-plugin 声明的版本字面量（多行 DOTALL 匹配）。 */
    private static final Pattern PLUGIN_VERSION = Pattern.compile(
            "fastddd-maven-plugin</artifactId>\\s*<version>([^<]+)</version>", Pattern.DOTALL);

    @Test
    void readmeSnippetsUseOneCurrentPluginVersion() throws IOException {
        for (String name : READMES) {
            List<String> versions = pluginVersions(readme(name));
            assertFalse(versions.isEmpty(), name + " 须包含插件声明片段");
            assertTrue(versions.stream().noneMatch("1.0.0"::equals),
                    name + " 不得残留未发布到 Maven Central 的 1.0.0，实际: " + versions);
            assertEquals(1, versions.stream().distinct().count(),
                    name + " 所有片段须使用同一个插件版本，实际: " + versions);
        }
    }

    @Test
    void readmeStatesTablesTakesRealTableNamesAndTablePrefixIsNotPrepended() throws IOException {
        for (String name : READMES) {
            String readme = readme(name);
            assertTrue(readme.contains("tables=user") && readme.contains("tables=sys_user"),
                    name + " 须说明 tables 写真实表名：tables=user 找不到 sys_user");
            assertTrue(readme.contains("tablePrefix"), name + " 须提到 tablePrefix");
        }
    }

    @Test
    void readmeStatesBundledDriversAndPluginDependencyForOthers() throws IOException {
        for (String name : READMES) {
            String readme = readme(name);
            for (String token : List.of("MySQL", "PostgreSQL", "Oracle", "SQL Server", "H2", "<dependencies>")) {
                assertTrue(readme.contains(token), name + " 须说明自带驱动与插件 <dependencies> 的写法，缺: " + token);
            }
        }
    }

    @Test
    void readmeStatesUrlBasedDriverDetectionAndBuildFailureOnUnreachableDatabaseOrUnknownTable() throws IOException {
        String en = readme("README.md");
        assertTrue(en.contains("detected from the JDBC URL"), "英文 README 须说明 driverClassName 按 JDBC URL 检测");
        assertTrue(en.contains("fails the build"), "英文 README 须说明连不上数据库 / 表不存在时构建失败");

        String zh = readme("README.zh-CN.md");
        assertTrue(zh.contains("按 JDBC URL 自动检测"), "中文 README 须说明 driverClassName 按 JDBC URL 检测");
        assertTrue(zh.contains("构建失败"), "中文 README 须说明连不上数据库 / 表不存在时构建失败");
    }

    // ==================== 辅助 ====================

    private static String readme(String name) throws IOException {
        return Files.readString(Path.of(name), StandardCharsets.UTF_8);
    }

    private static List<String> pluginVersions(String readme) {
        List<String> versions = new ArrayList<>();
        Matcher matcher = PLUGIN_VERSION.matcher(readme);
        while (matcher.find()) {
            versions.add(matcher.group(1).trim());
        }
        return versions;
    }
}
