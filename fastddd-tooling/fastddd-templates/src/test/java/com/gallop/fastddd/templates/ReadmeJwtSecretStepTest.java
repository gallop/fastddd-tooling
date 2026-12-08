package com.gallop.fastddd.templates;

import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 生成项目 README 的 JWT 密钥步骤契约（Tooling 1.0.8）。
 *
 * <p>历史缺陷：启用 Security 模块生成的项目，{@code application.yml} 以 {@code ${JWT_SECRET}}
 * 引用 JWT 签名密钥、框架没有回落值，{@code JWT_SECRET} 没设置时启动失败；README 的快速开始
 * 只字未提这个变量。</p>
 *
 * <p>修复语义：仅当 Security 模块启用时，在「编译」与「运行」两步之间输出一个设置
 * {@code JWT_SECRET} 的步骤——用途、长度要求（至少 64 字节）、如何生成、POSIX shell 与
 * PowerShell 各一个带明显占位符的示例、变量缺失时的启动报错原文。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class ReadmeJwtSecretStepTest {

    /**
     * 框架 1.1.4 在 {@code JWT_SECRET} 没设置时的启动报错原文
     * （{@code JwtProperties.validateHmacSecret()}，框架提交 {@code 3c8d0d9}）。
     */
    private static final String FRAMEWORK_UNRESOLVED_PLACEHOLDER_ERROR =
            "fastddd.security.jwt.secret still contains the placeholder '${JWT_SECRET}': the variable is not set, "
            + "so Spring kept the placeholder text as the secret value. Define the variable in the environment "
            + "before starting; refusing to start with a placeholder as the JWT key";

    /** README 示例里的显式占位符：不是可用的密钥。 */
    private static final String PLACEHOLDER = "REPLACE_WITH_THE_GENERATED_VALUE";

    @Test
    void securityModuleRendersJwtSecretStepBetweenCompileAndRun() throws IOException {
        String readme = render("zh", Set.of("security"));

        assertThat(readme).as("启用 Security 模块时 README 必须交代 JWT_SECRET").contains("JWT_SECRET");
        assertThat(readme).contains("openssl rand -base64 64");
        assertThat(readme).contains("export JWT_SECRET=\"" + PLACEHOLDER + "\"");
        assertThat(readme).contains("$env:JWT_SECRET = \"" + PLACEHOLDER + "\"");
        assertThat(readme)
                .as("变量没设置时的启动报错必须原文引用")
                .contains(FRAMEWORK_UNRESOLVED_PLACEHOLDER_ERROR);

        int compile = readme.indexOf("### " + message("zh", "proj.readme.compile"));
        int jwtSecret = readme.indexOf("### " + message("zh", "proj.readme.jwtSecretTitle"));
        int run = readme.indexOf("### " + message("zh", "proj.readme.run"));
        assertThat(compile).isPositive();
        assertThat(jwtSecret).as("JWT 密钥步骤位于「编译」之后").isGreaterThan(compile);
        assertThat(run).as("JWT 密钥步骤位于「运行」之前").isGreaterThan(jwtSecret);
        // 步骤只出现一次
        assertThat(readme.split("### " + java.util.regex.Pattern.quote(message("zh", "proj.readme.jwtSecretTitle")), -1))
                .hasSize(2);
    }

    /** 未启用 Security 模块：README 不出现这一步（两种语言的标题都含 JWT_SECRET，按它判断）。 */
    @Test
    void withoutSecurityModuleReadmeHasNoJwtSecretStep() throws IOException {
        for (Set<String> modules : List.of(Set.<String>of(), Set.of("cache"))) {
            String readme = render("zh", modules);
            assertThat(readme).as("模块 %s", modules).doesNotContain("JWT_SECRET");
        }
    }

    @Test
    void englishReadmeRendersTheStepInEnglish() throws IOException {
        String readme = render("en", Set.of("security"));

        assertThat(readme).as("英文 README 同样必须有 JWT_SECRET 步骤").contains("JWT_SECRET");
        assertThat(readme).contains("### " + message("en", "proj.readme.jwtSecretTitle"));
        assertThat(readme).doesNotContain("### " + message("zh", "proj.readme.jwtSecretTitle"));
        assertThat(readme).contains(FRAMEWORK_UNRESOLVED_PLACEHOLDER_ERROR);
    }

    /** 示例只带明显的占位符；README 里没有看起来可用的密钥（没有 64 位以上的 base64 形态串）。 */
    @Test
    void jwtSecretExamplesCarryAnObviousPlaceholderNotAUsableSecret() throws IOException {
        String readme = render("en", Set.of("security"));

        List<String> assignments = readme.lines()
                .filter(line -> line.contains("JWT_SECRET=") || line.contains("JWT_SECRET = "))
                .collect(Collectors.toList());
        assertThat(assignments).as("POSIX shell 与 PowerShell 各一个赋值示例").hasSize(2);
        assertThat(assignments)
                .allMatch(line -> line.contains(PLACEHOLDER), "赋值示例只能用占位符，实际: " + assignments);
        assertThat(readme).doesNotContainPattern("[A-Za-z0-9+/]{64,}={0,2}");
    }

    // ==================== 辅助 ====================

    private static String render(String language, Set<String> modules) throws IOException {
        Configuration configuration = new Configuration(Configuration.VERSION_2_3_32);
        configuration.setClassForTemplateLoading(TemplateContext.class, "/templates");
        configuration.setDefaultEncoding(StandardCharsets.UTF_8.name());
        configuration.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        configuration.setLogTemplateExceptions(false);
        TemplateMessages.apply(configuration, language);

        TemplateContext context = TemplateContext.builder()
                .groupId("com.test")
                .artifactId("jwt-app")
                .version("1.0.0-SNAPSHOT")
                .packageName("com.test.app")
                .modelType(TemplateContext.ModelType.ANEMIC)
                .databaseType(TemplateContext.DatabaseType.MYSQL)
                .modules(modules)
                .fastdddVersion("1.1.4")
                .fastdddToolingVersion("1.0.8")
                .javaVersion("21")
                .springBootVersion("3.5.16")
                .build()
                .calculatePackages();
        return new TemplateRenderer(configuration).renderProjectTemplate("README.md.ftl", context);
    }

    /** 指定语言字典里的点分键取值（如 proj.readme.compile）。 */
    private static String message(String language, String dottedKey) {
        Object current = TemplateMessages.load(language);
        for (String part : dottedKey.split("\\.")) {
            current = ((Map<?, ?>) current).get(part);
        }
        return String.valueOf(current);
    }
}
