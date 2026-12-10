package com.dddex.xiaoxiang.sect;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.cultivation.realm.Realm;
import com.xiaoxiang.cultivation.cultivation.realm.SubStage;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 玩家创建的宗门 NPC 阵亡后按修为延迟重生：
 * 修为越高等待越久，最长 5 分钟；重生期间在宗门成员列表显示“重”。
 */
@Mod.EventBusSubscriber(modid = "xiaoxiang_cultivation_dddex")
public final class SectNpcRespawnHandler {
    /** 最低修为的重生等待（30 秒）。 */
    private static final long MIN_TICKS = 600L;
    /** 最高修为的重生等待（5 分钟）。 */
    private static final long MAX_TICKS = 6000L;
    /** 重生失败重试间隔（5 秒）。 */
    private static final long RETRY_TICKS = 100L;
    /** 重试次数上限，超过后放弃（成员保持阵亡状态）。 */
    private static final int MAX_ATTEMPTS = 120;

    private static Field obituariesField;
    private static boolean obituariesReflectionFailed;

    private SectNpcRespawnHandler() {
    }

    @SubscribeEvent
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        if (!(event.getEntity() instanceof WanderingCultivatorEntity npc)
                || !(npc.level() instanceof ServerLevel level)) {
            return;
        }
        SectSavedData data = SectSavedData.get(level);
        String sectId = data.sectIdOf(npc);
        if (sectId == null || !sectId.startsWith("player:")) {
            return;
        }
        Optional<SectSavedData.SectRecord> record = data.byId(sectId);
        if (record.isEmpty()) {
            return;
        }
        UUID memberId = npc.getUUID();
        XddRespawnData respawns = XddRespawnData.get(level.getServer());
        if (respawns.entry(memberId) != null) {
            return;
        }
        // 只处理名册中真实存在的 NPC 成员
        boolean listed = data.diplomaticRoster(sectId).stream()
                .anyMatch(row -> memberId.equals(row.getUUID("Uuid")) && !row.getBoolean("Player"));
        if (!listed) {
            return;
        }

        String realmId = data.memberRealmIdForGameTest(sectId, memberId);
        String subStageId = data.memberSubStageIdForGameTest(sectId, memberId);
        String hallId = data.memberHallIdForGameTest(sectId, memberId);
        long duration = respawnTicks(realmId, subStageId);
        BlockPos spawnPos = record.get().corePos != null
                ? record.get().corePos.above(2)
                : record.get().center.above();
        respawns.schedule(new XddRespawnData.Entry(
                memberId,
                sectId,
                npc.getDisplayName().getString(),
                realmId,
                subStageId,
                hallId,
                record.get().dimension,
                spawnPos,
                level.getGameTime() + duration,
                0));
    }

    /**
     * 保险：旧残魂实体在新身体已经存在、或成员亡魂标记已被清除时，禁止其重新加入世界，
     * 避免同 UUID 的新旧两个实体并存。
     */
    @SubscribeEvent
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof WanderingCultivatorEntity soul)
                || !soul.isNpcSoulState()) {
            return;
        }
        if (hasLivingBody(level, soul.getUUID()) || isStaleSoul(level, soul)) {
            event.setCanceled(true);
        }
    }

    /** 世界中是否已存在该 UUID 的活着的非亡魂身体。 */
    private static boolean hasLivingBody(ServerLevel level, UUID memberId) {
        for (ServerLevel candidate : level.getServer().getAllLevels()) {
            if (candidate.getEntity(memberId) instanceof WanderingCultivatorEntity npc
                    && !npc.isNpcSoulState()
                    && !npc.isRemoved()) {
                return true;
            }
        }
        return false;
    }

    /** 成员亡魂标记已被清除且重生队列已结束的残魂属于过期残留。 */
    private static boolean isStaleSoul(ServerLevel level, WanderingCultivatorEntity soul) {
        SectSavedData data = SectSavedData.get(level);
        String sectId = data.sectIdOf(soul);
        if (sectId == null) {
            return false;
        }
        Optional<SectSavedData.SectRecord> record = data.byId(sectId);
        if (record.isEmpty() || XddSectMemberState.isSoulState(record.get(), soul.getUUID())) {
            return false;
        }
        return XddRespawnData.get(level.getServer()).entry(soul.getUUID()) == null;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || server.getTickCount() % 20 != 0) {
            return;
        }
        XddRespawnData respawns = XddRespawnData.get(server);
        List<XddRespawnData.Entry> due = respawns.due(server.overworld().getGameTime());
        if (due.isEmpty()) {
            return;
        }
        SectSavedData sectData = SectSavedData.get(server.overworld());
        for (XddRespawnData.Entry entry : due) {
            revive(server, sectData, respawns, entry);
        }
    }

    private static void revive(MinecraftServer server, SectSavedData sectData, XddRespawnData respawns,
            XddRespawnData.Entry entry) {
        Optional<SectSavedData.SectRecord> recordOpt = sectData.byId(entry.sectId());
        if (recordOpt.isEmpty()) {
            respawns.remove(entry.id());
            return;
        }
        SectSavedData.SectRecord record = recordOpt.get();
        ServerLevel level = levelOf(server, record.dimension);
        if (level == null) {
            respawns.remove(entry.id());
            return;
        }
        // 确保出生区块已加载，便于实体真正加入世界
        level.getChunkAt(entry.spawnPos());
        // 卡在“魂”状态的成员先清除残魂与亡魂标记，下一轮再具现肉身
        if (clearSoulLimbo(level, sectData, record, entry.id())) {
            respawns.reschedule(entry, server.overworld().getGameTime() + RETRY_TICKS, entry.attempts());
            return;
        }
        WanderingCultivatorEntity npc = sectData.materializeMemberBodyForGameTest(
                level, entry.sectId(), entry.id(), entry.spawnPos());
        if (npc != null) {
            removeObituary(sectData, record, entry.id());
            respawns.remove(entry.id());
            return;
        }
        int attempts = entry.attempts() + 1;
        if (attempts > MAX_ATTEMPTS) {
            respawns.remove(entry.id());
        } else {
            respawns.reschedule(entry, server.overworld().getGameTime() + RETRY_TICKS, attempts);
        }
    }

    /**
     * 清除卡死的亡魂状态：丢弃残留亡魂实体并复位成员亡魂标记。
     *
     * @return 是否做了清理（做了清理则推迟本轮具现，等下一轮再重建肉身）
     */
    private static boolean clearSoulLimbo(ServerLevel level, SectSavedData data,
            SectSavedData.SectRecord record, UUID memberId) {
        WanderingCultivatorEntity soul = null;
        for (ServerLevel candidate : level.getServer().getAllLevels()) {
            if (candidate.getEntity(memberId) instanceof WanderingCultivatorEntity npc && npc.isNpcSoulState()) {
                soul = npc;
                break;
            }
        }
        boolean flagCleared = XddSectMemberState.clearSoulState(record, memberId);
        if (flagCleared) {
            data.setDirty();
        }
        if (soul != null) {
            soul.discard();
        }
        return flagCleared || soul != null;
    }

    private static ServerLevel levelOf(MinecraftServer server, String dimensionId) {
        ResourceLocation location = ResourceLocation.tryParse(dimensionId);
        if (location == null) {
            return null;
        }
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, location));
    }

    /** 重生完成后移除讣告记录，让成员名册恢复为存活状态。 */
    private static void removeObituary(SectSavedData data, SectSavedData.SectRecord record, UUID memberId) {
        Field field = obituariesField();
        if (field == null) {
            return;
        }
        try {
            Object value = field.get(record);
            if (!(value instanceof List<?> list)) {
                return;
            }
            boolean changed = list.removeIf(element -> memberId.equals(readObituaryUuid(element)));
            if (changed) {
                data.setDirty();
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // 反射失败不影响重生本体
        }
    }

    private static UUID readObituaryUuid(Object obituary) {
        if (obituary == null) {
            return null;
        }
        try {
            Field field = obituary.getClass().getDeclaredField("uuid");
            field.setAccessible(true);
            return (UUID) field.get(obituary);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static Field obituariesField() {
        if (obituariesField != null || obituariesReflectionFailed) {
            return obituariesField;
        }
        try {
            Field field = SectSavedData.SectRecord.class.getDeclaredField("obituaries");
            field.setAccessible(true);
            obituariesField = field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            obituariesReflectionFailed = true;
        }
        return obituariesField;
    }

    /** 修为越高等待越久：30 秒起步，最高 5 分钟。 */
    public static long respawnTicks(String realmId, String subStageId) {
        int progress = progressIndex(realmId, subStageId);
        int max = maxProgressIndex();
        double ratio = max <= 0 ? 0.0D : Math.min(1.0D, progress / (double) max);
        return MIN_TICKS + Math.round((MAX_TICKS - MIN_TICKS) * ratio);
    }

    private static int progressIndex(String realmId, String subStageId) {
        if (realmId == null || subStageId == null) {
            return 0;
        }
        try {
            Realm realm = Realm.byId(realmId);
            SubStage stage = SubStage.byId(subStageId);
            return realm == null || stage == null ? 0 : Math.max(0, realm.progressIndex(stage));
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static int maxProgressIndex() {
        int max = 0;
        for (Realm realm : Realm.values()) {
            for (SubStage stage : SubStage.values()) {
                try {
                    max = Math.max(max, realm.progressIndex(stage));
                } catch (RuntimeException ignored) {
                    // 个别境界可能不支持该小境界
                }
            }
        }
        return max;
    }
}
