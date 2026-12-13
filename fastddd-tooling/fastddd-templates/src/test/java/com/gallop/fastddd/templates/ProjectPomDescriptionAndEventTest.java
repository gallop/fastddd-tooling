package com.gallop.fastddd.templates;

import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 生成项目 POM 的描述，以及事件模块带来的属性。
 *
 * <p>两个历史缺陷：</p>
 * <ul>
 *   <li>描述里的模型名称写死为中文，{@code init.language=en} 生成的 POM 成了中英混排
 *       （FastDDD Application - 充血模型 Model）。现在描述按语言取值，中文的结果不变。</li>
 *   <li>{@code <rocketmq.version>5.1.4} 写在一个不会成立的分支里：{@code enableEvent} 只在逐上下文的变量表里，
 *       渲染 POM 用的是项目级上下文。它就算成立也是错的——5.1.4 是 RocketMQ 客户端的版本，fastddd-bom 里的
 *       {@code rocketmq.version} 2.2.3 指的是 rocketmq-spring-boot-starter，同名不同义。</li>
 * </ul>
 *
 * @author gallop
 * @since 2026-12-13
 */
class ProjectPomDescriptionAndEventTest {

    private TemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        TemplateMessages.apply(configuration, TemplateMessages.DEFAULT_LANGUAGE);
        renderer = new TemplateRenderer(configuration);
    }

    @Test
    void englishProjectsGetAnEnglishDescription() throws Exception {
        TemplateRenderer english = rendererFor("en");

        assertThat(descriptionOf(english.render("project/pom.xml.ftl", context("RICH", false))))
                .isEqualTo("FastDDD Application - Rich Model");
        assertThat(descriptionOf(english.render("project/pom.xml.ftl", context("ANEMIC", false))))
                .isEqualTo("FastDDD Application - Anemic Model");
    }

    @Test
    void chineseDescriptionIsUnchanged() throws Exception {
        assertThat(descriptionOf(renderer.render("project/pom.xml.ftl", context("RICH", false))))
                .isEqualTo("FastDDD Application - 充血模型 Model");
        assertThat(descriptionOf(renderer.render("project/pom.xml.ftl", context("ANEMIC", false))))
                .isEqualTo("FastDDD Application - 贫血模型 Model");
    }

    @Test
    void customProjectDescriptionIsUsedAsItIs() throws Exception {
        TemplateContext ctx = context("RICH", false);
        assertThat(descriptionOf(renderer.render("project/pom.xml.ftl", ctx))).isEqualTo("FastDDD Application - 充血模型 Model");

        TemplateContext custom = TemplateContext.builder()
                .groupId("com.test")
                .artifactId("desc-app")
                .version("1.0.0")
                .packageName("com.test.app")
                .projectDescription("Order centre of the shop")
                .modelType(TemplateContext.ModelType.RICH)
                .databaseType(TemplateContext.DatabaseType.H2)
                .modules(Set.of())
                .fastdddVersion("1.1.4")
                .fastdddToolingVersion("1.0.8")
                .javaVersion("21")
                .springBootVersion("3.5.16")
                .build()
                .calculatePackages();
        assertThat(descriptionOf(renderer.render("project/pom.xml.ftl", custom)))
                .isEqualTo("Order centre of the shop");
    }

    @Test
    void eventModuleAddsNoRocketmqVersionProperty() throws Exception {
        assertThat(renderer.render("project/pom.xml.ftl", context("RICH", true)))
                .as("开着事件模块的 RICH 项目")
                .contains("<artifactId>fast-ddd-event</artifactId>")
                .doesNotContain("rocketmq.version");
        assertThat(renderer.render("project/pom.xml.ftl", context("ANEMIC", true)))
                .as("开着事件模块的 ANEMIC 项目")
                .contains("<artifactId>fast-ddd-event</artifactId>")
                .doesNotContain("rocketmq.version");
    }

    /** 逐上下文的变量表里有 enableEvent；哪个调用方把它带进 POM 的变量，也不能冒出这个属性。 */
    @Test
    void rocketmqVersionIsNotRenderedEvenWhenTheVariableIsPassedIn() throws Exception {
        Map<String, Object> vars = new HashMap<>(context("ANEMIC", true).toTemplateVariables());
        vars.put("enableEvent", Boolean.TRUE);

        assertThat(renderer.render("project/pom.xml.ftl", vars)).doesNotContain("rocketmq.version");
    }

    // ==================== 辅助 ====================

    private static TemplateRenderer rendererFor(String language) {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        TemplateMessages.apply(configuration, language);
        return new TemplateRenderer(configuration);
    }

    private static TemplateContext context(String modelType, boolean event) {
        return TemplateContext.builder()
                .groupId("com.test")
                .artifactId("desc-app")
                .version("1.0.0")
                .packageName("com.test.app")
                .modelType("RICH".equals(modelType) ? TemplateContext.ModelType.RICH : TemplateContext.ModelType.ANEMIC)
                .databaseType(TemplateContext.DatabaseType.H2)
                .modules(event ? Set.of("event") : Set.of())
                .fastdddVersion("1.1.4")
                .fastdddToolingVersion("1.0.8")
                .javaVersion("21")
                .springBootVersion("3.5.16")
                .build()
                .calculatePackages();
    }

    private static String descriptionOf(String pom) {
        String open = "<description>";
        return pom.substring(pom.indexOf(open) + open.length(), pom.indexOf("</description>"));
    }
}
