package com.dddex.xiaoxiang.client;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.network.RespawnRosterRequestPacket;
import com.dddex.xiaoxiang.network.XddNetwork;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/**
 * 客户端缓存：本宗门阵亡重生中的 NPC 成员及剩余时间。
 */
public final class XddRespawnClient {
    /** 单个重生成员信息。expireClientTick 为客户端本地到期 tick。 */
    public record Entry(String name, String realmId, String subStageId, String hallId, long expireClientTick) {
    }

    private static final Map<UUID, Entry> ENTRIES = new HashMap<>();
    private static long lastRequestMillis;

    private XddRespawnClient() {
    }

    /** 界面每帧调用，1 秒最多请求一次。 */
    public static void requestIfStale() {
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastRequestMillis < 1000L) {
            return;
        }
        lastRequestMillis = now;
        XddNetwork.CHANNEL.sendToServer(new RespawnRosterRequestPacket());
    }

    public static void receive(CompoundTag root) {
        Minecraft minecraft = Minecraft.getInstance();
        long now = minecraft.level == null ? 0L : minecraft.level.getGameTime();
        Map<UUID, Entry> next = new HashMap<>();
        ListTag members = root.getList("Members", Tag.TAG_COMPOUND);
        for (Tag element : members) {
            CompoundTag row = (CompoundTag) element;
            if (!row.hasUUID("Uuid")) {
                continue;
            }
            UUID id = row.getUUID("Uuid");
            long remain = Math.max(0L, row.getLong("RemainTicks"));
            next.put(id, new Entry(
                    row.getString("Name"),
                    row.getString("RealmId"),
                    row.getString("SubStageId"),
                    row.getString("HallId"),
                    now + remain));
        }
        ENTRIES.clear();
        ENTRIES.putAll(next);
    }

    /** 剩余 tick 数；不在重生状态返回 0。 */
    public static long remainingTicks(UUID id) {
        Entry entry = ENTRIES.get(id);
        if (entry == null) {
            return 0L;
        }
        Minecraft minecraft = Minecraft.getInstance();
        long now = minecraft.level == null ? 0L : minecraft.level.getGameTime();
        long remain = entry.expireClientTick() - now;
        return Math.max(0L, remain);
    }

    public static boolean isRespawning(UUID id) {
        return id != null && remainingTicks(id) > 0L;
    }

    /** 解析成员 uuid 字符串；失败返回 null。 */
    public static UUID parse(String memberId) {
        if (memberId == null || memberId.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(memberId);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public static Entry entry(UUID id) {
        return id == null ? null : ENTRIES.get(id);
    }
}
