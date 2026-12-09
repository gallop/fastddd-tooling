package com.gallop.fastddd.maven.plugin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code init-project} 对目标 Framework 版本做的矩阵校验（Tooling 1.0.8）。
 *
 * <p>历史缺陷：校验只查兼容矩阵的 {@code framework-lines}（平台基线线），认证配套登记在
 * {@code compatible-tuples}。Framework 1.1.x 的认证版本只登记在元组里，所以每个认证过的配套版本
 * （如 1.1.3）都会让 {@code init-project} 打一条「未在兼容矩阵登记」的 WARNING。
 * 修复：两处任一有登记就算已登记，两处都没有才告警。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
class InitProjectMojoFrameworkVersionMatrixTest {

    private static final String UNREGISTERED = "未在兼容矩阵登记";

    @TempDir
    Path tempDir;

    @Test
    void frameworkVersionRegisteredInCompatibleTuplesDoesNotWarn() throws Exception {
        // 1.1.3 只登记在 compatible-tuples（Tooling 1.0.7 的配套元组），framework-lines 里没有它
        RecordingLog log = generate("1.1.3");

        assertTrue(log.warnings.stream().noneMatch(w -> w.contains(UNREGISTERED)),
                "认证过的配套版本不得告警: " + log.warnings);
    }

    @Test
    void unregisteredFrameworkVersionStillWarns() throws Exception {
        RecordingLog log = generate("9.9.9");

        assertEquals(1, log.warnings.stream().filter(w -> w.contains(UNREGISTERED)).count(),
                "两处都没登记的版本仍须告警: " + log.warnings);
        String warning = log.warnings.stream().filter(w -> w.contains(UNREGISTERED)).findFirst().orElseThrow();
        assertTrue(warning.contains("9.9.9"), warning);
    }

    private RecordingLog generate(String frameworkVersion) throws Exception {
        InitProjectMojo mojo = new InitProjectMojo();
        RecordingLog log = new RecordingLog();
        mojo.setLog(log);
        MojoFields.set(mojo, "groupId", "com.example");
        MojoFields.set(mojo, "artifactId", "matrix-app");
        MojoFields.set(mojo, "version", "1.0.0");
        MojoFields.set(mojo, "packageName", "com.example.matrix");
        MojoFields.set(mojo, "modelType", "ANEMIC");
        MojoFields.set(mojo, "databaseType", "H2");
        MojoFields.set(mojo, "fastdddVersion", frameworkVersion);
        MojoFields.set(mojo, "outputDir", tempDir.toFile());
        mojo.execute();
        return log;
    }
}
