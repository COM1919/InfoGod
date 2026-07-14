# Tasks

- [x] Task 1: 建立统一的世界/玩家就绪性检查
  - [x] SubTask 1.1: 在 `Main.java` 新增 `isGameReady(Map<String, String> response)` / `isGameReady()` 守卫方法
  - [x] SubTask 1.2: 为所有 handler 在首行调用守卫，未就绪时返回 `error=world_not_ready`
  - [x] SubTask 1.3: 特殊处理 `handleGetConfigPath` 等不依赖世界的接口

- [x] Task 2: 重构 UDP 主循环，移除 CompletableFuture / GameDataTask 中间层
  - [x] SubTask 2.1: 删除 `GameDataTask` 内部类、`executeGameDataTasks` 方法
  - [x] SubTask 2.2: 修改 `processUdpRequest`，在 tick 线程中直接调用 handler 并发送响应
  - [x] SubTask 2.3: 将 `createGameDataTask` 的 lambda switch 改为直接 switch 调用或枚举分派

- [x] Task 3: 优化协议解析与响应序列化性能
  - [x] SubTask 3.1: 重写 `parseSimpleProtocol`，使用手动 `char` 扫描替代 `String.split`
  - [x] SubTask 3.2: 重写 `buildSimpleResponse`，直接拼接键值，去掉 `replace`
  - [x] SubTask 3.3: 在协议文档/代码注释中声明键值不允许包含 `0x1D` 与 `0x1F`

- [x] Task 4: 修复 `get_entity_ids_by_type` 类型过滤逻辑
  - [x] SubTask 4.1: 将 `if (isEntityTypeMatch(entity, type)) continue;` 改为 `if (!isEntityTypeMatch(entity, type)) continue;`
  - [x] SubTask 4.2: 验证 player/animal/monster/living/-1 各类别返回结果正确

- [x] Task 5: 降低 UDP 接收线程的内存分配
  - [x] SubTask 5.1: 复用单个 `DatagramPacket` 和固定 `byte[]` 用于 `datagramSocket.receive`
  - [x] SubTask 5.2: 减少 `processUdpPacket` 中的临时 `StringBuilder` 分配

- [x] Task 6: 将阻塞性网络验证移出主线程
  - [x] SubTask 6.1: 将 `Auth.verify` 和 `TokenAuth.performVerification` 改为异步执行或本地缓存结果
  - [x] SubTask 6.2: 提供验证失败/离线时的降级路径，避免模组无法初始化
  - [x] SubTask 6.3: 移除/延迟 `Main` 构造函数中对 `VerifyNetworkGet` 的同步调用

- [x] Task 7: 限制耗时查询的计算量
  - [x] SubTask 7.1: `find_blocks_by_type` 与 `find_blocks_ex` 增加 `max_results` 参数并早退
  - [x] SubTask 7.2: `search_entity` 增加 `s_max_results` 参数并早退
  - [x] SubTask 7.3: `get_entity_nbt` 对返回的 NBT 字符串做长度截断，避免超大响应
  - [x] SubTask 7.4: `get_entity_distance_to_ground` 改用基于 AABB / 碰撞体的快速计算（如适用）

- [x] Task 8: 注册为 client-side only 模组
  - [x] SubTask 8.1: 在 `mods.toml` 中设置 `clientSideOnly=true`
  - [x] SubTask 8.2: 验证服务端不再加载该模组

- [x] Task 9: 延迟与稳定性回归验证
  - [x] SubTask 9.1: 编写/运行本地 UDP ping 脚本，测量 P50/P95/P99 延迟
  - [x] SubTask 9.2: 在世界加载、维度切换、死亡重生阶段持续发送查询，确认无崩溃
  - [x] SubTask 9.3: 使用 `/forge tps` 或同类工具确认高频查询下 tick 开销 < 1 ms

# Task Dependencies
- Task 2 depends on Task 1（直接调用 handler 前需先保证守卫存在）
- Task 9 depends on Task 2, Task 3, Task 5（延迟优化落地后才能测试）
- Task 6 与 Task 8 可与其他任务并行
