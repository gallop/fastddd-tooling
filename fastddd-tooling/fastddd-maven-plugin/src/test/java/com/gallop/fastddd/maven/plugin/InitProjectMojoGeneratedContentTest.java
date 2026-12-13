package com.gallop.fastddd.maven.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code init-project} 生成内容的三处修正，Mojo 层：
 * <ul>
 *   <li>上下文名以 s 结尾时 Controller 的路径不再多一个 s（after_sales → {@code /api/afterSales}）。</li>
 *   <li>{@code init.language=en} 生成的 POM 描述是纯英文；中文的不变。</li>
 *   <li>开着事件模块生成的 POM 没有 {@code rocketmq.version} 属性。</li>
 * </ul>
 *
 * @author gallop
 * @since 2026-12-13
 */
class InitProjectMojoGeneratedContentTest {

    @TempDir
    Path tempDir;

    @Test
    void controllersOfContextsNamedWithATrailingSDoNotGetASecondS() throws Exception {
        Path project = generate("paths-app", "RICH", "after_sales,order_item", false, null);

        String afterSales = Files.readString(sourceFile(project, "AfterSalesController.java"));
        assertTrue(afterSales.contains("@RequestMapping(\"/api/afterSales\")"), afterSales);
        assertFalse(afterSales.contains("afterSaless") || afterSales.contains("AfterSaless"), afterSales);
        String orderItem = Files.readString(sourceFile(project, "OrderItemController.java"));
        assertTrue(orderItem.contains("@RequestMapping(\"/api/orderItems\")"), orderItem);
    }

    @Test
    void englishProjectsGetAnEnglishPomDescription() throws Exception {
        String description = descriptionOf(generate("en-app", "RICH", null, false, "en"));

        assertEquals("FastDDD Application - Rich Model", description);
        assertFalse(description.matches(".*\\p{IsHan}.*"), "英文项目的 POM 描述不得有中文: " + description);
    }

    @Test
    void chinesePomDescriptionIsUnchanged() throws Exception {
        assertEquals("FastDDD Application - 充血模型 Model",
                descriptionOf(generate("zh-rich", "RICH", null, false, "zh")));
        assertEquals("FastDDD Application - 贫血模型 Model",
                descriptionOf(generate("zh-anemic", "ANEMIC", null, false, "zh")));
    }

    @Test
    void eventModuleAddsNoRocketmqVersionProperty() throws Exception {
        Path project = generate("event-app", "RICH", "order", true, null);

        String pom = Files.readString(project.resolve("pom.xml"));
        assertTrue(pom.contains("<artifactId>fast-ddd-event</artifactId>"), "开着事件模块时要带上 fast-ddd-event");
        assertFalse(pom.contains("rocketmq.version"), "5.1.4 是 RocketMQ 客户端的版本，和 fastddd-bom 里同名的 "
                + "rocketmq.version（rocketmq-spring-boot-starter 2.2.3）不是一回事: " + pom);
        assertTrue(Files.isRegularFile(sourceFile(project, "OrderCreatedEvent.java")), "开启事件模块时生成领域事件");
    }

    // ==================== 辅助 ====================

    private Path generate(String artifactId, String modelType, String contexts, boolean event, String language)
            throws Exception {
        InitProjectMojo mojo = new InitProjectMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "groupId", "com.example");
        MojoFields.set(mojo, "artifactId", artifactId);
        MojoFields.set(mojo, "version", "1.0.0");
        MojoFields.set(mojo, "modelType", modelType);
        MojoFields.set(mojo, "databaseType", "H2");
        MojoFields.set(mojo, "contexts", contexts);
        MojoFields.set(mojo, "enableEvent", event);
        MojoFields.set(mojo, "language", language);
        MojoFields.set(mojo, "outputDir", tempDir.toFile());
        mojo.execute();
        return tempDir.resolve(artifactId);
    }

    private static Path sourceFile(Path project, String fileName) throws Exception {
        try (Stream<Path> sources = Files.walk(project.resolve("src/main/java"))) {
            return sources.filter(path -> path.getFileName().toString().equals(fileName))
                    .findFirst().orElseThrow(() -> new AssertionError("生成的源码里没有 " + fileName));
        }
    }

    private static String descriptionOf(Path project) throws Exception {
        String pom = Files.readString(project.resolve("pom.xml"));
        String open = "<description>";
        return pom.substring(pom.indexOf(open) + open.length(), pom.indexOf("</description>"));
    }
}
