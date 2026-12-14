package com.gallop.fastddd.maven.plugin;

import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code init.contexts} 里只差大小写的两个上下文让构建失败。
 *
 * <p>历史缺陷：重名检查区分大小写，{@code OrderItem} 和 {@code Orderitem} 能通过检查，两个包名也就只差大小写
 * （{@code orderItem}、{@code orderitem}）。在 Windows、macOS 这类不区分大小写的文件系统上，两个上下文写进同一个目录，
 * 后生成的覆盖先生成的。</p>
 *
 * @author gallop
 * @since 2026-12-14
 */
class InitProjectMojoContextNameCaseTest {

    @TempDir
    Path tempDir;

    @Test
    void contextsThatDifferOnlyInCaseFailTheBuildBeforeAnythingIsGenerated() throws IOException {
        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> generate("case-clash", "order_item,orderitem"));

        assertTrue(e.getMessage().contains("重复的 context 名称"), e.getMessage());
        assertTrue(e.getMessage().contains("OrderItem") && e.getMessage().contains("Orderitem"),
                "错误信息要写出两个名字: " + e.getMessage());
        assertTrue(e.getMessage().contains("只差大小写") && e.getMessage().contains("覆盖"),
                "错误信息要说明原因: " + e.getMessage());
        try (Stream<Path> generated = Files.list(tempDir)) {
            assertTrue(generated.count() == 0, "构建失败时不该生成任何文件");
        }
    }

    @Test
    void identicalNamesKeepTheUsualMessage() {
        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> generate("dup", "order_item, order_item"));

        assertTrue(e.getMessage().contains("重复的 context 名称: 'OrderItem'。请检查 -Dinit.contexts 参数。"), e.getMessage());
        assertTrue(!e.getMessage().contains("只差大小写"), e.getMessage());
    }

    @Test
    void contextsThatDifferInMoreThanCaseAreBothGenerated() throws Exception {
        Path project = generate("two-contexts", "order_item,sales_order");

        assertTrue(Files.isDirectory(project.resolve("src/main/java/com/example/orderItem")), "order_item 的包");
        assertTrue(Files.isDirectory(project.resolve("src/main/java/com/example/salesOrder")), "sales_order 的包");
    }

    private Path generate(String artifactId, String contexts) throws Exception {
        InitProjectMojo mojo = new InitProjectMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "groupId", "com.example");
        MojoFields.set(mojo, "artifactId", artifactId);
        MojoFields.set(mojo, "version", "1.0.0");
        MojoFields.set(mojo, "modelType", "RICH");
        MojoFields.set(mojo, "databaseType", "H2");
        MojoFields.set(mojo, "contexts", contexts);
        MojoFields.set(mojo, "outputDir", tempDir.toFile());
        mojo.execute();
        return tempDir.resolve(artifactId);
    }
}
