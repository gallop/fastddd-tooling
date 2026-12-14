package com.gallop.fastddd.maven.plugin;

import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code init.idStrategy} 的校验：只接受 AUTO、ASSIGN_ID、INPUT、NONE（不区分大小写），其余值让构建失败并列出可接受的值。
 *
 * <p>历史缺陷：这个参数只做了一次 toUpperCase()，任何值都会写进生成项目的 {@code application.yml}
 * （{@code -Dinit.idStrategy=SEQUENCE} 得到 {@code id-type: sequence}），到运行时才出错。</p>
 *
 * <p>可接受的值与 {@code com.gallop.fastddd.tooling.api.IdStrategy} 是同一份；生成的 README、application.yml 注释
 * 里列的也必须是这一组。MyBatis-Plus 自己的 {@code ASSIGN_UUID} 不接受：生成的示例类主键都是 {@code Long}，
 * 它要求主键是 {@code String}。</p>
 *
 * @author gallop
 * @since 2026-12-13
 */
class InitProjectMojoIdStrategyValidationTest {

    private static final String ACCEPTED = "AUTO, ASSIGN_ID, INPUT, NONE";

    /** 生成的 README 里主键策略表的行：{@code | `ASSIGN_ID` | …}。README 里只有这一张表用大写代码做第一列。 */
    private static final Pattern README_STRATEGY_ROW = Pattern.compile("^\\| `([A-Z_]+)` \\|");

    /** application.yml 注释里出现的主键策略代码。 */
    private static final Pattern YAML_STRATEGY =
            Pattern.compile("(?<![A-Za-z_])(auto|assign_id|input|none|assign_uuid)(?![A-Za-z_])");

    @TempDir
    Path tempDir;

    @ParameterizedTest
    @ValueSource(strings = {"AUTO", "ASSIGN_ID", "INPUT", "NONE"})
    void documentedStrategiesAreAccepted(String idStrategy) throws Exception {
        Path project = generate("ok-" + idStrategy.toLowerCase(Locale.ROOT), idStrategy, null);

        String yml = Files.readString(project.resolve("src/main/resources/application.yml"));
        assertTrue(yml.contains("id-type: ${mybatis-plus.id-type:" + idStrategy.toLowerCase(Locale.ROOT) + "}"),
                "application.yml 的 id-type 默认值随所选策略: " + yml);
        assertTrue(Files.readString(project.resolve("README.md")).contains("**" + idStrategy + "**"),
                "README 写出规范化后的策略");
    }

    @Test
    void lowerCaseAndSurroundingSpacesAreAccepted() throws Exception {
        Path project = generate("ok-lower", " assign_id ", null);

        String yml = Files.readString(project.resolve("src/main/resources/application.yml"));
        assertTrue(yml.contains("id-type: ${mybatis-plus.id-type:assign_id}"), yml);
        assertTrue(Files.readString(project.resolve("README.md")).contains("**ASSIGN_ID**"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"SEQUENCE", "UUID", "ASSIGN_UUID", "", "  "})
    void otherValuesFailTheBuildAndListTheAcceptedOnes(String idStrategy) {
        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> generate("bad", idStrategy, null));

        assertTrue(e.getMessage().contains("init.idStrategy"), e.getMessage());
        assertTrue(e.getMessage().contains(ACCEPTED), "错误信息要列出可接受的值: " + e.getMessage());
        assertTrue(e.getMessage().contains("'" + idStrategy + "'"), "错误信息要写明当前的值: " + e.getMessage());
        try (Stream<Path> generated = Files.list(tempDir)) {
            assertTrue(generated.count() == 0, "构建失败时不该生成任何文件");
        } catch (IOException io) {
            throw new AssertionError("读取输出目录失败: " + tempDir, io);
        }
    }

    /** 生成的注释、README 与校验范围一致：README 的策略表和 application.yml 的注释列的正是可接受的四个。 */
    @Test
    void readmeAndYmlCommentListExactlyTheAcceptedStrategies() throws Exception {
        Set<String> expected = Set.of("AUTO", "ASSIGN_ID", "INPUT", "NONE");

        for (String language : new String[] {"zh", "en"}) {
            Path project = generate("doc-" + language, null, language);

            Set<String> fromReadme = new TreeSet<>();
            for (String line : Files.readAllLines(project.resolve("README.md"))) {
                Matcher row = README_STRATEGY_ROW.matcher(line);
                if (row.find()) {
                    fromReadme.add(row.group(1));
                }
            }
            Set<String> fromYml = new TreeSet<>();
            for (String line : Files.readAllLines(project.resolve("src/main/resources/application.yml"))) {
                if (!line.stripLeading().startsWith("#")) {
                    continue;
                }
                Matcher strategy = YAML_STRATEGY.matcher(line);
                while (strategy.find()) {
                    fromYml.add(strategy.group(1).toUpperCase(Locale.ROOT));
                }
            }
            assertEquals(expected, fromReadme, language + " README 的主键策略表");
            assertEquals(expected, fromYml, language + " application.yml 的注释");
        }
    }

    /**
     * 生成的 README 不把 {@code AUTO} 写成默认：{@code init.idStrategy} 不设时生成的是 {@code ASSIGN_ID}，
     * 当前项目用哪个，README 在策略表的上方单独写了一行。
     */
    @ParameterizedTest
    @ValueSource(strings = {"zh", "en"})
    void readmeDoesNotCallAutoTheDefaultStrategy(String language) throws Exception {
        Path project = generate("doc-auto-" + language, null, language);

        List<String> autoRows = Files.readAllLines(project.resolve("README.md")).stream()
                .filter(line -> line.startsWith("| `AUTO` |"))
                .toList();
        assertEquals(1, autoRows.size(), "README 的主键策略表里有且只有一行 AUTO: " + autoRows);
        assertFalse(autoRows.get(0).contains("默认") || autoRows.get(0).toLowerCase(Locale.ROOT).contains("default"),
                autoRows.get(0));
        assertTrue(Files.readString(project.resolve("README.md")).contains("**ASSIGN_ID**"),
                "不设 idStrategy 时项目用的是 ASSIGN_ID");
    }

    // ==================== 辅助 ====================

    private Path generate(String artifactId, String idStrategy, String language) throws Exception {
        InitProjectMojo mojo = new InitProjectMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "groupId", "com.example");
        MojoFields.set(mojo, "artifactId", artifactId);
        MojoFields.set(mojo, "version", "1.0.0");
        MojoFields.set(mojo, "modelType", "ANEMIC");
        MojoFields.set(mojo, "databaseType", "H2");
        MojoFields.set(mojo, "idStrategy", idStrategy);
        MojoFields.set(mojo, "language", language);
        MojoFields.set(mojo, "outputDir", tempDir.toFile());
        mojo.execute();
        return tempDir.resolve(artifactId);
    }
}
