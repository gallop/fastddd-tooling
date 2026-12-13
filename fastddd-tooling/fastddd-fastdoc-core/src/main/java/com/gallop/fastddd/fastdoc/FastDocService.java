package com.gallop.fastddd.fastdoc;

import com.gallop.fastddd.fastdoc.model.DatabaseDocMetadata;
import com.gallop.fastddd.fastdoc.model.TableDocMetadata;
import lombok.extern.slf4j.Slf4j;

import javax.sql.DataSource;
import java.sql.*;
import java.util.*;

/**
 * FastDoc数据库文档生成服务
 * 提供数据库元数据提取和文档生成功能
 *
 * @author gallop
 * @date 2024-12-19
 */
@Slf4j
public class FastDocService {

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

    private final DataSource dataSource;
    private final boolean includeSystemTables;
    private final List<String> tablePatterns;

    public FastDocService(DataSource dataSource) {
        this(dataSource, false, null);
    }

    /**
     * @param dataSource          数据源
     * @param includeSystemTables 是否把系统库、系统 schema 里的表也写进文档
     * @param tablePattern        只写表名匹配的表：JDBC 通配符（% 任意多个字符，_ 单个字符），逗号分隔多个模式；
     *                            null 或空白表示全部表
     */
    public FastDocService(DataSource dataSource, boolean includeSystemTables, String tablePattern) {
        this.dataSource = dataSource;
        this.includeSystemTables = includeSystemTables;
        this.tablePatterns = splitTablePatterns(tablePattern);
    }
    private final Map<Integer, String> jdbcTypeToJavaType = new HashMap<>();
    private final Map<Integer, String> jdbcTypeToSqlType = new HashMap<>();

    /**
     * 初始化JDBC类型映射
     */
    {
        // JDBC类型到Java类型映射
        jdbcTypeToJavaType.put(Types.CHAR, "String");
        jdbcTypeToJavaType.put(Types.VARCHAR, "String");
        jdbcTypeToJavaType.put(Types.LONGVARCHAR, "String");
        jdbcTypeToJavaType.put(Types.NCHAR, "String");
        jdbcTypeToJavaType.put(Types.NVARCHAR, "String");
        jdbcTypeToJavaType.put(Types.LONGNVARCHAR, "String");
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
        jdbcTypeToJavaType.put(Types.NCLOB, "String");

        // JDBC类型到SQL类型映射
        jdbcTypeToSqlType.put(Types.CHAR, "CHAR");
        jdbcTypeToSqlType.put(Types.VARCHAR, "VARCHAR");
        jdbcTypeToSqlType.put(Types.LONGVARCHAR, "TEXT");
        jdbcTypeToSqlType.put(Types.NCHAR, "NCHAR");
        jdbcTypeToSqlType.put(Types.NVARCHAR, "NVARCHAR");
        jdbcTypeToSqlType.put(Types.LONGNVARCHAR, "NTEXT");
        jdbcTypeToSqlType.put(Types.NUMERIC, "NUMERIC");
        jdbcTypeToSqlType.put(Types.DECIMAL, "DECIMAL");
        jdbcTypeToSqlType.put(Types.BIT, "BIT");
        jdbcTypeToSqlType.put(Types.BOOLEAN, "BOOLEAN");
        jdbcTypeToSqlType.put(Types.TINYINT, "TINYINT");
        jdbcTypeToSqlType.put(Types.SMALLINT, "SMALLINT");
        jdbcTypeToSqlType.put(Types.INTEGER, "INT");
        jdbcTypeToSqlType.put(Types.BIGINT, "BIGINT");
        jdbcTypeToSqlType.put(Types.REAL, "REAL");
        jdbcTypeToSqlType.put(Types.FLOAT, "FLOAT");
        jdbcTypeToSqlType.put(Types.DOUBLE, "DOUBLE");
        jdbcTypeToSqlType.put(Types.BINARY, "BINARY");
        jdbcTypeToSqlType.put(Types.VARBINARY, "VARBINARY");
        jdbcTypeToSqlType.put(Types.LONGVARBINARY, "BLOB");
        jdbcTypeToSqlType.put(Types.DATE, "DATE");
        jdbcTypeToSqlType.put(Types.TIME, "TIME");
        jdbcTypeToSqlType.put(Types.TIMESTAMP, "TIMESTAMP");
        jdbcTypeToSqlType.put(Types.BLOB, "BLOB");
        jdbcTypeToSqlType.put(Types.CLOB, "CLOB");
        jdbcTypeToSqlType.put(Types.NCLOB, "NCLOB");
    }

    /**
     * 提取数据库文档元数据
     *
     * @return 数据库文档元数据
     */
    public DatabaseDocMetadata extractDatabaseMetadata() {
        log.info("开始提取数据库文档元数据");

        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();

            // 连接所在的库：MySQL、SQL Server 的 catalog，PostgreSQL 的 database；Oracle 和 URL 里没有库名时为 null
            String catalog = catalogOf(connection);
            String schema = connection.getSchema();

            DatabaseDocMetadata databaseDoc = new DatabaseDocMetadata();

            // 设置数据库基本信息
            databaseDoc.setDatabaseName(connection.getCatalog());
            databaseDoc.setDatabaseType(metaData.getDatabaseProductName());
            databaseDoc.setDatabaseVersion(metaData.getDatabaseProductVersion());
            databaseDoc.setDriverName(metaData.getDriverName());
            databaseDoc.setDriverVersion(metaData.getDriverVersion());
            databaseDoc.setUrl(metaData.getURL());
            databaseDoc.setUserName(metaData.getUserName());
            databaseDoc.setGenerateTime(new java.util.Date());

            // 获取当前库所有表的元数据
            List<TableDocMetadata> tables = extractTablesMetadata(metaData, catalog, schema);
            databaseDoc.setTables(tables);

            log.info("数据库文档元数据提取完成，共提取{}张表", tables.size());
            return databaseDoc;

        } catch (SQLException e) {
            log.error("提取数据库文档元数据失败", e);
            throw new IllegalStateException("提取数据库文档元数据失败", e);
        }
    }

    /**
     * 提取指定表的文档元数据
     *
     * @param tableName 表名
     * @return 表文档元数据
     */
    public TableDocMetadata extractTableMetadata(String tableName) {
        log.info("开始提取表[{}]的文档元数据", tableName);

        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData metaData = connection.getMetaData();

            // 只在连接所在的库里找：不带库去读，别的库里的同名表会被当成这张表
            TableDocMetadata table = extractSingleTableMetadata(metaData, catalogOf(connection), null, tableName);
            if (table != null) {
                log.info("表[{}]文档元数据提取完成", tableName);
            } else {
                log.warn("未找到表[{}]", tableName);
            }

            return table;

        } catch (SQLException e) {
            log.error("提取表[{}]文档元数据失败", tableName, e);
            throw new IllegalStateException("提取表文档元数据失败: " + tableName, e);
        }
    }

    /**
     * 提取当前库所有表的元数据
     *
     * <p>读表时带上连接所在的库（catalog）：不带库去读，MySQL、SQL Server 驱动会把同一台服务器上
     * 其他库的表一并返回。系统库、系统 schema 里的表默认跳过，只看表所在的库和 schema，不看表名。</p>
     *
     * @param metaData 数据库元数据
     * @param catalog  连接所在的库
     * @param schema   连接所在的 schema
     * @return 表元数据列表
     * @throws SQLException SQL异常
     */
    private List<TableDocMetadata> extractTablesMetadata(DatabaseMetaData metaData, String catalog, String schema)
            throws SQLException {
        // 同一张表可能被多个表名模式命中，按「库 + schema + 表名」去重
        Map<String, TableDocMetadata> tables = new LinkedHashMap<>();

        String databaseProductName = metaData.getDatabaseProductName();
        for (String tablePattern : tablePatterns) {
            // 先把表清单读完，再逐表提取。提取单表时要再读一次表清单（extractSingleTableMetadata），
            // SQL Server 驱动复用读表清单的语句，边遍历边提取会在下一次 next() 报「结果集已关闭」
            List<TableRef> found = new ArrayList<>();
            try (ResultSet rs = metaData.getTables(catalog, null, tablePattern, new String[]{"TABLE"})) {
                while (rs.next()) {
                    found.add(new TableRef(rs.getString("TABLE_CAT"), rs.getString("TABLE_SCHEM"),
                            rs.getString("TABLE_NAME")));
                }
            }

            for (TableRef ref : found) {
                String key = ref.catalog() + "/" + ref.schema() + "/" + ref.name();

                if (tables.containsKey(key)
                        || (!includeSystemTables
                                && isSystemTable(ref.catalog(), ref.schema(), catalog, schema, databaseProductName))) {
                    continue;
                }

                TableDocMetadata table = extractSingleTableMetadata(metaData, ref.catalog(), ref.schema(), ref.name());
                if (table != null) {
                    tables.put(key, table);
                }
            }
        }

        return new ArrayList<>(tables.values());
    }

    /** 表清单里的一行：表所在的库、schema 和表名。 */
    private record TableRef(String catalog, String schema, String name) {
    }

    /**
     * 提取单个表的元数据
     *
     * @param metaData  数据库元数据
     * @param catalog   表所在的库；null 表示不限
     * @param schema    表所在的 schema；null 表示不限
     * @param tableName 表名
     * @return 表元数据
     * @throws SQLException SQL异常
     */
    private TableDocMetadata extractSingleTableMetadata(DatabaseMetaData metaData, String catalog, String schema,
                                                        String tableName) throws SQLException {
        // 获取表基本信息
        try (ResultSet rs = metaData.getTables(catalog, schema, tableName, new String[]{"TABLE"})) {
            if (rs.next()) {
                TableDocMetadata table = new TableDocMetadata();
                table.setTableName(rs.getString("TABLE_NAME"));
                table.setTableComment(rs.getString("REMARKS"));
                table.setTableType(rs.getString("TABLE_TYPE"));

                // 获取列信息
                extractColumnsMetadata(metaData, catalog, schema, table);

                // 获取主键信息
                extractPrimaryKeysMetadata(metaData, catalog, schema, table);

                // 获取索引信息
                extractIndexesMetadata(metaData, catalog, schema, table);

                // 获取外键信息
                extractForeignKeysMetadata(metaData, catalog, schema, table);

                return table;
            }
        }

        return null;
    }

    /**
     * 提取列元数据
     *
     * @param metaData 数据库元数据
     * @param catalog  表所在的库；null 表示不限
     * @param schema   表所在的 schema；null 表示不限
     * @param table    表元数据
     * @throws SQLException SQL异常
     */
    private void extractColumnsMetadata(DatabaseMetaData metaData, String catalog, String schema,
                                        TableDocMetadata table) throws SQLException {
        try (ResultSet rs = metaData.getColumns(catalog, schema, table.getTableName(), "%")) {
            while (rs.next()) {
                TableDocMetadata.ColumnDocMetadata column = new TableDocMetadata.ColumnDocMetadata();

                column.setColumnName(rs.getString("COLUMN_NAME"));
                column.setColumnComment(rs.getString("REMARKS"));
                column.setOrdinalPosition(rs.getInt("ORDINAL_POSITION"));

                int dataType = rs.getInt("DATA_TYPE");
                column.setDataType(dataType);
                column.setDataTypeName(rs.getString("TYPE_NAME"));
                column.setColumnSize(rs.getInt("COLUMN_SIZE"));
                column.setDecimalDigits(rs.getInt("DECIMAL_DIGITS"));
                column.setNullable(rs.getInt("NULLABLE") == DatabaseMetaData.columnNullable);

                String defaultValue = rs.getString("COLUMN_DEF");
                column.setDefaultValue(defaultValue);

                // 设置Java类型和SQL类型
                column.setJavaType(jdbcTypeToJavaType.getOrDefault(dataType, "Object"));
                column.setSqlType(jdbcTypeToSqlType.getOrDefault(dataType, "UNKNOWN"));

                // 检查是否自增列
                String isAutoIncrement = rs.getString("IS_AUTOINCREMENT");
                column.setAutoIncrement("YES".equals(isAutoIncrement));

                table.getColumns().add(column);
            }
        }
    }

    /**
     * 提取主键元数据
     *
     * @param metaData 数据库元数据
     * @param catalog  表所在的库；null 表示不限
     * @param schema   表所在的 schema；null 表示不限
     * @param table    表元数据
     * @throws SQLException SQL异常
     */
    private void extractPrimaryKeysMetadata(DatabaseMetaData metaData, String catalog, String schema,
                                            TableDocMetadata table) throws SQLException {
        try (ResultSet rs = metaData.getPrimaryKeys(catalog, schema, table.getTableName())) {
            while (rs.next()) {
                String columnName = rs.getString("COLUMN_NAME");
                String pkName = rs.getString("PK_NAME");
                int keySeq = rs.getInt("KEY_SEQ");

                // 在列列表中找到对应的列，并标记为主键
                for (TableDocMetadata.ColumnDocMetadata column : table.getColumns()) {
                    if (column.getColumnName().equals(columnName)) {
                        column.setPrimaryKey(true);
                        column.setPrimaryKeyName(pkName);
                        column.setPrimaryKeySequence(keySeq);
                        table.getPrimaryKeys().add(column);
                        break;
                    }
                }
            }
        }
    }

    /**
     * 提取索引元数据
     *
     * @param metaData 数据库元数据
     * @param catalog  表所在的库；null 表示不限
     * @param schema   表所在的 schema；null 表示不限
     * @param table    表元数据
     * @throws SQLException SQL异常
     */
    private void extractIndexesMetadata(DatabaseMetaData metaData, String catalog, String schema,
                                        TableDocMetadata table) throws SQLException {
        try (ResultSet rs = metaData.getIndexInfo(catalog, schema, table.getTableName(), false, false)) {
            Map<String, TableDocMetadata.IndexDocMetadata> indexMap = new HashMap<>();

            while (rs.next()) {
                String indexName = rs.getString("INDEX_NAME");

                // 跳过主键索引
                if (indexName == null || "PRIMARY".equals(indexName)) {
                    continue;
                }

                TableDocMetadata.IndexDocMetadata index = indexMap.computeIfAbsent(indexName, k -> {
                    TableDocMetadata.IndexDocMetadata idx = new TableDocMetadata.IndexDocMetadata();
                    idx.setIndexName(indexName);
                    try {
                        idx.setUnique(!rs.getBoolean("NON_UNIQUE"));
                        idx.setIndexType(rs.getString("TYPE"));
                    } catch (SQLException e) {
                        log.warn("读取索引[{}]元数据失败: {}", indexName, e.getMessage());
                    }
                    return idx;
                });

                String columnName = rs.getString("COLUMN_NAME");
                if (columnName != null) {
                    index.getColumns().add(columnName);
                }
            }

            table.setIndexes(new ArrayList<>(indexMap.values()));
        }
    }

    /**
     * 提取外键元数据
     *
     * @param metaData 数据库元数据
     * @param catalog  表所在的库；null 表示不限
     * @param schema   表所在的 schema；null 表示不限
     * @param table    表元数据
     * @throws SQLException SQL异常
     */
    private void extractForeignKeysMetadata(DatabaseMetaData metaData, String catalog, String schema,
                                            TableDocMetadata table) throws SQLException {
        try (ResultSet rs = metaData.getImportedKeys(catalog, schema, table.getTableName())) {
            while (rs.next()) {
                TableDocMetadata.ForeignKeyDocMetadata foreignKey = new TableDocMetadata.ForeignKeyDocMetadata();

                foreignKey.setForeignKeyName(rs.getString("FK_NAME"));
                foreignKey.setColumnName(rs.getString("FKCOLUMN_NAME"));
                foreignKey.setReferencedTableName(rs.getString("PKTABLE_NAME"));
                foreignKey.setReferencedColumnName(rs.getString("PKCOLUMN_NAME"));
                foreignKey.setUpdateRule(rs.getInt("UPDATE_RULE"));
                foreignKey.setDeleteRule(rs.getInt("DELETE_RULE"));

                table.getForeignKeys().add(foreignKey);
            }
        }
    }

    /**
     * 把逗号分隔的表名模式拆开；没有给出任何模式时返回只含 % 的列表（全部表）
     */
    private static List<String> splitTablePatterns(String tablePattern) {
        if (tablePattern == null || tablePattern.isBlank()) {
            return List.of("%");
        }
        List<String> patterns = new ArrayList<>();
        for (String item : tablePattern.split(",")) {
            String pattern = item.trim();
            if (!pattern.isEmpty() && !patterns.contains(pattern)) {
                patterns.add(pattern);
            }
        }
        return patterns.isEmpty() ? List.of("%") : List.copyOf(patterns);
    }

    /**
     * 判断一张表是不是系统表：只看它所在的库和 schema，不看表名。
     *
     * <p>业务表的表名同样可能以 sys、user_ 这类前缀开头，按表名前缀判断会把 sys_user 这样的表漏掉。
     * MySQL 的系统表在 mysql 等系统库里，PostgreSQL、SQL Server 的在 pg_catalog、sys 等 schema 里
     * （SQL Server 的每个用户库都自带 sys schema 里的系统表），看所在位置才准。连接本身所在的库和 schema
     * 不算系统库：连上去就是为了给它写文档。例外是 SQL Server 的系统库：URL 里不写 databaseName 时，
     * 连接落在 master 里，那里只有系统表。</p>
     *
     * <p>{@code generate-code}（{@code DatabaseMetadataService}）用的是同一条规则；两个模块之间没有依赖，
     * 各留一份，改这里时也要改那里。</p>
     *
     * @param tableCatalog        表所在的库
     * @param tableSchema         表所在的 schema
     * @param currentCatalog      连接所在的库
     * @param currentSchema       连接所在的 schema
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

    private static boolean isSqlServer(String databaseProductName) {
        return databaseProductName != null
                && databaseProductName.toLowerCase(Locale.ROOT).contains("sql server");
    }

    private static boolean isSystemSchema(String schema) {
        String lower = schema.toLowerCase(Locale.ROOT);
        return lower.startsWith("pg_") || SYSTEM_SCHEMAS.contains(lower);
    }

    private static boolean isSame(String one, String other) {
        return one == null ? other == null : one.equalsIgnoreCase(other);
    }

    /**
     * 读表时使用的库：连接的当前库。
     *
     * <p>JDBC URL 里没有写库名时，MySQL 驱动的 {@code getCatalog()} 返回空串，Oracle 驱动返回 null。
     * 这两种情况都不限库，所以空串按 null 处理；带着空串去读，一张表都读不到。</p>
     */
    private static String catalogOf(Connection connection) throws SQLException {
        String catalog = connection.getCatalog();
        return catalog == null || catalog.isBlank() ? null : catalog;
    }
}