package com.dddex.xiaoxiang.network;

import com.dddex.xiaoxiang.config.FeatureGuard;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.sect.NpcRecruitRules;
import com.xiaoxiang.cultivation.cultivation.sect.SectRole;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.network.NetworkEvent;

import java.util.function.Supplier;

/**
 * 客户端请求：邀请正在交流的外门修士加入玩家所在宗门。
 *
 * <p>入宗完全复用原模组“每日申请人”路径（{@link SectSavedData#admitApplicant}）：
 * 临时写入申请人标签后调用原方法，由原方法完成长老权限、宗门住所、维度、距离、
 * 视线、目标是否已有宗门等全部校验；无论成败都会清理临时标签。
 */
public record InviteNpcToSectPacket(int entityId) {
    private static final String APPLICANT_TAG = "SectApplicant270";
    private static final String APPLICANT_EXPIRES_TAG = "ApplicantExpires270";
    /** 与原版 {@code admitApplicant} 保持一致的距离限制（4 格）。 */
    private static final double MAX_DISTANCE_SQR = 16.0;

    public void encode(FriendlyByteBuf buf) {
        buf.writeVarInt(this.entityId);
    }

    public static InviteNpcToSectPacket decode(FriendlyByteBuf buf) {
        return new InviteNpcToSectPacket(buf.readVarInt());
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> this.handleServer(context.getSender()));
        context.setPacketHandled(true);
    }

    private void handleServer(ServerPlayer player) {
        // 网络包不可信，所有条件都必须在服务端重新校验
        if (player == null || !FeatureGuard.allow(player, XddFeature.INVITE_NPC)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        Entity target = level.getEntity(this.entityId);
        if (!(target instanceof WanderingCultivatorEntity npc) || !npc.isAlive() || npc.isRemoved()) {
            return;
        }
        // 孟婆、地府使者与天机阁 NPC 由各自系统管理，拒绝加入宗门
        if (!NpcRecruitRules.isRecruitable(npc)) {
            inform(player, "message.xiaoxiang_cultivation_dddex.invite.unavailable");
            return;
        }

        SectSavedData data = SectSavedData.get(level);
        String sectId = data.sectIdOf(player);
        if (sectId == null) {
            inform(player, "message.xiaoxiang_cultivation_dddex.invite.not_in_sect");
            return;
        }
        if (!data.roleOf(player).sameOrHigherThan(SectRole.ELDER)) {
            inform(player, "message.xiaoxiang_cultivation_dddex.invite.no_permission");
            return;
        }
        if (npc.hasSectMembership()) {
            inform(player, "message.xiaoxiang_cultivation_dddex.invite.has_sect", npc.getDisplayName());
            return;
        }
        if (player.distanceToSqr(npc) > MAX_DISTANCE_SQR || !player.hasLineOfSight(npc)) {
            inform(player, "message.xiaoxiang_cultivation_dddex.invite.too_far");
            return;
        }

        CompoundTag persistent = npc.getPersistentData();
        // 若目标本身就是每日申请人（已有真实标签），保留其原始申请信息，不覆盖也不清理
        boolean synthetic = !persistent.contains(APPLICANT_TAG);
        if (synthetic) {
            persistent.putString(APPLICANT_TAG, sectId);
            persistent.putLong(APPLICANT_EXPIRES_TAG, level.getGameTime() + 100L);
        }

        boolean admitted;
        try {
            admitted = data.admitApplicant(player, npc);
        } finally {
            if (synthetic) {
                // 临时标签只为复用原版准入逻辑，无论成功失败都清掉
                persistent.remove(APPLICANT_TAG);
                persistent.remove(APPLICANT_EXPIRES_TAG);
            }
        }

        if (admitted) {
            inform(player, "message.xiaoxiang_cultivation_dddex.invite.success", npc.getDisplayName());
        } else {
            inform(player, "message.xiaoxiang_cultivation_dddex.invite.unavailable");
        }
    }

    private static void inform(ServerPlayer player, String key, Object... args) {
        player.displayClientMessage(Component.translatable(key, args), false);
    }
}
