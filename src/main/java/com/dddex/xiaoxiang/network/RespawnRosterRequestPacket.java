package com.dddex.xiaoxiang.network;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.sect.XddRespawnData;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端请求：同步本宗门当前处于阵亡重生状态的 NPC 成员。
 */
public record RespawnRosterRequestPacket() {
    public void encode(FriendlyByteBuf buf) {
    }

    public static RespawnRosterRequestPacket decode(FriendlyByteBuf buf) {
        return new RespawnRosterRequestPacket();
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> this.handleServer(context.getSender()));
        context.setPacketHandled(true);
    }

    private void handleServer(ServerPlayer player) {
        // 轮询包禁用时静默丢弃，避免每秒向玩家重复发送提示
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        CompoundTag root = new CompoundTag();
        ListTag members = new ListTag();
        if (player != null) {
            SectSavedData data = SectSavedData.get(player.serverLevel());
            String sectId = data.sectIdOf(player);
            if (sectId != null) {
                long now = player.serverLevel().getGameTime();
                List<XddRespawnData.Entry> entries = XddRespawnData.get(player.server).forSect(sectId);
                for (XddRespawnData.Entry entry : entries) {
                    CompoundTag row = new CompoundTag();
                    row.putUUID("Uuid", entry.id());
                    row.putString("Name", entry.name());
                    row.putLong("RemainTicks", Math.max(0L, entry.dueGameTime() - now));
                    row.putString("RealmId", entry.realmId() == null ? "" : entry.realmId());
                    row.putString("SubStageId", entry.subStageId() == null ? "" : entry.subStageId());
                    row.putString("HallId", entry.hallId() == null ? "" : entry.hallId());
                    members.add(row);
                }
            }
        }
        root.put("Members", members);
        if (player != null) {
            XddNetwork.CHANNEL.sendTo(new RespawnRosterResponsePacket(root), player.connection.connection,
                    net.minecraftforge.network.NetworkDirection.PLAY_TO_CLIENT);
        }
    }
}
