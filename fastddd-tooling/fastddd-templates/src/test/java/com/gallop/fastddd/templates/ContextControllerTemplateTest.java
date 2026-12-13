package com.gallop.fastddd.templates;

import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 上下文 Controller 模板的资源路径和文档文字。
 *
 * <p>历史缺陷：{@code Controller.ftl} 给资源路径一律加 s，上下文名以 s 结尾时就多出一个
 * （after_sales 得到 {@code /api/afterSaless}）；{@code @Tag} 和「List all」的摘要文字同样。</p>
 *
 * <p>现在：变量名以 s 结尾时不再加 s（{@code /api/afterSales}），其余不变（order_item 仍是
 * {@code /api/orderItems}）。只处理结尾的 s，不做 y → ies 之类的变化。</p>
 *
 * @author gallop
 * @since 2026-12-13
 */
class ContextControllerTemplateTest {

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
    void contextNameNotEndingWithSKeepsItsPluralPath() throws IOException {
        String controller = render("OrderItem", "orderItem");

        assertThat(controller)
                .contains("@RequestMapping(\"/api/orderItems\")")
                .contains("@Tag(name = \"OrderItems\")")
                .contains("@Operation(summary = \"List all OrderItems\")");
    }

    @Test
    void contextNameEndingWithSDoesNotGetASecondS() throws IOException {
        String controller = render("AfterSales", "afterSales");

        assertThat(controller)
                .contains("@RequestMapping(\"/api/afterSales\")")
                .contains("@Tag(name = \"AfterSales\")")
                .contains("@Operation(summary = \"List all AfterSales\")")
                .doesNotContain("afterSaless")
                .doesNotContain("AfterSaless");
    }

    /** Controller.ftl 用到的变量，与 InitProjectMojo 生成单个上下文时放进变量表的同名。 */
    private String render(String className, String varName) throws IOException {
        String contextPackage = "com.example.app." + varName;
        Map<String, Object> vars = new HashMap<>();
        vars.put("contextInterfacesPkg", contextPackage + ".interfaces");
        vars.put("contextApplicationPkg", contextPackage + ".application");
        vars.put("contextDomainPkg", contextPackage + ".domain");
        vars.put("contextDtoPkg", contextPackage + ".interfaces.dto");
        vars.put("aggregateClassName", className);
        vars.put("aggregateVarName", varName);
        vars.put("author", "gallop");
        vars.put("date", "2026-12-13");
        return renderer.render("project/context/Controller.ftl", vars);
    }
}
