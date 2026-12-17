# spring-boot-mongo-secure — MongoDB 文件服务（标准实现）

对照模块：[spring-boot-mongo-insecure](../spring-boot-mongo-insecure/)（**XSS 演示靶场**，故意留洞，含完整攻击面清单与 Payload）。

## 定位

同一套"MongoDB 存文件 + Thymeleaf 上传页"的功能，换成可以直接参考的安全写法：

1. 落库前按**文件头 magic number** 嗅探真实类型，白名单（`png/jpeg/gif/pdf/txt`）外直接拒绝，
   并用嗅探结果覆盖客户端声明的 `Content-Type`；
2. 只有 `png/jpeg/gif` 允许**内联渲染**，其余强制 `attachment` + `application/octet-stream`；
3. 响应加 `X-Content-Type-Options: nosniff` 与 `Content-Security-Policy: default-src 'none'; sandbox`；
4. 文件名去路径分隔符与控制字符，用 **RFC 5987** 编码写入 `Content-Disposition`，既防 CRLF 注入也解决中文乱码；
5. 不声明 `@CrossOrigin`（同源页面用不到），写操作用 POST。

## 启动

```bash
# 需要本地 MongoDB（127.0.0.1:27017），库名 employees_secure
mvn -pl spring-boot-mongo-secure spring-boot:run
```

- 首页：http://localhost:8081/
- 与靶场（8080）可以同时跑：端口、库名、会话配置都已分开。

## 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/` | 文件列表（最新 20 条） |
| POST | `/` | 表单上传；被拒绝时回列表并给出 `Upload rejected: ...` |
| POST | `/upload` | 上传接口，返回 `//host:port/view/{id}`；类型不允许时返回 400 |
| GET | `/view/{id}` | 在线预览：图片内联，其余强制下载 |
| GET | `/files/{id}` | 下载（始终 `attachment`） |
| GET | `/files/{pageIndex}/{pageSize}` | 分页查询 |
| DELETE | `/{id}` | 删除文件 |
| POST | `/api/v1/employee`、`/api/v2/employee` | 两套 Service 实现演示（写操作用 POST） |
| POST | `/article/add`、`GET /article/list`、`GET /article/get` | MongoTemplate DAO 演示 |

## 与靶场的对照

| 环节 | spring-boot-mongo-insecure（靶场） | 本模块 |
| --- | --- | --- |
| 上传类型判定 | 信任客户端 `Content-Type` | 文件头嗅探 + 白名单，用真实类型覆盖声明值 |
| 在线预览 | 任意类型内联渲染 | 仅图片内联，其余强制下载 |
| 响应头 | 无加固 | `nosniff` + `CSP: default-src 'none'; sandbox` |
| 文件名 | 手工编码，可 CRLF 注入、中文乱码 | 控制字符过滤 + RFC 5987 编码 |
| 跨域 | `@CrossOrigin("*")` | 不声明 |
| 会话 | — | `server.servlet.session.tracking-modes=cookie`，避免 redirect URL 带 `;jsessionid` |
| 端口 / 库 | 8080 / `employees` | 8081 / `employees_secure` |

## 仍然没做的（刻意保持示例级）

- 无鉴权、无限流：真实服务要在此之上补认证授权与配额。
- 文件二进制内嵌文档，受 BSON 16MB 限制；大文件应改用 GridFS。
- 列表接口 `/files/{pageIndex}/{pageSize}` 会带出 `content`，生产环境应做字段投影只返回元数据。
- 下载时整文件读进内存。
