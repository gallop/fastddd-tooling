package com.gallop.fastddd.templates;

import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 生成项目版本解耦回归测试（ECO-003 后续：生成通道双版本轴）。
 *
 * <p>历史缺陷：{@code pom.xml.ftl} 中 fastddd-maven-plugin 复用 Framework 版本变量
 * {@code ${fastdddVersion}}，导致生成项目的 Tooling 插件版本由 Framework 版本推导。
 * 本测试用<b>互不相同</b>的 Framework / Tooling 版本渲染模板，断言两条版本轴各自独立：
 * 框架依赖走 Framework 轴，插件版本走 Tooling 轴（{@code fastddd-tooling.version} 属性）。</p>
 *
 * <p>断言基于渲染后的实际 POM（DOM 解析），不是模板文本匹配。</p>
 *
 * @author gallop
 * @since 1.0.0-jdk21
 */
class GeneratedProjectVersionDecouplingTest {

    /** 三轴刻意互不相同，避免相同版本掩盖耦合。 */
    private static final String FRAMEWORK_VERSION = "9.9.1-framework-axis-SNAPSHOT";
    private static final String TOOLING_VERSION = "9.9.2-tooling-axis-SNAPSHOT";

    /**
     * 生成 POM 里对 Framework 版本属性的引用（FastDDD 依赖不再各自写死版本字面量，
     * 统一引用 {@code <properties>} 里的 {@code fastddd.version}，构建生成项目时由 Maven 解析）。
     */
    private static final String FASTDDD_VERSION_PROPERTY_REF = "${fastddd.version}";

    private TemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        // L4：注入文案字典（测试走缺省 zh，与历史断言的生成结果一致）
        TemplateMessages.apply(configuration, TemplateMessages.DEFAULT_LANGUAGE);

        renderer = new TemplateRenderer(configuration);
    }

    @Test
    void generatedPomSeparatesFrameworkAndToolingVersionAxes() throws Exception {
        String pom = renderer.render("project/pom.xml.ftl", contextWithDistinctVersions());

        Document doc = parse(pom);

        // Framework 轴：属性 = Framework 版本；全部框架依赖引用该属性，解析后的有效版本仍是 Framework 轴
        assertThat(propertyOf(doc, "fastddd.version")).isEqualTo(FRAMEWORK_VERSION);
        for (String artifactId : List.of("fast-ddd-model", "fast-ddd-web", "fast-ddd-crud")) {
            assertThat(dependencyVersionOf(doc, artifactId))
                    .as("%s 的版本必须引用 fastddd.version 属性", artifactId)
                    .isEqualTo(FASTDDD_VERSION_PROPERTY_REF);
            assertThat(resolvedVersionOf(doc, dependencyVersionOf(doc, artifactId)))
                    .as("%s 解析属性引用后的有效版本", artifactId)
                    .isEqualTo(FRAMEWORK_VERSION);
        }

        // Tooling 轴：独立属性 + 插件引用该属性（而非 Framework 版本字面量）
        assertThat(propertyOf(doc, "fastddd-tooling.version")).isEqualTo(TOOLING_VERSION);
        assertThat(pluginVersionOf(doc, "fastddd-maven-plugin"))
                .as("fastddd-maven-plugin 版本必须走 fastddd-tooling.version 属性（Tooling 轴）")
                .isEqualTo("${fastddd-tooling.version}")
                .isNotEqualTo(FRAMEWORK_VERSION);
    }

    @Test
    void generatedReadmeUsesToolingAxisForPluginCommands() throws Exception {
        String readme = renderer.render("project/README.md.ftl", contextWithDistinctVersions());

        assertThat(readme)
                .as("README 的 generate-code 命令不得用 Framework 版本调用插件")
                .contains("fastddd-maven-plugin:${fastddd-tooling.version}:generate-code")
                .doesNotContain("fastddd-maven-plugin:" + FRAMEWORK_VERSION);
        assertThat(readme)
                .as("生成工具版本标签走 Tooling 轴")
                .contains("FastDDD Initializr v" + TOOLING_VERSION);
    }

    /**
     * 兼容回落：调用方未设置 Tooling 版本时（旧通道/直接 Map 渲染），
     * TemplateContext 提供独立字面量回落，插件版本不再跟随 Framework 轴。
     */
    @Test
    void toolingAxisFallsBackIndependentlyOfFrameworkAxis() throws Exception {
        TemplateContext ctx = TemplateContext.builder()
                .groupId("com.test")
                .artifactId("fallback-app")
                .version("1.0.0-SNAPSHOT")
                .packageName("com.test.app")
                .modelType(TemplateContext.ModelType.ANEMIC)
                .databaseType(TemplateContext.DatabaseType.MYSQL)
                .fastdddVersion(FRAMEWORK_VERSION)
                .build()
                .calculatePackages();

        String pom = renderer.render("project/pom.xml.ftl", ctx);
        Document doc = parse(pom);

        String toolingFallback = propertyOf(doc, "fastddd-tooling.version");
        assertThat(toolingFallback).isNotBlank();
        assertThat(toolingFallback)
                .as("回落值不得取自 Framework 轴（旧实现把插件版本钉在框架版本上）")
                .isNotEqualTo(FRAMEWORK_VERSION);
        assertThat(dependencyVersionOf(doc, "fast-ddd-web")).isEqualTo(FASTDDD_VERSION_PROPERTY_REF);
        assertThat(resolvedVersionOf(doc, dependencyVersionOf(doc, "fast-ddd-web"))).isEqualTo(FRAMEWORK_VERSION);
    }

    /**
     * Tooling 1.0.8：{@code fastddd.version} 属性此前只声明不使用——每个 FastDDD 依赖都带着
     * 渲染期写死的版本字面量，升级 Framework 要逐处修改、容易漏改。现在每个 FastDDD 依赖都引用
     * 该属性；Framework 版本字面量只在 {@code <properties>} 里出现一次。
     */
    @Test
    void everyFastdddDependencyReferencesTheFastdddVersionProperty() throws Exception {
        TemplateContext ctx = contextWithDistinctVersions();
        ctx.setModules(java.util.Set.of("security", "cache", "event", "search", "monitor"));
        ctx.setModelType(TemplateContext.ModelType.RICH);

        String pom = renderer.render("project/pom.xml.ftl", ctx);
        Document doc = parse(pom);

        List<String> fastdddArtifacts = new ArrayList<>();
        for (Node dependency : directDependencies(doc)) {
            if (!"io.github.gallop.fastddd".equals(childText(dependency, "groupId"))) {
                continue;
            }
            String artifactId = childText(dependency, "artifactId");
            fastdddArtifacts.add(artifactId);
            assertThat(childText(dependency, "version"))
                    .as("FastDDD 依赖 %s 的版本", artifactId)
                    .isEqualTo(FASTDDD_VERSION_PROPERTY_REF);
        }
        assertThat(fastdddArtifacts).containsExactlyInAnyOrder(
                "fast-ddd-model", "fast-ddd-web", "fast-ddd-crud", "fast-ddd-application",
                "fast-ddd-cache", "fast-ddd-event", "fast-ddd-search", "fast-ddd-monitor",
                "fast-ddd-security-starter");

        // Framework 版本字面量只出现在 <properties> 的 fastddd.version 里，依赖声明里没有
        int propertiesEnd = pom.indexOf("</properties>");
        assertThat(propertiesEnd).isPositive();
        assertThat(pom.substring(0, propertiesEnd))
                .contains("<fastddd.version>" + FRAMEWORK_VERSION + "</fastddd.version>");
        assertThat(pom.substring(propertiesEnd)).doesNotContain(FRAMEWORK_VERSION);
    }

    /**
     * 安全修复覆盖（2026-12，依据 OWASP Dependency-Check）：生成工程以 spring-boot-starter-parent 为 parent，
     * 没有 import fastddd-bom，Boot 受管的 Commons Lang、Tomcat、Jackson、Log4j2 都要靠 Boot 的版本属性带上来，
     * 版本与 fastddd-bom 一致。少了这些属性，新生成的工程会带着已知高危漏洞启动。
     */
    @Test
    void generatedPomDeclaresSecurityFixVersionsOfBootManagedLibraries() throws Exception {
        Document doc = parse(renderer.render("project/pom.xml.ftl", contextWithDistinctVersions()));

        assertThat(propertyOf(doc, "tomcat.version")).isEqualTo("10.1.59");
        assertThat(propertyOf(doc, "commons-lang3.version")).isEqualTo("3.18.0");
        assertThat(propertyOf(doc, "jackson-bom.version"))
                .as("Jackson：版本与 fastddd-bom 一致，属性名用 Boot 的")
                .isEqualTo("2.21.5");
        assertThat(propertyOf(doc, "log4j2.version"))
                .as("Log4j2：版本与 fastddd-bom 一致；log4j-bom.version 是框架 BOM 自己的属性名，这里不生效")
                .isEqualTo("2.25.5");
    }

    /**
     * 历史缺陷：POM 里的注释写的是 Netty / Jackson / Log4j2 由 import 的 fastddd-bom 带上来、不用声明，
     * 而生成的 POM 没有 import 任何 BOM。
     */
    @Test
    void generatedPomCommentNoLongerSaysTheVersionsComeThroughTheImportedBom() throws Exception {
        String chinese = renderer.render("project/pom.xml.ftl", contextWithDistinctVersions());
        assertThat(chinese)
                .doesNotContain("由 import 的 fastddd-bom")
                .contains("<jackson-bom.version>2.21.5</jackson-bom.version>")
                .contains("<log4j2.version>2.25.5</log4j2.version>");

        String english = rendererFor("en").render("project/pom.xml.ftl", contextWithDistinctVersions());
        assertThat(english).doesNotContain("imported fastddd-bom");
    }

    // ==================== 辅助 ====================

    /** 按指定语言注入文案字典的渲染器。 */
    private static TemplateRenderer rendererFor(String language) {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        TemplateMessages.apply(configuration, language);
        return new TemplateRenderer(configuration);
    }

    private TemplateContext contextWithDistinctVersions() {
        return TemplateContext.builder()
                .groupId("com.test")
                .artifactId("decoupled-app")
                .version("1.0.0-SNAPSHOT")
                .packageName("com.test.app")
                .modelType(TemplateContext.ModelType.ANEMIC)
                .databaseType(TemplateContext.DatabaseType.MYSQL)
                .modules(java.util.Set.of("security"))
                .fastdddVersion(FRAMEWORK_VERSION)
                .fastdddToolingVersion(TOOLING_VERSION)
                .javaVersion("21")
                .springBootVersion("3.5.16")
                .build()
                .calculatePackages();
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newDefaultInstance();
        f.setNamespaceAware(false);
        return f.newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static String propertyOf(Document doc, String name) {
        NodeList properties = doc.getElementsByTagName("properties");
        for (int i = 0; i < properties.getLength(); i++) {
            NodeList children = properties.item(i).getChildNodes();
            for (int j = 0; j < children.getLength(); j++) {
                Node child = children.item(j);
                if (name.equals(child.getNodeName())) {
                    return child.getTextContent().trim();
                }
            }
        }
        return null;
    }

    private static String dependencyVersionOf(Document doc, String artifactId) {
        return versionInBlock(doc, "dependencies", artifactId);
    }

    private static String pluginVersionOf(Document doc, String artifactId) {
        return versionInBlock(doc, "plugins", artifactId);
    }

    private static String versionInBlock(Document doc, String blockTag, String artifactId) {
        NodeList blocks = doc.getElementsByTagName(blockTag);
        for (int i = 0; i < blocks.getLength(); i++) {
            NodeList children = blocks.item(i).getChildNodes();
            for (int j = 0; j < children.getLength(); j++) {
                Node entry = children.item(j);
                if (!("dependency".equals(entry.getNodeName()) || "plugin".equals(entry.getNodeName()))) {
                    continue;
                }
                String id = childText(entry, "artifactId");
                if (artifactId.equals(id)) {
                    return childText(entry, "version");
                }
            }
        }
        return null;
    }

    /** {@code <dependencies>} 下第一层的 {@code <dependency>} 节点（不含 dependencyManagement）。 */
    private static List<Node> directDependencies(Document doc) {
        List<Node> result = new ArrayList<>();
        NodeList blocks = doc.getElementsByTagName("dependencies");
        for (int i = 0; i < blocks.getLength(); i++) {
            NodeList children = blocks.item(i).getChildNodes();
            for (int j = 0; j < children.getLength(); j++) {
                Node child = children.item(j);
                if ("dependency".equals(child.getNodeName())) {
                    result.add(child);
                }
            }
        }
        return result;
    }

    /** 把 {@code ${property}} 形式的版本引用解析成 {@code <properties>} 里的值；字面量原样返回。 */
    private static String resolvedVersionOf(Document doc, String version) {
        if (version != null && version.startsWith("${") && version.endsWith("}")) {
            return propertyOf(doc, version.substring(2, version.length() - 1));
        }
        return version;
    }

    private static String childText(Node entry, String name) {
        NodeList children = entry.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (name.equals(child.getNodeName())) {
                return child.getTextContent().trim();
            }
        }
        return null;
    }
}
