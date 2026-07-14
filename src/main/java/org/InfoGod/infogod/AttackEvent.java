package org.InfoGod.infogod;

// 攻击事件记录类
public class AttackEvent {
    final int attackerId;
    final int targetId;
    final String attackType;
    final long timestamp;
    final boolean targetDead;

    AttackEvent(int attackerId, int targetId, String attackType, long timestamp, boolean targetDead) {
        this.attackerId = attackerId;
        this.targetId = targetId;
        this.attackType = attackType;
        this.timestamp = timestamp;
        this.targetDead = targetDead;
    }
}