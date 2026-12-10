package com.dddex.xiaoxiang.network;

import com.dddex.xiaoxiang.config.FeatureGuard;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.cultivation.realm.Realm;
import com.xiaoxiang.cultivation.cultivation.realm.SubStage;
import com.xiaoxiang.cultivation.cultivation.sect.SectRole;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.PacketDistributor;

import java.util.function.Supplier;

/**
 * 客户端请求：打开“人员管理界面（宗主专属）”。
 * 服务端校验宗主身份后，返回按修为从高到低排序的完整成员名册。
 */
public record PersonnelRosterRequestPacket(UUID requestId) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(this.requestId);
    }

    public static PersonnelRosterRequestPacket decode(FriendlyByteBuf buf) {
        return new PersonnelRosterRequestPacket(buf.readUUID());
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> this.handleServer(context.getSender()));
        context.setPacketHandled(true);
    }

    private void handleServer(ServerPlayer player) {
        if (player == null || !FeatureGuard.allow(player, XddFeature.PERSONNEL_UI)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        SectSavedData data = SectSavedData.get(level);
        String sectId = data.sectIdOf(player);
        SectRole role = data.roleOf(player);
        if (sectId == null || sectId.isBlank() || role != SectRole.MASTER) {
            player.displayClientMessage(Component.translatable("xdd.personnel.no_permission"), false);
            return;
        }

        List<CompoundTag> rows = new ArrayList<>();
        for (CompoundTag row : data.diplomaticRoster(sectId)) {
            CompoundTag entry = row.copy();
            UUID memberId = row.getUUID("Uuid");
            String realmId = data.memberRealmIdForGameTest(sectId, memberId);
            String subStageId = data.memberSubStageIdForGameTest(sectId, memberId);
            Realm realm = realmId == null ? null : Realm.byId(realmId);
            SubStage subStage = subStageId == null ? null : SubStage.byId(subStageId);
            entry.putString("Realm", realmId == null ? "" : realmId);
            entry.putString("SubStage", subStageId == null ? "" : subStageId);
            entry.putInt("Score", realm != null && subStage != null ? realm.progressIndex(subStage) : 0);
            rows.add(entry);
        }
        rows.sort(Comparator.comparingInt((CompoundTag tag) -> tag.getInt("Score")).reversed()
                .thenComparing(tag -> tag.getString("Name")));

        CompoundTag root = new CompoundTag();
        root.putString("Sect", sectId);
        ListTag members = new ListTag();
        members.addAll(rows);
        root.put("Members", members);

        XddNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new PersonnelRosterResponsePacket(this.requestId, root));
    }
}
