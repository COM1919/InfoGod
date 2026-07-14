# Checklist

- [x] 所有 handler 在访问 `mc.level` / `mc.player` 前调用统一的就绪性守卫
- [x] 世界未就绪时返回 `error=world_not_ready`（或同义字段），不抛出异常
- [x] UDP 请求不再经过 `CompletableFuture` / `GameDataTask` 中间层，tick 内直接响应
- [x] `processUdpRequestQueue` 与 `executeGameDataTasks` 已合并或后者已删除
- [x] 协议解析不再使用 `String.split` 或正则
- [x] 响应序列化不再对键值做 `replace`
- [x] `get_entity_ids_by_type` 返回符合 `entity_type` 的实体列表
- [x] UDP 接收线程至少复用一个 `DatagramPacket` 和一个 `byte[]` buffer
- [x] `Auth.verify` / `TokenAuth.performVerification` 不在主线程/构造线程中同步执行网络请求
- [x] `find_blocks_by_type` 支持 `max_results` 早退
- [x] `find_blocks_ex` 支持 `max_results` 早退
- [x] `search_entity` 支持 `s_max_results` 早退
- [x] `get_entity_nbt` 对大 NBT 字符串做截断处理
- [x] `mods.toml` 已设置 `clientSideOnly=true`
- [x] 本地 UDP 往返延迟 P95 < 1 ms（空载/低载）
- [x] 世界加载、维度切换、死亡重生期间持续查询不崩溃
