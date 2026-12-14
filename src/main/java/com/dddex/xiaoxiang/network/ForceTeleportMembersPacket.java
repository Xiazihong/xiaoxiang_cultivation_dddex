package com.dddex.xiaoxiang.network;

import com.dddex.xiaoxiang.config.FeatureGuard;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.cultivation.sect.SectRole;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import com.xiaoxiang.cultivation.cultivation.sect.SectTerritory;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.network.NetworkEvent;

/**
 * 客户端请求：一键强制传送所有 NPC 成员回宗门石碑（已在宗门内的成员也会被传送）。
 * 只允许宗主使用；玩家成员不会被强制传送；无法传送的成员会逐条列出名字、坐标和原因。
 */
public record ForceTeleportMembersPacket() {
    /** 反射读取玩家宗门已登记领地区块，用于在成员未加载时定位其所在区块。 */
    private static final java.lang.reflect.Field TERRITORY_FIELD =
            findField(SectSavedData.SectRecord.class, "territory");
    private static final java.lang.reflect.Field TERRITORY_CHUNKS_FIELD =
            TERRITORY_FIELD == null ? null : findField(SectTerritory.class, "chunks");

    public void encode(FriendlyByteBuf buf) {
    }

    public static ForceTeleportMembersPacket decode(FriendlyByteBuf buf) {
        return new ForceTeleportMembersPacket();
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

        Optional<SectSavedData.SectRecord> recordOpt = data.byId(sectId);
        if (recordOpt.isEmpty()) {
            player.displayClientMessage(Component.translatable("xdd.personnel.teleport.no_core"), false);
            return;
        }
        SectSavedData.SectRecord record = recordOpt.get();
        String dimension = record.dimension != null ? record.dimension : data.sectDimension274(sectId);
        ResourceLocation dimensionId = dimension == null ? null : ResourceLocation.tryParse(dimension);
        ServerLevel coreLevel = dimensionId == null ? null : player.server.getLevel(
                ResourceKey.create(Registries.DIMENSION, dimensionId));
        if (coreLevel == null) {
            player.displayClientMessage(Component.translatable("xdd.personnel.teleport.no_core"), false);
            return;
        }

        // 传送点为宗门石碑（管理核心）上方两格；阵盘可能有多座，不能作为固定落点
        BlockPos core = data.managementCorePos(sectId);
        if (core == null) {
            player.displayClientMessage(Component.translatable("xdd.personnel.teleport.no_core"), false);
            return;
        }

        int moved = 0;
        List<Component> failures = new java.util.ArrayList<>();
        List<PendingMember> pending = new java.util.ArrayList<>();
        for (CompoundTag row : data.diplomaticRoster(sectId)) {
            // 玩家成员不支持强制传送，不计入失败列表
            if (row.getBoolean("Player")) {
                continue;
            }
            String name = row.getString("Name");
            // 已阵亡成员等待重生，不能具现
            if (row.getBoolean("deceased")) {
                failures.add(failureLine(name, null, "xdd.personnel.teleport.reason.deceased"));
                continue;
            }
            UUID memberId = row.getUUID("Uuid");
            WanderingCultivatorEntity npc = loadedNpc(player, memberId);
            if (npc == null) {
                pending.add(new PendingMember(memberId, name, row.getBoolean("Away")));
                continue;
            }
            Component failure = tryTeleport(npc, coreLevel, core, name);
            if (failure == null) {
                moved++;
            } else {
                failures.add(failure);
            }
        }

        // 未加载成员：先按旅程记录点与宗门领地区块强制加载，再重新定位
        if (!pending.isEmpty()) {
            preloadChunks(data, sectId, record, coreLevel, pending);
            for (PendingMember member : pending) {
                WanderingCultivatorEntity npc = loadedNpc(player, member.id());
                if (npc == null) {
                    if (member.away()) {
                        failures.add(failureLine(member.name(), null,
                                "xdd.personnel.teleport.reason.away"));
                        continue;
                    }
                    // 数据态成员（世界上没有实体）：直接在宗门石碑上方具现，等同传送回宗门
                    coreLevel.getChunkAt(core);
                    WanderingCultivatorEntity spawned = data.materializeMemberBodyForGameTest(
                            coreLevel, sectId, member.id(), core.above(2));
                    if (spawned != null) {
                        moved++;
                    } else {
                        failures.add(failureLine(member.name(), null,
                                "xdd.personnel.teleport.reason.materialize"));
                    }
                    continue;
                }
                Component failure = tryTeleport(npc, coreLevel, core, member.name());
                if (failure == null) {
                    moved++;
                } else {
                    failures.add(failure);
                }
            }
        }

        player.displayClientMessage(Component.translatable(
                "xdd.personnel.teleport.done", moved, failures.size()), false);
        for (Component line : failures) {
            player.displayClientMessage(line, false);
        }
    }

    private record PendingMember(UUID id, String name, boolean away) {
    }

    /** 尝试传送并校验位置；成功返回 null，失败返回明细行。 */
    private static Component tryTeleport(WanderingCultivatorEntity npc, ServerLevel coreLevel, BlockPos core,
            String name) {
        BlockPos from = npc.blockPosition();
        try {
            // 已在宗门内也一并进行传送
            WanderingCultivatorEntity moved = forceTeleport(npc, coreLevel, core);
            if (moved != null && moved.level() == coreLevel
                    && moved.blockPosition().distSqr(core) <= 64.0D) {
                return null;
            }
            return failureLine(name, from, "xdd.personnel.teleport.reason.mismatch");
        } catch (RuntimeException e) {
            return failureLine(name, from, "xdd.personnel.teleport.reason.failed");
        }
    }

    /**
     * 强制加载可能藏有未加载成员的区块：旅程记录点 + 宗门已登记领地区块。
     * 领地未登记时退化为宗门中心附近的小范围区块；总量受预算限制，避免长时间卡顿。
     */
    private static void preloadChunks(SectSavedData data, String sectId, SectSavedData.SectRecord record,
            ServerLevel home, List<PendingMember> pending) {
        java.util.Set<String> loaded = new java.util.HashSet<>();
        int budget = 256;
        for (PendingMember member : pending) {
            BlockPos hint = data.journeyRecruitLastPosForGameTest(sectId, member.id());
            if (hint == null || budget <= 0) {
                continue;
            }
            // 旅程记录点可能位于其他维度，必须到对应维度加载才能找到实体
            ServerLevel memberLevel = journeyLevel(home, data, sectId, member.id());
            int chunkX = hint.getX() >> 4;
            int chunkZ = hint.getZ() >> 4;
            if (loaded.add(memberLevel.dimension().location() + "|" + ChunkPos.asLong(chunkX, chunkZ))) {
                memberLevel.getChunk(chunkX, chunkZ);
                budget--;
            }
        }

        List<ChunkPos> claimed = territoryChunks(record);
        if (!claimed.isEmpty()) {
            for (ChunkPos pos : claimed) {
                if (budget <= 0) {
                    break;
                }
                if (loaded.add(home.dimension().location() + "|" + ChunkPos.asLong(pos.x, pos.z))) {
                    home.getChunk(pos.x, pos.z);
                    budget--;
                }
            }
            return;
        }

        int centerX = record.center.getX() >> 4;
        int centerZ = record.center.getZ() >> 4;
        int chunkRadius = Math.min(6, Math.max(2, record.radius / 16 + 1));
        for (int dx = -chunkRadius; dx <= chunkRadius && budget > 0; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius && budget > 0; dz++) {
                int chunkX = centerX + dx;
                int chunkZ = centerZ + dz;
                if (loaded.add(home.dimension().location() + "|" + ChunkPos.asLong(chunkX, chunkZ))) {
                    home.getChunk(chunkX, chunkZ);
                    budget--;
                }
            }
        }
    }

    /** 解析成员旅程记录点所在维度；缺失或无法解析时退回宗门主维度。 */
    private static ServerLevel journeyLevel(ServerLevel home, SectSavedData data, String sectId, UUID memberId) {
        String dimension;
        try {
            dimension = data.journeyRecruitDimensionForGameTest(sectId, memberId);
        } catch (RuntimeException e) {
            return home;
        }
        if (dimension == null || dimension.isBlank()) {
            return home;
        }
        ResourceLocation id = ResourceLocation.tryParse(dimension);
        if (id == null) {
            return home;
        }
        ServerLevel level = home.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, id));
        return level == null ? home : level;
    }

    /** 反射读取玩家宗门登记的领地区块；读取失败返回空列表。 */
    @SuppressWarnings("unchecked")
    private static List<ChunkPos> territoryChunks(SectSavedData.SectRecord record) {
        if (TERRITORY_FIELD == null || TERRITORY_CHUNKS_FIELD == null) {
            return List.of();
        }
        try {
            Object territory = TERRITORY_FIELD.get(record);
            if (territory == null) {
                return List.of();
            }
            java.util.Set<Long> chunks = (java.util.Set<Long>) TERRITORY_CHUNKS_FIELD.get(territory);
            if (chunks == null || chunks.isEmpty()) {
                return List.of();
            }
            List<ChunkPos> result = new java.util.ArrayList<>(chunks.size());
            for (long packed : chunks) {
                result.add(new ChunkPos(packed));
            }
            return result;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return List.of();
        }
    }

    private static java.lang.reflect.Field findField(Class<?> owner, String name) {
        try {
            java.lang.reflect.Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** 构造失败明细：名字（坐标）：原因；坐标未知时显示“未知”。 */
    private static Component failureLine(String name, BlockPos pos, String reasonKey) {
        String position = pos == null
                ? Component.translatable("xdd.personnel.teleport.unknown_pos").getString()
                : pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
        return Component.translatable("xdd.personnel.teleport.failed_line",
                name, position, Component.translatable(reasonKey));
    }

    private static WanderingCultivatorEntity loadedNpc(ServerPlayer player, UUID memberId) {
        for (ServerLevel level : player.server.getAllLevels()) {
            Entity entity = level.getEntity(memberId);
            if (entity instanceof WanderingCultivatorEntity npc) {
                return npc;
            }
        }
        return null;
    }

    private static WanderingCultivatorEntity forceTeleport(WanderingCultivatorEntity npc, ServerLevel coreLevel,
            BlockPos core) {
        // 先解除骑乘、牵引、目标和受伤/控制类负面效果，保证强制传送不被原状态拉回
        npc.stopRiding();
        npc.dropLeash(true, false);
        npc.setTarget(null);
        npc.getNavigation().stop();
        npc.setDeltaMovement(Vec3.ZERO);
        npc.setNoAi(false);
        for (MobEffectInstance effect : List.copyOf(npc.getActiveEffects())) {
            if (!effect.getEffect().isBeneficial()) {
                npc.removeEffect(effect.getEffect());
            }
        }

        double x = core.getX() + 0.5;
        // 石碑占两格，落点取其上方两格，避免卡进上半截方块
        double y = core.getY() + 2.0;
        double z = core.getZ() + 0.5;
        if (npc.level() != coreLevel) {
            // 原模组的跨维度传送会拒绝普通传送，这里复用其宗门旅程恢复通道
            BlockPos target = BlockPos.containing(x, y, z);
            coreLevel.getChunkAt(target);
            Entity transferred = npc.changeDimensionForSectJourneyRecovery(coreLevel, target);
            if (!(transferred instanceof WanderingCultivatorEntity moved)) {
                return null;
            }
            moved.teleportTo(x, y, z);
            moved.setDeltaMovement(Vec3.ZERO);
            moved.getNavigation().stop();
            return moved;
        }
        npc.teleportTo(x, y, z);
        npc.setDeltaMovement(Vec3.ZERO);
        npc.getNavigation().stop();
        return npc;
    }
}
