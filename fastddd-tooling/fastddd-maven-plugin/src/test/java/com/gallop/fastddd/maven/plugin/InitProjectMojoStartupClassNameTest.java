package com.gallop.fastddd.maven.plugin;

import org.apache.maven.plugin.MojoExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code init-project} 的启动类与上下文生成的类同名时，生成之前就让构建失败。
 *
 * <p>历史缺陷：启动类按 artifactId 取名（return-request-service → ReturnRequestService），上下文的应用服务按
 * 上下文名取名（return_request → ReturnRequestService）。{@code -Dinit.artifactId=return-request-service
 * -Dinit.contexts=return_request} 能生成成功，项目启动时 Spring 把两个类注册成同名的 Bean，报
 * ConflictingBeanDefinitionException。命名规则没有改，只加了校验。</p>
 *
 * <p>拦下的范围是上下文生成的每一个类。其中真正让项目启动不了的，是同名的类为 Spring Bean 的时候
 * （Service、Controller、Mapper、RepositoryImpl；启动类本身就是 Bean）；同名的只是聚合根、状态枚举这类时，
 * 用 1.0.8 实测项目能启动，也照样拦下。</p>
 *
 * @author gallop
 * @since 2026-12-13
 */
class InitProjectMojoStartupClassNameTest {

    @TempDir
    Path tempDir;

    @Test
    void startupClassNamedLikeAContextServiceFailsBeforeAnythingIsGenerated() {
        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> generate("return-request-service", "RICH", "return_request", false));

        assertTrue(e.getMessage().contains("return-request-service"), "要写明 artifactId: " + e.getMessage());
        assertTrue(e.getMessage().contains("return_request"), "要写明上下文名: " + e.getMessage());
        assertTrue(e.getMessage().contains("ReturnRequestService"), "要写明冲突的类名: " + e.getMessage());
        assertTrue(e.getMessage().contains("无法启动"), "要写明后果: " + e.getMessage());
        assertTrue(e.getMessage().contains("-Dinit.artifactId") && e.getMessage().contains("上下文名"),
                "要写明怎么办（换 artifactId 或换上下文名）: " + e.getMessage());
        assertNothingGenerated();
    }

    /** 聚合根不是 Spring Bean（这样的项目其实能启动），按「任何同名的类都拦下」的规则一样失败。 */
    @Test
    void startupClassNamedLikeTheAggregateRootFailsAsWell() {
        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> generate("return-request", "RICH", "return_request", false));

        assertTrue(e.getMessage().contains("ReturnRequest"), e.getMessage());
        assertNothingGenerated();
    }

    /** 同名的是 Spring Bean 的时候（这里是应用服务），错误信息要把「项目无法启动」讲清楚。 */
    @Test
    void messageNamesTheBeansThatMakeTheProjectFailToStart() {
        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> generate("order-mapper", "RICH", "order", false));

        assertTrue(e.getMessage().contains("Spring Bean") && e.getMessage().contains("ConflictingBeanDefinitionException"),
                e.getMessage());
    }

    /** 领域事件类只在开启事件模块时生成：没开的时候，和它同名不算冲突。 */
    @Test
    void startupClassNamedLikeTheEventClassCountsOnlyWhenTheEventModuleIsOn() throws Exception {
        generate("order-created-event", "RICH", "order", false);

        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> generate("order-created-event", "RICH", "order", true));
        assertTrue(e.getMessage().contains("OrderCreatedEvent"), e.getMessage());
    }

    @Test
    void otherStartupNamesPass() throws Exception {
        Path project = generate("returns-service", "RICH", "return_request", false);

        assertTrue(Files.isRegularFile(project.resolve("src/main/java/com/example/ReturnsService.java")),
                "启动类按 artifactId 取名");
        assertTrue(Files.isRegularFile(project.resolve(
                        "src/main/java/com/example/returnRequest/application/ReturnRequestService.java")),
                "上下文的应用服务按上下文名取名");
    }

    /** ANEMIC 不生成上下文，这条校验对它没有影响：原有行为不变。 */
    @Test
    void anemicProjectsAreNotAffected() throws Exception {
        generate("return-request-service", "ANEMIC", null, false);

        MojoExecutionException e = assertThrows(MojoExecutionException.class,
                () -> generate("anemic-ctx", "ANEMIC", "return_request", false));
        assertTrue(e.getMessage().contains("modelType=RICH"), "ANEMIC 带上下文仍是原来的报错: " + e.getMessage());
    }

    /** 顶层类型声明：行首的 class / interface / record / enum，带可选的 public 等修饰符。 */
    private static final Pattern TYPE_DECLARATION = Pattern.compile(
            "^(?:public\\s+)?(?:abstract\\s+)?(?:final\\s+)?(?:class|interface|record|enum)\\s+([A-Za-z0-9_]+)",
            Pattern.MULTILINE);

    /**
     * 校验用的类型清单必须就是上下文实际生成的那一份：生成的源文件里声明的顶层类型，一个不多、一个不少。
     * 往上下文里加一种类、或者改了类名而没改清单时，这里会红——否则启动类的校验就会漏报或多报。
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void contextTypeListMatchesTheClassesAContextReallyGenerates(boolean event) throws Exception {
        Path project = generate("types-" + event, "RICH", "order", event);

        Set<String> declared = new TreeSet<>();
        try (Stream<Path> sources = Files.walk(project.resolve("src/main/java/com/example/order"))) {
            for (Path file : sources.filter(path -> path.toString().endsWith(".java")).toList()) {
                Matcher type = TYPE_DECLARATION.matcher(Files.readString(file));
                assertTrue(type.find(), file + " 里找不到顶层类型声明");
                declared.add(type.group(1));
            }
        }
        assertEquals(new TreeSet<>(InitProjectMojo.generatedContextClassNames("Order", event)), declared);
    }

    // ==================== 辅助 ====================

    private Path generate(String artifactId, String modelType, String contexts, boolean event) throws Exception {
        InitProjectMojo mojo = new InitProjectMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "groupId", "com.example");
        MojoFields.set(mojo, "artifactId", artifactId);
        MojoFields.set(mojo, "version", "1.0.0");
        MojoFields.set(mojo, "modelType", modelType);
        MojoFields.set(mojo, "databaseType", "H2");
        MojoFields.set(mojo, "contexts", contexts);
        MojoFields.set(mojo, "enableEvent", event);
        MojoFields.set(mojo, "outputDir", tempDir.toFile());
        mojo.execute();
        return tempDir.resolve(artifactId);
    }

    /** 校验在生成之前：输出目录里不该出现任何项目目录。 */
    private void assertNothingGenerated() {
        try (Stream<Path> generated = Files.list(tempDir)) {
            assertTrue(generated.count() == 0, "构建失败时不该生成任何文件");
        } catch (IOException e) {
            throw new AssertionError("读取输出目录失败: " + tempDir, e);
        }
    }
}
