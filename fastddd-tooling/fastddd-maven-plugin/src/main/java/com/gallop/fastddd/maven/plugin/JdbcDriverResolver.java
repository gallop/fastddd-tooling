package com.gallop.fastddd.maven.plugin;

import java.util.function.Consumer;

/**
 * JDBC 驱动类名解析（{@code generate-code} / {@code generate-doc} 共用；包级可见便于单测）。
 *
 * <p>约定：显式给出且非空白的 {@code driverClassName} 优先；否则按 JDBC URL 前缀自动检测；
 * 均无法识别时回退 MySQL 驱动并告警。返回值恒非 null。</p>
 *
 * <p>历史缺陷（Tooling 1.0.7，gallop/fastddd-framework#8）：两个 Mojo 先把可能为 null 的 {@code driverClassName}
 * 字段写进数据库配置（覆盖了配置类自带的默认值），之后才在参数校验里自动检测，检测结果从未回写，
 * 最终 {@code Class.forName(null)} 抛 NullPointerException。现把解析收敛到组装配置的这一处。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
final class JdbcDriverResolver {

    /** 无法识别 URL 前缀时的回退驱动（与生成器 {@code DatabaseConfig} 的默认值一致）。 */
    static final String FALLBACK_DRIVER = "com.mysql.cj.jdbc.Driver";

    /** 无法识别 URL 前缀时的告警文案。 */
    static final String UNDETECTED_WARNING = "无法自动检测数据库驱动，请手动指定 driverClassName 参数";

    private JdbcDriverResolver() {
    }

    /**
     * 解析最终生效的驱动类名。
     *
     * @param url                     JDBC URL（用于自动检测）
     * @param explicitDriverClassName 用户显式给出的驱动类名（null 或空白视为未给出）
     * @param warningSink             无法识别 URL 前缀时的告警接收器（通常为 {@code getLog()::warn}）
     * @return 非 null 的驱动类名
     */
    static String resolve(String url, String explicitDriverClassName, Consumer<String> warningSink) {
        if (explicitDriverClassName != null && !explicitDriverClassName.trim().isEmpty()) {
            return explicitDriverClassName;
        }
        return detect(url, warningSink);
    }

    /**
     * 按 JDBC URL 前缀自动检测驱动类名。
     *
     * @param url         JDBC URL
     * @param warningSink 无法识别前缀时的告警接收器
     * @return 检测到的驱动类名；无法识别时为 {@link #FALLBACK_DRIVER}
     */
    static String detect(String url, Consumer<String> warningSink) {
        if (url != null) {
            if (url.startsWith("jdbc:mysql:")) {
                return "com.mysql.cj.jdbc.Driver";
            } else if (url.startsWith("jdbc:postgresql:")) {
                return "org.postgresql.Driver";
            } else if (url.startsWith("jdbc:oracle:")) {
                return "oracle.jdbc.OracleDriver";
            } else if (url.startsWith("jdbc:sqlserver:")) {
                return "com.microsoft.sqlserver.jdbc.SQLServerDriver";
            } else if (url.startsWith("jdbc:h2:")) {
                return "org.h2.Driver";
            }
        }
        warningSink.accept(UNDETECTED_WARNING);
        return FALLBACK_DRIVER;
    }
}
