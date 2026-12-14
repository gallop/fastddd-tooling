package com.gallop.fastddd.maven.plugin;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * 测试专用 JDBC 驱动：不连接任何数据库，经 {@link Proxy} 返回预置的 {@link DatabaseMetaData}。
 *
 * <p>让 {@code generate-code}、{@code generate-doc} 在单测里走完整的「连接 → 读表 → 生成」路径而无需真实数据库，
 * 且不引入任何新测试依赖。只实现 {@code DatabaseMetadataService}、{@code FastDocService} 用到的方法
 * （{@code getTables} / {@code getColumns} / {@code getPrimaryKeys} / {@code getIndexInfo} / {@code getImportedKeys}
 * 及 {@link ResultSet} 的按列名取值）。</p>
 *
 * <p>每张预置表归属一个库（catalog，缺省 {@link #DEFAULT_CATALOG}）和一个 schema（缺省 null）。
 * 读表方法按传入的 catalog / schema 参数过滤，传 null 表示不限，与真实驱动的约定一致；
 * 连接的当前库由 {@link #connectsTo} 指定（缺省 {@link #DEFAULT_CATALOG}，JDBC URL 里没有库名时是 {@link #NO_DATABASE}）。</p>
 *
 * <p>读表清单（{@code getTables}）按 SQL Server 驱动的行为来：驱动复用读表清单的语句，再读一次，
 * 上一次读出的结果集就被关掉了（之后 {@code next()} 报「结果集已关闭」）。这是几个支持的驱动里最严格的一个，
 * 按它来写，读表代码如果在遍历表清单的途中又去读表清单，测试就会失败。{@link #getDatabaseProductName()}
 * 缺省是 {@link #DEFAULT_PRODUCT}，用 {@link #product} 换成别的数据库。</p>
 *
 * @author gallop
 * @since 1.0.8
 */
public final class CannedMetadataDriver implements Driver {

    /** 本驱动接受的 URL 前缀（端口仅为占位，不会发起任何网络连接）。 */
    public static final String URL_PREFIX = "jdbc:fdt108a:canned:";

    /** 测试里传给 Mojo 的 JDBC URL（不会发起任何网络连接）。 */
    public static final String URL = URL_PREFIX + "//127.0.0.1:1/canned_db";

    private static final String SQL_SERVER_TEST_HOST = "canned.invalid";

    /**
     * SQL Server 形态、没有写 {@code databaseName} 的 JDBC URL，同样由本驱动应答（主机名是测试专用的占位）。
     * 只有这个主机名会被接受，写成别的 SQL Server 地址的 URL 仍然落到真实驱动上。
     */
    public static final String SQL_SERVER_URL = "jdbc:sqlserver://" + SQL_SERVER_TEST_HOST + ":1433;encrypt=false";

    /** 缺省的数据库产品名，即 {@code DatabaseMetaData#getDatabaseProductName()} 的缺省返回值。 */
    public static final String DEFAULT_PRODUCT = "CannedDB";

    /** SQL Server 驱动报告的数据库产品名。 */
    public static final String SQL_SERVER = "Microsoft SQL Server";

    /** 默认的当前库：预置表缺省归属它，{@code Connection#getCatalog()} 缺省返回它。 */
    public static final String DEFAULT_CATALOG = "canned_db";

    /**
     * JDBC URL 里没有写库名。按 MySQL 驱动的约定，这时 {@code Connection#getCatalog()} 返回空串而不是 null，
     * 读表方法带上这个空串去的库也一张表都读不到。
     */
    public static final String NO_DATABASE = "";

    /** 默认预置表：t_user、t_order（各含 id BIGINT 主键）。 */
    public static final String USER_TABLE = "t_user";
    public static final String ORDER_TABLE = "t_order";

    private static final CannedMetadataDriver INSTANCE = new CannedMetadataDriver();
    private static volatile List<CannedTable> served = defaultTables();
    private static volatile String currentCatalog = DEFAULT_CATALOG;
    private static volatile String currentProduct = DEFAULT_PRODUCT;
    /** 还没有关闭的读表清单结果集；下一次读表清单时把它们关掉（SQL Server 驱动复用语句的行为）。 */
    private static final List<ResultSetHandler> openTableResults = new ArrayList<>();

    static {
        try {
            DriverManager.registerDriver(INSTANCE);
        } catch (SQLException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /** 公共无参构造：{@code HikariConfig#setDriverClassName} 会实例化驱动类。 */
    public CannedMetadataDriver() {
    }

    /** 让 {@code Class.forName(CannedMetadataDriver.class.getName())} 触发注册。 */
    public static void ensureRegistered() {
        // static initializer does the registration
    }

    /** 替换预置表（每张表含一列 id BIGINT 主键与一列 name VARCHAR）。 */
    public static void serveSimpleTables(String... tableNames) {
        List<CannedTable> tables = new ArrayList<>();
        for (String name : tableNames) {
            tables.add(CannedTable.simple(name));
        }
        served = List.copyOf(tables);
    }

    /** 直接指定元数据里的表（可跨库、跨 schema；用完调 {@link #reset()}）。 */
    public static void serve(CannedTable... tables) {
        served = List.of(tables);
    }

    /**
     * 指定连接的当前库，即 {@code Connection#getCatalog()} 的返回值。
     *
     * @param catalog 库名；JDBC URL 里没有库名时传 {@link #NO_DATABASE}（MySQL 驱动的约定）
     */
    public static void connectsTo(String catalog) {
        currentCatalog = catalog;
    }

    /** 指定数据库产品名，即 {@code DatabaseMetaData#getDatabaseProductName()} 的返回值；例如 {@link #SQL_SERVER}。 */
    public static void product(String productName) {
        currentProduct = productName;
    }

    /** 恢复默认预置表、默认当前库和默认产品名。 */
    public static void reset() {
        served = defaultTables();
        currentCatalog = DEFAULT_CATALOG;
        currentProduct = DEFAULT_PRODUCT;
        openTableResults.clear();
    }

    private static List<CannedTable> defaultTables() {
        return List.of(
                new CannedTable(USER_TABLE, "用户表", List.of(
                        CannedColumn.of("id", Types.BIGINT, "BIGINT", 20, 0, false, "主键", "NO"),
                        CannedColumn.of("username", Types.VARCHAR, "VARCHAR", 50, 0, false, "用户名", "NO"),
                        CannedColumn.of("password", Types.VARCHAR, "VARCHAR", 100, 0, false, "密码", "NO"),
                        CannedColumn.of("created_at", Types.TIMESTAMP, "DATETIME", 19, 0, true, "创建时间", "NO")
                ), "id"),
                new CannedTable(ORDER_TABLE, "订单表", List.of(
                        CannedColumn.of("id", Types.BIGINT, "BIGINT", 20, 0, false, "主键", "NO"),
                        CannedColumn.of("order_no", Types.VARCHAR, "VARCHAR", 32, 0, false, "订单号", "NO"),
                        CannedColumn.of("amount", Types.DECIMAL, "DECIMAL", 10, 2, true, "金额", "NO")
                ), "id"));
    }

    // ==================== java.sql.Driver ====================

    @Override
    public Connection connect(String url, Properties info) {
        if (!acceptsURL(url)) {
            return null;
        }
        String connectedUrl = url;
        return newProxy(Connection.class, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getMetaData":
                    return metadata(connectedUrl);
                case "getCatalog":
                    return currentCatalog;
                case "getSchema":
                    return null;
                case "isClosed":
                    return false;
                case "isValid":
                    return true;
                default:
                    return defaultValue(method);
            }
        });
    }

    @Override
    public boolean acceptsURL(String url) {
        return url != null && (url.startsWith(URL_PREFIX) || url.startsWith("jdbc:sqlserver://" + SQL_SERVER_TEST_HOST));
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) {
        return new DriverPropertyInfo[0];
    }

    @Override
    public int getMajorVersion() {
        return 4;
    }

    @Override
    public int getMinorVersion() {
        return 0;
    }

    @Override
    public boolean jdbcCompliant() {
        return false;
    }

    @Override
    public Logger getParentLogger() {
        return Logger.getLogger("canned");
    }

    // ==================== 预置元数据 ====================

    private static DatabaseMetaData metadata(String url) {
        List<CannedTable> snapshot = served;
        return newProxy(DatabaseMetaData.class, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getTables": { // (catalog, schema, tableNamePattern, types[])
                    List<Map<String, Object>> rows = new ArrayList<>();
                    for (CannedTable table : snapshot) {
                        if (inScope(table, (String) args[0], (String) args[1])
                                && matches((String) args[2], table.name())) {
                            rows.add(row("TABLE_CAT", table.catalog(), "TABLE_SCHEM", table.schema(),
                                    "TABLE_NAME", table.name(), "TABLE_TYPE", "TABLE", "REMARKS", table.remark()));
                        }
                    }
                    // SQL Server 驱动复用读表清单的语句：再读一次，上一次读出的结果集就关掉了
                    for (ResultSetHandler previous : openTableResults) {
                        previous.close();
                    }
                    openTableResults.clear();
                    return resultSet(rows, true);
                }
                case "getColumns": { // (catalog, schema, tableNamePattern, columnNamePattern)
                    List<Map<String, Object>> rows = new ArrayList<>();
                    for (CannedTable table : snapshot) {
                        if (!inScope(table, (String) args[0], (String) args[1])
                                || !table.name().equals(args[2])) {
                            continue;
                        }
                        int ordinal = 1;
                        for (CannedColumn column : table.columns()) {
                            if (matches((String) args[3], column.name())) {
                                rows.add(row("TABLE_NAME", table.name(), "COLUMN_NAME", column.name(),
                                        "DATA_TYPE", column.dataType(), "TYPE_NAME", column.typeName(),
                                        "COLUMN_SIZE", column.size(), "DECIMAL_DIGITS", column.digits(),
                                        "NULLABLE", column.nullable() ? DatabaseMetaData.columnNullable
                                                : DatabaseMetaData.columnNoNulls,
                                        "REMARKS", column.remark(), "COLUMN_DEF", null,
                                        "ORDINAL_POSITION", ordinal, "IS_AUTOINCREMENT", column.autoIncrement(),
                                        "IS_NULLABLE", column.nullable() ? "YES" : "NO",
                                        "SQL_DATA_TYPE", column.dataType(), "SQL_DATETIME_SUB", 0));
                            }
                            ordinal++;
                        }
                    }
                    return resultSet(rows);
                }
                case "getPrimaryKeys":    // (catalog, schema, table)
                case "getIndexInfo":      // (catalog, schema, table, unique, approximate)：预置表没有索引
                case "getImportedKeys": { // (catalog, schema, table)：预置表没有外键
                    List<Map<String, Object>> rows = new ArrayList<>();
                    for (CannedTable table : snapshot) {
                        if ("getPrimaryKeys".equals(method.getName())
                                && inScope(table, (String) args[0], (String) args[1])
                                && table.name().equals(args[2])) {
                            rows.add(row("TABLE_NAME", table.name(), "COLUMN_NAME", table.pkColumn(),
                                    "PK_NAME", "PRIMARY", "KEY_SEQ", 1));
                        }
                    }
                    return resultSet(rows);
                }
                case "getDatabaseProductName":
                    return currentProduct;
                case "getDatabaseProductVersion":
                    return "1.0";
                case "getDriverName":
                    return "canned";
                case "getDriverVersion":
                    return "1.0";
                case "getURL":
                    return url;
                case "getUserName":
                    return "sa";
                default:
                    return defaultValue(method);
            }
        });
    }

    private static ResultSet resultSet(List<Map<String, Object>> rows) {
        return resultSet(rows, false);
    }

    /** {@code tableList=true}：这是读表清单的结果集，记下来，下一次读表清单时它会被关掉。 */
    private static ResultSet resultSet(List<Map<String, Object>> rows, boolean tableList) {
        ResultSetHandler handler = new ResultSetHandler(rows);
        if (tableList) {
            openTableResults.add(handler);
        }
        return newProxy(ResultSet.class, handler);
    }

    /** catalog / schema 参数为 null 表示不限；schema 参数按 JDBC 约定是模式（支持 % 和 _）。 */
    private static boolean inScope(CannedTable table, String catalog, String schema) {
        if (catalog != null && !catalog.equalsIgnoreCase(table.catalog())) {
            return false;
        }
        return schema == null || (table.schema() != null && matches(schema, table.schema()));
    }

    private static boolean matches(String pattern, String value) {
        if (pattern == null || pattern.isEmpty() || "%".equals(pattern)) {
            return true;
        }
        if (pattern.indexOf('%') >= 0 || pattern.indexOf('_') >= 0) {
            String regex = Pattern.quote(pattern).replace("%", "\\E.*\\Q").replace("_", "\\E.\\Q");
            return value.matches(regex);
        }
        return pattern.equals(value);
    }

    private static Map<String, Object> row(Object... keyValues) {
        Map<String, Object> row = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            row.put((String) keyValues[i], keyValues[i + 1]);
        }
        return row;
    }

    // ==================== Proxy 基础设施 ====================

    @SuppressWarnings("unchecked")
    private static <T> T newProxy(Class<T> type, InvocationHandler handler) {
        return (T) Proxy.newProxyInstance(CannedMetadataDriver.class.getClassLoader(),
                new Class<?>[] {type}, handler);
    }

    /** 基本类型返回零值，引用类型返回 null——覆盖未被显式处理的 JDBC 方法。 */
    private static Object defaultValue(Method method) {
        Class<?> returnType = method.getReturnType();
        if (!returnType.isPrimitive()) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == char.class) {
            return '\0';
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == float.class) {
            return 0f;
        }
        if (returnType == double.class) {
            return 0d;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        return 0;
    }

    private static Object objectMethod(Object proxy, Method method, Object[] args) {
        switch (method.getName()) {
            case "toString":
                return "canned-" + proxy.getClass().getInterfaces()[0].getSimpleName();
            case "hashCode":
                return System.identityHashCode(proxy);
            case "equals":
                return proxy == args[0];
            default:
                return null;
        }
    }

    private static boolean isObjectMethod(Method method) {
        return method.getDeclaringClass() == Object.class;
    }

    /** 基于 {@code List<Map>} 的只前向结果集：支持 next / close / 按列名 get{Type}。 */
    private static final class ResultSetHandler implements InvocationHandler {

        private final List<Map<String, Object>> rows;
        private int cursor = -1;
        private boolean closed;

        private ResultSetHandler(List<Map<String, Object>> rows) {
            this.rows = rows;
        }

        /** 驱动复用语句时被关掉：之后再取下一行就报「结果集已关闭」。 */
        private void close() {
            closed = true;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (isObjectMethod(method)) {
                return objectMethod(proxy, method, args);
            }
            switch (method.getName()) {
                case "next":
                    if (closed) {
                        // 与 SQL Server 驱动同一个说法
                        throw new SQLException("结果集已关闭。");
                    }
                    return ++cursor < rows.size();
                case "close":
                    closed = true;
                    return null;
                case "isClosed":
                    return closed;
                case "wasNull":
                    return false;
                case "getMetaData":
                    return null;
                default:
                    break;
            }
            if (method.getName().startsWith("get") && args != null && args.length > 0
                    && cursor >= 0 && cursor < rows.size()) {
                Object key = args[0];
                Object value = key instanceof String ? rows.get(cursor).get(key) : null;
                return convert(value, method.getReturnType());
            }
            return defaultValue(method);
        }

        private static Object convert(Object value, Class<?> targetType) {
            if (value == null) {
                return targetType.isPrimitive() ? zero(targetType) : null;
            }
            if (targetType == String.class) {
                return String.valueOf(value);
            }
            if (targetType == int.class || targetType == Integer.class) {
                return ((Number) value).intValue();
            }
            if (targetType == long.class || targetType == Long.class) {
                return ((Number) value).longValue();
            }
            if (targetType == boolean.class || targetType == Boolean.class) {
                return value instanceof Boolean ? value : Boolean.parseBoolean(value.toString());
            }
            return value;
        }

        private static Object zero(Class<?> targetType) {
            if (targetType == int.class) {
                return 0;
            }
            if (targetType == long.class) {
                return 0L;
            }
            if (targetType == boolean.class) {
                return false;
            }
            if (targetType == double.class) {
                return 0d;
            }
            if (targetType == float.class) {
                return 0f;
            }
            return null;
        }
    }

    // ==================== 预置数据模型 ====================

    /** 预置表：归属库 {@code catalog} 下的 schema {@code schema}（可为 null）。 */
    record CannedTable(String catalog, String schema, String name, String remark, List<CannedColumn> columns,
                       String pkColumn) {

        /** 当前库（{@link CannedMetadataDriver#DEFAULT_CATALOG}）里的一张表。 */
        CannedTable(String name, String remark, List<CannedColumn> columns, String pkColumn) {
            this(DEFAULT_CATALOG, null, name, remark, columns, pkColumn);
        }

        static CannedTable simple(String name) {
            return simple(DEFAULT_CATALOG, null, name);
        }

        /** 指定库、schema 里的一张简单表：id BIGINT 主键，外加一列 name VARCHAR。 */
        static CannedTable simple(String catalog, String schema, String name) {
            return new CannedTable(catalog, schema, name, name, Arrays.asList(
                    CannedColumn.of("id", Types.BIGINT, "BIGINT", 20, 0, false, "主键", "NO"),
                    CannedColumn.of("name", Types.VARCHAR, "VARCHAR", 64, 0, true, "名称", "NO")), "id");
        }
    }

    /** 预置列。 */
    record CannedColumn(String name, int dataType, String typeName, int size, int digits, boolean nullable,
                        String remark, String autoIncrement) {

        static CannedColumn of(String name, int dataType, String typeName, int size, int digits, boolean nullable,
                               String remark, String autoIncrement) {
            return new CannedColumn(name, dataType, typeName, size, digits, nullable, remark, autoIncrement);
        }
    }
}
