# SimpleAsk 架构设计文档

## 整体架构

```
Vue 前端 :5173 ──HTTP──▶ SpringBoot :8080 ──OpenAI兼容API──▶ ai-gateway.linkheer.com
                              │
                              ▼
                        MySQL huangxun :3306 (root/空密码)
```

## 数据库表结构

### conversations（会话表）
| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键，自增 |
| title | VARCHAR(255) | 会话标题，默认'新对话' |
| created_at | DATETIME | 创建时间 |
| updated_at | DATETIME | 更新时间 |

### messages（消息表）
| 字段 | 类型 | 说明 |
|------|------|------|
| id | BIGINT | 主键，自增 |
| conversation_id | BIGINT | 外键，关联会话 |
| role | VARCHAR(16) | 'user' 或 'assistant' |
| content | TEXT | 消息内容 |
| model | VARCHAR(64) | 使用的模型（仅assistant消息）|
| created_at | DATETIME | 创建时间 |

## 后端 API

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | /api/conversations | 获取会话列表 |
| POST | /api/conversations | 创建新会话 |
| GET | /api/conversations/{id} | 获取会话详情(含消息) |
| DELETE | /api/conversations/{id} | 删除会话 |
| POST | /api/chat/stream | 流式聊天(纯文本流，text/plain) |
| POST | /api/chat | 非流式聊天 |
| GET | /api/models | 获取可用模型列表 |

## 流式实现

后端 `StreamingResponseBody` + `MediaType.TEXT_PLAIN_VALUE` 输出纯文本流，逐 chunk 写入 `OutputStream`。前端 `fetch + ReadableStream` 消费，通过 `AbortController` 支持取消。

不经过 SSE 包装，避免解析开销和 `data:` 前缀问题。

## 关键安全措施

- **XSS**：前端 DOMPurify 清洗 Markdown 渲染结果
- **参数校验**：`ChatRequest` 使用 Jakarta Validation（`@NotBlank`/`@NotNull`/`@Valid`）
- **错误详情**：网关 4xx/5xx 时读取 errorStream 返回具体错误信息
- **404 映射**：`ResponseStatusException(HttpStatus.NOT_FOUND)` 正确返回 404

## 技术栈

| 前端 | 后端 |
|------|------|
| Vue 3 + Composition API | Spring Boot 3.2 |
| Vite | Spring Data JPA |
| Axios | MySQL Connector (huangxun) |
| marked (Markdown) | StreamingResponseBody |
| DOMPurify (XSS清洗) | HttpURLConnection |

## 可用模型（硬编码）

qwen3.5-plus, qwen3.6-plus, kimi-k2.5, kimi-k2.6, glm-5, glm-5.1,
doubao-seed-2-0-code, doubao-seed-2-0-pro, deepseek-v4-pro, deepseek-v4-flash
