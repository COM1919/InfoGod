# InfoGod 查询延迟优化与加载崩溃修复 Spec

## Why
当前 UDP 查询链路的端到端延迟稳定在约 12 ms，远高于本地回环的理论亚毫秒级别；同时世界加载阶段继续发送查询会触发空指针/未初始化对象崩溃，影响稳定性。

## What Changes
- 简化 UDP 收发路径：接收线程只做最小解包并入队；主线程 tick 中直接分派 handler 并立即发送响应，去掉 `CompletableFuture` / `GameDataTask` 中间层。
- 引入统一的世界/玩家就绪检查，所有 handler 在进入 Minecraft API 前统一校验 `mc.level`、`mc.player` 及相关对象是否可用。
- 替换高开销协议解析/序列化（`String.split`、全局字符替换）为基于 `char` 的手动扫描与 `StringBuilder` 直接拼接。
- 修复 `get_entity_ids_by_type` 的类型过滤逻辑错误。
- 调整每 tick 处理上限，避免请求堆积；同时移除 `checkListeners` 中的重复调用。
- 将阻塞性网络验证（`Auth.verify`、`TokenAuth.performVerification`）改为异步或缓存，避免模组初始化/主线程卡顿。
- 在 `mods.toml` 中标记 `clientSideOnly=true`，防止服务端加载。
- 复用 `DatagramPacket` / byte buffer，减少 GC 压力。
- 对耗时查询（方块搜索、NBT 序列化、光线检测）增加可选半径/数量上限与早退机制，并返回部分结果而非阻塞。

## Impact
- Affected specs: UDP 通信协议、所有游戏数据查询 API、监听器系统、模组初始化流程。
- Affected code:
  - `src/main/java/org/InfoGod/infogod/Main.java`（核心逻辑、UDP 循环、handler 入口）
  - `src/main/java/org/InfoGod/infogod/Auth.java`
  - `src/main/java/org/InfoGod/infogod/TokenAuth.java`
  - `src/main/resources/META-INF/mods.toml`

## ADDED Requirements

### Requirement: 亚毫秒 UDP 查询延迟
The system SHALL 将本地 UDP 查询的端到端延迟（从收到请求到发出响应）降低至 1 ms 以内（P95，空载/低载）。

#### Scenario: 空载 ping
- **WHEN** 本地进程发送 `type=get_current_player_id`
- **THEN** 模组在同一 client tick 内完成处理并返回响应，总延迟 < 1 ms。

### Requirement: 世界加载期查询不崩溃
The system SHALL 在世界/维度切换、玩家未完全生成等未就绪阶段，对所有查询返回安全错误而不是抛出异常或崩溃。

#### Scenario: 加载世界中查询实体位置
- **WHEN** `mc.level` 为 null 或 `mc.player` 为 null 或世界仍在加载
- **THEN** 响应包含 `error=world_not_ready`（或同义字段），且不访问 Minecraft 内部 API。

### Requirement: 耗时查询可配置上限
The system SHALL 对 `find_blocks_by_type`、`find_blocks_ex`、`search_entity`、`get_entity_nbt` 等可能产生大量数据的查询提供结果数量/半径上限，并在达到上限后提前返回。

#### Scenario: 限制方块搜索结果
- **WHEN** 请求包含 `max_results=50`
- **THEN** 收集到 50 个结果后立即停止扫描并返回，不继续遍历整个半径。

## MODIFIED Requirements

### Requirement: Handler 入口统一增加就绪检查
**原实现**：各 handler 单独检查 `mc.level == null`，且部分 handler 未检查 `mc.player`。
**修改后**：新增 `isGameReady(response)` / `isGameReady()` 守卫；所有 handler 在调用 Minecraft API 前先调用该守卫，未就绪时填充错误并立即返回。

### Requirement: UDP 请求在主线程 tick 内同步处理
**原实现**：接收线程将请求放入 `udpRequestQueue`；`onClientTick` 中再生成 `GameDataTask` 入队，由 `executeGameDataTasks` 执行；通过 `CompletableFuture.whenComplete` 发送响应。
**修改后**：`onClientTick` 中从 `udpRequestQueue` 取出请求后直接调用对应 handler，handler 填充响应 Map 后立即 `sendUdpResponseImmediately`。保留队列用于接收线程到主线程的线程安全传递，但不再引入 future/task 中间层。

### Requirement: `get_entity_ids_by_type` 类型过滤逻辑
**原实现**：`if (isEntityTypeMatch(entity, type)) continue;` 导致匹配实体被跳过。
**修改后**：`if (!isEntityTypeMatch(entity, type)) continue;`，仅跳过不匹配实体。

### Requirement: 协议解析与序列化性能
**原实现**：`parseSimpleProtocol` 使用 `String.split`（正则），`buildSimpleResponse` 对每个键值做 `replace`。
**修改后**：解析采用单次扫描字符数组，按 `FIELD_SEPARATOR` / `KEY_VALUE_SEPARATOR` 切分；序列化直接追加到 `StringBuilder`，协议保证键值不包含这两个字符从而无需替换。

### Requirement: 接收线程内存分配
**原实现**：每次 `receive` 都新建 `byte[BUFFER_SIZE]` 和 `DatagramPacket`。
**修改后**：使用一个固定大小的 `byte[]` 和复用的 `DatagramPacket`（UDP 单线程接收，可安全复用）。

### Requirement: 监听器触发开销
**原实现**：`onClientTick` 调用 `processUdpRequestQueue`，其内部又调用 `checkListeners`；`onClientTick` 末尾再次调用 `checkListeners`。
**修改后**：`onClientTick` 中每个 tick 只调用一次 `checkListeners`；监听器触发频率由 `minInterval` 控制，避免每次 tick 都重复构造 Map。

## REMOVED Requirements

### Requirement: CompletableFuture / GameDataTask 异步响应链路
**Reason**: 该链路仅在同一 tick 内调度，未真正实现跨 tick 并发，却引入了 future 创建、`whenComplete` 回调、额外队列等开销，并导致响应至少延后到任务被调度时才发出。
**Migration**: 移除 `GameDataTask` 类与 `executeGameDataTasks` 方法；`createGameDataTask` 改为返回枚举或直接 switch 调用；响应仍通过 UDP 同步发送。

### Requirement: 每请求一个 `CompletableFuture`
**Reason**: 每次请求新建 `CompletableFuture`，造成大量临时对象与回调调度开销。
**Migration**: 直接同步填充响应 Map 并发送。
