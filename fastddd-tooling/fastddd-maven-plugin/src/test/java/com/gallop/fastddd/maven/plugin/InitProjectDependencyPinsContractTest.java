package com.gallop.fastddd.maven.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code init-project} 生成的 POM 钉住 Jackson 和 Log4j2 的安全版本。
 *
 * <p>历史缺陷：{@code pom.xml.ftl} 以 spring-boot-starter-parent 为 parent，没有 import fastddd-bom，
 * 注释却写的是 Netty / Jackson / Log4j2 由 import 的 fastddd-bom 带上来、不用声明。生成的项目因此解析到
 * Boot 3.5.16 自带的 Jackson 2.21.4 和 Log4j2 2.24.3，而 fastddd-bom 的注释写明这两个版本带已知高危漏洞。</p>
 *
 * <p>契约四条：两个属性出现在生成的 POM 里，值是安全版本；属性名是 Boot 导入 jackson-bom、log4j-bom 时读的
 * 那两个（框架 BOM 的 {@code log4j-bom.version} 在 Boot 父 POM 下不生效）；钉的版本不低于框架 fastddd-bom
 * 受管的版本；既有的 Tomcat、Commons Lang 覆盖不受影响。</p>
 *
 * @author gallop
 * @since 2026-12-13
 */
class InitProjectDependencyPinsContractTest {

    /** Boot 导入 jackson-bom 时读的属性，也是 fastddd-bom 里的属性名。 */
    private static final String JACKSON_PIN = "jackson-bom.version";

    /** Boot 导入 log4j-bom 时读的属性；fastddd-bom 里受管同一组构件的属性叫 log4j-bom.version。 */
    private static final String LOG4J2_PIN = "log4j2.version";

    @TempDir
    Path tempDir;

    @Test
    void richProjectWithEveryModulePinsJacksonAndLog4j2() throws Exception {
        assertPins(generate("RICH", true));
    }

    @Test
    void anemicProjectPinsJacksonAndLog4j2() throws Exception {
        assertPins(generate("ANEMIC", false));
    }

    /** 属性名必须是 Boot 读的那两个：Boot 自己导入 jackson-bom / log4j-bom 时引用的占位符。 */
    @Test
    void pinsUseThePropertiesBootReadsWhenItImportsTheTwoBoms() throws Exception {
        Document generated = generate("ANEMIC", false);
        String bootVersion = bootParentVersion(generated);
        Document boot = repositoryPom("org.springframework.boot", "spring-boot-dependencies", bootVersion);

        assertEquals("${" + JACKSON_PIN + "}", managedVersion(boot, "com.fasterxml.jackson", "jackson-bom"),
                "Boot " + bootVersion + " 导入 jackson-bom 的方式变了，模板里的属性名要跟着核对");
        assertEquals("${" + LOG4J2_PIN + "}", managedVersion(boot, "org.apache.logging.log4j", "log4j-bom"),
                "Boot " + bootVersion + " 导入 log4j-bom 的方式变了，模板里的属性名要跟着核对");
        assertNotNull(propertyOf(generated, JACKSON_PIN), "生成的 POM 须声明 Boot 读的 " + JACKSON_PIN);
        assertNotNull(propertyOf(generated, LOG4J2_PIN), "生成的 POM 须声明 Boot 读的 " + LOG4J2_PIN);
    }

    /** 钉的版本不能低于框架 fastddd-bom 受管的版本：框架再升 Jackson / Log4j2 时，这里提醒同步。 */
    @Test
    void pinsAreNotBelowTheVersionsTheFrameworkBomManages() throws Exception {
        Document generated = generate("ANEMIC", false);
        Document bom = repositoryPom("io.github.gallop.fastddd", "fastddd-bom", propertyOf(generated, "fastddd.version"));

        assertNotBelow(generated, JACKSON_PIN, bom, "com.fasterxml.jackson", "jackson-bom", "Jackson");
        assertNotBelow(generated, LOG4J2_PIN, bom, "org.apache.logging.log4j", "log4j-bom", "Log4j2");
    }

    // ==================== 断言辅助 ====================

    private static void assertPins(Document pom) {
        assertEquals("2.21.5", propertyOf(pom, JACKSON_PIN), "生成的 POM 须钉住 Jackson 的安全版本");
        assertEquals("2.25.5", propertyOf(pom, LOG4J2_PIN), "生成的 POM 须钉住 Log4j2 的安全版本");
        // 既有的安全覆盖不能少
        assertEquals("10.1.59", propertyOf(pom, "tomcat.version"));
        assertEquals("3.18.0", propertyOf(pom, "commons-lang3.version"));
    }

    /** 框架 BOM 没有经属性受管这个 BOM 时（1.1.4 之前的版本）无从比较，只核对生成的一侧。 */
    private static void assertNotBelow(Document generated, String pin, Document bom,
                                       String groupId, String artifactId, String library) {
        String pinned = propertyOf(generated, pin);
        assertNotNull(pinned, "生成的 POM 须声明 " + pin);
        String reference = resolvedIn(bom, managedVersion(bom, groupId, artifactId));
        if (reference == null) {
            return;
        }
        assertFalse(isLower(pinned, reference),
                library + "：生成的 POM 钉的是 " + pinned + "，低于框架 fastddd-bom 受管的 " + reference);
    }

    /** 点分数字比较，缺的段按 0 算；段里带非数字字符时只取开头连续的数字。 */
    private static boolean isLower(String version, String floor) {
        String[] left = version.split("\\.");
        String[] right = floor.split("\\.");
        for (int i = 0; i < Math.max(left.length, right.length); i++) {
            int a = segment(left, i);
            int b = segment(right, i);
            if (a != b) {
                return a < b;
            }
        }
        return false;
    }

    private static int segment(String[] parts, int index) {
        if (index >= parts.length) {
            return 0;
        }
        String digits = parts[index].replaceAll("\\D.*", "");
        return digits.isEmpty() ? 0 : Integer.parseInt(digits);
    }

    // ==================== 生成与 POM 读取辅助 ====================

    private Document generate(String modelType, boolean everyModule) throws Exception {
        InitProjectMojo mojo = new InitProjectMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "groupId", "com.example");
        MojoFields.set(mojo, "artifactId", "pins-app");
        MojoFields.set(mojo, "version", "1.0.0");
        MojoFields.set(mojo, "packageName", "com.example.pins");
        MojoFields.set(mojo, "modelType", modelType);
        MojoFields.set(mojo, "databaseType", "H2");
        MojoFields.set(mojo, "enableCache", everyModule);
        MojoFields.set(mojo, "enableEvent", everyModule);
        MojoFields.set(mojo, "enableSearch", everyModule);
        MojoFields.set(mojo, "enableMonitor", everyModule);
        MojoFields.set(mojo, "enableSecurity", everyModule);
        MojoFields.set(mojo, "outputDir", tempDir.toFile());
        mojo.execute();

        Path pom = tempDir.resolve("pins-app/pom.xml");
        assertTrue(Files.isRegularFile(pom), "生成的 POM 缺失: " + pom);
        return parse(Files.readString(pom));
    }

    /** 生成 POM 的 parent 是 spring-boot-starter-parent，它的版本就是要读的 Boot 版本。 */
    private static String bootParentVersion(Document generated) {
        NodeList parents = generated.getElementsByTagName("parent");
        assertEquals(1, parents.getLength(), "生成的 POM 须有且只有一个 parent");
        String version = text((Element) parents.item(0), "version");
        assertNotNull(version, "生成的 POM 须写明 parent 的版本");
        return version;
    }

    /** 本地 Maven 仓库里的 POM：先看 {@code maven.repo.local}，再回落到默认位置。 */
    private static Document repositoryPom(String groupId, String artifactId, String version) {
        String configured = System.getProperty("maven.repo.local");
        Path base = configured != null && !configured.isBlank()
                ? Path.of(configured)
                : Path.of(System.getProperty("user.home"), ".m2", "repository");
        Path pom = base.resolve(groupId.replace('.', '/') + "/" + artifactId + "/" + version
                + "/" + artifactId + "-" + version + ".pom");
        assertTrue(Files.isRegularFile(pom), "本地 Maven 仓库里找不到 " + pom
                + "（maven.repo.local=" + configured + "）");
        return parse(pom.toFile());
    }

    private static String propertyOf(Document pom, String name) {
        NodeList properties = pom.getElementsByTagName("properties");
        for (int i = 0; i < properties.getLength(); i++) {
            String value = text((Element) properties.item(i), name);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    /** {@code <dependencyManagement>} 里该构件受管的版本，原样返回（可能是 {@code ${property}}）。 */
    private static String managedVersion(Document pom, String groupId, String artifactId) {
        NodeList blocks = pom.getElementsByTagName("dependencyManagement");
        for (int i = 0; i < blocks.getLength(); i++) {
            NodeList entries = ((Element) blocks.item(i)).getElementsByTagName("dependency");
            for (int j = 0; j < entries.getLength(); j++) {
                Element entry = (Element) entries.item(j);
                if (groupId.equals(text(entry, "groupId")) && artifactId.equals(text(entry, "artifactId"))) {
                    return text(entry, "version");
                }
            }
        }
        return null;
    }

    /** 把 {@code ${property}} 形式的版本换成同一个 POM 的 {@code <properties>} 里的值；字面量原样返回。 */
    private static String resolvedIn(Document pom, String version) {
        if (version != null && version.startsWith("${") && version.endsWith("}")) {
            return propertyOf(pom, version.substring(2, version.length() - 1));
        }
        return version;
    }

    /** 该元素第一层里名为 {@code name} 的子元素的文本；没有时返回 null。 */
    private static String text(Element parent, String name) {
        NodeList nodes = parent.getElementsByTagName(name);
        for (int i = 0; i < nodes.getLength(); i++) {
            if (nodes.item(i).getParentNode() == parent) {
                return nodes.item(i).getTextContent().trim();
            }
        }
        return null;
    }

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newDefaultInstance();
        f.setNamespaceAware(false);
        DocumentBuilder b = f.newDocumentBuilder();
        return b.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static Document parse(File xml) {
        try {
            return parse(Files.readString(xml.toPath()));
        } catch (Exception e) {
            throw new IllegalStateException("解析 POM 失败: " + xml, e);
        }
    }
}
