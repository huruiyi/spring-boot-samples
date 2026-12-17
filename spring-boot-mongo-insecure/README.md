# spring-boot-mongo-insecure — MongoDB 文件服务（XSS 演示靶场）

> ⚠ **这是一个故意留洞的靶场，不是可参考的实现。**
> 只用于本地安全教学与防护对比，`server.address` 已限定 `localhost`，不要改成对外监听。
> 标准写法见同仓库的 [spring-boot-mongo-secure](../spring-boot-mongo-secure/)。

## 定位

一个用 MongoDB 存文件的示例（文件内容以 `org.bson.types.Binary` 内嵌在文档里，配 Thymeleaf 上传页），
同时把"**存储型 XSS**"的完整链路原样保留下来当教材：上传 → 落库 → 内联回显 → 脚本在同源下执行。

顺带演示的东西：

- `MongoRepository` 派生接口（`User`、`Employee`）
- `MongoTemplate` + 手写 DAO（`Article`，自定义 UUID 主键、`Criteria`/`Update` 条件更新）
- 同一接口两套 `@Service` 实现（`@Qualifier("v1")` / `v2`）

## 启动

```bash
# 需要本地 MongoDB（127.0.0.1:27017），库名 employees
mvn -pl spring-boot-mongo-insecure spring-boot:run
```

- 首页：http://localhost:8080/
- 靶场说明：http://localhost:8080/xss

## 路由一览

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/` | 文件列表（最新 20 条） |
| GET | `/xss` | 靶场说明页：漏洞链路、复现步骤、Payload A–G、防御对照 |
| GET | `/xss/filename` | **Payload G**：同一文件名用 `th:text` / `th:utext` 渲染的对比页 |
| POST | `/` | 表单上传，成功后 302 回列表 |
| POST | `/upload` | 上传接口，返回 `//host:port/view/{id}` |
| GET | `/view/{id}` | **漏洞点 2**：在线预览，按客户端声明的类型内联渲染 |
| GET | `/files/{id}` | 下载，**漏洞点 3**：手工拼接 `Content-Disposition` |
| GET | `/files/{pageIndex}/{pageSize}` | 分页查询（会把 `content` 二进制一起吐出来，仅演示用） |
| DELETE | `/{id}` | 删除文件，无鉴权 + 允许任意跨域 |
| GET | `/api/v1/employee`、`/api/v2/employee` | 两套 Service 实现演示（GET 带写副作用，反面教材） |
| GET | `/article/add`、`/article/list`、`/article/get` | MongoTemplate DAO 演示 |

## 故意保留的 4 处漏洞

| # | 位置 | 问题 | 后果 |
| --- | --- | --- | --- |
| 1 | `FileController.handleFileUpload()` | `new File(name, file.getContentType(), ...)`，完全信任客户端声明 | 上传 `.html` 就记成 `text/html` |
| 2 | `FileController.serveFileOnline()` | 把落库的 `Content-Type` 原样回显，且没有 `attachment` | 浏览器按内联渲染 → 脚本在站点域下执行（存储型 XSS） |
| 3 | `FileController.serveFile()` | `new String(name.getBytes("utf-8"), "ISO-8859-1")` | 中文乱码；文件名未过滤 `\r\n`，可向响应头注入 |
| 4 | 类级 `@CrossOrigin(origins = "*")` | 任意站点可跨域调用上传/删除 | 可配合钓鱼页批量投递 payload |

## 复现步骤

1. 把下面任一 Payload 存成本地文件，例如 `xss.html`。
2. 在首页点 Upload 上传（靶场不做任何类型校验，一定成功）。
3. 列表里点该行的"在线预览"，浏览器访问 `/view/{id}`。
4. 脚本立即执行 —— 恶意内容已经"存"进库，并能在站点同源下运行。
5. 刷新、换浏览器、重启应用后再打开链接，脚本依然执行（这才是"存储型"）。

### Payload A：最小验证

```html
<html><body>
<h3>XSS demo</h3>
<script>alert('XSS: ' + document.domain);</script>
</body></html>
```

### Payload B：读取当前站点 Cookie（演示凭证暴露面）

```html
<html><body>
<h3>Cookie: <span id="c"></span></h3>
<script>document.getElementById('c').textContent = document.cookie || '(empty)';</script>
</body></html>
```

### Payload C：SVG 同样能执行（说明"只挡 .html"不够）

```html
<svg xmlns="http://www.w3.org/2000/svg" onload="alert('XSS in SVG')">
  <text y="20">svg payload</text>
</svg>
```

### Payload D：文件名注入（验证漏洞点 3）

```
文件名：a"\r\nSet-Cookie: injected=1;.txt
下载时观察响应头：Content-Disposition 被换行截断，后面跟出一条伪造的响应头。
```

### Payload E：黑名单必死（页面内置实验，不需要上传）

`/xss` 的第六节复刻了真实项目里最常见的写法：**黑名单 `replace` 一遍再 `innerHTML`**。
过滤规则是单次替换、区分大小写，token 为 `<script`、`</script`、`onerror`、`onload`、`onclick`、`javascript:`。

| 样本 | 过滤后 | 结果 |
| --- | --- | --- |
| `<img src=x OnErRoR=alert(1)>` | 原样保留（黑名单区分大小写，HTML 属性名不区分） | 弹窗 |
| `<img src=x ononerrorerror=alert(1)>` | `<img src=x onerror=alert(1)>` —— 删掉一次 `onerror`，剩下的 `on` + `error` 正好拼回来 | 弹窗 |

结论：黑名单只能穷举已知形态，HTML 解析器接受的写法是无穷的；单次替换还会"生成"新的关键字。
真正的 **mXSS（变异型 XSS）** 目标是 DOM 白名单消毒器（DOMPurify 那类）——消毒时看到的 DOM 和浏览器
最终解析出的 DOM 不是同一棵树。样本依赖浏览器版本，页面里只做说明不内嵌运行。

### Payload F：GIF+HTML polyglot（页面按钮生成）

`/xss` 的第七节有个"生成并下载 polyglot.gif"按钮：前 35 字节是合法 1×1 GIF（`GIF89a` 开头），
后面直接接 HTML。同一个文件按不同方式上传：

| 上传声明 | 本靶场 | spring-boot-mongo-secure |
| --- | --- | --- |
| `image/gif` | 落库 `image/gif`，按图片渲染，不执行 | 嗅探 `image/gif`，白名单放行；inline + nosniff → 不执行 |
| `text/html` | 信任声明 → 落库 `text/html` → **按 HTML 执行** | 嗅探结果覆盖声明 → 仍按图片处理，不执行 |

结论：文件头嗅探只决定"收不收"，"会不会执行"由 `Content-Type` + `nosniff` + `Content-Disposition` 决定。
哪天把 `image/svg+xml` 加进内联白名单、或去掉 nosniff，今天打不动的文件明天就能打。

### Payload G：文件名（th:text 与 th:utext 一线之差）

打开 http://localhost:8080/xss/filename ，同一份文件名分别用 `th:text` 和 `th:utext` 渲染：

- 输入 `<img src=x onerror=alert('G')>` → 左侧显示字面文本，右侧弹窗；
- 输入 `"><svg onload=alert('G')>.png` → 右侧属性逃逸后执行。

Windows 文件名不允许 `< > "`，所以演示用"反射"版；真实系统里是上传文件名落库后，在列表页/导出/后台详情页
用 `utext` 或前端 `innerHTML` 渲染 —— 同一个存储型路径。

## 还能演示哪些同类场景

上面四个 Payload 覆盖的是"**存储型 + 载体伪造 + 响应头注入**"这一条链。同一个上传入口还有下面这些面，
按"离文件服务由近到远"分组，最后一列是 `spring-boot-mongo-secure` 当前实现的态度。

### 一、同一个上传入口，换载体

| 场景 | 原理 | 新版能否拦住 |
| --- | --- | --- |
| **mXSS（变异型 XSS）** | payload 藏在注释、非法嵌套里，浏览器重新序列化 DOM 后"长"出可执行节点，专门绕过字符串黑名单和旧版 DOMPurify。经典样本：`<svg></p><style><a id="</style><img src=1 onerror=alert(1)>">` | 它本身是 html，会被类型白名单拒；但风险在校验之后——下游若做"过滤后 innerHTML"仍可被打 |
| **Polyglot 文件** | 文件头是合法图片（如 `GIF89a`），后半段是 HTML。文件头嗅探通过，浏览器在特定类型/嗅探策略下按 HTML 解析 | 文件头白名单挡不住双重身份文件，真正救场的是 `nosniff` + 强制 `attachment` |
| **SVG 的其它触发点** | 除 `onload` 外还有 `<svg><script>`、`<use href="data:...">`、`<image href="javascript:...">`、SMIL `<animate onbegin>` | 被拒（svg 按内容嗅探成 `text/html`，不在白名单） |
| **HTML 的非 script 入口** | `<iframe srcdoc>`、`<meta http-equiv="refresh">`、`<object data>`、`<embed src="data:text/html;base64,...">`，用于绕过"只查 script 关键字"的过滤器 | 同上，靠类型白名单整体拒收 |
| **PDF 内嵌动作** | 合法 PDF 可通过白名单：内嵌 JS/自动动作、外部链接、表单提交。浏览器内建查看器基本不执行 PDF JS，桌面阅读器会；PDF.js 自身也出过 XSS（如 CVE-2024-4367） | 能上传，风险转移到"谁打开、用什么打开" |
| **元数据载体（EXIF / XMP）** | 图片合法，Comment/XMP 里塞 HTML，下游 CMS、图床、邮件网关提取元数据再渲染时触发 | 能上传，属于下游 XSS |
| **上传目录即 webroot** | 文件不经控制器、直接落盘到静态目录按 URL 访问，`.html` 天然同源执行，绕过 `Content-Disposition` | 本示例走 Mongo + 控制器，没有这个面；换成磁盘存储就是必踩点 |

### 二、入口在"元数据 / 页面渲染"，不在文件内容

| 场景 | 原理 | 本靶场现状 |
| --- | --- | --- |
| **文件名反射/存储型 XSS** | 文件名传 `"><img src=x onerror=alert(1)>.png`，上游用 `th:utext` 或前端 `innerHTML` 拼文件名就炸 | 安全——列表用的是 `th:text`（自动转义）。是"模板转义救了它"，不是设计对了 |
| **文件名 CRLF → 响应头注入/拆分** | 即 Payload D；再往上可做响应拆分、伪造 `Set-Cookie`、缓存投毒 | 靶场可复现；新版用控制字符过滤 + RFC 5987 编码已修 |
| **上传返回的 URL 被拼进页面** | `/upload` 返回 `//host:port/view/{id}`，若 host 取自 `Host`/`X-Forwarded-Host`，即可注入 `"><script>` | 当前 host 来自配置，不可控；改成回显 Host 头就是新洞 |
| **DOM 型 XSS（前端）** | `file.name` 直接进 `innerHTML`、`location.hash` 驱动渲染、`postMessage` 不校验来源、`createObjectURL` 后跳 `javascript:` | 前端只有 fileinput 插件，面很小；换成会回显文件名的上传组件就很常见 |
| **Blind XSS** | payload 不在用户端触发，而在后台审核页、日志查看器、运维预览里触发——文件服务最贴近现实的一类危害 | 靶场没有后台页；需要时可加一个"管理员预览"页面模拟 |
| **下游 / 二次渲染** | 文件被转发到 IM、邮件、工单系统，对方用预览服务内联渲染 HTML | 超出本示例范围，但真实事故里占大头 |

### 三、同一入口、但不是 XSS

- **CSRF / 越权**：靶场 `@CrossOrigin("*")` + DELETE 无鉴权，任意站点可删文件；XSS 拿到同源权限后再打 CSRF，就是完整链。
- **SSRF**：一旦支持"从 URL 导入文件"，可用内网地址探活、用 `gopher`/`file` 协议打内网服务。
- **XXE**：上传 SVG/XML 且服务端真去解析 XML 时触发。
- **Zip Slip / zip bomb**：上传压缩包后自动解压，条目名带 `../` 或解压比异常。
- **路径穿越**：文件名 `../../webapps/ROOT/x.jsp`，落到容器目录直接拿 webshell。
- **下载即执行**：`.hta`、`.js`、`.lnk` 投递给 Windows 用户（属于钓鱼，不是 XSS）。

### 如果只再加三个 Payload

按"教学价值 ÷ 实现成本"排：**mXSS**（说明为什么黑名单必死）→ **GIF + HTML polyglot**（说明 magic number 的边界、`nosniff` 不可省）→ **文件名存储型 XSS**（说明 `th:text` 与 `th:utext` 一线之差）。

## 防御对照（新版怎么做）

| 环节 | 本靶场 | spring-boot-mongo-secure |
| --- | --- | --- |
| 上传类型判定 | 信任客户端 `Content-Type` | 按文件头 magic number 嗅探，白名单外拒绝，并用真实类型覆盖声明值 |
| 在线预览 | 任意类型都内联渲染 | 仅 `png/jpeg/gif` 允许内联，其余强制 `attachment` + `application/octet-stream` |
| 响应头加固 | 无 | `X-Content-Type-Options: nosniff`、`Content-Security-Policy: default-src 'none'; sandbox` |
| 文件名处理 | 手工编码，可 CRLF 注入 | 去路径分隔符与控制字符 + RFC 5987 编码 |
| 跨域 | `origins = "*"` | 不声明 `@CrossOrigin` |
| 内存/大小 | 全量读进内存，内嵌文档（BSON 上限 16MB） | 同左（示例级）；生产大文件应换 GridFS |

## 与 spring-boot-mongo-secure 的关系

| | 本模块 | spring-boot-mongo-secure |
| --- | --- | --- |
| 角色 | XSS 演示靶场 | 标准/安全实现 |
| 端口 | 8080 | 8081 |
| 库名 | `employees` | `employees_secure` |
| 说明页 | `/xss` | 首页提示条 |

两者可以同时启动，互不干扰：

```bash
mvn -pl spring-boot-mongo-insecure spring-boot:run
mvn -pl spring-boot-mongo-secure spring-boot:run
```

同一个"含 `<script>` 的 .html"分别上传到两处：8080 返回 `/view/{id}`，打开即执行；8081 直接 400 拒绝。

## 说明

- 本模块里的 `utils/FileTypeValidator`、`exception/FileTypeNotAllowedException`、`FileTypeValidatorTest`
  属于标准实现，**未被本模块的 `FileController` 引用**，只作对照保留；不需要可以直接删。
- `MongoApplication` 每次启动都会写两条 User 示例数据（靶场保持教学直观，未做幂等）。
