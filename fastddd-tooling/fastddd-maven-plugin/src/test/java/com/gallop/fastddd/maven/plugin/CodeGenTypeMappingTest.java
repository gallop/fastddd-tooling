package com.gallop.fastddd.maven.plugin;

import com.gallop.fastddd.maven.plugin.CannedMetadataDriver.CannedColumn;
import com.gallop.fastddd.maven.plugin.CannedMetadataDriver.CannedTable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Types;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code generate-code} 按列的 JDBC 类型决定字段的 Java 类型，生成的每个类里 {@code java.time} 的字段类型都要有 import。
 *
 * <p>历史缺陷：类型表只有 22 项，SQL Server 的 {@code nvarchar}、{@code nchar}、{@code nvarchar(max)}、{@code ntext}、
 * {@code xml}、带时区的 {@code datetimeoffset} 这些列查不到，字段类型成了 {@code Object}；ANEMIC 的实体模板只 import 了
 * {@code java.time.LocalDateTime}，{@code date}、{@code time} 列生成的 {@code LocalDate}、{@code LocalTime}
 * 字段缺 import，生成的代码编译不过。</p>
 *
 * @author gallop
 * @since 2026-12-14
 */
class CodeGenTypeMappingTest {

    private static final Pattern JAVA_TIME_FIELD =
            Pattern.compile("private (LocalDate|LocalTime|LocalDateTime|OffsetTime|OffsetDateTime) [a-zA-Z0-9_]+;");
    private static final List<String> JAVA_TIME_TYPES =
            List.of("LocalDate", "LocalTime", "LocalDateTime", "OffsetTime", "OffsetDateTime");

    @TempDir
    Path tempDir;

    @AfterEach
    void resetCannedTables() {
        CannedMetadataDriver.reset();
    }

    // ==================== 国家字符集、带时区的时间：JDBC 标准的类型码 ====================

    @Test
    void standardNationalCharacterTypesBecomeStringFields() throws Exception {
        serveTable(
                column("order_no", Types.NVARCHAR, "nvarchar", 32),
                column("region_code", Types.NCHAR, "nchar", 4),
                column("remark", Types.LONGNVARCHAR, "nvarchar(max)", 2147483647),
                column("summary", Types.NCLOB, "nclob", 1000));
        generate("ANEMIC", "anemic");

        String entity = source("anemic", "Order.java");
        for (String field : List.of("orderNo", "regionCode", "remark", "summary")) {
            assertTrue(entity.contains("private String " + field + ";"), "field " + field + " in:\n" + entity);
        }
        assertTrue(!entity.contains("Object"), "no column may fall back to Object:\n" + entity);
    }

    // ==================== SQL Server 驱动自报的类型码 ====================
    // mssql-jdbc 13.6.3 对 SQL Server 2019 的 getColumns 实测：datetimeoffset 不报 TIMESTAMP_WITH_TIMEZONE，
    // ntext、xml 不报 LONGNVARCHAR，报的都是驱动自己的类型码（microsoft.sql.Types），不在 java.sql.Types 里。

    /** {@code microsoft.sql.Types.DATETIMEOFFSET}：datetimeoffset 列。 */
    private static final int MSSQL_DATETIMEOFFSET = -155;
    /** {@code microsoft.sql.Types.NTEXT}：ntext、xml 列。 */
    private static final int MSSQL_NTEXT = -16;
    /** sql_variant 列：按列的值而定，没有合适的 Java 类型。 */
    private static final int MSSQL_SQL_VARIANT = -150;

    @Test
    void sqlServerDriverTypeCodesBecomeTheExpectedJavaTypes() throws Exception {
        serveTable(
                column("updated_at", MSSQL_DATETIMEOFFSET, "datetimeoffset", 34),
                column("body", MSSQL_NTEXT, "ntext", 1073741823),
                column("payload_xml", MSSQL_NTEXT, "xml", 2147483647),
                column("raw_value", MSSQL_SQL_VARIANT, "sql_variant", 2147483647));
        for (String modelType : List.of("ANEMIC", "RICH")) {
            generate(modelType, modelType);

            Map<String, String> sources = sources(modelType);
            String all = String.join("\n", sources.values());
            assertTrue(all.contains("private OffsetDateTime updatedAt;"), modelType + ":\n" + all);
            assertTrue(all.contains("private String body;") && all.contains("private String payloadXml;"),
                    modelType + ":\n" + all);
            assertJavaTimeFieldsAreImported(sources);
            String entity = sources.values().stream()
                    .filter(source -> source.contains("rawValue"))
                    .findFirst().orElseThrow();
            assertTrue(entity.contains("private Object rawValue;"),
                    "sql_variant 没有对应的 Java 类型，字段类型保持 Object:\n" + entity);
        }
    }

    @Test
    void columnsWithATimeZoneBecomeOffsetDateTimeAndOffsetTime() throws Exception {
        serveTable(
                column("updated_at", Types.TIMESTAMP_WITH_TIMEZONE, "datetimeoffset", 34),
                column("open_time", Types.TIME_WITH_TIMEZONE, "time", 10));
        for (String modelType : List.of("ANEMIC", "RICH")) {
            generate(modelType, modelType);

            String all = String.join("\n", sources(modelType).values());
            assertTrue(all.contains("private OffsetDateTime updatedAt;"), modelType + ":\n" + all);
            assertTrue(all.contains("private OffsetTime openTime;"), modelType + ":\n" + all);
            assertJavaTimeFieldsAreImported(sources(modelType));
        }
    }

    // ==================== import ====================

    @Test
    void dateAndTimeColumnsGetAnImportInEveryGeneratedClass() throws Exception {
        serveTable(
                column("birth_date", Types.DATE, "date", 10),
                column("open_time", Types.TIME, "time", 8),
                column("created_at", Types.TIMESTAMP, "datetime", 19));
        for (String modelType : List.of("ANEMIC", "RICH")) {
            generate(modelType, modelType);

            Map<String, String> sources = sources(modelType);
            assertTrue(sources.values().stream().anyMatch(source -> source.contains("private LocalDate birthDate;")),
                    modelType + " has no field for the date column: " + sources.keySet());
            assertJavaTimeFieldsAreImported(sources);
        }
    }

    @Test
    void columnsThatWereAlreadyMappedGenerateTheSameCode() throws Exception {
        serveTable(
                column("order_no", Types.VARCHAR, "varchar", 32),
                decimalColumn("amount", 10, 2),
                column("created_at", Types.TIMESTAMP, "datetime", 19));
        generate("ANEMIC", "anemic");

        List<String> javaImports = source("anemic", "Order.java").lines()
                .filter(line -> line.startsWith("import java."))
                .sorted()
                .toList();
        assertEquals(List.of("import java.math.BigDecimal;", "import java.time.LocalDateTime;"), javaImports);
    }

    // ==================== helpers ====================

    private static void assertJavaTimeFieldsAreImported(Map<String, String> sources) {
        for (Map.Entry<String, String> file : sources.entrySet()) {
            for (String type : JAVA_TIME_TYPES) {
                Matcher fields = JAVA_TIME_FIELD.matcher(file.getValue());
                if (!fields.results().anyMatch(match -> type.equals(match.group(1)))) {
                    continue;
                }
                boolean imported = file.getValue().contains("import java.time." + type + ";")
                        || file.getValue().contains("import java.time.*;");
                assertTrue(imported, file.getKey() + " has a " + type + " field but no import for it");
            }
        }
    }

    private static CannedColumn column(String name, int dataType, String typeName, int size) {
        return CannedColumn.of(name, dataType, typeName, size, 0, true, name, "NO");
    }

    private static CannedColumn decimalColumn(String name, int size, int digits) {
        return CannedColumn.of(name, Types.DECIMAL, "decimal", size, digits, true, name, "NO");
    }

    private static void serveTable(CannedColumn... columns) {
        CannedMetadataDriver.product(CannedMetadataDriver.SQL_SERVER);
        List<CannedColumn> all = new java.util.ArrayList<>();
        all.add(CannedColumn.of("id", Types.BIGINT, "bigint", 19, 0, false, "主键", "YES"));
        all.addAll(List.of(columns));
        CannedMetadataDriver.serve(new CannedTable("t_order", "订单", all, "id"));
    }

    private void generate(String modelType, String outputSubDir) throws Exception {
        CodeGenMojo mojo = new CodeGenMojo();
        mojo.setLog(new RecordingLog());
        MojoFields.set(mojo, "url", CannedMetadataDriver.URL);
        MojoFields.set(mojo, "username", "sa");
        MojoFields.set(mojo, "password", "");
        MojoFields.set(mojo, "driverClassName", CannedMetadataDriver.class.getName());
        MojoFields.set(mojo, "basePackage", "com.example.canned");
        MojoFields.set(mojo, "outputDir", tempDir.resolve(outputSubDir).toString());
        MojoFields.set(mojo, "moduleName", "canned-app");
        MojoFields.set(mojo, "tablePrefix", "t_");
        MojoFields.set(mojo, "modelType", modelType);
        mojo.execute();
    }

    private String source(String outputSubDir, String fileName) throws IOException {
        String content = sources(outputSubDir).get(fileName);
        assertNotNull(content, fileName + " was not generated; files: " + sources(outputSubDir).keySet());
        return content;
    }

    private Map<String, String> sources(String outputSubDir) throws IOException {
        Path root = tempDir.resolve(outputSubDir);
        Map<String, String> result = new TreeMap<>();
        if (!Files.isDirectory(root)) {
            return result;
        }
        try (Stream<Path> files = Files.walk(root)) {
            files.filter(path -> path.getFileName().toString().endsWith(".java")).forEach(path -> {
                try {
                    result.put(path.getFileName().toString(), Files.readString(path, StandardCharsets.UTF_8));
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        }
        return result;
    }
}
