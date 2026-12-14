package com.gallop.fastddd.codegen.service;

import com.gallop.fastddd.codegen.config.DatabaseConfig;
import com.gallop.fastddd.common.model.ColumnMetadata;
import com.gallop.fastddd.common.model.TableMetadata;
import com.gallop.fastddd.codegen.util.NamingUtils;
import com.gallop.fastddd.tooling.api.DatabaseIntrospector;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.*;
import java.util.*;

/**
 * 数据库元数据提取服务
 *
 * <p>实现 Tooling 稳定契约 {@link DatabaseIntrospector}（SPLIT-003），使消费方可面向契约编程，
 * 不再绑定本具体类。{@link #getAllTables()} / {@link #getTable(String)} 签名与契约一致。</p>
 *
 * @author gallop
 * @date 2023-10-10
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DatabaseMetadataService implements DatabaseIntrospector {

    /**
     * SQL Server 的 datetimeoffset 列。mssql-jdbc 不报 JDBC 标准的 TIMESTAMP_WITH_TIMEZONE，报的是它自己的类型码
     * （microsoft.sql.Types.DATETIMEOFFSET）；驱动不是本模块的编译期依赖，所以写数值。
     */
    private static final int MSSQL_DATETIMEOFFSET = -155;
    /**
     * SQL Server 的 ntext、xml 列（microsoft.sql.Types.NTEXT），同样不是 JDBC 标准的类型码。
     */
    private static final int MSSQL_NTEXT = -16;

    private final DatabaseConfig databaseConfig;
    private final Map<Integer, String> jdbcTypeToJavaType = new HashMap<>();

    /**
     * 初始化JDBC类型到Java类型的映射
     */
    {
        jdbcTypeToJavaType.put(Types.CHAR, "String");
        jdbcTypeToJavaType.put(Types.VARCHAR, "String");
        jdbcTypeToJavaType.put(Types.LONGVARCHAR, "String");
        jdbcTypeToJavaType.put(Types.NUMERIC, "BigDecimal");
        jdbcTypeToJavaType.put(Types.DECIMAL, "BigDecimal");
        jdbcTypeToJavaType.put(Types.BIT, "Boolean");
        jdbcTypeToJavaType.put(Types.BOOLEAN, "Boolean");
        jdbcTypeToJavaType.put(Types.TINYINT, "Integer");
        jdbcTypeToJavaType.put(Types.SMALLINT, "Integer");
        jdbcTypeToJavaType.put(Types.INTEGER, "Integer");
        jdbcTypeToJavaType.put(Types.BIGINT, "Long");
        jdbcTypeToJavaType.put(Types.REAL, "Float");
        jdbcTypeToJavaType.put(Types.FLOAT, "Double");
        jdbcTypeToJavaType.put(Types.DOUBLE, "Double");
        jdbcTypeToJavaType.put(Types.BINARY, "byte[]");
        jdbcTypeToJavaType.put(Types.VARBINARY, "byte[]");
        jdbcTypeToJavaType.put(Types.LONGVARBINARY, "byte[]");
        jdbcTypeToJavaType.put(Types.DATE, "LocalDate");
        jdbcTypeToJavaType.put(Types.TIME, "LocalTime");
        jdbcTypeToJavaType.put(Types.TIMESTAMP, "LocalDateTime");
        jdbcTypeToJavaType.put(Types.BLOB, "byte[]");
        jdbcTypeToJavaType.put(Types.CLOB, "String");
        // 国家字符集类型和带时区的时间：JDBC 标准的类型码
        jdbcTypeToJavaType.put(Types.NVARCHAR, "String");
        jdbcTypeToJavaType.put(Types.NCHAR, "String");
        jdbcTypeToJavaType.put(Types.LONGNVARCHAR, "String");
        jdbcTypeToJavaType.put(Types.NCLOB, "String");
        jdbcTypeToJavaType.put(Types.TIMESTAMP_WITH_TIMEZONE, "OffsetDateTime");
        jdbcTypeToJavaType.put(Types.TIME_WITH_TIMEZONE, "OffsetTime");
        // SQL Server 驱动自报的类型码：datetimeoffset、ntext、xml 列
        jdbcTypeToJavaType.put(MSSQL_DATETIMEOFFSET, "OffsetDateTime");
        jdbcTypeToJavaType.put(MSSQL_NTEXT, "String");
    }

    /**
     * 获取数据库连接
     *
     * @return 数据库连接
     * @throws SQLException SQL异常
     */
    private Connection getConnection() throws SQLException {
        try {
            Class.forName(databaseConfig.getDriverClassName());
            return DriverManager.getConnection(
                    databaseConfig.getUrl(),
                    databaseConfig.getUsername(),
                    databaseConfig.getPassword()
            );
        } catch (ClassNotFoundException e) {
            throw new SQLException("数据库驱动类未找到: " + databaseConfig.getDriverClassName(), e);
        }
    }

    /**
     * 读表时使用的库：显式配置了 catalog 时用配置值，否则用连接的当前库。
     *
     * <p>不带库去读表，MySQL、SQL Server 驱动会把同一台服务器上其他库的表一并返回。</p>
     *
     * <p>JDBC URL 里没有写库名时，MySQL 驱动的 {@code getCatalog()} 返回空串。这时和以前一样不限库，
     * 所以空串按 null 处理；带着空串去读，一张表都读不到。</p>
     */
    private String catalogOf(Connection conn) throws SQLException {
        if (databaseConfig.getCatalog() != null && !databaseConfig.getCatalog().isBlank()) {
            return databaseConfig.getCatalog();
        }
        String catalog = conn.getCatalog();
        return catalog == null || catalog.isBlank() ? null : catalog;
    }

    /**
     * 获取所有表的元数据
     *
     * @return 表元数据列表
     */
    public List<TableMetadata> getAllTables() {
        List<TableMetadata> tables = new ArrayList<>();

        try (Connection conn = getConnection()) {
            DatabaseMetaData metaData = conn.getMetaData();
            String catalog = catalogOf(conn);
            String schema = databaseConfig.getSchema();

            // 获取所有表
            // 对于 MySQL: catalog 是数据库名, schema 通常为 null
            // 对于 PostgreSQL: schema 是模式名
            String databaseProductName = metaData.getDatabaseProductName();
            try (ResultSet rs = metaData.getTables(catalog, schema, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    // 系统表不生成代码：只看所在的库和 schema，不看表名。SQL Server 的每个用户库都自带
                    // sys schema 里的系统表，MySQL 的 URL 不写库名时会读到系统库里的表
                    if (isSystemTable(rs.getString("TABLE_CAT"), rs.getString("TABLE_SCHEM"), catalog, schema,
                            databaseProductName)) {
                        continue;
                    }

                    String tableName = rs.getString("TABLE_NAME");
                    String tableComment = rs.getString("REMARKS");
                    
                    // 创建表元数据对象
                    TableMetadata table = new TableMetadata();
                    table.setTableName(tableName);
                    table.setTableComment(tableComment);
                    
                    // 设置实体名称（去除表前缀，转为驼峰命名）
                    String entityName = tableName;
                    if (databaseConfig.getTablePrefix() != null && !databaseConfig.getTablePrefix().isEmpty()) {
                        if (entityName.startsWith(databaseConfig.getTablePrefix())) {
                            entityName = entityName.substring(databaseConfig.getTablePrefix().length());
                        }
                    }
                    table.setEntityName(NamingUtils.underscoreToCamel(entityName, true));
                    
                    // 获取表的列信息
                    getTableColumns(metaData, catalog, schema, table);

                    // 获取表的主键信息
                    getTablePrimaryKeys(metaData, catalog, schema, table);

                    tables.add(table);
                }
            }
        } catch (SQLException e) {
            log.error("获取数据库表元数据失败", e);
            throw new RuntimeException("获取数据库表元数据失败", e);
        }
        
        return tables;
    }

    /**
     * 获取指定表的元数据
     *
     * @param tableName 表名
     * @return 表元数据
     */
    public TableMetadata getTable(String tableName) {
        try (Connection conn = getConnection()) {
            DatabaseMetaData metaData = conn.getMetaData();
            String catalog = catalogOf(conn);
            String schema = databaseConfig.getSchema();

            // 获取表信息
            try (ResultSet rs = metaData.getTables(catalog, schema, tableName, new String[]{"TABLE"})) {
                if (rs.next()) {
                    String tableComment = rs.getString("REMARKS");
                    
                    // 创建表元数据对象
                    TableMetadata table = new TableMetadata();
                    table.setTableName(tableName);
                    table.setTableComment(tableComment);
                    
                    // 设置实体名称（去除表前缀，转为驼峰命名）
                    String entityName = tableName;
                    if (databaseConfig.getTablePrefix() != null && !databaseConfig.getTablePrefix().isEmpty()) {
                        if (entityName.startsWith(databaseConfig.getTablePrefix())) {
                            entityName = entityName.substring(databaseConfig.getTablePrefix().length());
                        }
                    }
                    table.setEntityName(NamingUtils.underscoreToCamel(entityName, true));
                    
                    // 获取表的列信息
                    getTableColumns(metaData, catalog, schema, table);

                    // 获取表的主键信息
                    getTablePrimaryKeys(metaData, catalog, schema, table);

                    return table;
                }
            }
        } catch (SQLException e) {
            log.error("获取表元数据失败: {}", tableName, e);
            throw new RuntimeException("获取表元数据失败: " + tableName, e);
        }
        
        return null;
    }

    /**
     * 获取表的列信息
     *
     * @param metaData 数据库元数据
     * @param catalog  表所在的库
     * @param schema   表所在的 schema
     * @param table    表元数据
     * @throws SQLException SQL异常
     */
    private void getTableColumns(DatabaseMetaData metaData, String catalog, String schema, TableMetadata table)
            throws SQLException {
        try (ResultSet rs = metaData.getColumns(catalog, schema, table.getTableName(), "%")) {
            while (rs.next()) {
                ColumnMetadata column = new ColumnMetadata();
                
                String columnName = rs.getString("COLUMN_NAME");
                column.setColumnName(columnName);
                column.setColumnComment(rs.getString("REMARKS"));
                column.setFieldName(NamingUtils.underscoreToCamel(columnName, false));
                
                int dataType = rs.getInt("DATA_TYPE");
                column.setDataType(dataType);
                column.setDataTypeName(rs.getString("TYPE_NAME"));
                column.setColumnSize(rs.getInt("COLUMN_SIZE"));
                column.setDecimalDigits(rs.getInt("DECIMAL_DIGITS"));
                column.setNullable(rs.getInt("NULLABLE") == DatabaseMetaData.columnNullable);
                
                // 设置Java类型
                String javaType = jdbcTypeToJavaType.getOrDefault(dataType, "Object");
                column.setJavaType(javaType);
                
                // 检查是否自增列（MySQL特有）
                String isAutoIncrement = rs.getString("IS_AUTOINCREMENT");
                column.setAutoIncrement("YES".equals(isAutoIncrement));
                
                table.getColumns().add(column);
            }
        }
    }

    /**
     * 获取表的主键信息
     *
     * @param metaData 数据库元数据
     * @param catalog  表所在的库
     * @param schema   表所在的 schema
     * @param table    表元数据
     * @throws SQLException SQL异常
     */
    private void getTablePrimaryKeys(DatabaseMetaData metaData, String catalog, String schema, TableMetadata table)
            throws SQLException {
        try (ResultSet rs = metaData.getPrimaryKeys(catalog, schema, table.getTableName())) {
            while (rs.next()) {
                String columnName = rs.getString("COLUMN_NAME");
                
                // 在列列表中找到对应的列，并标记为主键
                for (ColumnMetadata column : table.getColumns()) {
                    if (column.getColumnName().equals(columnName)) {
                        column.setPrimaryKey(true);
                        table.getPrimaryKeys().add(column);
                        break;
                    }
                }
            }
        }
    }

    // ==================== 系统表 ====================

    /** 连接所在的库之外、用来存放系统对象的库（小写）：MySQL 的系统库。 */
    private static final Set<String> SYSTEM_CATALOGS = Set.of(
            "information_schema", "mysql", "performance_schema", "sys");

    /**
     * SQL Server 的系统库（小写）。不带 {@code databaseName} 连上去时连接就落在 {@code master} 里，
     * 所以这几个库即使是连接所在的库也算系统库。别的数据库里叫 master、model 的是普通库，按产品名区分。
     */
    private static final Set<String> SQL_SERVER_SYSTEM_DATABASES = Set.of("master", "model", "msdb", "tempdb");

    /** 连接所在的 schema 之外、用来存放系统对象的 schema（小写）。PostgreSQL 的系统 schema 都以 pg_ 开头，另按前缀判断。 */
    private static final Set<String> SYSTEM_SCHEMAS = Set.of(
            "information_schema", "sys", "system", "pg_catalog", "ctxsys", "mdsys", "xdb", "wmsys", "outln", "audsys");

    /**
     * 判断一张表是不是系统表：只看它所在的库和 schema，不看表名。
     *
     * <p>业务表的表名同样可能以 sys、user_ 这类前缀开头，按表名前缀判断会把 sys_user 这样的表漏掉。
     * MySQL 的系统表在 mysql 等系统库里，PostgreSQL、SQL Server 的在 pg_catalog、sys 等 schema 里
     * （SQL Server 的每个用户库都自带 sys schema 里的系统表），看所在位置才准。读表时使用的 catalog、schema
     * 不算系统库：显式配置了就是为了读它。例外是 SQL Server 的系统库：URL 里不写 databaseName 时，
     * 连接落在 master 里，那里只有系统表。只对「生成全部的表」生效，{@code codegen.tables} 点名要的表照常生成。</p>
     *
     * <p>{@code generate-doc}（{@code FastDocService}）用的是同一条规则；两个模块之间没有依赖，
     * 各留一份，改这里时也要改那里。</p>
     *
     * @param tableCatalog        表所在的库
     * @param tableSchema         表所在的 schema
     * @param currentCatalog      读表时使用的库
     * @param currentSchema       读表时使用的 schema
     * @param databaseProductName 数据库产品名（{@code DatabaseMetaData#getDatabaseProductName()}）
     * @return 是否为系统表
     */
    private static boolean isSystemTable(String tableCatalog, String tableSchema,
                                         String currentCatalog, String currentSchema, String databaseProductName) {
        if (tableCatalog != null) {
            String catalog = tableCatalog.toLowerCase(Locale.ROOT);
            if (SQL_SERVER_SYSTEM_DATABASES.contains(catalog) && isSqlServer(databaseProductName)) {
                return true;
            }
            if (!isSame(tableCatalog, currentCatalog) && SYSTEM_CATALOGS.contains(catalog)) {
                return true;
            }
        }
        return !isSame(tableSchema, currentSchema) && tableSchema != null && isSystemSchema(tableSchema);
    }

    private static boolean isSystemSchema(String schema) {
        String lower = schema.toLowerCase(Locale.ROOT);
        return lower.startsWith("pg_") || SYSTEM_SCHEMAS.contains(lower);
    }

    private static boolean isSqlServer(String databaseProductName) {
        return databaseProductName != null
                && databaseProductName.toLowerCase(Locale.ROOT).contains("sql server");
    }

    private static boolean isSame(String one, String other) {
        return one == null ? other == null : one.equalsIgnoreCase(other);
    }
}