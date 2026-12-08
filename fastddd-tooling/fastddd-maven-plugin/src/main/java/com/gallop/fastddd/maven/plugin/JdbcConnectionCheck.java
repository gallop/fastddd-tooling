package com.gallop.fastddd.maven.plugin;

import org.apache.maven.plugin.MojoFailureException;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * 数据库连接可达性校验与「无法连接」失败消息（{@code generate-code} / {@code generate-doc} 共用；包级可见便于单测）。
 *
 * <p>规则：连不上数据库即构建失败（{@link MojoFailureException}），消息含从 JDBC URL 解析出的
 * 主机 / 端口 / 库名与底层原因；<b>绝不含密码</b>（不输出 URL 原文，原因文本中若出现密码串一律打码）。</p>
 *
 * <p>历史缺陷：{@code generate-code} 在指定 {@code codegen.tables} 时连接失败只逐表 WARNING，
 * 随后以「没有找到任何表」收尾，BUILD SUCCESS 且零产物；未指定 tables 时虽失败但消息只有「代码生成失败」。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
final class JdbcConnectionCheck {

    /** 密码打码占位。 */
    static final String MASK = "******";

    /** 原因文本最长字符数（驱动消息偶有整段 SQL 回显）。 */
    private static final int MAX_REASON_LENGTH = 600;

    /** 异常链最大遍历深度（防自引用环）。 */
    private static final int MAX_CAUSE_DEPTH = 20;

    private JdbcConnectionCheck() {
    }

    /**
     * 建立一次连接以确认数据库可达；任何失败均转为构建失败。
     *
     * @param driverClassName 驱动类名（非 null）
     * @param url             JDBC URL
     * @param username        用户名
     * @param password        密码（仅用于连接，不进入消息）
     * @throws MojoFailureException 驱动类未找到或无法建立连接
     */
    static void verifyReachable(String driverClassName, String url, String username, String password)
            throws MojoFailureException {
        try {
            Class.forName(driverClassName);
        } catch (ClassNotFoundException e) {
            throw new MojoFailureException(cannotConnectPrefix(url) + "数据库驱动类未找到: " + driverClassName, e);
        }
        try (Connection ignored = DriverManager.getConnection(url, username, password)) {
            // 仅验证可达性，随即归还
        } catch (SQLException e) {
            throw cannotConnect(url, e, password);
        }
    }

    /**
     * 构造「无法连接数据库」失败。
     *
     * @param url      JDBC URL（仅提取主机 / 端口 / 库名）
     * @param cause    底层异常（保留在异常链上，供 {@code -e} 排障）
     * @param password 密码（仅用于打码）
     * @return 构建失败异常
     */
    static MojoFailureException cannotConnect(String url, Throwable cause, String password) {
        return new MojoFailureException(cannotConnectPrefix(url) + describeCause(cause, password), cause);
    }

    /**
     * 异常链最深处的原因（优先取最深的 {@link SQLException}），压成单行并给密码打码。
     *
     * @param cause    异常链起点
     * @param password 密码（仅用于打码）
     * @return 单行原因
     */
    static String describeCause(Throwable cause, String password) {
        String reason = null;
        Throwable root = null;
        int depth = 0;
        for (Throwable t = cause; t != null && depth < MAX_CAUSE_DEPTH; t = t.getCause(), depth++) {
            if (t == root) {
                break;
            }
            root = t;
            if (t instanceof SQLException && hasText(t.getMessage())) {
                reason = t.getMessage();
            }
        }
        if (reason == null && root != null && hasText(root.getMessage())) {
            reason = root.getMessage();
        }
        if (reason == null) {
            reason = cause != null ? cause.getClass().getName() : JdbcUrls.UNKNOWN;
        }
        String singleLine = reason.replaceAll("\\s*[\\r\\n]+\\s*", " ").trim();
        if (singleLine.length() > MAX_REASON_LENGTH) {
            singleLine = singleLine.substring(0, MAX_REASON_LENGTH) + "...";
        }
        return mask(singleLine, password);
    }

    /**
     * 把文本中出现的密码串替换为 {@link #MASK}。
     *
     * @param text   文本
     * @param secret 密码
     * @return 打码后的文本
     */
    static String mask(String text, String secret) {
        return secret == null || secret.isEmpty() ? text : text.replace(secret, MASK);
    }

    private static String cannotConnectPrefix(String url) {
        return "无法连接数据库 (" + JdbcUrls.describe(url) + "): ";
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}
