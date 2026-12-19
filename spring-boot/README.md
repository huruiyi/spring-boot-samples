# spring-boot 模块说明

## Graceful Shutdown（优雅停机）

官方说明：[Graceful Shutdown](https://docs.spring.io/spring-boot/reference/web/graceful-shutdown.html)。

关闭应用上下文时，Web 服务器会先进入宽限期：已经接收的请求可以继续处理，新请求不再受理。超时由 `spring.lifecycle.timeout-per-shutdown-phase` 控制。

本模块使用 **Spring Boot 2.7.18 + Undertow**，和当前官方文档有两点差异：

1. Boot 2.7 默认 `server.shutdown=immediate`，需要显式写成 `graceful`。当前文档里的 Jetty / Reactor Netty / Tomcat 已默认启用优雅停机。
2. Tomcat / Jetty / Reactor Netty 在网络层停止接收新请求；**Undertow 仍接受连接，但对新请求立即返回 503**。

### 实现位置

| 文件 | 作用 |
|------|------|
| `src/main/resources/application.properties` | 开启优雅停机，并设置宽限期超时 |
| `com.example.web.GracefulShutdownController` | 提供 `/graceful/config`、`/graceful/ping`、`/graceful/slow` |
| `com.example.event.GracefulShutdownListener` | 启动完成和上下文关闭时打印停机配置与日志 |
| `src/main/resources/application-dev.properties` | 开启 Actuator `shutdown` 端点 |

首页接口列表里有 **GracefulShutdown** 分组，可直接调用即时接口。慢请求和停机建议用命令行，避免浏览器请求被页面刷新打断。

### 配置

`src/main/resources/application.properties`：

```properties
server.shutdown=graceful
spring.lifecycle.timeout-per-shutdown-phase=20s
```

关闭优雅停机：

```properties
server.shutdown=immediate
```

`dev` 环境已开启：

```properties
management.endpoint.shutdown.enabled=true
management.endpoints.web.exposure.include=*
```

Windows 上用 `POST /actuator/shutdown` 触发关闭，比直接杀进程更接近 Spring 的正常停机流程。IDE 的 Stop 如果没有发送合适的终止信号，也可能变成立即退出。

### 演示接口

| 接口 | 方法 | 说明 |
|------|------|------|
| `/graceful/config` | GET | 查看当前停机模式和超时 |
| `/graceful/ping` | GET | 即时探活，用来观察宽限期内的新请求 |
| `/graceful/slow?seconds=8` | GET | 模拟耗时请求，默认 8 秒，范围 1 到 60 秒 |
| `/actuator/shutdown` | POST | 触发应用关闭 |

本模块 `dev` 环境默认 HTTPS，端口 **443**，访问地址是 `https://localhost/`。自签名证书需要给 `curl.exe` 加 `-k`。PowerShell 里的 `curl` 可能是 `Invoke-WebRequest` 别名，建议始终写 **`curl.exe`**。

### 启动

先确保 Redis 可用。本机没有独立 Redis 进程时，可以用 Docker 镜像启动：

```powershell
docker run -d --name spring-boot-redis -p 6379:6379 redis:8.2-alpine
docker exec spring-boot-redis redis-cli ping
```

已有同名容器时，改用 `docker start spring-boot-redis`。

在 `spring-boot` 目录打包并启动：

```powershell
mvn -DskipTests package
java -jar target/spring-boot-0.0.1-SNAPSHOT.jar --app.startup-mail.enabled=false --spring.mail.username= --spring.mail.password= --management.health.mail.enabled=false --spring.redis.password=
```

本机 Redis 未启动时，再加上 `--spring.session.store-type=none`，否则应用会在启动阶段因无法连接 Redis Session 而失败。

启动成功后，日志会出现：

```text
[graceful-demo] 应用已就绪 server.shutdown=graceful timeout-per-shutdown-phase=20s
```

### 如何测试

测试需要两个终端：一个发慢请求，一个在慢请求尚未返回时触发关闭。停机必须发生在慢请求进行中，否则宽限期里没有进行中的请求，日志会立刻显示 `Graceful shutdown complete`，看不出等待效果。

**1. 确认配置**

```powershell
curl.exe -k https://localhost/graceful/config
curl.exe -k https://localhost/graceful/ping
```

`config` 应返回 `"server.shutdown":"graceful"`，`ping` 应返回 `"status":"UP"`。

**2. 优雅停机：进行中的请求应完成，新请求得到 503**

第一个终端先发慢请求，这个请求会卡住大约 8 秒：

```powershell
curl.exe -k "https://localhost/graceful/slow?seconds=8"
```

大约 1 秒后，第二个终端触发关闭。Actuator 的 shutdown 端点会先返回，大约 500ms 后才真正开始关闭上下文，因此稍等 1 秒再发新请求：

```powershell
curl.exe -k -X POST "https://localhost/actuator/shutdown"
Start-Sleep -Seconds 1
curl.exe -k -i "https://localhost/graceful/ping"
```

预期结果：

- `/actuator/shutdown` 返回 `{"message":"Shutting down, bye..."}`
- 进行中的 `/graceful/slow` 仍返回 `"completed": true`
- 宽限期开始后的 `/graceful/ping` 返回 **HTTP 503**
- 应用日志依次出现 `Commencing graceful shutdown`、`[graceful-demo] 慢请求完成`、`Graceful shutdown complete`，随后进程退出
- 进程退出后再访问，连接失败

本地实测对照：

| 场景 | 进行中的 `/graceful/slow` | 宽限期内的新 `/graceful/ping` |
|------|---------------------------|-------------------------------|
| `server.shutdown=graceful` | 等待结束后仍返回 `"completed": true` | **HTTP 503** |
| `server.shutdown=immediate` | 请求被中断，客户端拿不到完整响应 | 进程已退出，连接失败 |

优雅停机成功时，日志顺序类似：

```text
[graceful-demo] 慢请求开始 id=d2c43de0 wait=10s
[graceful-demo] 收到 ContextClosedEvent，开始关闭应用上下文。
Commencing graceful shutdown. Waiting for active requests to complete
[graceful-demo] 慢请求完成 id=d2c43de0 elapsed=10006ms
Graceful shutdown complete
```

立即停机时，慢请求线程通常会出现：

```text
java.lang.InterruptedException: sleep interrupted
```

**3. 对照：立即停机**

重新启动时加上 `--server.shutdown=immediate`，重复第 2 步。此时慢请求通常会被中断，客户端看到连接被重置或空响应。

### 常见失败

| 现象 | 原因 | 处理 |
|------|------|------|
| `curl: (60) schannel: SEC_E_UNTRUSTED_ROOT` | 本机 HTTPS 使用自签名证书，请求还没到达应用 | 命令加上 `-k` |
| shutdown 没有按预期关闭 | 使用了 GET，或漏了 `-X POST` | 使用 `curl.exe -k -X POST "https://localhost/actuator/shutdown"` |
| 慢请求已经返回后才停机 | 停机发生时没有进行中的请求 | 慢请求发出后约 1 秒内触发关闭 |
| 宽限期内 `ping` 仍返回 200 | shutdown 刚返回，上下文尚未开始关闭 | `POST` 之后等待约 1 秒再发新请求 |
| 应用启动失败，提示无法连接 Redis | Redis Session 需要 `localhost:6379` | 先启动 Redis，或临时加 `--spring.session.store-type=none` |

测完后应用会退出。需要继续访问首页时，按上面的启动命令重新启动。

## 本地启动与邮件通知

启动通知开关为 `app.startup-mail.enabled`，默认值为 `true`；未配置时保留原有行为，启动时发送两封通知邮件。设置为 `false` 时不创建两个启动邮件任务，不影响手动邮件接口。

本机未配置邮件账号、Redis 无密码时，可以在打包后使用以下命令启动：

```powershell
java -jar target/spring-boot-0.0.1-SNAPSHOT.jar --app.startup-mail.enabled=false --spring.mail.username= --spring.mail.password= --management.health.mail.enabled=false --spring.redis.password=
```

以上覆盖参数仅对本次进程生效；邮件健康检查因未配置邮件服务而关闭，Redis 健康检查仍保留。默认使用 `dev` 环境，访问地址为 `https://localhost/`。需要发送邮件时，应先配置原有邮件环境变量，并移除邮件相关覆盖参数。

## DateTimeEndPoint（自定义 Actuator 端点）

类：`com.example.config.DateTimeEndPoint`  
端点 ID：`datetime`  
路径：`/actuator/datetime`

用于演示自定义 Actuator：`GET` 查询当前时间，`POST` 动态修改时间格式。

### 1. 配置开关

`application-dev.properties`：

```properties
management.endpoint.datetime.enabled=true
management.endpoints.web.exposure.include=*
```

Bean 在 `WebConfig` 中通过 `@ConditionalOnAvailableEndpoint` 注册，开关关闭时不会创建该端点。

### 2. 当前环境访问地址

本模块 `dev` 环境启用了 HTTPS，端口为 **443**（默认 HTTPS 端口，URL 中可省略）：

| 操作 | 方法 | URL |
|------|------|-----|
| 查询时间 | GET | `https://localhost/actuator/datetime` |
| 修改格式 | POST | `https://localhost/actuator/datetime` |

自签名证书需加 `-k`（curl）或 `-SkipCertificateCheck`（PowerShell）。

### 3. 查询（GET / @ReadOperation）

```bash
curl.exe -k https://localhost/actuator/datetime
```

成功响应示例：

```json
{"format":"yyyy-MM-dd HH:mm:ss","time":"2026-08-19 15:31:45"}
```

### 4. 修改格式（POST / @WriteOperation）

JSON 根字段名必须是 **`format`**，与方法参数名一致：

```java
@WriteOperation
public Map<String, Object> setDateTime(String format) { ... }
```

`format` 需符合 `DateTimeFormatter` 模式，例如：

- `yyyy-MM-dd HH:mm:ss`
- `yyyy年MM月dd日 HH:mm:ss`
- `HH:mm:ss`

#### 4.1 Git Bash / Linux / macOS（bash）

```bash
curl -k -X POST 'https://localhost/actuator/datetime' \
  -H 'Content-Type: application/json' \
  -d '{"format":"yyyy年MM月dd日 HH:mm:ss"}'
```

#### 4.2 Windows PowerShell（推荐）

PowerShell 中 **不要** 使用 bash 风格的 `\"` 转义，否则请求体会变成字面量 `{\"format\":...}`，服务端报：

`JSON parse error: Unexpected character ('\')`

正确写法（单引号包住 JSON，内部用双引号）：

```powershell
curl.exe -k -X POST "https://localhost/actuator/datetime" `
  -H "Content-Type: application/json" `
  -d '{"format":"yyyy年MM月dd日 HH:mm:ss"}'
```

或用文件传 body（最稳妥，避免转义问题）：

```powershell
'{"format":"yyyy年MM月dd日 HH:mm:ss"}' | Out-File -Encoding utf8NoBOM body.json
curl.exe -k -X POST "https://localhost/actuator/datetime" `
  -H "Content-Type: application/json" `
  --data-binary "@body.json"
```

或用 PowerShell 原生：

```powershell
Invoke-RestMethod -SkipCertificateCheck -Method Post `
  -Uri "https://localhost/actuator/datetime" `
  -ContentType "application/json; charset=utf-8" `
  -Body '{"format":"yyyy-MM-dd HH:mm:ss"}'
```

> 注意：PowerShell 里 `curl` 可能是 `Invoke-WebRequest` 的别名，建议始终写 **`curl.exe`**。

#### 4.3 查询参数方式（可选）

POST 的 `format` 也可放在 query；Actuator 写操作仍建议带上 JSON Content-Type：

```powershell
curl.exe -k -X POST "https://localhost/actuator/datetime?format=yyyy-MM-dd" `
  -H "Content-Type: application/json" `
  -d "{}"
```

### 5. 成功 / 失败对照

| 场景 | HTTP | 说明 |
|------|------|------|
| GET 正常 | 200 | 返回 `format` + `time` |
| POST 正常 | 200 | 返回更新后的 `format` + `time` |
| JSON 转义错误（PowerShell 误用 `\"`） | 400 | `Unexpected character ('\')` |
| POST 未带 `Content-Type: application/json` | 415 | Unsupported Media Type |
| `format` 非法模式 | 500 | `非法时间格式: ...` |

### 6. 首页联调

打开 `https://localhost/`，在接口列表中选择：

- `自定义日期端点·查询`（GET）
- `自定义日期端点·改格式`（POST，body 已预填 JSON）

### 7. 实现要点

1. `@Endpoint(id = "datetime")` → 路径 `/actuator/datetime`
2. `@ReadOperation` → GET；`@WriteOperation` → POST
3. 参数从 **JSON 根属性** 或 **query** 映射到方法参数，仅支持简单类型
4. 需保留方法参数名（本项目使用 `spring-boot-starter-parent`，默认开启 `-parameters`）
5. 时间格式使用 `DateTimeFormatter`（线程安全），不要用非线程安全的 `SimpleDateFormat`

---

## SSL 证书（PKCS12）

以下是使用 `keytool` 生成 PKCS12 格式 SSL 证书的完整命令，包含了所有必要的基本信息（口令、域名、组织等）：

```bash
keytool -genkeypair \
-alias mycert \
-keyalg RSA \
-keysize 2048 \
-storetype PKCS12 \
-keystore keystore.p12 \
-validity 365 \
-dname "CN=localhost, OU=部门名称, O=组织名称, L=城市, ST=省份, C=CN" \
-storepass your_keystore_password \
-keypass your_key_password
```

### 参数说明：
1. **基本配置**：
   - `-alias mycert`：证书别名
   - `-keyalg RSA`：使用 RSA 算法
   - `-keysize 2048`：密钥长度 2048 位
   - `-storetype PKCS12`：证书格式为 PKCS12
   - `-keystore keystore.p12`：生成的证书文件名
   - `-validity 365`：证书有效期 365 天

2. **证书主体信息（-dname 参数）**：
   - `CN=localhost`：**必须与访问域名一致**（开发环境可使用 `localhost`）
   - `OU=部门名称`：组织单位
   - `O=组织名称`：组织名称
   - `L=城市`：城市
   - `ST=省份`：省份
   - `C=CN`：国家代码（中国为 `CN`）

3. **密码配置**：
   - `-storepass your_keystore_password`：证书库密码
   - `-keypass your_key_password`：私钥密码（建议与证书库密码一致）


### Spring Boot 配置示例
生成证书后，在 `application.properties` 中添加以下配置：

```properties
server.port=8443
server.ssl.key-store=classpath:keystore.p12
server.ssl.key-store-type=PKCS12
server.ssl.key-store-password=your_keystore_password
server.ssl.key-alias=mycert
server.ssl.key-password=your_key_password  # 如果与 keystore 密码相同，可省略
```


### 注意事项：
1. **CN 必须匹配域名**：
   - 如果是生产环境，`CN` 应设置为实际访问的域名（如 `www.example.com`）
   - 开发环境可使用 `localhost`，但浏览器仍会显示安全警告

2. **密码安全**：
   - 不要在配置文件中硬编码密码，建议使用环境变量或配置中心管理
   - 生产环境建议使用更复杂的密码

3. **自签名证书限制**：
   - 自签名证书仅适用于开发和测试环境
   - 生产环境需使用受信任的 CA 颁发的证书（如 Let's Encrypt）


如果需要生成包含 SAN（Subject Alternative Name）的证书（支持多个域名或 IP），可以使用以下扩展命令：

```bash
 keytool -genkeypair \
-alias mycert \
-keyalg RSA \
-keysize 2048 \
-storetype PKCS12 \
-keystore keystore.p12 \
-validity 365 \
-dname "CN=localhost, OU=部门名称, O=组织名称, L=城市, ST=省份, C=CN" \
-ext "SAN=DNS:localhost,IP:127.0.0.1,IP:172.22.128.30" \
-storepass your_keystore_password \
-keypass your_key_password
```

```shell
  keytool -genkeypair -alias fairy-vip-cert -keyalg RSA -keysize 2048 -storetype PKCS12 -keystore keystore.p12 -validity 365 -dname "CN=172.22.128.30, OU=fairy-dev, O=fairy-vip, L=zhengzhou, ST=henan, C=CN" -ext "SAN=DNS:localhost,IP:127.0.0.1,IP:172.22.128.30" -storepass 'fairy-vip-pass' -keypass 'fairy-vip-pass'
```

### 导入证书到系统信任存储
#### Windows
1. 导出证书为 CRT 格式：
   ```bash
     keytool -export -alias fairy-vip-cert -keystore keystore.p12 -rfc -file localip.crt
   ```

2. 双击 `localip.crt` 文件
3. 点击"安装证书"
4. 选择"本地计算机"
5. 存储位置选择"受信任的根证书颁发机构"
6. 完成导入后重启浏览器

### 验证证书密码正确性
可以通过以下命令验证证书密码是否正确：

```bash
  keytool -list -v -keystore keystore.p12 -storetype PKCS12
```
