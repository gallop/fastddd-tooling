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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 多通道项目的父 POM 钉住 Jackson 和 Log4j2 的安全版本。
 *
 * <p>历史缺陷：{@code parent-pom.xml.ftl} 和单应用 POM 一样以 spring-boot-starter-parent 为 parent，
 * 没有 import fastddd-bom，注释却写的是 Netty / Jackson / Log4j2 由 import 的 fastddd-bom 带上来、不用声明。
 * 子应用和公共模块的 parent 都是它，版本覆盖要声明在这一层。</p>
 *
 * @author gallop
 * @since 2026-12-13
 */
class MultiChannelParentPomSecurityPinsTest {

    private static final String TEMPLATE = "project/multi-channel/parent-pom.xml.ftl";

    private Configuration configuration;
    private TemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        useLanguage(TemplateMessages.DEFAULT_LANGUAGE);
    }

    @Test
    void parentPomPinsJacksonAndLog4j2WithThePropertiesBootReads() throws Exception {
        Document doc = parse(render());

        assertThat(propertyOf(doc, "jackson-bom.version"))
                .as("Jackson：版本与 fastddd-bom 一致，属性名用 Boot 的")
                .isEqualTo("2.21.5");
        assertThat(propertyOf(doc, "log4j2.version"))
                .as("Log4j2：版本与 fastddd-bom 一致；log4j-bom.version 是框架 BOM 自己的属性名，这里不生效")
                .isEqualTo("2.25.5");
        // 既有覆盖不能少
        assertThat(propertyOf(doc, "tomcat.version")).isEqualTo("10.1.59");
        assertThat(propertyOf(doc, "commons-lang3.version")).isEqualTo("3.18.0");
    }

    @Test
    void parentPomCommentNoLongerSaysTheVersionsComeThroughTheImportedBom() throws Exception {
        assertThat(render()).doesNotContain("由 import 的 fastddd-bom");

        useLanguage("en");
        assertThat(render()).doesNotContain("imported fastddd-bom");
    }

    // ==================== 辅助 ====================

    private void useLanguage(String language) {
        TemplateMessages.apply(configuration, language);
        renderer = new TemplateRenderer(configuration);
    }

    private String render() throws Exception {
        return renderer.render(TEMPLATE, variables());
    }

    /** {@code parent-pom.xml.ftl} 渲染所需的最小变量集：两个列表各给一项，让模块列表有内容。 */
    private static Map<String, Object> variables() {
        Map<String, Object> vars = new HashMap<>();
        vars.put("groupId", "com.example.mall");
        vars.put("artifactId", "mall");
        vars.put("version", "1.0.0");
        vars.put("javaVersion", "21");
        vars.put("fastdddVersion", "1.1.4");
        vars.put("springBootVersion", "3.5.16");
        Map<String, Object> subApp = new HashMap<>();
        subApp.put("moduleName", "app-order");
        Map<String, Object> commonModule = new HashMap<>();
        commonModule.put("moduleName", "common-shared");
        vars.put("subApps", List.of(subApp));
        vars.put("commonModules", List.of(commonModule));
        return vars;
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
}
