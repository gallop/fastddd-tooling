-- ============================================
-- ${msg.proj.schemaSql.title}
-- ============================================
-- ${msg.proj.schemaSql.note1}
-- ${msg.proj.schemaSql.note2}
<#if (businessTables![])?has_content>
<#list businessTables as table>
CREATE TABLE IF NOT EXISTS ${table} (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'created',
    deleted TINYINT DEFAULT 0 NOT NULL,
    create_time TIMESTAMP,
    update_time TIMESTAMP,
    create_user VARCHAR(50),
    update_user VARCHAR(50)
);

</#list>
</#if>
