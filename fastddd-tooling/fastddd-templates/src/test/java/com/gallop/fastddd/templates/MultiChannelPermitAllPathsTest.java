package com.gallop.fastddd.templates;

import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.AntPathMatcher;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 多端模板 {@code multi-channel/sub-app-application.yml.ftl} 的 {@code permit-all-paths} 契约
 * （Tooling 1.0.8）。
 *
 * <p>历史缺陷：子应用配置把 {@code /api/auth/**} 整体放行——{@code /api/auth/userinfo}、
 * {@code /api/auth/logout} 这两个需要令牌的端点也变成公开；同时列表里没有接口文档路径，而
 * {@code fastddd.security.http.permit-all-paths} 是<b>整体替换</b>框架默认白名单、不是追加，
 * 所以 {@code /doc.html} 变成 401（补上 {@code /doc.html} 后页面白屏，脚本在 {@code /webjars/**} 下）。</p>
 *
 * <p>修复语义：列表 = 框架默认白名单原样一份（{@code SecurityHttpProperties}，框架提交
 * {@code 5891545}，随 1.1.4 发布，顺序同默认值）。生成的子应用自己公开的认证端点
 * （{@code /api/auth/login}、{@code /api/auth/refresh}）与 Actuator 健康检查本来就在默认白名单里，
 * 不需要另加。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class MultiChannelPermitAllPathsTest {

    /** 框架默认白名单，顺序与 {@code SecurityHttpProperties.permitAllPaths} 的默认值一致。 */
    private static final List<String> FRAMEWORK_DEFAULT_WHITELIST = List.of(
            "/public/**",
            "/auth/**",
            "/api/auth/login",
            "/api/auth/code/send",
            "/api/auth/refresh",
            "/actuator/health",
            "/actuator/health/**",
            "/actuator/info",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/swagger-resources/**",
            "/doc.html",
            "/webjars/**",
            "/error");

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
    void permitAllPathsIsExactlyTheFrameworkDefaultWhitelist() throws IOException {
        assertThat(permitAllPaths()).containsExactlyElementsOf(FRAMEWORK_DEFAULT_WHITELIST);
    }

    /** 需要令牌的端点不得被任何放行规则命中（{@code /api/auth/**} 通配符已移除）。 */
    @Test
    void tokenRequiredAuthEndpointsStayProtectedWhilePublicOnesArePermitted() throws IOException {
        List<String> paths = permitAllPaths();
        AntPathMatcher matcher = new AntPathMatcher();

        assertThat(paths).doesNotContain("/api/auth/**");
        for (String path : paths) {
            assertThat(matcher.match(path, "/api/auth/userinfo"))
                    .as("需要令牌的 /api/auth/userinfo 不得被放行规则 %s 命中", path).isFalse();
            assertThat(matcher.match(path, "/api/auth/logout"))
                    .as("需要令牌的 /api/auth/logout 不得被放行规则 %s 命中", path).isFalse();
        }

        for (String publicPath : List.of(
                "/api/auth/login", "/api/auth/refresh", "/api/auth/code/send",
                "/actuator/health", "/actuator/health/liveness", "/actuator/info",
                "/doc.html", "/webjars/js/app.js", "/swagger-ui/index.html",
                "/v3/api-docs", "/swagger-resources/configuration/ui", "/error")) {
            assertThat(paths.stream().anyMatch(pattern -> matcher.match(pattern, publicPath)))
                    .as("公开路径 %s 必须被放行", publicPath).isTrue();
        }
    }

    // ==================== 辅助 ====================

    private List<String> permitAllPaths() throws IOException {
        Map<String, Object> subApp = new LinkedHashMap<>();
        subApp.put("port", "8081");
        subApp.put("moduleName", "customer-app");
        subApp.put("channel", "CUSTOMER");
        subApp.put("corsOrigins", "http://localhost:3000");
        subApp.put("wechatMiniAppId", "");
        subApp.put("wechatMiniSecret", "");
        subApp.put("packageName", "com.example.customer");

        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("subApp", subApp);
        vars.put("databaseType", "MYSQL");
        vars.put("databaseName", "shop");
        vars.put("basePackage", "com.example");

        Map<String, Object> root = new Yaml().load(renderer.render("project/multi-channel/sub-app-application.yml.ftl", vars));
        Object http = root.get("fastddd") instanceof Map<?, ?> fastddd ? ((Map<?, ?>) fastddd).get("security") : null;
        Object permitAll = http instanceof Map<?, ?> security ? ((Map<?, ?>) security).get("http") : null;
        Object paths = permitAll instanceof Map<?, ?> httpMap ? ((Map<?, ?>) httpMap).get("permit-all-paths") : null;
        assertThat(paths).as("fastddd.security.http.permit-all-paths").isInstanceOf(List.class);
        @SuppressWarnings("unchecked")
        List<String> result = (List<String>) paths;
        return result;
    }
}
