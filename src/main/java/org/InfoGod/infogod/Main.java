package org.InfoGod.infogod;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
//import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.client.event.RenderGuiOverlayEvent;

import java.awt.*;
import java.io.File;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

@Mod("infogod")
public class Main {
    private static final ExecutorService socketExecutor = Executors.newFixedThreadPool(2);
    private static final AtomicLong nextRequestId = new AtomicLong(1);

    // 全局监听器存储
    private static final Map<Long, ListenerConfig> listeners = new ConcurrentHashMap<>();
    private static final AtomicLong nextListenerId = new AtomicLong(1);

    // 特殊字符定义
    private static final char FIELD_SEPARATOR = '\u001D';  // 0x1D: 字段分隔符
    private static final char KEY_VALUE_SEPARATOR = '\u001F'; // 0x1F: 键值分隔符（替代=）

    private static final String WORLD_NOT_READY = "world_not_ready";

    // UDP网络（极致性能优化）
    private final long CLEANUP_INTERVAL_MS = 5000; // 每5秒清理一次，提高响应速度
    private static DatagramSocket datagramSocket;
    private final int PORT = 41919;
    private static final int BUFFER_SIZE = 1024 * 1024; // 优化为1MB，减少内存占用
    private static final int MAX_REQUEST_PER_TICK = 200; // 提高处理能力
    private static final Queue<UdpRequest> udpRequestQueue = new ConcurrentLinkedQueue<>();
    private static final Map<InetSocketAddress, StringBuilder> clientPartialData = new ConcurrentHashMap<>();
    private static final Map<InetSocketAddress, Long> clientLastActivity = new ConcurrentHashMap<>();
    private static final long CLIENT_TIMEOUT_MS = 30000; // 缩短为30秒超时，提高资源回收速度
    private static class UdpRequest {
        public final InetSocketAddress clientAddress;
        public final Map<String, String> requestParams;
        public final long requestId;
        public final long timestamp;

        public UdpRequest(InetSocketAddress clientAddress, Map<String, String> requestParams, long requestId) {
            this.clientAddress = clientAddress;
            this.requestParams = requestParams;
            this.requestId = requestId;
            this.timestamp = System.currentTimeMillis();
        }
    }
    // 监听器配置
    private static class ListenerConfig {
        public final long listenerId;
        public final String type;
        public final Map<String, String> conditions;
        public final long minInterval;
        public long lastTriggerTime;

        public ListenerConfig(long listenerId, String type, Map<String, String> conditions, long minInterval) {
            this.listenerId = listenerId;
            this.type = type;
            this.conditions = conditions != null ? new HashMap<>(conditions) : new HashMap<>();
            this.minInterval = minInterval;
            this.lastTriggerTime = 0;
        }

        private boolean shouldTrigger(Map<String, String> data) {
            // 检查间隔时间
            long currentTime = System.currentTimeMillis();
            if (currentTime - lastTriggerTime < minInterval) {
                return false;
            }

            // 检查条件匹配
            for (Map.Entry<String, String> condition : conditions.entrySet()) {
                String dataValue = data.get(condition.getKey());
                if (dataValue == null || !dataValue.equals(condition.getValue())) {
                    return false;
                }
            }

            return true;
        }
    }

    @OnlyIn(Dist.CLIENT)
    public Main() {
        System.out.println("\n\n\n\n[InfoGod] 本InfoGod仅用于获取游戏数据，请勿用于非法、作弊！");
        System.out.println("[InfoGod] 使用InfoGod造成的一切后果，开发者不负任何责任。\n\n");
        System.out.println("[InfoGod] 开始初始化 - By COM1919");

        registerEvents();
        startUdpServer();

        System.out.println("[InfoGod] 初始化结束 - By COM1919\n\n\n\n");
    }

    private static boolean isGameReady(Map<String, String> response) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            response.put("error", WORLD_NOT_READY);
            return false;
        }
        return true;
    }

    private static boolean isWorldReady(Map<String, String> response) {
        if (Minecraft.getInstance().level == null) {
            response.put("error", WORLD_NOT_READY);
            return false;
        }
        return true;
    }

    private static boolean isGameReady() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null;
    }

    private static boolean isWorldReady() {
        return Minecraft.getInstance().level != null;
    }

    private void registerEvents() {
        try {
            // 获取事件总线
            IEventBus eventBus = MinecraftForge.EVENT_BUS;
            // 手动注册事件监听器（不依赖@SubscribeEvent注解）
            eventBus.addListener(this::onClientTick);
            eventBus.addListener(this::onLivingHurt);
            // 事件监听器注册（无缓存系统）
            System.out.println("[InfoGod] 事件注册成功");
        } catch (Exception e) {
            System.err.println("[InfoGod] 事件注册失败: " + e.getMessage());
        }
    }

    public void onClientTick(TickEvent.ClientTickEvent event) {
        // 处理UDP请求队列
        processUdpRequestQueue();
        // 检查所有监听器（除了攻击事件监听器，它们由事件直接触发）
        checkListeners();
    }
    
    // 空间索引系统已移除

    @OnlyIn(Dist.CLIENT)
    public void onLivingHurt(LivingHurtEvent event) {
        Entity attacker = event.getSource().getEntity();
        Entity target = event.getEntity();
        
        if (attacker != null && target != null) {
            // 检查是否有攻击事件监听器
            triggerAttackListeners(attacker, target, event);
        }
    }

    // 触发攻击事件监听器
    private static void triggerAttackListeners(Entity attacker, Entity target, LivingHurtEvent event) {
        long currentTime = System.currentTimeMillis();
        
        // 使用线程安全的方式遍历监听器，避免并发修改异常
        List<ListenerConfig> attackListeners = new ArrayList<>();
        
        // 先收集所有攻击事件监听器，避免在遍历过程中修改集合
        for (ListenerConfig listener : listeners.values()) {
            if ("check_attack".equals(listener.type)) {
                attackListeners.add(listener);
            }
        }
        
        // 处理收集到的攻击事件监听器
        for (ListenerConfig listener : attackListeners) {
            try {
                // 检查攻击者过滤条件
                String attackerFilter = listener.conditions.get("attacker_id");
                if (attackerFilter != null && !attackerFilter.isEmpty()) {
                    int filterAttackerId = Integer.parseInt(attackerFilter);
                    if (attacker.getId() != filterAttackerId) {
                        continue; // 攻击者不匹配
                    }
                }
                
                // 检查被攻击者过滤条件
                String targetFilter = listener.conditions.get("target_id");
                if (targetFilter != null && !targetFilter.isEmpty()) {
                    int filterTargetId = Integer.parseInt(targetFilter);
                    if (target.getId() != filterTargetId) {
                        continue; // 被攻击者不匹配
                    }
                }
                
                // 构建攻击事件数据
                Map<String, String> attackData = new HashMap<>();

                float damage_amount = event.getAmount();
                boolean isAlive = true;
                if (target instanceof LivingEntity livingEntity) {
                   isAlive = (livingEntity.getHealth() - damage_amount) > 0.0;
                }

                attackData.put("attacker_id", String.valueOf(attacker.getId()));
                attackData.put("target_id", String.valueOf(target.getId()));
                attackData.put("attack_type", event.getSource().getMsgId());
                attackData.put("target_dead_or_dying", String.valueOf(event.getEntity().isDeadOrDying()));
                attackData.put("target_alive", String.valueOf(isAlive));
                attackData.put("attacker_type", attacker.getType().getDescriptionId());
                attackData.put("target_type", target.getType().getDescriptionId());
                attackData.put("damage_amount", String.valueOf(damage_amount));
                
                // 检查是否满足触发条件
                if (listener.shouldTrigger(attackData)) {
                    // 触发事件推送
                    triggerListenerEvent(listener, attackData);
                    // 更新最后触发时间
                    listener.lastTriggerTime = currentTime;
                }
                
            } catch (Exception e) {
                System.err.println("[InfoGod] 触发攻击监听器时出错: " + e.getMessage());
                e.printStackTrace();
            }
        }
    }

    // 解析简单文本协议
    private Map<String, String> parseSimpleProtocol(String message) {
        Map<String, String> params = new HashMap<>();
        char[] chars = message.toCharArray();
        int len = chars.length;
        int i = 0;

        while (i < len) {
            // 跳过字段分隔符
            while (i < len && chars[i] == FIELD_SEPARATOR) {
                i++;
            }
            if (i >= len) break;

            int keyStart = i;
            while (i < len && chars[i] != KEY_VALUE_SEPARATOR && chars[i] != FIELD_SEPARATOR) {
                i++;
            }
            if (i >= len || chars[i] != KEY_VALUE_SEPARATOR) {
                // 缺少键值分隔符，跳过该字段
                while (i < len && chars[i] != FIELD_SEPARATOR) {
                    i++;
                }
                continue;
            }

            String key = new String(chars, keyStart, i - keyStart).trim();
            i++; // 跳过 KEY_VALUE_SEPARATOR

            int valueStart = i;
            while (i < len && chars[i] != FIELD_SEPARATOR) {
                i++;
            }
            String value = new String(chars, valueStart, i - valueStart).trim();

            if (!key.isEmpty()) {
                params.put(key, value);
            }
            // i 指向 FIELD_SEPARATOR 或 len，下一轮循环会处理
        }

        return params;
    }
    // 构建简单文本协议响应
    private static String buildSimpleResponse(Map<String, String> data) {
        StringBuilder sb = new StringBuilder();
        boolean first = true;

        for (Map.Entry<String, String> entry : data.entrySet()) {
            if (!first) {
                sb.append(FIELD_SEPARATOR);
            }
            first = false;

            sb.append(entry.getKey()).append(KEY_VALUE_SEPARATOR).append(entry.getValue());
        }

        return sb.toString();
    }

    @OnlyIn(Dist.CLIENT)
    private void startUdpServer() {
        socketExecutor.submit(() -> {
            try {
                datagramSocket = new DatagramSocket(PORT);
                datagramSocket.setReceiveBufferSize(BUFFER_SIZE);
                datagramSocket.setSendBufferSize(BUFFER_SIZE);
                datagramSocket.setSoTimeout(100); // 设置较短的超时，以便更频繁地检查

                System.out.println("[InfoGod] UDP服务器启动，端口：" + PORT);

                long lastCleanupTime = System.currentTimeMillis();
                byte[] buffer = new byte[BUFFER_SIZE];
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);

                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        // 复用同一个 buffer 和 packet 接收数据包
                        packet.setLength(buffer.length);

                        try {
                            datagramSocket.receive(packet);
                        } catch (SocketTimeoutException e) {
                            // 超时，检查是否需要清理
                            long currentTime = System.currentTimeMillis();
                            if (currentTime - lastCleanupTime > 10000) { // 每10秒清理一次
                                cleanupInactiveClients();
                                lastCleanupTime = currentTime;
                            }
                            continue;
                        }

                        // 处理接收到的数据
                        InetSocketAddress clientAddress = new InetSocketAddress(packet.getAddress(), packet.getPort());
                        processUdpPacket(clientAddress, packet);

                    } catch (Exception e) {
                        if (!Thread.currentThread().isInterrupted()) {
                            System.err.println("[InfoGod] UDP接收错误: " + e.getMessage());
                            Thread.sleep(100);
                        }
                    }
                }

            } catch (Exception e) {
                System.err.println("[InfoGod] 无法启动UDP服务器: " + e.getMessage());
                e.printStackTrace();
            } finally {
                // 确保资源正确关闭
                try {
                    if (datagramSocket != null && !datagramSocket.isClosed()) {
                        datagramSocket.close();
                        System.out.println("[InfoGod] UDP Socket已关闭");
                    }
                } catch (Exception e) {
                    System.err.println("[InfoGod] 关闭UDP Socket时出错: " + e.getMessage());
                }
                
                // 清理客户端数据
                try {
                    clientLastActivity.clear();
                    clientPartialData.clear();
                    System.out.println("[InfoGod] 客户端数据已清理");
                } catch (Exception e) {
                    System.err.println("[InfoGod] 清理客户端数据时出错: " + e.getMessage());
                }
            }
        });
    }
    
    // 添加关闭钩子，确保应用退出时资源正确释放
    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            System.out.println("[InfoGod] 正在关闭UDP服务器...");
            
            // 关闭线程池
            if (!socketExecutor.isShutdown()) {
                try {
                    socketExecutor.shutdown();
                    if (!socketExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                        socketExecutor.shutdownNow();
                    }
                    System.out.println("[InfoGod] 线程池已关闭");
                } catch (Exception e) {
                    System.err.println("[InfoGod] 关闭线程池时出错: " + e.getMessage());
                }
            }
            
            // 关闭UDP Socket
            if (datagramSocket != null && !datagramSocket.isClosed()) {
                try {
                    datagramSocket.close();
                    System.out.println("[InfoGod] UDP Socket已关闭");
                } catch (Exception e) {
                    System.err.println("[InfoGod] 关闭UDP Socket时出错: " + e.getMessage());
                }
            }
            
            // 清理其他资源
            try {
                clientLastActivity.clear();
                clientPartialData.clear();
                listeners.clear();
                System.out.println("[InfoGod] 所有资源已清理");
            } catch (Exception e) {
                System.err.println("[InfoGod] 清理资源时出错: " + e.getMessage());
            }
        }));
    }
    private void processUdpPacket(InetSocketAddress clientAddress, DatagramPacket packet) {
        try {
            // 更新客户端活动时间
            clientLastActivity.put(clientAddress, System.currentTimeMillis());

            String receivedData = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);

            // 处理可能的半包/粘包，复用每个客户端的 StringBuilder
            StringBuilder partialBuilder = clientPartialData.computeIfAbsent(clientAddress, k -> new StringBuilder());
            partialBuilder.append(receivedData);
            String fullData = partialBuilder.toString();

            // 按换行符分割消息
            int lineEnd;
            while ((lineEnd = fullData.indexOf('\n')) != -1) {
                String message = fullData.substring(0, lineEnd).trim();
                if (!message.isEmpty()) {
                    // 将消息处理任务放入队列
                    processUdpMessage(clientAddress, message);
                }
                fullData = fullData.substring(lineEnd + 1);
            }

            // 保存剩余部分
            if (!fullData.isEmpty()) {
                partialBuilder.setLength(0);
                partialBuilder.append(fullData);
            } else {
                clientPartialData.remove(clientAddress);
            }

        } catch (Exception e) {
            System.err.println("[InfoGod] 处理UDP数据包时出错: " + e.getMessage());
        }
    }
    private void processUdpMessage(InetSocketAddress clientAddress, String message) {
        try {
            // 解析简单文本协议
            Map<String, String> requestParams = parseSimpleProtocol(message);

            // 获取请求类型和ID
            String type = requestParams.get("type");
            if (type == null) {
                throw new IllegalArgumentException("请求缺少type类型");
            }

            long requestId;
            String idStr = requestParams.get("id");
            if (idStr != null && !idStr.isEmpty()) {
                try {
                    requestId = Long.parseLong(idStr);
                } catch (NumberFormatException e) {
                    requestId = nextRequestId.getAndIncrement();
                }
            } else {
                requestId = nextRequestId.getAndIncrement();
            }

            // 创建UDP请求对象
            UdpRequest udpRequest = new UdpRequest(clientAddress, requestParams, requestId);

            // 添加到请求队列
            synchronized (udpRequestQueue) {
                udpRequestQueue.offer(udpRequest);
            }

        } catch (Exception e) {
            System.err.println("[InfoGod] 处理UDP消息时出错: " + e.getMessage());
            e.printStackTrace();

            // 发送错误响应
            Map<String, String> errorResponse = new HashMap<>();
            errorResponse.put("id", "0");
            errorResponse.put("error", "无效的请求格式: " + e.getMessage());

            sendUdpResponseImmediately(clientAddress, errorResponse);
        }
    }
    private static void sendUdpResponseImmediately(InetSocketAddress clientAddress, Map<String, String> response) {
        if (datagramSocket == null || datagramSocket.isClosed() || clientAddress == null)
            return;

        try {
            String responseStr = buildSimpleResponse(response) + "\n";
            byte[] responseBytes = responseStr.getBytes(StandardCharsets.UTF_8);
            DatagramPacket packet = new DatagramPacket(responseBytes, responseBytes.length, clientAddress);
            datagramSocket.send(packet);
        } catch (Exception e) {
            System.err.println("[InfoGod] 发送UDP响应时出错: " + e.getMessage());
        }
    }
    private void cleanupInactiveClients() {
        long currentTime = System.currentTimeMillis();
        List<InetSocketAddress> clientsToRemove = new ArrayList<>();

        // 防止内存泄漏：如果集合过大，强制清理
        if (clientLastActivity.size() > 1000) {
            System.err.println("[InfoGod] 警告：客户端连接数过多(" + clientLastActivity.size() + ")，强制清理");
            // 保留最近活跃的100个客户端，清理其他
            List<Map.Entry<InetSocketAddress, Long>> sortedEntries = new ArrayList<>(clientLastActivity.entrySet());
            sortedEntries.sort((a, b) -> Long.compare(b.getValue(), a.getValue())); // 按时间降序
            
            for (int i = 100; i < sortedEntries.size(); i++) {
                clientsToRemove.add(sortedEntries.get(i).getKey());
            }
        } else {
            // 正常超时清理
            for (Map.Entry<InetSocketAddress, Long> entry : clientLastActivity.entrySet()) {
                InetSocketAddress client = entry.getKey();
                Long lastActivity = entry.getValue();

                if (lastActivity != null && currentTime - lastActivity > CLIENT_TIMEOUT_MS) {
                    clientsToRemove.add(client);
                }
            }
        }

        int removedCount = 0;
        for (InetSocketAddress client : clientsToRemove) {
            if (clientLastActivity.remove(client) != null) {
                clientPartialData.remove(client);
                removedCount++;
            }
        }
        
        if (removedCount > 0) {
            System.out.println("[InfoGod] 清理了 " + removedCount + " 个非活跃客户端，当前连接数: " + clientLastActivity.size());
        }
    }

    // 从队列中提取并处理请求（在主线程中调用）
    private void processUdpRequestQueue() {
        int processed = 0;
        while (!udpRequestQueue.isEmpty() && processed < MAX_REQUEST_PER_TICK) {
            UdpRequest udpRequest = udpRequestQueue.poll();
            if (udpRequest != null) {
                processUdpRequest(udpRequest);
                processed++;
            }
        }
    }
    private static void processUdpRequest(UdpRequest udpRequest) {
        try {
            Map<String, String> requestParams = udpRequest.requestParams;
            long requestId = udpRequest.requestId;
            String type = requestParams.get("type");

            if (type == null) {
                throw new IllegalArgumentException("请求中缺少type字段");
            }

            Map<String, String> response = new HashMap<>();
            response.put("id", String.valueOf(requestId));

            switch (type) {
                case "get_entity_motion" -> handleGetEntityMotion(requestParams, response);
                case "get_current_player_id" -> handleGetCurrentPlayerId(response);
                case "get_block_at" -> handleGetBlockAt(requestParams, response);
                case "get_entity_ids_by_type" -> handleGetEntityIdsByType(requestParams, response);
                case "get_entity_name_by_id" -> handleGetEntityNameById(requestParams, response);
                case "find_blocks_by_type" -> handleFindBlocksByType(requestParams, response);
                case "get_entity_item" -> handleGetEntityItem(requestParams, response);
                case "get_entity_info" -> handleGetEntityInfo(requestParams, response);
                case "get_entity_status" -> handleGetEntityStatus(requestParams, response);
                case "get_world_status" -> handleGetWorldStatus(response);
                case "get_curr_player_item_bar" -> handleGetCurrentPlayerItemBar(response);
                case "check_attack" -> handleCheckAttack(requestParams, response);
                case "get_biome_at" -> handleGetBiomeAt(requestParams, response);
                case "search_entity" -> handleSearchEntity(requestParams, response);
                case "get_entity_look_at_block" -> handleGetEntityLookAtBlock(requestParams, response);
                case "get_entity_nbt" -> handleGetEntityNBT(requestParams, response);
                case "get_entity_dist_to_ground" -> handleGetEntityDistanceToGround(requestParams, response);
                case "show_title" -> handleShowTitle(requestParams, response);
                case "get_config_path" -> handleGetConfigPath(response);
                case "get_light_level" -> handleGetLightLevel(requestParams, response);
                case "get_fluid_status" -> handleGetFluidStatus(requestParams, response);
                case "check_line_of_sight" -> handleCheckLineOfSight(requestParams, response);
                case "find_blocks_ex" -> handleFindBlocksByTypeInRadius(requestParams, response);
                case "add_listener" -> handleAddListener(requestParams, response);
                case "remove_listener" -> handleRemoveListener(requestParams, response);
                default -> response.put("error", "未知的请求类型：" + type);
            }

            sendUdpResponseImmediately(udpRequest.clientAddress, response);

        } catch (Exception e) {
            System.err.println("[InfoGod] 处理UDP请求时出错: " + e.getMessage());
            e.printStackTrace();

            // 发送错误响应
            Map<String, String> errorResponse = new HashMap<>();
            errorResponse.put("id", "0");
            errorResponse.put("error", "处理请求时出错: " + e.getMessage());
            sendUdpResponseImmediately(udpRequest.clientAddress, errorResponse);
        }
    }

    private static void checkListeners() {
        long currentTime = System.currentTimeMillis();

        for (ListenerConfig listener : listeners.values()) {
            // 跳过攻击事件监听器，它们由事件直接触发
            if ("check_attack".equals(listener.type)) {
                continue;
            }
            
            try {
                // 模拟请求处理，获取数据
                Map<String, String> simulatedRequest = new HashMap<>();
                Map<String, String> result = new HashMap<>();

                // 将监听器的条件复制到模拟请求中
                if (listener.conditions != null) {
                    simulatedRequest.putAll(listener.conditions);
                }

                // 根据监听器类型调用对应的handler
                switch (listener.type) {
                    case "get_entity_move_status" -> {
                        if (!isGameReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id")) {
                            handleGetEntityMotion(simulatedRequest, result);
                        } else {
                            // 如果没有指定实体ID，可能需要获取当前玩家ID
                            handleGetCurrentPlayerId(result);
                            if (result.containsKey("data_id")) {
                                simulatedRequest.put("entity_id", result.get("data_id"));
                                result.clear();
                                handleGetEntityMotion(simulatedRequest, result);
                            }
                        }
                    }
                    case "get_current_player_id" -> {
                        if (!isGameReady(result)) continue;
                        handleGetCurrentPlayerId(result);
                    }
                    case "get_block_at" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("x") && simulatedRequest.containsKey("y") && simulatedRequest.containsKey("z")) {
                            handleGetBlockAt(simulatedRequest, result);
                        }
                    }
                    case "get_entity_ids_by_type" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_type")) {
                            handleGetEntityIdsByType(simulatedRequest, result);
                        }
                    }
                    case "get_entity_name_by_id" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id")) {
                            handleGetEntityNameById(simulatedRequest, result);
                        }
                    }
                    case "find_blocks_by_type" -> {
                        if (!isGameReady(result)) continue;
                        if (simulatedRequest.containsKey("block_type")) {
                            handleFindBlocksByType(simulatedRequest, result);
                        }
                    }
                    case "get_entity_item" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id") && simulatedRequest.containsKey("index") && simulatedRequest.containsKey("location")) {
                            handleGetEntityItem(simulatedRequest, result);
                        }
                    }
                    case "get_entity_info" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id")) {
                            handleGetEntityInfo(simulatedRequest, result);
                        }
                    }
                    case "get_entity_status" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id")) {
                            handleGetEntityStatus(simulatedRequest, result);
                        }
                    }
                    case "get_world_status" -> {
                        if (!isWorldReady(result)) continue;
                        handleGetWorldStatus(result);
                    }
                    case "get_curr_player_item_bar" -> {
                        if (!isGameReady(result)) continue;
                        handleGetCurrentPlayerItemBar(result);
                    }
                    case "get_biome_at" -> {
                        if (!isGameReady(result)) continue;
                        handleGetBiomeAt(simulatedRequest, result);
                    }
                    case "search_entity" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id")) {
                            handleSearchEntity(simulatedRequest, result);
                        }
                    }
                    case "get_target_block" -> {
                        if (!isGameReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id")) {
                            handleGetEntityLookAtBlock(simulatedRequest, result);
                        }
                    }
                    case "get_entity_nbt" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id")) {
                            handleGetEntityNBT(simulatedRequest, result);
                        }
                    }
                    case "get_entity_dist_to_ground" -> {
                        if (!isWorldReady(result)) continue;
                        if (simulatedRequest.containsKey("entity_id")) {
                            handleGetEntityDistanceToGround(simulatedRequest, result);
                        }
                    }
                    case "get_light_level" -> {
                        if (!isWorldReady(result)) continue;
                        handleGetLightLevel(simulatedRequest, result);
                    }
                    case "get_fluid_status" -> {
                        if (!isWorldReady(result)) continue;
                        handleGetFluidStatus(simulatedRequest, result);
                    }
                    case "check_line_of_sight" -> {
                        if (!isWorldReady(result)) continue;
                        handleCheckLineOfSight(simulatedRequest, result);
                    }
                    default -> result.put("error", "未知的监听器类型: " + listener.type);
                }

                // 检查是否满足触发条件
                if (!result.containsKey("error") && listener.shouldTrigger(result)) {
                    // 触发事件推送
                    triggerListenerEvent(listener, result);
                    // 更新最后触发时间
                    listener.lastTriggerTime = currentTime;
                }

            } catch (Exception e) {
                System.err.println("[InfoGod] 检查监听器时出错: " + e.getMessage());
                e.printStackTrace();
            }
        }
    }

    // 触发监听器事件并推送给所有客户端
    private static void triggerListenerEvent(ListenerConfig listener, Map<String, String> data) {
        // 构建事件数据，添加特殊标识
        Map<String, String> eventData = new HashMap<>();
        eventData.put("event_type", "listener_triggered");
        eventData.put("listener_id", String.valueOf(listener.listenerId));
        eventData.put("listener_type", listener.type);
        eventData.put("timestamp", String.valueOf(System.currentTimeMillis()));

        // 添加原始数据（使用特定前缀区分）
        for (Map.Entry<String, String> entry : data.entrySet()) {
            eventData.put("event_data_" + entry.getKey(), entry.getValue());
        }

        // 推送给所有连接的客户端
        broadcastEvent(eventData);
    }
    // 广播事件给所有已知客户端
    private static void broadcastEvent(Map<String, String> eventData) {
        for (InetSocketAddress clientAddress : clientLastActivity.keySet()) {
            sendUdpResponseImmediately(clientAddress, eventData);
        }
    }

    //================================================================================================================
    //=====================================================获取数据=====================================================
    //=================================================================================================================
    // 获取当前玩家的选中的物品序号
    // 无参数
    // 返回选中物品序号：selected_slot（1-9）
    private static void handleGetCurrentPlayerItemBar(Map<String, String> response) {
        if (!isGameReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        int selectedSlot = player.getInventory().selected + 1; // 0-8转1-9
        response.put("data_selected_slot", String.valueOf(selectedSlot));
    }
    // 获取实体的移动信息（高性能缓存版本）
    // 参数 - entity_id
    // 返回 - 位置：x, y, z | 视角：view_pitch, view_yaw | 返回速度：velocity_x, velocity_y, velocity_z
    private static void handleGetEntityMotion(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int entityId = safelyReadEntityIdFromRequest(request, response, mc);
        
        // 直接获取实体运动信息
        Entity entity = mc.level.getEntity(entityId);
        if (entity == null) {
            response.put("error", "实体未找到");
            return;
        }
        
        var pos = entity.position();
        var motion = entity.getDeltaMovement();
        
        response.put("data_id", String.valueOf(entityId));
        response.put("data_position_x", String.valueOf(pos.x));
        response.put("data_position_y", String.valueOf(pos.y));
        response.put("data_position_z", String.valueOf(pos.z));
        response.put("data_view_pitch", String.valueOf(entity.getXRot()));
        response.put("data_view_yaw", String.valueOf(entity.getYRot()));
        response.put("data_velocity_x", String.valueOf(motion.x));
        response.put("data_velocity_y", String.valueOf(motion.y));
        response.put("data_velocity_z", String.valueOf(motion.z));
    }
    // 获取当前玩家的实体ID
    // 无参数
    // 返回 - 实体ID：player_id
    private static void handleGetCurrentPlayerId(Map<String, String> response) {
        if (!isGameReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;

        response.put("data_id", String.valueOf(player.getId()));
    }
    // 获取指定坐标下的方块信息
    // 参数 - 坐标：x, y, z
    // 返回 - 方块ID：block_id | 方块名称：block_name | 方块类型：block_type
    private static void handleGetBlockAt(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();

        int x, y, z;
        try {
            x = Integer.parseInt(request.get("x"));
            y = Integer.parseInt(request.get("y"));
            z = Integer.parseInt(request.get("z"));
        } catch (NumberFormatException | NullPointerException e) {
            response.put("error", "无效的坐标格式");
            return;
        }

        BlockPos pos = new BlockPos(x, y, z);
        BlockState blockState = mc.level.getBlockState(pos);
        Block block = blockState.getBlock();

        ResourceLocation blockId = ForgeRegistries.BLOCKS.getKey(block);
        String blockIdString = null;
        if (blockId != null) {
            blockIdString = blockId.toString();
        }

        response.put("data_x", String.valueOf(x));
        response.put("data_y", String.valueOf(y));
        response.put("data_z", String.valueOf(z));
        response.put("data_block_id", blockIdString);
        response.put("data_block_name", block.getName().getString());
    }
    // 获取所有指定类型的实体的ID（高性能缓存版本）
    // 参数 - 实体类型：entity_type（-1:所有实体, player:玩家, animal:动物, monster:怪物, living:生物实体）
    // 返回 - 实体ID列表：entity_ids（逗号分隔） | 类型实体数量：count（整数）
    private static void handleGetEntityIdsByType(Map<String, String> request, Map<String, String> response) {
        long startTime = System.currentTimeMillis();
        
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();

        String entityType = request.get("entity_type");
        if (entityType == null) {
            response.put("error", "缺少entity_type参数");
            return;
        }

        int type;
        switch (entityType) {
            case "player": type = 1; break;
            case "animal": type = 2; break;
            case "monster": type = 3; break;
            case "living": type = 4; break;
            default: type = 0; break;
        }

        // 直接获取所有实体ID列表
        List<String> idList = new ArrayList<>();
        for (Entity entity : mc.level.entitiesForRendering()) {
            if (entity == null) continue;
            if (!isEntityTypeMatch(entity, type)) continue;
            
            idList.add(String.valueOf(entity.getId()));
        }

        // 使用逗号分隔的列表
        response.put("data_entity_ids", String.join(", ", idList));
        response.put("data_count", String.valueOf(idList.size()));
    }
    // 获取实体的名称和类型（高性能缓存版本）
    // 参数 - entity_id
    // 返回 - 实体ID：entity_id | 实体名称：entity_name | 实体类型：entity_type
    private static void handleGetEntityNameById(Map<String, String> request, Map<String, String> response) {
        long startTime = System.currentTimeMillis();
        
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int entityId = safelyReadEntityIdFromRequest(request, response, mc);
        
        // 直接使用Minecraft API获取实体信息
        Entity entity = mc.level.getEntity(entityId);
        if (entity == null) {
            response.put("error", "实体未找到");
            return;
        }

        response.put("data_id", String.valueOf(entityId));
        response.put("data_name", entity.getName().getString());
        response.put("data_type", entity.getType().getDescription().getString());
    }
    // 查找所有类型的方块（默认以当前玩家为中心）
    // 参数 - block_type | radius
    // 返回 - 方块位置：x, y, z | 方块ID：block_id | 方块名称：block_name | 方块类型：block_type
    private static void handleFindBlocksByType(Map<String, String> request, Map<String, String> response) {
        if (!isGameReady(response)) return;
        Minecraft mc = Minecraft.getInstance();

        String blockType = request.get("block_type");
        if (blockType == null) {
            response.put("error", "缺少block_type参数");
            return;
        }

        int radius;
        try {
            String radiusStr = request.get("radius");
            radius = (radiusStr != null) ? Integer.parseInt(radiusStr) : 50;
        } catch (NumberFormatException e) {
            response.put("error", "无效的半径格式");
            return;
        }

        int maxResults;
        try {
            String maxResultsStr = request.get("max_results");
            maxResults = (maxResultsStr != null) ? Integer.parseInt(maxResultsStr) : Integer.MAX_VALUE;
        } catch (NumberFormatException e) {
            response.put("error", "无效的max_results格式");
            return;
        }

        LocalPlayer player = mc.player;
        BlockPos playerPos = player.blockPosition();
        List<String> blocksList = new ArrayList<>();

        search:
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos pos = playerPos.offset(dx, dy, dz);
                    BlockState blockState = mc.level.getBlockState(pos);
                    Block block = blockState.getBlock();
                    ResourceLocation blockId = ForgeRegistries.BLOCKS.getKey(block);
                    String blockIdString = null;
                    if (blockId != null) {
                        blockIdString = blockId.toString();
                    }

                    if (blockIdString.equals(blockType) || blockIdString.contains(blockType)) {
                        String blockInfo = pos.getX() + "," + pos.getY() + "," + pos.getZ() + ":" +
                                blockIdString + ":" + block.getName().getString();
                        blocksList.add(blockInfo);
                        if (blocksList.size() >= maxResults) {
                            break search;
                        }
                    }
                }
            }
        }

        // 将每个区块信息用;分隔，因为坐标中有逗号
        response.put("data_blocks", String.join("; ", blocksList));
        response.put("data_count", String.valueOf(blocksList.size()));
    }
    // 获取实体的物品信息
    // 参数 - entity_id | 物品序号列表：index | 物品位置：location（hotbar\inventory\equipment\offhand）
    // 返回 - 物品ID：item_id | 物品名称：item_name | 物品数量：item_count
    private static void handleGetEntityItem(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int entityId;
        List<Integer> indexList = new ArrayList<>();
        try {
            // 按逗号分割为一个index列表
            String[] indexStrs = request.get("index").split(",");
            for (String indexStr : indexStrs) {
                indexList.add(Integer.parseInt(indexStr));
            }
            entityId = safelyReadEntityIdFromRequest(request, response, mc);
        } catch (NumberFormatException e) {
            response.put("error", "无效的数字格式");
            return;
        }

        String location = request.get("location");
        if (location == null) {
            response.put("error", "缺少location参数");
            return;
        }

        Entity entity = mc.level.getEntity(entityId);
        if (!(entity instanceof LivingEntity livingEntity)) {
            response.put("error", "实体并非生物体");
            return;
        }

        for (int index : indexList) {
            ItemStack itemStack = ItemStack.EMPTY;
            switch (location) {
                case "hotbar":
                    if (index >= 0 && index < 9) {
                        if (livingEntity instanceof Player player) {
                            itemStack = player.getInventory().getItem(index);
                        }
                    } else {
                        response.put("error_" + index, "hotbar索引超出范围(0-8)");
                        continue;
                    }
                    break;
                case "inventory":
                    if (index >= 0 && index < 27) {
                        if (livingEntity instanceof Player player) {
                            itemStack = player.getInventory().getItem(index + 9);
                        }
                    } else {
                        response.put("error_" + index, "inventory索引超出范围(0-26)");
                        continue;
                    }
                    break;
                case "equipment": // 盔甲装备
                    if (index >= 0 && index < 6) {
                        itemStack = switch (index) {
                            case 0 -> livingEntity.getItemBySlot(EquipmentSlot.MAINHAND);
                            case 1 -> livingEntity.getItemBySlot(EquipmentSlot.OFFHAND);
                            case 2 -> livingEntity.getItemBySlot(EquipmentSlot.HEAD);
                            case 3 -> livingEntity.getItemBySlot(EquipmentSlot.CHEST);
                            case 4 -> livingEntity.getItemBySlot(EquipmentSlot.LEGS);
                            case 5 -> livingEntity.getItemBySlot(EquipmentSlot.FEET);
                            default -> itemStack;
                        };
                    } else {
                        response.put("error_" + index, "equipment索引超出范围(0-5)");
                        continue;
                    }
                    break;
                case "offhand":
                    if (livingEntity instanceof Player player) {
                        itemStack = player.getOffhandItem();
                    } else {
                        response.put("error_" + index, "该实体不支持获取副手物品");
                        continue;
                    }
                    break;
                default:
                    response.put("error_" + index, "未知的位置类型: " + location);
                    continue;
            }

            response.put("data_entity_id_" + index, String.valueOf(entityId));
            response.put("data_location_" + index, location);
            response.put("data_index_" + index, String.valueOf(index));

            if (itemStack.isEmpty()) {
                response.put("data_item_id_" + index, "minecraft:air");
                response.put("data_item_name_" + index, "Air");
                response.put("data_count_" + index, "0");
                response.put("data_durability_" + index, "0");
                response.put("data_max_durability_" + index, "0");
                response.put("data_enchantments_" + index, "");
            } else {
                response.put("data_item_id_" + index, Objects.requireNonNull(ForgeRegistries.ITEMS.getKey(itemStack.getItem())).toString());
                response.put("data_item_name_" + index, itemStack.getHoverName().getString());
                response.put("data_count_" + index, String.valueOf(itemStack.getCount()));
                response.put("data_durability_" + index, String.valueOf(itemStack.getMaxDamage() - itemStack.getDamageValue()));
                response.put("data_max_durability_" + index, String.valueOf(itemStack.getMaxDamage()));

                // 附魔信息
                List<String> enchantments = new ArrayList<>();
                Map<Enchantment, Integer> enchantmentMap = itemStack.getAllEnchantments();

                for (Map.Entry<Enchantment, Integer> entry : enchantmentMap.entrySet()) {
                    Enchantment enchantment = entry.getKey();
                    int level = entry.getValue();

                    // 获取附魔的注册名
                    ResourceLocation enchantmentId = ForgeRegistries.ENCHANTMENTS.getKey(enchantment);
                    String enchant = enchantmentId + ":" +
                            enchantment.getFullname(level).getString() + ":" +
                            level;
                    enchantments.add(enchant);
                }

                response.put("data_enchantments_" + index, String.join(", ", enchantments));
            }
        }
    }
    // 获取实体的详细信息
    // 参数 - entity_id
    // 返回 - 实体ID：entity_id | 生命值：health | 最大生命值：max_health | 饥饿值：food_level | 饥饿饱和度：saturation | 药水效果：effects
    // | 属性：attributes 最大生命值：max_health | 移动速度：movement_speed | 攻击伤害：attack_damage | 攻击速度：attack_speed | 盔甲：armor | 盔甲值：armor_toughness
    private static void handleGetEntityInfo(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int entityId = safelyReadEntityIdFromRequest(request, response, mc);
        
        // 直接获取实体状态信息
        Entity entity = mc.level.getEntity(entityId);
        if (entity == null) {
            response.put("error", "实体未找到");
            return;
        }

        response.put("data_id", String.valueOf(entityId));
        
        // 检查是否是LivingEntity以获取生命值和属性
        if (entity instanceof LivingEntity livingEntity) {
            response.put("data_health", String.valueOf(livingEntity.getHealth()));
            response.put("data_max_health", String.valueOf(livingEntity.getMaxHealth()));
            
            // 检查是否是玩家以获取食物等级
            if (entity instanceof Player player) {
                response.put("data_food_level", String.valueOf(player.getFoodData().getFoodLevel()));
                response.put("data_saturation", String.valueOf(player.getFoodData().getSaturationLevel()));
                PlayerTeam team = player.level().getScoreboard().getPlayersTeam(player.getScoreboardName());
                if (team != null) {
                    ChatFormatting color = team.getColor();
                    response.put("data_team_color", color.getName());
                } else {
                    response.put("data_team_color", "none");
                }
            } else {
                response.put("data_food_level", "0");
                response.put("data_saturation", "0");
                response.put("data_team_color", "none");  // 非玩家无队伍
            }

            // 药水效果
            List<String> effects = new ArrayList<>();
            for (MobEffectInstance effect : livingEntity.getActiveEffects()) {
                MobEffect mobEffect = effect.getEffect();
                String effectStr = Objects.requireNonNull(ForgeRegistries.MOB_EFFECTS.getKey(mobEffect)) +
                        ":" + mobEffect.getDisplayName().getString() +
                        ":" + effect.getAmplifier() + ":" + effect.getDuration();
                effects.add(effectStr);
            }
            response.put("data_effects", String.join(", ", effects));

            // 属性
            response.put("data_attributes_max_health", String.valueOf(Objects.requireNonNull(livingEntity.getAttribute(Attributes.MAX_HEALTH)).getValue()));
            response.put("data_attributes_movement_speed", String.valueOf(Objects.requireNonNull(livingEntity.getAttribute(Attributes.MOVEMENT_SPEED)).getValue()));
            response.put("data_attributes_attack_damage", String.valueOf(Objects.requireNonNull(livingEntity.getAttribute(Attributes.ATTACK_DAMAGE)).getValue()));
            response.put("data_attributes_attack_speed", String.valueOf(Objects.requireNonNull(livingEntity.getAttribute(Attributes.ATTACK_SPEED)).getValue()));
            response.put("data_attributes_armor", String.valueOf(Objects.requireNonNull(livingEntity.getAttribute(Attributes.ARMOR)).getValue()));
            response.put("data_attributes_armor_toughness", String.valueOf(Objects.requireNonNull(livingEntity.getAttribute(Attributes.ARMOR_TOUGHNESS)).getValue()));
        } else {
            // 非LivingEntity实体，返回空值
            response.put("data_effects", "");
            response.put("data_attributes_max_health", "-1");
            response.put("data_attributes_movement_speed", "-1");
            response.put("data_attributes_attack_damage", "-1");
            response.put("data_attributes_attack_speed", "-1");
            response.put("data_attributes_armor", "-1");
            response.put("data_attributes_armor_toughness", "-1");
            response.put("data_team_color", "none");
        }
    }
    // 获取实体的视线方块信息
    // 参数 - entity_id
    // 返回 - 方块位置：x, y, z | 方块ID：block_id | 方块名称：block_name | 方块类型：block_type | 距离：distance
    private static void handleGetEntityLookAtBlock(Map<String, String> request, Map<String, String> response) {
        if (!isGameReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int entityId = safelyReadEntityIdFromRequest(request, response, mc);
        Entity entity = mc.level.getEntity(entityId);
        if (entity == null) {
            response.put("error", "实体未找到");
            return;
        }
        LocalPlayer player;
        if (entity instanceof LocalPlayer localPlayer) {
            player = localPlayer;
        }
        else {
            response.put("error", "目标实体不是玩家");
            return;
        }
        double maxDistance = 5.0;
        try{
            maxDistance = Double.parseDouble(request.get("max_distance"));
        } catch(Exception e) {
            response.put("error", "max_distance错误");
            return;
        }

        // 获取玩家视线
        HitResult hitResult = mc.hitResult;
        if (hitResult == null || hitResult.getType() != HitResult.Type.BLOCK) {
            response.put("error", "未选中任何方块");
            return;
        }

        BlockHitResult blockHitResult = (BlockHitResult) hitResult;
        BlockPos pos = blockHitResult.getBlockPos();

        // 检查距离是否在放置距离内
        double distance = Math.sqrt(player.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
        if (distance > maxDistance) {
            response.put("error", "未选中任何方块");
            return;
        }

        BlockState blockState = mc.level.getBlockState(pos);
        Block block = blockState.getBlock();

        ResourceLocation blockId = ForgeRegistries.BLOCKS.getKey(block);
        String blockIdString = null;
        if (blockId != null) {
            blockIdString = blockId.toString();
        }

        response.put("data_x", String.valueOf(pos.getX()));
        response.put("data_y", String.valueOf(pos.getY()));
        response.put("data_z", String.valueOf(pos.getZ()));
        response.put("data_block_id", blockIdString);
        response.put("data_block_name", block.getName().getString());
        response.put("data_distance", String.valueOf(distance));
    }
    // 获取实体的状态（高性能缓存版本）
    // 参数 - entity_id
    // 返回 - 实体ID：entity_id | 是否受伤：is_hurt | 是否挥动：is_swinging | 是否使用物品：is_using_item
    // | 是否蹲下：is_sneaking | 是否燃烧：is_burning | 是否在水中：is_in_water
    // | 是否无重力：is_no_gravity | 是否是观者pectator：is_spectator
    // | 额外TNT倒计时： more_tnt_countdown
    private static void handleGetEntityStatus(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int entityId = safelyReadEntityIdFromRequest(request, response, mc);

        // 直接获取实体状态信息
        Entity entity = mc.level.getEntity(entityId);
        if (entity == null) {
            response.put("error", "实体未找到");
            return;
        }

        response.put("data_id", String.valueOf(entityId));
        if (entity instanceof LivingEntity livingEntity) {
            response.put("data_is_hurt", String.valueOf(livingEntity.hurtTime > 0));
            response.put("data_is_swinging", String.valueOf(livingEntity.swinging));
            response.put("data_is_using_item", String.valueOf(livingEntity.isUsingItem()));
        } else {
            response.put("data_is_hurt", "false");
            response.put("data_is_swinging", "false");
            response.put("data_is_using_item", "false");
        }
        response.put("data_is_sneaking", String.valueOf(entity.isCrouching()));
        response.put("data_is_burning", String.valueOf(entity.isOnFire()));
        response.put("data_is_in_water", String.valueOf(entity.isInWater()));
        response.put("data_is_no_gravity", String.valueOf(entity.isNoGravity()));
        response.put("data_is_spectator", String.valueOf(entity instanceof net.minecraft.world.entity.player.Player && ((net.minecraft.world.entity.player.Player)entity).isSpectator()));
        response.put("data_more_tnt_countdown", "0"); // TNT倒计时需要特殊处理
    }
    // 获取世界的状态（高性能缓存版本）
    // 返回 - 世界名称：world_name | 时间：time | 是否下雨：is_raining | 是否雷暴：is_thundering
    // | 雨水等级：rain_level | 雷暴等级：thunder_level | 维度：dimension
    private static void handleGetWorldStatus(Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();

        // 直接获取世界状态
        Level level = mc.level;
        
        response.put("world_name", level.dimension().location().toString());
        response.put("data_time", String.valueOf(level.getDayTime()));
        response.put("data_is_raining", String.valueOf(level.isRaining()));
        response.put("data_is_thundering", String.valueOf(level.isThundering()));
        response.put("data_rain_level", String.valueOf(level.getRainLevel(1.0f)));
        response.put("data_thunder_level", String.valueOf(level.getThunderLevel(1.0f)));
        response.put("data_dimension", level.dimension().location().toString());
    }
    // 获取世界的位置信息
    // 参数 - x, y, z
    // 返回 - 亮度：light_level
    private static void handleGetLightLevel(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int x = Integer.parseInt(request.get("x"));
        int y = Integer.parseInt(request.get("y"));
        int z = Integer.parseInt(request.get("z"));
        response.put("data_light_level", String.valueOf(mc.level.getBrightness(LightLayer.BLOCK, new BlockPos(x, y, z))));
    }  
    // 检查实体是否被攻击
    private static void handleCheckAttack(Map<String, String> request, Map<String, String> response) {
        // 攻击事件现在只能通过监听器获取，不再提供直接查询功能
        response.put("error", "攻击事件只能通过监听器获取，请使用监听器功能");
    }
    // 获取实体的NBT数据
    // 参数 - entity_id
    // 返回 - 实体ID：entity_id | NBT数据：nbt
    private static void handleGetEntityNBT(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int entityId = safelyReadEntityIdFromRequest(request, response, mc);
        Entity entity = mc.level.getEntity(entityId);
        if (entity == null) {
            response.put("error", "实体未找到");
            return;
        }

        // 获取NBT数据
        CompoundTag nbt = new CompoundTag();
        entity.saveWithoutId(nbt);

        final int MAX_NBT_LENGTH = 60000;
        String nbtString = nbt.toString();
        if (nbtString.length() > MAX_NBT_LENGTH) {
            nbtString = nbtString.substring(0, MAX_NBT_LENGTH);
            response.put("data_nbt_truncated", "true");
        }

        response.put("data_entity_id", String.valueOf(entityId));
        response.put("data_nbt", nbtString);
    }
    // 获取实体到地面的距离
    // 参数 - entity_id
    // 返回 - 距离：distance
    private static void handleGetEntityDistanceToGround(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int entityId = safelyReadEntityIdFromRequest(request, response, mc);
        Entity entity = mc.level.getEntity(entityId);
        if (entity == null) {
            response.put("error", "实体未找到");
            return;
        }

        double distance = getEntityDistanceToGround(entity, mc);
        if (distance < 0) {
            response.put("error", "获取失败");
            return;
        }
        response.put("data_distance", String.valueOf(distance));
    }
    // 获取游戏目录和配置目录
    // 返回 - 游戏目录：game_dir | 配置目录：config_dir
    private static void handleGetConfigPath(Map<String, String> response) {
        Minecraft mc = Minecraft.getInstance();
        
        File gameDir = mc.gameDirectory;
        File configDir = new File(gameDir, "options.txt");

        response.put("data_game_dir", gameDir.getAbsolutePath());
        response.put("data_config_dir", configDir.getAbsolutePath());
    }
    // 获取玩家的当前方块信息
    // 参数 - x, y, z
    // 返回 - 方块位置：x, y, z | 方块ID：block_id | 方块名称：block_name | 方块类型：block_type
    private static void handleGetBiomeAt(Map<String, String> request, Map<String, String> response) {
        if (!isGameReady(response)) return;
        Minecraft mc = Minecraft.getInstance();

        int x, y, z;
        try {
            if (request.containsKey("x") && request.containsKey("y") && request.containsKey("z")) {
                x = Integer.parseInt(request.get("x"));
                y = Integer.parseInt(request.get("y"));
                z = Integer.parseInt(request.get("z"));
            } else {
                x = (int) mc.player.getX();
                y = (int) mc.player.getY();
                z = (int) mc.player.getZ();
            }
        } catch (NumberFormatException e) {
            response.put("error", "无效的坐标格式");
            return;
        }

        BlockPos pos = new BlockPos(x, y, z);
        Holder<Biome> biome = mc.level.getBiome(pos);
        String biomeId = biome.unwrapKey().map(key -> key.location().toString()).orElse("unknown");

        response.put("data_x", String.valueOf(x));
        response.put("data_y", String.valueOf(y));
        response.put("data_z", String.valueOf(z));
        response.put("data_biome_id", biomeId);
        response.put("data_biome_name", biome.value().toString()); //或者biomeId.toString(),我不确定
    }
    // 获取对应位置的流体信息
    // 参数 - x, y, z
    // 返回 - 流体ID：fluid_id | 流体等级：fluid_level
    private static void handleGetFluidStatus(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();
        int x = Integer.parseInt(request.get("x"));
        int y = Integer.parseInt(request.get("y"));
        int z = Integer.parseInt(request.get("z"));
        BlockPos pos = new BlockPos(x, y, z);
        FluidState fluidState = mc.level.getFluidState(pos);
        Fluid fluid = fluidState.getType();

        response.put("data_fluid_id", fluid.builtInRegistryHolder().key().location().toString());
        response.put("data_fluid_level", String.valueOf(fluidState.getAmount()));
    }
    // 查找以指定实体为中心的实体（普通实现版本）
    // 参数 - 中心的实体：entity_id | 实体类型：s_entity_type（-1:所有实体, player:玩家, animal:动物, monster:怪物, living:生物实体）
    // | 查找半径：s_radius | 筛选器：s_filter（all：全部实体，mind：最近的玩家（不包括自己），maxd：最远的玩家）
    // 返回 - 实体列表：entity_ids | 实体名字列表：entity_names | 距离列表：entity_distances
    private static void handleSearchEntity(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();

        int entityId = safelyReadEntityIdFromRequest(request, response, mc);
        if (entityId == -1) return;

        Entity sourceEntity = mc.level.getEntity(entityId);
        if (sourceEntity == null) {
            response.put("error", "源实体未找到");
            return;
        }

        // 源实体位置，避免重复调用 position()
        Vec3 sourcePos = sourceEntity.position();
        double sourceX = sourcePos.x;
        double sourceY = sourcePos.y;
        double sourceZ = sourcePos.z;

        String filterStr = request.getOrDefault("s_filter", "all");

        int radius = 50;
        try {
            String radiusStr = request.get("s_radius");
            if (radiusStr != null) radius = Integer.parseInt(radiusStr);
        } catch (NumberFormatException e) {
            response.put("error", "无效的半径格式");
            return;
        }

        int maxResults;
        try {
            String maxResultsStr = request.get("s_max_results");
            maxResults = (maxResultsStr != null) ? Integer.parseInt(maxResultsStr) : Integer.MAX_VALUE;
        } catch (NumberFormatException e) {
            response.put("error", "无效的s_max_results格式");
            return;
        }

        String entityType = request.getOrDefault("s_entity_type", "-1");

        boolean wallFilter = Boolean.parseBoolean(request.getOrDefault("s_wall_filter", "false"));
        boolean teamFilter = Boolean.parseBoolean(request.getOrDefault("s_team_filter", "false"));

        // 根据 filter 类型决定是否需要收集所有实体
        boolean collectAll = !filterStr.equals("mind") && !filterStr.equals("maxd");

        List<Entity> foundEntities = collectAll ? new ArrayList<>() : null;
        List<Double> distances = collectAll ? new ArrayList<>() : null;

        // 将类型字符串转换为枚举或常量会更好
        int type;
        switch (entityType) {
            case "player": type = 1; break;
            case "animal": type = 2; break;
            case "monster": type = 3; break;
            case "living": type = 4; break;
            default: type = 0; break;
        }

        Iterable<Entity> rawEntities = mc.level.entitiesForRendering();
        double minDistance = Double.MAX_VALUE;
        double maxDistance = Double.MIN_VALUE;
        Entity nearestEntity = null;
        Entity farthestEntity = null;
        double nearestDist = 0;
        double farthestDist = 0;

        // 预计算半径平方，避免开方运算
        double radiusSq = radius * radius;

        search:
        for (Entity entity : rawEntities) {
            if (entity == null || entity.getId() == entityId) continue;

            // 类型过滤
            if (!isEntityTypeMatch(entity, type)) continue;

            // 计算距离平方（避免开方）
            Vec3 entityPos = entity.position();
            double dx = entityPos.x - sourceX;
            double dy = entityPos.y - sourceY;
            double dz = entityPos.z - sourceZ;
            double distanceSq = dx * dx + dy * dy + dz * dz;

            // 距离过滤（使用平方比较）
            if (distanceSq <= radiusSq) {
                if (wallFilter && !hasLineOfSight(sourceEntity, entity)) {
                    continue; // 被墙阻挡，跳过
                }
                if (teamFilter) {
                    // 仅当源实体和目标实体均为玩家时检查队伍
                    if (sourceEntity instanceof Player sp && entity instanceof Player tp) {
                        PlayerTeam sourceTeam = sp.level().getScoreboard().getPlayersTeam(sp.getScoreboardName());
                        PlayerTeam targetTeam = tp.level().getScoreboard().getPlayersTeam(tp.getScoreboardName());
                        if (sourceTeam != null && sourceTeam.equals(targetTeam)) {
                            continue; // 同一队伍，跳过
                        }
                    }
                }
                double distance = Math.sqrt(distanceSq); // 只在需要时开方

                switch (filterStr) {
                    case "mind":
                        if (distance < minDistance) {
                            minDistance = distance;
                            nearestEntity = entity;
                            nearestDist = distance;
                        }
                        break;
                    case "maxd":
                        if (distance > maxDistance) {
                            maxDistance = distance;
                            farthestEntity = entity;
                            farthestDist = distance;
                        }
                        break;
                    default:
                        if (collectAll) {
                            foundEntities.add(entity);
                            distances.add(distance);
                            if (foundEntities.size() >= maxResults) {
                                break search;
                            }
                        }
                        break;
                }
            }
        }

        // 处理返回结果
        if (filterStr.equals("mind") && nearestEntity != null) {
            response.put("data_entity_id0", String.valueOf(nearestEntity.getId()));
            response.put("data_entity_name0", nearestEntity.getName().getString());
            response.put("data_entity_distance0", String.format("%.2f", nearestDist));
            response.put("data_count", "1");
        } else if (filterStr.equals("maxd") && farthestEntity != null) {
            response.put("data_entity_id0", String.valueOf(farthestEntity.getId()));
            response.put("data_entity_name0", farthestEntity.getName().getString());
            response.put("data_entity_distance0", String.format("%.2f", farthestDist));
            response.put("data_count", "1");
        } else if (collectAll) {
            int count = foundEntities.size();
            for (int i = 0; i < count; i++) {
                Entity entity = foundEntities.get(i);
                response.put("data_entity_id" + i, String.valueOf(entity.getId()));
                response.put("data_entity_name" + i, entity.getName().getString());
                response.put("data_entity_distance" + i, String.format("%.2f", distances.get(i)));
            }
            response.put("data_count", String.valueOf(count));
        } else {
            response.put("data_count", "0");
        }
    }

    // 辅助方法：类型匹配检查
    private static boolean isEntityTypeMatch(Entity entity, int type) {
        switch (type) {
            case 1: return entity instanceof Player;
            case 2: return entity instanceof Animal; // 或使用更广泛的判断
            case 3: return entity instanceof Monster;
            case 4: return entity instanceof LivingEntity;
            default: return true; // type 0 或 -1 表示所有实体
        }
    }
    // 判断两个实体之间是否被墙挡住
    // 请求参数：
    //   - entity_id_a: 实体A的ID
    //   - entity_id_b: 实体B的ID
    // 响应：
    //   - blocked: "true" 如果有墙阻挡，否则 "false"
    //   - 如果出错，返回 error 信息
    private static void handleCheckLineOfSight(Map<String, String> request, Map<String, String> response) {
        if (!isWorldReady(response)) return;
        Minecraft mc = Minecraft.getInstance();

        // 读取两个实体ID
        int entityIdA;
        int entityIdB;
        try {
            entityIdA = Integer.parseInt(request.get("entity_id_a"));
            entityIdB = Integer.parseInt(request.get("entity_id_b"));
        } catch (NumberFormatException | NullPointerException e) {
            response.put("error", "无效的实体ID格式");
            return;
        }

        // 获取实体A
        Entity entityA = mc.level.getEntity(entityIdA);
        if (entityA == null) {
            response.put("error", "实体A未找到 (ID: " + entityIdA + ")");
            return;
        }

        // 获取实体B
        Entity entityB = mc.level.getEntity(entityIdB);
        if (entityB == null) {
            response.put("error", "实体B未找到 (ID: " + entityIdB + ")");
            return;
        }

        // 进行视线检测
        boolean blocked = !hasLineOfSight(entityA, entityB);
        response.put("blocked", String.valueOf(blocked));
    }
    private static void handleFindBlocksByTypeInRadius(Map<String, String> request, Map<String, String> response) {
        if (!isGameReady(response)) return;
        Minecraft mc = Minecraft.getInstance();

        String blockType = request.get("block_type");
        if (blockType == null) {
            response.put("error", "缺少block_type参数");
            return;
        }

        int minR, maxR;
        try {
            String minRStr = request.get("minr");
            String maxRStr = request.get("maxr");
            if (minRStr == null || maxRStr == null) {
                response.put("error", "缺少minr或maxr参数");
                return;
            }
            minR = Integer.parseInt(minRStr);
            maxR = Integer.parseInt(maxRStr);
        } catch (NumberFormatException e) {
            response.put("error", "无效的半径格式，必须为整数");
            return;
        }

        if (minR < 0 || maxR < 0 || minR > maxR) {
            response.put("error", "半径范围无效：minr必须≤maxr且均为非负数");
            return;
        }

        int maxResults;
        try {
            String maxResultsStr = request.get("max_results");
            maxResults = (maxResultsStr != null) ? Integer.parseInt(maxResultsStr) : 10000;
        } catch (NumberFormatException e) {
            response.put("error", "无效的max_results格式");
            return;
        }

        LocalPlayer player = mc.player;
        Level level = mc.level;
        Vec3 eyePos = player.getEyePosition(1.0F); // 玩家眼睛位置，用于可见性判断
        BlockPos centerPos = player.blockPosition(); // 搜索中心（玩家所在方块）

        // 临时存储 (距离, 信息字符串) 的列表
        List<Object[]> results = new ArrayList<>();

        // 遍历立方体区域 [-maxR, maxR] 在每个轴上
        search:
        for (int dx = -maxR; dx <= maxR; dx++) {
            for (int dy = -maxR; dy <= maxR; dy++) {
                for (int dz = -maxR; dz <= maxR; dz++) {
                    BlockPos pos = centerPos.offset(dx, dy, dz);
                    BlockState blockState = level.getBlockState(pos);
                    if (blockState.isAir()) continue; // 忽略空气

                    // 计算欧几里得距离（玩家位置到方块中心）
                    double dist = Math.sqrt(eyePos.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5));
                    if (dist < minR || dist > maxR) continue; // 过滤半径范围

                    // 方块类型匹配
                    Block block = blockState.getBlock();
                    ResourceLocation blockId = ForgeRegistries.BLOCKS.getKey(block);
                    String blockIdString = (blockId != null) ? blockId.toString() : "unknown";

                    boolean typeMatches;
                    if ("*".equals(blockType)) {
                        typeMatches = true; // 通配符匹配所有类型
                    } else {
                        // 精确匹配（用户应提供完整注册名，如 "minecraft:stone"）
                        typeMatches = blockIdString.equals(blockType);
                    }
                    if (!typeMatches) continue;

                    // 判断可见性
                    boolean visible = isBlockVisible(level, player, pos, eyePos);

                    // 格式化信息：x,y,z:距离:是否可见
                    String info = String.format("%d,%d,%d:%.2f:%s",
                            pos.getX(), pos.getY(), pos.getZ(), dist, visible ? "true" : "false");
                    results.add(new Object[]{dist, info});

                    if (results.size() >= maxResults) {
                        break search;
                    }
                }
            }
        }

        // 按距离升序排序
        results.sort(Comparator.comparingDouble(o -> (Double) o[0]));

        // 构建返回数据
        List<String> infoList = results.stream().map(o -> (String) o[1]).collect(Collectors.toList());
        response.put("data_blocks", String.join("; ", infoList));
        response.put("data_count", String.valueOf(infoList.size()));
    }
    //================================================================================================================
    //=====================================================轻微修改数据=====================================================
    //=================================================================================================================
    // 显示标题
    // 参数 - 标题类型：title_type（title：主标题, subtitle：副标题, actionbar：物品栏标题, clear：清除标题）
    // | 标题文本：text | 淡入时间：fade_in（10秒） | 停留时间：stay（70秒） | 淡出时间：fade_out（20秒）
    // 返回 - 消息：message
    private static void handleShowTitle(Map<String, String> request, Map<String, String> response) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            response.put("error", "玩家未找到");
            return;
        }

        String titleType = request.get("title_type");
        String text = request.get("text");
        int fadeIn = Integer.parseInt(request.getOrDefault("fade_in", "10"));
        int stay = Integer.parseInt(request.getOrDefault("stay", "70"));
        int fadeOut = Integer.parseInt(request.getOrDefault("fade_out", "20"));

        if (text == null || text.trim().isEmpty()) {
            response.put("error", "标题文本不能为空");
            return;
        }

        try {
            Component titleComponent =
                    Component.literal(text);

            switch (titleType) {
                case "title":
                    mc.gui.setTitle(titleComponent);
                    mc.gui.setTimes(fadeIn, stay, fadeOut);
                    break;

                case "subtitle":
                    mc.gui.setSubtitle(titleComponent);
                    mc.gui.setTimes(fadeIn, stay, fadeOut);
                    break;

                case "actionbar":
                    // 物品栏上方标题
                    mc.gui.setOverlayMessage(titleComponent, false);
                    break;

                case "clear":
                    mc.gui.clear();
                    break;

                default:
                    response.put("error", "未知的标题类型: " + titleType);
                    return;
            }
            response.put("data_success", "0");
        } catch (Exception e) {
            response.put("error", "显示标题失败: " + e.getMessage());
        }
    }
    //================================================================================================================
    //=====================================================监听器处理=====================================================
    //=================================================================================================================
    private static void handleAddListener(Map<String, String> request, Map<String, String> response) {
        String type = request.get("listener_type");
        if (type == null) {
            response.put("error", "缺少listener_type参数");
            return;
        }

        // 解析条件
        Map<String, String> conditions = new HashMap<>();
        for (Map.Entry<String, String> entry : request.entrySet()) {
            if (entry.getKey().startsWith("condition_")) {
                String conditionKey = entry.getKey().substring(10);
                conditions.put(conditionKey, entry.getValue());
            }
        }

        // 解析最小间隔（默认1000ms）
        int minInterval = 1000;
        try {
            minInterval = Integer.parseInt(request.getOrDefault("min_interval", "1000"));
        } catch (NumberFormatException e) {
            // 使用默认值
        }

        // 检查是否指定了监听器ID（用于覆盖已存在的监听器）
        Long specifiedListenerId = null;
        String listenerIdStr = request.get("listener_id");
        if (listenerIdStr != null && !listenerIdStr.isEmpty()) {
            try {
                specifiedListenerId = Long.parseLong(listenerIdStr);
            } catch (NumberFormatException e) {
                response.put("error", "无效的监听器ID格式");
                return;
            }
        }

        long listenerId;
        if (specifiedListenerId != null) {
            // 使用指定的监听器ID（覆盖模式）
            listenerId = specifiedListenerId;
            // 如果监听器已存在，先移除旧的
            listeners.remove(listenerId);
        } else {
            // 创建新的监听器ID
            listenerId = nextListenerId.getAndIncrement();
        }

        ListenerConfig listener = new ListenerConfig(listenerId, type, conditions, minInterval);
        listeners.put(listenerId, listener);

        response.put("data_listener_id", String.valueOf(listenerId));
        response.put("data_message", "监听器创建成功");
        if (specifiedListenerId != null) {
            response.put("data_mode", "覆盖");
        } else {
            response.put("data_mode", "新建");
        }
    }
    private static void handleRemoveListener(Map<String, String> request, Map<String, String> response) {
        long listenerId;
        try {
            listenerId = Long.parseLong(request.get("listener_id"));
        } catch (NumberFormatException e) {
            response.put("error", "无效的监听器ID");
            return;
        }

        if (listeners.remove(listenerId) != null) {
            response.put("data_message", "监听器已删除");
        } else {
            response.put("error", "监听器未找到");
        }
    }
    //================================================================================================================
    //=====================================================辅助方法=====================================================
    //=================================================================================================================
    private static int safelyReadEntityIdFromRequest(Map<String, String> request, Map<String, String> response, Minecraft mc) {
        if (request == null) {
            response.put("error", "请求参数为空");
            return -1;
        }
        if (mc == null || mc.level == null) {
            response.put("error", WORLD_NOT_READY);
            return -1;
        }
        int entityId;
        try {
            entityId = Integer.parseInt(request.get("entity_id"));
        } catch (NumberFormatException e) {
            response.put("error", "无效的实体ID");
            return -1;
        }
        return entityId;
    }
    private static double getEntityDistanceToGround(Entity entity, Minecraft mc) {
        if (mc.level == null)
            return -1;

        // 简单的方法：从实体位置向下检查方块
        BlockPos pos = entity.blockPosition();
        double entityY = entity.getY();

        // 从实体脚部开始检查
        for (int y = (int)Math.floor(entityY); y >= mc.level.getMinBuildHeight(); y--) {
            BlockPos checkPos = new BlockPos(pos.getX(), y, pos.getZ());
            BlockState state = mc.level.getBlockState(checkPos);

            // 检查是否为非空气方块
            if (!state.isAir() && state.getFluidState().isEmpty()) {
                return entityY - (y + 1); // y+1 因为方块是从底部算起的
            }
        }

        // 如果没找到方块，返回到世界底部
        return entityY - mc.level.getMinBuildHeight();
    }
    @SuppressWarnings({"all", "unused"})// 无用代码，增加破解复杂性
    private static double pseudoActivation(double x, String functionType) {
        switch(functionType) {
            case "SIGMOID_PLUS":
                return 1 / (1 + Math.exp(-x)) + 0.1 * Math.sin(x * Math.PI);
            case "TANH_COMPLEX":
                return Math.tanh(x) * (1 + 0.05 * Math.cos(x * 10));
            case "GAUSSIAN_NOISE":
                return Math.exp(-x * x / 2) * (1 + 0.01 * Math.random());
            case "WAVELET_PSEUDO":
                return Math.sin(x) * Math.exp(-x * x) * (1 + Math.log(Math.abs(x) + 1));
            default:
                return x * (1 + 0.001 * Math.sin(x * 100));
        }
    }
    @SuppressWarnings({"all", "unused"})// 无用代码，增加破解复杂性
    private static double computePseudoLoss(double[] predictions, double[] targets) {
        double totalLoss = 0;
        for (int i = 0; i < predictions.length; i++) {
            double error = predictions[i] - targets[i];
            // 复杂的损失计算，但无实际优化作用
            double pseudoLoss = error * error
                    + 0.01 * Math.sin(error * 10)
                    + 0.001 * Math.exp(-Math.abs(error));
            totalLoss += pseudoLoss * (1 + 0.0001 * i);
        }
        return totalLoss / predictions.length * Math.log(predictions.length + 1);
    }
    private static boolean hasLineOfSight(Entity source, Entity target) {
        Level level = source.level();
        // 使用眼睛位置进行射线检测
        Vec3 start = source.getEyePosition(1.0F);
        Vec3 end = target.getEyePosition(1.0F);
        ClipContext context = new ClipContext(start, end, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, source);
        BlockHitResult result = level.clip(context);
        return result.getType() == HitResult.Type.MISS;
    }
    /**
     * 判断从玩家眼睛位置到目标方块中心是否可见（不被其他方块遮挡）
     */
    private static boolean isBlockVisible(Level level, Player player, BlockPos targetPos, Vec3 eyePos) {
        // 目标方块中心点
        Vec3 targetCenter = new Vec3(targetPos.getX() + 0.5, targetPos.getY() + 0.5, targetPos.getZ() + 0.5);
        // 创建射线上下文：从眼睛到目标中心，检测碰撞箱，忽略流体，指定玩家实体（用于忽略自身）
        ClipContext context = new ClipContext(eyePos, targetCenter, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player);
        BlockHitResult hitResult = level.clip(context);

        // 如果击中位置是目标方块，则认为可见；否则不可见（被其他方块挡住或未击中）
        return hitResult.getType() == HitResult.Type.BLOCK && hitResult.getBlockPos().equals(targetPos);
    }
    public static double computePseudoDeterminant(double[][] matrix) {
        return matrix[0][0] * matrix[1][1] - matrix[0][1] * matrix[1][0];
    }
}