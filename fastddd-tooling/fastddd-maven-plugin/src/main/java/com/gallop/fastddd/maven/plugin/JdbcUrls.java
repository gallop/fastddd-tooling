package com.gallop.fastddd.maven.plugin;

import java.util.Locale;

/**
 * JDBC URL 主机 / 端口 / 库名解析（仅用于失败消息中的定位信息；包级可见便于单测）。
 *
 * <p>只提取 host、port、database 三个定位字段，<b>绝不输出 URL 原文</b>——SQL Server 等驱动的 URL
 * 可以携带 password 参数。覆盖 Maven 插件已支持自动检测的五种数据库形态：</p>
 * <ul>
 *   <li>MySQL / PostgreSQL：{@code //host:port/database?params}（端口缺省分别回退 3306 / 5432）</li>
 *   <li>Oracle：{@code thin:@//host:port/service} 或 {@code thin:@host:port:sid}（端口缺省 1521）</li>
 *   <li>SQL Server：{@code //host:port;databaseName=x}（端口缺省 1433）</li>
 *   <li>H2：{@code mem:x} / {@code file:x} / {@code tcp://host:port/x}</li>
 * </ul>
 *
 * @author gallop
 * @since 1.0.8
 */
final class JdbcUrls {

    /** 无法从 URL 得到的字段以此占位。 */
    static final String UNKNOWN = "?";

    private static final int MAX_PARAM_LENGTH = 200;

    private JdbcUrls() {
    }

    /**
     * 定位信息三元组。
     *
     * @param host     主机
     * @param port     端口
     * @param database 库名（或 Oracle service/sid）
     */
    record Endpoint(String host, String port, String database) {
    }

    /**
     * 从 JDBC URL 解析主机 / 端口 / 库名。
     *
     * @param url JDBC URL
     * @return 三元组；无法解析的字段为 {@link #UNKNOWN}
     */
    static Endpoint parse(String url) {
        if (url == null || url.isBlank()) {
            return new Endpoint(UNKNOWN, UNKNOWN, UNKNOWN);
        }
        String s = url.trim();
        if (!s.startsWith("jdbc:")) {
            return new Endpoint(UNKNOWN, UNKNOWN, UNKNOWN);
        }
        s = s.substring("jdbc:".length());
        int colon = s.indexOf(':');
        if (colon < 0) {
            return new Endpoint(UNKNOWN, UNKNOWN, UNKNOWN);
        }
        String subProtocol = s.substring(0, colon).toLowerCase(Locale.ROOT);
        String rest = s.substring(colon + 1);
        if ("oracle".equals(subProtocol)) {
            // jdbc:oracle:thin:@//host:port/service 或 jdbc:oracle:thin:@host:port:sid
            int at = rest.lastIndexOf('@');
            rest = at >= 0 ? rest.substring(at + 1) : rest;
        }

        String host = null;
        String port = null;
        String database = null;
        String tail = "";

        int authorityStart = rest.indexOf("//");
        if (authorityStart >= 0) {
            String authority = rest.substring(authorityStart + 2);
            int end = indexOfAny(authority, "/;?\\");
            if (end >= 0) {
                tail = authority.substring(end);
                authority = authority.substring(0, end);
            }
            String first = authority.split(",")[0].trim(); // 多主机形态取第一个
            if (first.startsWith("[")) { // IPv6 字面量 [::1]:3306
                int close = first.indexOf(']');
                host = close >= 0 ? first.substring(0, close + 1) : first;
                int p = first.indexOf(':', close + 1);
                port = p >= 0 ? first.substring(p + 1) : null;
            } else {
                int p = first.lastIndexOf(':');
                if (p >= 0) {
                    host = first.substring(0, p);
                    port = first.substring(p + 1);
                } else {
                    host = first;
                }
            }
        } else if ("oracle".equals(subProtocol)) {
            String[] segments = rest.split("[;?]")[0].split(":");
            host = segments.length > 0 ? segments[0] : null;
            port = segments.length > 1 ? segments[1] : null;
            database = segments.length > 2 ? segments[2] : null;
        } else if ("h2".equals(subProtocol)) {
            // jdbc:h2:mem:name / jdbc:h2:file:path / jdbc:h2:~/path（tcp:// 与 ssl:// 形态走 // 分支）
            String target = rest.split("[;?]")[0];
            if (target.startsWith("mem:")) {
                host = "(mem)";
                database = target.substring(4);
            } else if (target.startsWith("file:")) {
                host = "(file)";
                database = target.substring(5);
            } else {
                host = "(embedded)";
                database = target;
            }
        } else {
            // 形如 jdbc:postgresql:database（主机与端口取驱动默认值）
            String target = rest.split("[;?]")[0];
            database = target.startsWith("/") ? target.substring(1) : target;
        }

        if (database == null && !tail.isEmpty()) {
            int queryStart = indexOfAny(tail, "?;");
            String path = queryStart >= 0 ? tail.substring(0, queryStart) : tail;
            String params = queryStart >= 0 ? tail.substring(queryStart + 1) : "";
            if (!path.isEmpty() && !"/".equals(path)) {
                database = path.startsWith("/") ? path.substring(1) : path;
            }
            if (database == null) {
                database = paramValue(params, "databaseName");
            }
        }

        return new Endpoint(orUnknown(host), orUnknown(orDefault(port, defaultPort(subProtocol))),
                orUnknown(database));
    }

    /**
     * 失败消息用的定位串：{@code host=127.0.0.1, port=18497, database=codegen}。
     *
     * @param url JDBC URL
     * @return 不含密码与 URL 原文的定位串
     */
    static String describe(String url) {
        Endpoint endpoint = parse(url);
        return "host=" + endpoint.host() + ", port=" + endpoint.port() + ", database=" + endpoint.database();
    }

    /**
     * SQL Server 的 URL 没有写 {@code databaseName} 时返回一句提示，其余情况返回空串。
     *
     * <p>不写时连接落在系统库 {@code master} 里，那里只有系统表，读表的结果是一张表都没有。
     * 提示里不带主机、端口和 URL 原文。</p>
     *
     * @param url JDBC URL
     * @return 提示，以句号开头，可以直接接在一条消息后面
     */
    static String missingDatabaseNameHint(String url) {
        if (url == null || !url.trim().toLowerCase(Locale.ROOT).startsWith("jdbc:sqlserver:")) {
            return "";
        }
        if (!UNKNOWN.equals(parse(url).database())) {
            return "";
        }
        return "。SQL Server 的 URL 没有写 databaseName，连接落在系统库 master 里，那里只有系统表；"
                + "要读业务表请加上 databaseName=<库名>";
    }

    // ==================== 内部实现 ====================

    private static String defaultPort(String subProtocol) {
        return switch (subProtocol) {
            case "mysql", "mysql+srv", "mariadb" -> "3306";
            case "postgresql" -> "5432";
            case "oracle" -> "1521";
            case "sqlserver" -> "1433";
            default -> null;
        };
    }

    private static int indexOfAny(String s, String chars) {
        for (int i = 0; i < s.length(); i++) {
            if (chars.indexOf(s.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }

    private static String paramValue(String params, String key) {
        for (String pair : params.split("[&;]")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).trim().equalsIgnoreCase(key)) {
                String value = pair.substring(eq + 1).trim();
                return value.length() > MAX_PARAM_LENGTH ? value.substring(0, MAX_PARAM_LENGTH) : value;
            }
        }
        return null;
    }

    private static String orDefault(String value, String fallback) {
        return value != null && !value.isEmpty() ? value : fallback;
    }

    private static String orUnknown(String value) {
        return value != null && !value.isEmpty() ? value : UNKNOWN;
    }
}
