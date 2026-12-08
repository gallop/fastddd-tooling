package com.gallop.fastddd.templates;

import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 生成项目 {@code application.yml.ftl} 的 {@code fastddd} 段契约。
 *
 * <p>历史缺陷（Tooling 1.0.8）：未选择任何可选模块时，渲染结果仍然输出
 * {@code fastddd:} 键（连同它的注释行），下面却没有任何子项——一个空键。</p>
 *
 * <p>修复语义：{@code fastddd} 键及其注释只在它确实有子项时输出。会产出配置的模块是
 * security / cache / monitor / search（event 在本模板里没有配置块）。</p>
 *
 * <p>回归面分两类：</p>
 * <ul>
 *   <li><b>修复断言</b>：无模块、仅 event —— 不出现 {@code fastddd:} 行、不出现对应注释，
 *       YAML 解析后也没有 {@code fastddd} 键。</li>
 *   <li><b>守护断言（黄金产物）</b>：选了会产出配置的模块时，输出必须与修复前的模板
 *       （{@code 9e80baa}，即 1.0.7）逐字节一致。黄金文件存放在
 *       {@code src/test/resources/golden/application-yml/}，由修复前的模板渲染生成；模板有
 *       意变更时用 {@code -Dfastddd.golden.generate=true} 重新生成并连同 diff 一起评审。</li>
 * </ul>
 *
 * <p>比较前两边都把 CRLF 归一为 LF：模板与黄金文件在 Windows 检出时是 CRLF。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class ApplicationYmlFastdddSectionTest {

    private static final Path GOLDEN_DIR = Path.of("src/test/resources/golden/application-yml");

    /** 黄金产物覆盖的模块组合：名称 → 模块集合。 */
    private static final Map<String, Set<String>> GOLDEN_MODULE_SETS = new LinkedHashMap<>();

    static {
        GOLDEN_MODULE_SETS.put("security", Set.of("security"));
        GOLDEN_MODULE_SETS.put("cache", Set.of("cache"));
        GOLDEN_MODULE_SETS.put("monitor", Set.of("monitor"));
        GOLDEN_MODULE_SETS.put("search", Set.of("search"));
        GOLDEN_MODULE_SETS.put("all-configuring-modules",
                Set.of("security", "cache", "event", "monitor", "search"));
    }

    private static TemplateRenderer renderer;

    @BeforeAll
    static void setUp() throws IOException {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        TemplateMessages.apply(configuration, TemplateMessages.DEFAULT_LANGUAGE);
        renderer = new TemplateRenderer(configuration);

        if (Boolean.getBoolean("fastddd.golden.generate")) {
            regenerateGoldens();
        }
    }

    // ==================== 修复断言 ====================

    /** 未选择任何可选模块：不输出空的 fastddd 键，也不输出它的注释。 */
    @Test
    void noModulesOmitsTheEmptyFastdddKeyAndItsComment() throws IOException {
        String rendered = render(Set.of());

        assertThat(rendered).doesNotContainPattern("(?m)^fastddd:\r?$");
        assertThat(rendered).doesNotContain("# " + message("proj.appYml.fastdddNote"));
        assertThat(yamlRoot(rendered)).doesNotContainKey("fastddd");
    }

    /** 只选 event（本模板没有它的配置块）：同样没有子项，不输出空的 fastddd 键。 */
    @Test
    void eventOnlyOmitsTheEmptyFastdddKeyToo() throws IOException {
        String rendered = render(Set.of("event"));

        assertThat(rendered).doesNotContainPattern("(?m)^fastddd:\r?$");
        assertThat(yamlRoot(rendered)).doesNotContainKey("fastddd");
    }

    /** 无模块时 fastddd 段之外的内容不受影响：前后相邻的两段照常输出。 */
    @Test
    void noModulesKeepsTheNeighbouringSections() throws IOException {
        String rendered = normalize(render(Set.of()));

        int springdoc = rendered.indexOf("springdoc:");
        int logging = rendered.indexOf("logging:");
        assertThat(springdoc).isPositive();
        assertThat(logging).isGreaterThan(springdoc);
        // 两段之间只隔一个空行（fastddd 段连同其前后空行一起消失）
        assertThat(rendered.substring(springdoc, logging))
                .isEqualTo("springdoc:\n  api-docs:\n    enabled: true\n  swagger-ui:\n    enabled: true\n"
                        + "    path: /swagger-ui.html\n\n# " + message("proj.appYml.loggingNote") + "\n");
    }

    // ==================== 守护断言（黄金产物） ====================

    /** 选了会产出配置的模块：输出与修复前的模板（9e80baa）逐字节一致。 */
    @Test
    void configuringModulesRenderExactlyAsBeforeTheFix() throws IOException {
        assertThat(GOLDEN_MODULE_SETS).isNotEmpty();
        for (Map.Entry<String, Set<String>> entry : GOLDEN_MODULE_SETS.entrySet()) {
            Path golden = goldenFile(entry.getKey());
            assertThat(Files.exists(golden))
                    .as("黄金产物缺失: %s（模板有意变更时用 -Dfastddd.golden.generate=true 重新生成）", golden)
                    .isTrue();
            String expected = normalize(Files.readString(golden, StandardCharsets.UTF_8));
            String actual = normalize(render(entry.getValue()));
            assertThat(actual)
                    .as("模块 %s 的渲染结果与修复前不一致", entry.getValue())
                    .isEqualTo(expected);
        }
    }

    // ==================== 辅助 ====================

    private static String render(Set<String> modules) throws IOException {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("artifactId", "test-app");
        vars.put("packageName", "com.test.app");
        vars.put("databaseType", "MYSQL");
        vars.put("databaseName", "test-app");
        vars.put("databaseDriver", "com.mysql.cj.jdbc.Driver");
        vars.put("datasourceUrl", "");
        vars.put("modules", modules);
        return renderer.render("project/application.yml.ftl", vars);
    }

    private static Path goldenFile(String name) {
        return GOLDEN_DIR.resolve("application-yml-" + name + ".golden.yml");
    }

    private static void regenerateGoldens() throws IOException {
        Files.createDirectories(GOLDEN_DIR);
        for (Map.Entry<String, Set<String>> entry : GOLDEN_MODULE_SETS.entrySet()) {
            Files.writeString(goldenFile(entry.getKey()), render(entry.getValue()), StandardCharsets.UTF_8);
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> yamlRoot(String rendered) {
        return (Map<String, Object>) new Yaml().load(rendered);
    }

    /** 缺省语言字典里的点分键取值（如 proj.appYml.fastdddNote）。 */
    private static String message(String dottedKey) {
        Object current = TemplateMessages.load(TemplateMessages.DEFAULT_LANGUAGE);
        for (String part : dottedKey.split("\\.")) {
            current = ((Map<?, ?>) current).get(part);
        }
        return String.valueOf(current);
    }

    /** CRLF 归一为 LF（Windows 检出时模板与黄金文件都是 CRLF）。 */
    private static String normalize(String text) {
        return text.replace("\r\n", "\n");
    }
}
