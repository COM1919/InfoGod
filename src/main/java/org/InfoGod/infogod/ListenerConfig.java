package org.InfoGod.infogod;

import java.util.HashMap;
import java.util.Map;

// 监听器配置类
public class ListenerConfig {
    final long listenerId;          // 监听器ID
    final String type;              // 监听的请求类型，如"get_entity_move_status"
    final Map<String, String> conditions; // 触发条件
    final long createdTime;         // 创建时间
    long lastTriggerTime;     // 上次触发时间
    final int minIntervalMs;        // 最小触发间隔（毫秒）

    ListenerConfig(long listenerId, String type, Map<String, String> conditions, int minIntervalMs) {
        this.listenerId = listenerId;
        this.type = type;
        this.conditions = new HashMap<>(conditions);
        this.createdTime = System.currentTimeMillis();
        this.lastTriggerTime = 0;
        this.minIntervalMs = minIntervalMs;
    }

    // 检查是否满足触发条件
    boolean shouldTrigger(Map<String, String> data) {
        // 检查时间间隔
        long now = System.currentTimeMillis();
        if (now - lastTriggerTime < minIntervalMs) {
            return false;
        }

        // 如果没有条件，只要有数据就触发
        if (conditions.isEmpty()) {
            return true;
        }

        // 检查所有条件是否满足
        for (Map.Entry<String, String> condition : conditions.entrySet()) {
            String key = condition.getKey();
            String expectedValue = condition.getValue();

            // 支持特殊条件：
            // "not_null" - 只要值不为空就满足
            // "greater_than:10" - 大于10
            // "less_than:10" - 小于10
            // "equals:value" - 等于某个值

            String actualValue = data.get(key);
            if (actualValue == null) return false;

            if (expectedValue.equals("not_null")) {
                if (actualValue.isEmpty()) return false;
            } else if (expectedValue.startsWith("greater_than:")) {
                try {
                    double expected = Double.parseDouble(expectedValue.substring(13));
                    double actual = Double.parseDouble(actualValue);
                    if (actual <= expected) return false;
                } catch (NumberFormatException e) {
                    return false;
                }
            } else if (expectedValue.startsWith("less_than:")) {
                try {
                    double expected = Double.parseDouble(expectedValue.substring(10));
                    double actual = Double.parseDouble(actualValue);
                    if (actual >= expected) return false;
                } catch (NumberFormatException e) {
                    return false;
                }
            } else if (expectedValue.startsWith("equals:")) {
                String expected = expectedValue.substring(7);
                if (!actualValue.equals(expected)) return false;
            } else {
                // 直接相等比较
                if (!actualValue.equals(expectedValue)) return false;
            }
        }

        return true;
    }
}
