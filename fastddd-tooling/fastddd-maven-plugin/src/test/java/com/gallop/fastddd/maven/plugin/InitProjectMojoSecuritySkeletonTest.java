package com.gallop.fastddd.maven.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code init-project -Dinit.enableSecurity=true} 的生成物覆盖（Tooling 1.0.8）。
 *
 * <p>历史缺陷：简单布局只生成 {@code AppIdentityService}（SecurityIdentityService）。框架
 * {@code FastDddSecurityAutoConfiguration#securityPermissionService} 在没有
 * {@code SecurityPermissionService} Bean 时回退到抛 UnsupportedOperationException 的默认实现，
 * {@code AuthController.login} 取权限一步即异常并被兜底 catch 转为 401「认证失败」——
 * 即便身份 SPI 已实现也永远登不进去。修复：同包再生成 {@code AppPermissionService}（默认拒绝），
 * README 说明两个 SPI 都要实现后登录才可用，并点名登录路径调用的方法。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class InitProjectMojoSecuritySkeletonTest {

    @TempDir
    Path tempDir;

    @Test
    void securitySkeletonGeneratesBothSpiStubsAndExplainsThemInReadme() throws Exception {
        Path project = generate(true);

        String permission = Files.readString(
                project.resolve("src/main/java/com/example/sec/security/AppPermissionService.java"));
        assertTrue(permission.contains("package com.example.sec.security;"), permission);
        assertTrue(permission.contains("public class AppPermissionService implements SecurityPermissionService {"),
                permission);
        assertTrue(permission.contains("public List<String> getPermissionsByUserId(String userId)"), permission);
        assertTrue(permission.contains("public List<String> getRolesByUserId(String userId)"), permission);
        assertTrue(permission.contains("return Collections.emptyList();"), "默认拒绝: " + permission);
        assertTrue(permission.contains("// TODO:"), permission);
        assertFalse(permission.contains("${"), "不得残留 FreeMarker 插值: " + permission);

        // 与 AppIdentityService 同包同在
        assertTrue(Files.isRegularFile(
                project.resolve("src/main/java/com/example/sec/security/AppIdentityService.java")));

        String readme = Files.readString(project.resolve("README.md"));
        assertTrue(readme.contains("`AppIdentityService`") && readme.contains("`AppPermissionService`"),
                "README 须点名两个 SPI 实现类: " + readme);
        assertTrue(readme.contains("`loadUserByUsername(String)`") && readme.contains("`getUserInfo(String)`")
                && readme.contains("`getPermissionsByUserId(String)`"),
                "README 须点名登录路径调用的方法: " + readme);
        assertTrue(readme.contains("认证失败"), "README 须说明缺实现时登录返回「认证失败」: " + readme);
        assertTrue(readme.contains("`com.example.sec.security`"), readme);
    }

    @Test
    void withoutSecurityNoSkeletonAndNoReadmeSection() throws Exception {
        Path project = generate(false);

        assertFalse(Files.exists(project.resolve("src/main/java/com/example/sec/security")));
        String readme = Files.readString(project.resolve("README.md"));
        assertFalse(readme.contains("AppPermissionService"), "未启用安全模块时不得出现该段落: " + readme);
    }

    private Path generate(boolean enableSecurity) throws Exception {
        InitProjectMojo mojo = new InitProjectMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "groupId", "com.example");
        MojoFields.set(mojo, "artifactId", "sec-app");
        MojoFields.set(mojo, "version", "1.0.0");
        MojoFields.set(mojo, "packageName", "com.example.sec");
        MojoFields.set(mojo, "modelType", "ANEMIC");
        MojoFields.set(mojo, "databaseType", "H2");
        MojoFields.set(mojo, "enableSecurity", enableSecurity);
        MojoFields.set(mojo, "outputDir", tempDir.toFile());
        mojo.execute();
        return tempDir.resolve("sec-app");
    }
}
