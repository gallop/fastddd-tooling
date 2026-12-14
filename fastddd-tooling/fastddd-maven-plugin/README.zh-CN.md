# FastDDD Maven Plugin

[English](README.md) | **简体中文**

FastDDD框架的Maven插件，提供代码生成、数据库文档生成等功能。

## 功能特性

- **代码生成**: 根据数据库表结构自动生成Java代码
- **文档生成**: 生成数据库文档，支持Markdown和HTML格式
- **多数据库支持**: 支持MySQL、PostgreSQL、Oracle、SQL Server等主流数据库
- **高度可配置**: 提供丰富的配置选项，满足不同项目需求

## 快速开始

### 1. 添加插件依赖

在项目的`pom.xml`文件中添加插件：

```xml
<build>
    <plugins>
        <plugin>
            <groupId>io.github.gallop.fastddd</groupId>
            <artifactId>fastddd-maven-plugin</artifactId>
            <version>1.0.9</version>
        </plugin>
    </plugins>
</build>
```

### 2. 代码生成

```bash
mvn fastddd:generate-code \
  -Dcodegen.url=jdbc:mysql://localhost:3306/test \
  -Dcodegen.username=root \
  -Dcodegen.password=password \
  -Dcodegen.basePackage=com.example
```

### 3. 文档生成

```bash
mvn fastddd:generate-doc \
  -Dfastdoc.url=jdbc:mysql://localhost:3306/test \
  -Dfastdoc.username=root \
  -Dfastdoc.password=password
```

## 详细配置

### 代码生成配置

#### 必需参数

| 参数 | 说明 | 示例 |
|------|------|------|
| `codegen.url` | 数据库连接URL | `jdbc:mysql://localhost:3306/test` |
| `codegen.username` | 数据库用户名 | `root` |
| `codegen.password` | 数据库密码 | `password` |
| `codegen.basePackage` | 基础包名 | `com.example` |

#### 可选参数

| 参数 | 说明 | 默认值 |
|------|------|--------|
| `codegen.driverClassName` | 数据库驱动类名。可选：不设置时按 JDBC URL 自动检测（见下文“支持的数据库”） | 按 URL 检测 |
| `codegen.outputDir` | 输出目录 | `target/generated-sources/fastddd` |
| `codegen.tables` | 要生成的表的真实表名（逗号分隔）。`tablePrefix` **不会**被拼到这些表名前面 | 当前库的表，系统库、系统 schema 里的除外（SQL Server 每个用户库自带的 `sys` schema 里的表也不生成）；URL 里没有写库名时是能看到的全部表 |
| `codegen.tablePrefix` | 从表名推导生成的类名时去掉的前缀；不会补到 `tables` 的取值上 | 无 |
| `codegen.generateEntity` | 是否生成实体类 | `true` |
| `codegen.generateRepository` | 是否生成Repository接口 | `true` |
| `codegen.generateService` | 是否生成Service接口和实现 | `true` |
| `codegen.generateController` | 是否生成Controller | `true` |
| `codegen.generateDto` | 是否生成DTO类 | `true` |
| `codegen.generateMapper` | 是否生成Mapper接口 | `false` |
| `codegen.overwrite` | 是否覆盖已存在的文件 | `false` |
| `codegen.author` | 作者信息 | `FastDDD` |
| `codegen.moduleName` | 模块名称 | 项目artifactId |
| `codegen.useLombok` | 是否使用Lombok注解 | `true` |
| `codegen.useSwagger` | 是否使用Swagger注解 | `true` |
| `codegen.useJpa` | 是否使用JPA注解 | `true` |
| `codegen.useValidation` | 是否使用验证注解 | `true` |
| `codegen.modelType` | 模型类型：`ANEMIC`（贫血模型）或 `RICH`（充血模型） | `ANEMIC` |
| `codegen.enableCQRS` | 是否启用CQRS模式（仅当modelType=RICH时有效） | `false` |
| `codegen.language` | 生成注释/文案语言（javadoc、校验消息、日志消息、Swagger 注解值）：`zh` / `en`（不影响代码结构） | `zh` |

> `tables` 写的是**真实表名**，`tablePrefix` 不会被拼在前面。例如表名是 `sys_user` 时，`tables=user` 找不到这张表（表不存在，构建失败）——要写 `tables=sys_user`。前缀只在推导生成的类名时去掉。

### 文档生成配置

#### 必需参数

| 参数 | 说明 | 示例 |
|------|------|------|
| `fastdoc.url` | 数据库连接URL | `jdbc:mysql://localhost:3306/test` |
| `fastdoc.username` | 数据库用户名 | `root` |
| `fastdoc.password` | 数据库密码 | `password` |

#### 可选参数

| 参数 | 说明 | 默认值 |
|------|------|--------|
| `fastdoc.driverClassName` | 数据库驱动类名。可选：不设置时按 JDBC URL 自动检测 | 按 URL 检测 |
| `fastdoc.outputDir` | 输出目录 | `target/fastdoc` |
| `fastdoc.format` | 输出格式 | `both` |
| `fastdoc.includeSystemTables` | 是否把系统库、系统 schema 里的表（如 MySQL 的 `mysql` 库、PostgreSQL 的 `pg_catalog`、SQL Server 用户库的 `sys`）也写进文档。系统表按表所在的库和 schema 判断，不看表名，`sys_user` 这类表照常生成 | `false` |
| `fastdoc.tablePattern` | 只写表名匹配的表：JDBC 通配符（`%` 任意多个字符，`_` 单个字符），逗号分隔多个模式，如 `t_order%,sys_user`。不设置时写当前库的全部业务表 | 无 |
| `fastdoc.generateSeparateTableDocs` | 是否生成单独的表文档 | `true` |
| `fastdoc.title` | 文档标题 | 项目名称 + " 数据库文档" |
| `fastdoc.description` | 文档描述 | 无 |
| `fastdoc.author` | 作者信息 | `FastDDD` |
| `fastdoc.version` | 版本信息 | 项目版本 |

## 使用示例

### 完整的代码生成配置

```xml
<plugin>
    <groupId>io.github.gallop.fastddd</groupId>
    <artifactId>fastddd-maven-plugin</artifactId>
    <version>1.0.9</version>
    <configuration>
        <url>jdbc:mysql://localhost:3306/test</url>
        <username>root</username>
        <password>password</password>
        <basePackage>com.example</basePackage>
        <tables>t_user,t_order,t_product</tables>
        <tablePrefix>t_</tablePrefix>
        <author>gallop</author>
        <useLombok>true</useLombok>
        <useSwagger>true</useSwagger>
    </configuration>
    <executions>
        <execution>
            <goals>
                <goal>generate-code</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

### 完整的文档生成配置

```xml
<plugin>
    <groupId>io.github.gallop.fastddd</groupId>
    <artifactId>fastddd-maven-plugin</artifactId>
    <version>1.0.9</version>
    <configuration>
        <url>jdbc:mysql://localhost:3306/test</url>
        <username>root</username>
        <password>password</password>
        <format>html</format>
        <title>测试数据库文档</title>
        <description>这是一个测试数据库的文档</description>
        <author>gallop</author>
    </configuration>
    <executions>
        <execution>
            <goals>
                <goal>generate-doc</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

### 命令行使用

#### 生成指定表的代码

```bash
mvn fastddd:generate-code \
  -Dcodegen.url=jdbc:mysql://localhost:3306/test \
  -Dcodegen.username=root \
  -Dcodegen.password=password \
  -Dcodegen.basePackage=com.example \
  -Dcodegen.tables=t_user,t_order \
  -Dcodegen.tablePrefix=t_ \
  -Dcodegen.author=gallop
```

#### 生成HTML格式的数据库文档

```bash
mvn fastddd:generate-doc \
  -Dfastdoc.url=jdbc:mysql://localhost:3306/test \
  -Dfastdoc.username=root \
  -Dfastdoc.password=password \
  -Dfastdoc.format=html \
  -Dfastdoc.title="测试数据库文档" \
  -Dfastdoc.author=gallop
```

> **说明**：`generate-doc` 只写 JDBC URL 里那个库的表，同一台服务器上别的库的表不会混进来。URL 里没有写库名时不限库，读到的是能看到的全部表（系统库、系统 schema 里的除外）。SQL Server 的每个用户库都自带 `sys` schema 里的系统表（如 `trace_xe_action_map`），同样不写。SQL Server 的 URL 要写 `databaseName`：不写时连到的是系统库 `master`，一张业务表都读不到。一张表都没有时打一条 WARNING，构建仍然成功。

## 支持的数据库

- MySQL 5.7+
- PostgreSQL 9.6+
- Oracle 11g+
- SQL Server 2012+
- H2 Database

SQL Server 的 JDBC URL 要写 `databaseName`，并带上 `encrypt=false` 或 `trustServerCertificate=true`，例如`jdbc:sqlserver://localhost:1433;databaseName=shop;encrypt=false`。不写 `databaseName` 时连到的是系统库 `master`；不带 `encrypt` 时驱动默认加密连接，服务器用自签名证书时连不上。

### JDBC 驱动

插件自带 MySQL、PostgreSQL、Oracle、SQL Server 的 JDBC 驱动，使用这几个数据库不需要额外加依赖。`driverClassName` 是可选参数：不设置时按 JDBC URL 自动检测驱动（`jdbc:mysql:`、`jdbc:postgresql:`、`jdbc:oracle:`、`jdbc:sqlserver:`、`jdbc:h2:`）。

其他数据库（例如未自带驱动的 H2）需要在项目 `pom.xml` 的插件 `<dependencies>` 里加上驱动（示例用的是 Spring Boot 3.5 管理的 H2 版本）：

```xml
<plugin>
    <groupId>io.github.gallop.fastddd</groupId>
    <artifactId>fastddd-maven-plugin</artifactId>
    <version>1.0.9</version>
    <dependencies>
        <dependency>
            <groupId>com.h2database</groupId>
            <artifactId>h2</artifactId>
            <version>2.3.232</version>
        </dependency>
    </dependencies>
</plugin>
```

数据库连不上，或者 `tables` 里的表名在数据库中不存在时，`generate-code` 会让构建失败，而不是只打印警告。

## 模型类型说明

FastDDD 支持两种领域模型类型：

### ANEMIC（贫血模型）- 默认

贫血模型是传统的分层架构模式，业务逻辑主要在 Service 层，实体类只包含数据和简单的 getter/setter。

**生成的代码结构：**
```
src/main/java/
└── com/example/
    ├── entity/          # PO 实体类（继承 BasePO）
    │   ├── UserPO.java
    │   └── OrderPO.java
    ├── repository/      # Repository 接口（继承 BaseMapper）
    │   ├── UserMapper.java
    │   └── OrderMapper.java
    ├── service/         # Service 接口和实现（继承 IService/BaseServiceImpl）
    │   ├── UserService.java
    │   ├── UserServiceImpl.java
    │   ├── OrderService.java
    │   └── OrderServiceImpl.java
    ├── controller/      # Controller 类（继承 BaseController）
    │   ├── UserController.java
    │   └── OrderController.java
    └── dto/            # DTO 类
        ├── UserDTO.java
        └── OrderDTO.java
```

### RICH（充血模型）

充血模型是 DDD 推荐的模式，业务逻辑封装在实体内部，通过 Repository 模式访问数据，支持 CQRS。

**生成的代码结构：**
```
src/main/java/
└── com/example/
    ├── domain/          # 领域层
    │   ├── User.java              # 聚合根（继承 AggregateRoot）
    │   ├── UserId.java            # 值对象
    │   ├── UserCreatedEvent.java  # 领域事件
    │   └── ...
    ├── application/     # 应用层
    │   ├── ApplicationService.java   # 应用服务
    │   ├── command/                   # 命令
    │   │   ├── CreateUserCommand.java
    │   │   └── ...
    │   ├── handler/                   # 命令处理器
    │   │   ├── CreateUserCommandHandler.java
    │   │   └── ...
    │   └── query/                     # 查询
    │       ├── GetUserByIdQuery.java
    │       └── ...
    ├── infrastructure/  # 基础设施层
    │   ├── persistence/
    │   │   ├── UserPO.java            # 持久化对象
    │   │   ├── UserMapper.java        # Entity-PO 映射器（MapStruct）
    │   │   ├── UserRepository.java    # Repository 接口
    │   │   └── UserRepositoryImpl.java # Repository 实现
    │   └── config/
    │       └── MapStructConfig.java
    └── interfaces/      # 接口层
        ├── controller/
        │   ├── UserCommandController.java  # 命令控制器
        │   └── UserQueryController.java    # 查询控制器
        └── dto/
            ├── UserDto.java
            └── CreateUserRequest.java
```

### CQRS 模式

当 `enableCQRS=true` 时，会为每个聚合生成独立的命令和查询类：

**命令（Command）：**
- Create{Entity}Command - 创建实体
- Update{Entity}Command - 更新实体
- Delete{Entity}Command - 删除实体

**查询（Query）：**
- Get{Entity}ByIdQuery - 根据ID查询
- Get{Entity}By{Criteria}Query - 根据条件查询

**控制器：**
- {Entity}CommandController - 处理写操作
- {Entity}QueryController - 处理读操作

### 生成充血模型代码示例

#### 生成基础充血模型代码

```bash
mvn fastddd:generate-code \
  -Dcodegen.url=jdbc:mysql://localhost:3306/test \
  -Dcodegen.username=root \
  -Dcodegen.password=password \
  -Dcodegen.basePackage=com.example \
  -Dcodegen.modelType=RICH
```

#### 生成充血模型 + CQRS 代码

```bash
mvn fastddd:generate-code \
  -Dcodegen.url=jdbc:mysql://localhost:3306/test \
  -Dcodegen.username=root \
  -Dcodegen.password=password \
  -Dcodegen.basePackage=com.example \
  -Dcodegen.modelType=RICH \
  -Dcodegen.enableCQRS=true
```

#### 在 POM 中配置充血模型生成

```xml
<plugin>
    <groupId>io.github.gallop.fastddd</groupId>
    <artifactId>fastddd-maven-plugin</artifactId>
    <version>1.0.9</version>
    <configuration>
        <url>jdbc:mysql://localhost:3306/test</url>
        <username>root</username>
        <password>password</password>
        <basePackage>com.example</basePackage>
        <modelType>RICH</modelType>
        <enableCQRS>true</enableCQRS>
        <tables>t_user,t_order</tables>
        <author>gallop</author>
    </configuration>
    <executions>
        <execution>
            <goals>
                <goal>generate-code</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

## 生成的文档格式

### Markdown格式

- `database_[数据库名]_[时间戳].md` - 数据库总览文档
- `table_[表名]_[时间戳].md` - 单个表的详细文档

### HTML格式

- `database_[数据库名]_[时间戳].html` - 数据库总览文档
- `table_[表名]_[时间戳].html` - 单个表的详细文档

## 获取帮助

```bash
# 显示所有可用目标
mvn fastddd:help

# 显示代码生成的详细帮助
mvn fastddd:help -Dgoal=generate-code

# 显示文档生成的详细帮助
mvn fastddd:help -Dgoal=generate-doc
```

## 许可证

本项目采用 Apache License 2.0 许可证。

## 贡献

欢迎提交Issue和Pull Request来帮助改进这个项目。

## 联系方式

- 作者: gallop
- 邮箱: gallop@example.com
- 项目地址：将在 Community 公开仓库创建后随发布说明公布
