package com.dddex.xiaoxiang.sect;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.cultivation.realm.Realm;
import com.xiaoxiang.cultivation.cultivation.realm.SubStage;
import com.xiaoxiang.cultivation.cultivation.companion.Mentorship;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import com.xiaoxiang.cultivation.entity.npc.CorpseEntity;
import com.xiaoxiang.cultivation.entity.npc.NpcDeathReceiptSavedData;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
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

    /** 已在死亡前清空战利品的成员，用于死亡被其他机制阻止时回滚。 */
    private static final Set<UUID> LOOT_CLEARED = new HashSet<>();

    /** 死亡瞬间抓取的实体快照，重生时用于恢复装备、物品、功法与术法。 */
    private static final Map<UUID, CompoundTag> DEATH_SNAPSHOTS = new HashMap<>();

    /** 死亡瞬间抓取的师徒关系；原模组会在转亡魂后解除该 NPC 的徒弟关系。 */
    private static final Map<UUID, CompoundTag> DEATH_RELATIONS = new HashMap<>();

    /** 死亡前解析出的宗门 ID；NPC 转亡魂后实体上的宗门数据可能被清空。 */
    private static final Map<UUID, String> DEATH_SECTS = new HashMap<>();

    /** 原模组带快照的具现方法，优先使用以保证身份、性别、修为等状态一致。 */
    private static Method materializeWithTag;
    private static boolean materializeReflectionFailed;

    private static Field mentorMastersField;
    private static Field mentorPupilsField;
    private static Field mentorNamesField;
    private static Field mentorDeathNoticesField;
    private static boolean mentorReflectionFailed;

    /** 回填快照时剔除的运行时字段，避免新身体沿用死亡位置、亡魂状态与死亡回执。 */
    private static final String[] RUNTIME_TAGS = {
            "Pos", "Motion", "Rotation", "FallDistance", "Fire", "Air", "OnGround",
            "Invulnerable", "PortalCooldown", "UUID", "Health", "HurtTime", "HurtByTimestamp",
            "DeathTime", "AbsorptionAmount", "AttackTime", "Brain", "Passengers",
            "Leash", "Leashed", "Vehicle", "RootVehicle", "HurtBy",
            "LastHurtByMob", "LastHurtByMobTimestamp", "LastHurtMob", "LastHurtMobTimestamp",
            "AngryAt", "AngryTime",
            "NpcDeathReceiptId",
            "NpcSoulState", "npcSoulState", "NpcSoulTicks", "npcSoulTicks",
            "SoulDriftTicks", "soulDriftTicks", "wasSoul"
    };

    private SectNpcRespawnHandler() {
    }

    /**
     * 在 {@code die()} 入口记录死亡前状态并清空战利品。
     *
     * <p>原模组在死亡事件的 HIGHEST 阶段就完成战利品结算和亡魂转换，
     * 因此必须比事件更早执行；清空战利品后由重生快照回填，避免遗体/仓库复制装备。
     */
    public static void captureBeforeDeath(WanderingCultivatorEntity npc) {
        if (!(npc.level() instanceof ServerLevel level) || !XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        // 亡魂消散阶段不再覆盖第一次死亡时的快照
        if (npc.isNpcSoulState()) {
            return;
        }
        CompoundTag snapshot = new CompoundTag();
        npc.save(snapshot);
        DEATH_SNAPSHOTS.put(npc.getUUID(), snapshot);
        CompoundTag relations = captureMentorship(level.getServer(), npc.getUUID());
        if (!relations.isEmpty()) {
            DEATH_RELATIONS.put(npc.getUUID(), relations);
        }
        SectSavedData data = SectSavedData.get(level);
        String sectId = resolveSectId(data, npc);
        if (sectId != null) {
            DEATH_SECTS.put(npc.getUUID(), sectId);
            if (XddRespawnData.get(level.getServer()).entry(npc.getUUID()) == null) {
                npc.clearDeathLootWithoutDrop();
                LOOT_CLEARED.add(npc.getUUID());
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void captureDeathSnapshot(LivingDeathEvent event) {
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        if (event.getEntity() instanceof WanderingCultivatorEntity npc
                && npc.level() instanceof ServerLevel level) {
            // 正常情况下 die() 入口已完成抓取，这里仅作为异常情况下的兜底
            if (!DEATH_SNAPSHOTS.containsKey(npc.getUUID())) {
                CompoundTag snapshot = new CompoundTag();
                npc.save(snapshot);
                DEATH_SNAPSHOTS.put(npc.getUUID(), snapshot);
            }
            if (!DEATH_RELATIONS.containsKey(npc.getUUID())) {
                CompoundTag relations = captureMentorship(level.getServer(), npc.getUUID());
                if (!relations.isEmpty()) {
                    DEATH_RELATIONS.put(npc.getUUID(), relations);
                }
            }
            if (!DEATH_SECTS.containsKey(npc.getUUID())) {
                String sectId = resolveSectId(SectSavedData.get(level), npc);
                if (sectId != null) {
                    DEATH_SECTS.put(npc.getUUID(), sectId);
                }
            }
        }
    }

    /**
     * 兜底清空死亡战利品。
     *
     * <p>正常情况下 {@link #captureBeforeDeath} 已在 {@code die()} 入口完成快照与清空；
     * 这里仅处理混合注入未生效或事件被提前触发的异常情况。
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void clearDeathLootBeforeSoul(LivingDeathEvent event) {
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        if (!(event.getEntity() instanceof WanderingCultivatorEntity npc)
                || !(npc.level() instanceof ServerLevel level)) {
            return;
        }
        if (!DEATH_SNAPSHOTS.containsKey(npc.getUUID())
                || !isRespawnCandidate(level, npc)
                || XddRespawnData.get(level.getServer()).entry(npc.getUUID()) != null) {
            return;
        }
        npc.clearDeathLootWithoutDrop();
        LOOT_CLEARED.add(npc.getUUID());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof WanderingCultivatorEntity npc)
                || !(npc.level() instanceof ServerLevel level)) {
            return;
        }
        CompoundTag snapshot = DEATH_SNAPSHOTS.remove(npc.getUUID());
        CompoundTag relations = DEATH_RELATIONS.remove(npc.getUUID());
        String resolvedSectId = DEATH_SECTS.remove(npc.getUUID());
        boolean lootCleared = LOOT_CLEARED.remove(npc.getUUID());
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            rollbackLoot(npc, snapshot, lootCleared);
            return;
        }
        // 原模组会取消 NPC 的死亡事件并转为亡魂，因此不能用 isCanceled 判断；
        // 只有真正进入亡魂状态才登记重生，被其他机制救回时回滚战利品
        if (!npc.isNpcSoulState()) {
            rollbackLoot(npc, snapshot, lootCleared);
            return;
        }
        SectSavedData data = SectSavedData.get(level);
        String sectId = resolvedSectId != null ? resolvedSectId : resolveSectId(data, npc);
        if (sectId == null) {
            rollbackLoot(npc, snapshot, lootCleared);
            return;
        }
        Optional<SectSavedData.SectRecord> record = data.byId(sectId);
        if (record.isEmpty()) {
            rollbackLoot(npc, snapshot, lootCleared);
            return;
        }
        UUID memberId = npc.getUUID();
        XddRespawnData respawns = XddRespawnData.get(level.getServer());
        if (respawns.entry(memberId) != null) {
            return;
        }
        // 死亡后原模组会写讣告并把成员排除出名册接口，这里直接查成员表
        if (!XddSectMemberState.hasMember(record.get(), memberId)) {
            rollbackLoot(npc, snapshot, lootCleared);
            return;
        }
        if (snapshot == null) {
            snapshot = new CompoundTag();
            npc.save(snapshot);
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
                0,
                snapshot,
                relations));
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
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        // 仅玩家创建的宗门弟子由本附属接管重生，其遗体被清空后没有保留价值：
        // 延迟 1 tick 再移除，让原模组先完成亡魂登记与死亡回执，避免打断重生流程；
        // NPC 自立宗门的弟子不进入重生流程，必须保留原模组遗体与战利品
        if (event.getEntity() instanceof CorpseEntity corpse && corpse.isNpcCorpse()) {
            UUID owner = corpse.getOwnerUuid();
            if (owner != null && isPlayerSectMember(SectSavedData.get(level), owner)) {
                MinecraftServer server = level.getServer();
                server.tell(new TickTask(server.getTickCount() + 1, () -> {
                    if (!corpse.isRemoved()) {
                        corpse.discard();
                    }
                }));
            }
            return;
        }
        if (!(event.getEntity() instanceof WanderingCultivatorEntity soul)
                || !soul.isNpcSoulState()) {
            return;
        }
        if (hasLivingBody(level, soul.getUUID()) || isStaleSoul(level, soul)) {
            event.setCanceled(true);
        }
    }

    /**
     * 强制复活指定宗门的全部“重”（待重生）与“魂”（亡魂）成员，无视重生冷却。
     *
     * <p>“重”成员直接走原有重生流程结算；“魂”成员先丢弃残魂并清除亡魂标记，
     * 再按成员记录具现肉身。NPC 自立宗门没有本附属的重生队列，只处理其中的亡魂成员。
     *
     * @return 本轮真正完成具现的成员数量
     */
    public static int forceReviveAll(MinecraftServer server, SectSavedData data,
                                     SectSavedData.SectRecord record, String sectId) {
        ServerLevel level = levelOf(server, record.dimension);
        if (level == null) {
            return 0;
        }
        BlockPos spawnPos = record.corePos != null
                ? record.corePos.above(2)
                : record.center != null ? record.center.above() : null;
        if (spawnPos == null) {
            return 0;
        }
        // 保证具现位置所在区块已加载
        level.getChunkAt(spawnPos);
        XddRespawnData respawns = XddRespawnData.get(server);
        int revived = 0;
        // 1. 已在重生队列中的成员：不看剩余冷却，直接按原流程结算
        for (XddRespawnData.Entry entry : respawns.forSect(sectId)) {
            revive(server, data, respawns, entry);
            if (respawns.entry(entry.id()) == null) {
                revived++;
            }
        }
        // 2. 仅处于亡魂状态的成员（NPC 自立宗门没有重生队列，全部走这里）
        for (UUID memberId : XddSectMemberState.soulMembers(record)) {
            if (respawns.entry(memberId) != null
                    || !XddSectMemberState.hasMember(record, memberId)
                    || hasLivingBody(level, memberId)) {
                continue;
            }
            // 先清残魂与亡魂标记，再立即走重生流程具现肉身
            clearSoulLimbo(level, data, record, memberId);
            XddRespawnData.Entry entry = new XddRespawnData.Entry(
                    memberId, sectId, "", "", "", "",
                    record.dimension, spawnPos,
                    server.overworld().getGameTime(), 0, null, null);
            respawns.schedule(entry);
            revive(server, data, respawns, entry);
            if (respawns.entry(memberId) == null) {
                revived++;
            }
        }
        return revived;
    }

    /**
     * 是否为玩家创建的宗门（{@code player:} 前缀）的成员。
     *
     * <p>只有这类宗门由本附属接管阵亡重生，其空遗体才需要移除；
     * NPC 自立宗门的弟子沿用原模组遗体与战利品，不做任何处理。
     */
    private static boolean isPlayerSectMember(SectSavedData data, UUID memberId) {
        String sectId = XddSectMemberState.findSectId(data, memberId);
        return sectId != null && sectId.startsWith("player:");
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
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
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
        WanderingCultivatorEntity npc = materializeWithSnapshot(sectData, level, record, entry);
        if (npc == null) {
            // 回退：原模组随机身体
            npc = sectData.materializeMemberBodyForGameTest(
                    level, entry.sectId(), entry.id(), entry.spawnPos());
        }
        if (npc != null) {
            // 原模组具现后还会用成员记录覆盖装备、修为与交易点等（死亡结算数据），
            // 这里最后再用死亡快照覆盖一次，确保重生前后状态一致
            restoreSnapshot(npc, entry);
            restoreMentorship(level.getServer(), npc, entry);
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
            markDeathReceiptReanimated(level.getServer(), soul);
            soul.discard();
        }
        return flagCleared || soul != null;
    }

    /**
     * 优先调用原模组“带 NBT 快照”的具现流程。
     *
     * <p>该流程会在 finalizeSpawn 之前恢复完整身体数据，随后再写入成员当前的姓名、职位与住所，
     * 因此性别、灵根、体质、修为、真元、正邪值、交易点与简介等都会保持死亡前状态。
     */
    private static WanderingCultivatorEntity materializeWithSnapshot(
            SectSavedData sectData, ServerLevel level, SectSavedData.SectRecord record, XddRespawnData.Entry entry) {
        CompoundTag snapshot = entry.snapshot();
        if (snapshot == null || snapshot.isEmpty()) {
            return null;
        }
        Object member = XddSectMemberState.memberRecord(record, entry.id());
        if (member == null) {
            return null;
        }
        try {
            if (materializeWithTag == null && !materializeReflectionFailed) {
                materializeWithTag = SectSavedData.class.getDeclaredMethod("materializeMemberBody",
                        ServerLevel.class,
                        SectSavedData.SectRecord.class,
                        Class.forName("com.xiaoxiang.cultivation.cultivation.sect.SectSavedData$MemberRecord"),
                        BlockPos.class,
                        CompoundTag.class);
                materializeWithTag.setAccessible(true);
            }
            if (materializeWithTag == null) {
                return null;
            }
            return (WanderingCultivatorEntity) materializeWithTag.invoke(
                    sectData, level, record, member, entry.spawnPos(), sanitizeSnapshot(snapshot));
        } catch (Throwable ignored) {
            materializeReflectionFailed = true;
            materializeWithTag = null;
            return null;
        }
    }

    /** 复制快照并剔除死亡位置、濒死状态、亡魂标记等运行时字段。 */
    private static CompoundTag sanitizeSnapshot(CompoundTag snapshot) {
        CompoundTag tag = snapshot.copy();
        for (String key : RUNTIME_TAGS) {
            tag.remove(key);
        }
        return tag;
    }

    /**
     * 回退路径：把死亡快照回填到随机生成的新身体。
     *
     * <p>包含 ForgeCaps，用于恢复能力数据中的修为、正邪值、交易点等信息；
     * 因为重生的是同一成员，覆盖后的宗门身份与具现流程写入的值一致。
     */
    private static void restoreSnapshot(WanderingCultivatorEntity npc, XddRespawnData.Entry entry) {
        CompoundTag snapshot = entry.snapshot();
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        try {
            npc.load(sanitizeSnapshot(snapshot));
        } catch (RuntimeException ignored) {
            // 快照损坏时保留原模组生成的身体，不影响重生流程
            return;
        }
        npc.setUUID(entry.id());
        npc.moveTo(entry.spawnPos().getX() + 0.5D, entry.spawnPos().getY(), entry.spawnPos().getZ() + 0.5D,
                npc.getYRot(), npc.getXRot());
        npc.setDeltaMovement(Vec3.ZERO);
        npc.setHealth(npc.getMaxHealth());
        npc.setPersistenceRequired();
    }

    /** 解析 NPC 所属玩家宗门；实体宗门数据丢失时按成员 UUID 反查存档。 */
    private static String resolveSectId(SectSavedData data, WanderingCultivatorEntity npc) {
        String sectId = data.sectIdOf(npc);
        if (sectId == null || !sectId.startsWith("player:")) {
            sectId = XddSectMemberState.findSectId(data, npc.getUUID());
        }
        return sectId != null && sectId.startsWith("player:") ? sectId : null;
    }

    /** 判断该 NPC 是否为玩家宗门成员（死亡处理前调用，此时成员记录仍完整）。 */
    private static boolean isRespawnCandidate(ServerLevel level, WanderingCultivatorEntity npc) {
        try {
            SectSavedData data = SectSavedData.get(level);
            String sectId = resolveSectId(data, npc);
            if (sectId == null) {
                return false;
            }
            Optional<SectSavedData.SectRecord> record = data.byId(sectId);
            return record.isPresent() && XddSectMemberState.hasMember(record.get(), npc.getUUID());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** 死亡未真正发生或无法登记重生时，把已清空的战利品从快照回滚。 */
    private static void rollbackLoot(WanderingCultivatorEntity npc, CompoundTag snapshot, boolean lootCleared) {
        if (!lootCleared || snapshot == null || snapshot.isEmpty()) {
            return;
        }
        Vec3 pos = npc.position();
        float yaw = npc.getYRot();
        float pitch = npc.getXRot();
        try {
            npc.load(sanitizeSnapshot(snapshot));
        } catch (RuntimeException e) {
            return;
        }
        npc.moveTo(pos.x, pos.y, pos.z, yaw, pitch);
        npc.setDeltaMovement(Vec3.ZERO);
    }

    /** 抓取死亡前的师徒关系；原模组会在 NPC 转亡魂后自动解除其徒弟关系。 */
    private static CompoundTag captureMentorship(MinecraftServer server, UUID memberId) {
        CompoundTag tag = new CompoundTag();
        try {
            Mentorship mentorship = Mentorship.get(server);
            CompoundTag names = new CompoundTag();
            Component selfName = mentorship.name(memberId);
            if (selfName != null) {
                names.putString(memberId.toString(), Component.Serializer.toJson(selfName));
            }
            UUID masterId = mentorship.master(memberId);
            if (masterId != null) {
                tag.put("Master", NbtUtils.createUUID(masterId));
                Component masterName = mentorship.name(masterId);
                if (masterName != null) {
                    names.putString(masterId.toString(), Component.Serializer.toJson(masterName));
                }
            }
            ListTag pupils = new ListTag();
            for (UUID pupilId : mentorship.pupils(memberId)) {
                pupils.add(NbtUtils.createUUID(pupilId));
                Component pupilName = mentorship.name(pupilId);
                if (pupilName != null) {
                    names.putString(pupilId.toString(), Component.Serializer.toJson(pupilName));
                }
            }
            if (!pupils.isEmpty()) {
                tag.put("Pupils", pupils);
            }
            if (!names.isEmpty()) {
                tag.put("Names", names);
            }
        } catch (RuntimeException ignored) {
            // 关系读取失败时不影响重生与装备恢复
        }
        return tag;
    }

    /** 重生后恢复师徒关系，并清掉原模组待投递的“师父陨落”通知。 */
    @SuppressWarnings("unchecked")
    private static void restoreMentorship(MinecraftServer server, WanderingCultivatorEntity npc,
                                          XddRespawnData.Entry entry) {
        CompoundTag relations = entry.relations();
        if (relations == null || relations.isEmpty() || !initMentorshipReflection()) {
            return;
        }
        try {
            Mentorship mentorship = Mentorship.get(server);
            Map<UUID, UUID> masters = (Map<UUID, UUID>) mentorMastersField.get(mentorship);
            Map<UUID, Set<UUID>> pupils = (Map<UUID, Set<UUID>>) mentorPupilsField.get(mentorship);
            Map<UUID, Component> names = (Map<UUID, Component>) mentorNamesField.get(mentorship);
            Map<UUID, UUID> notices = (Map<UUID, UUID>) mentorDeathNoticesField.get(mentorship);
            UUID memberId = entry.id();

            if (relations.contains("Master")) {
                UUID masterId = NbtUtils.loadUUID(relations.get("Master"));
                masters.put(memberId, masterId);
                pupils.computeIfAbsent(masterId, key -> new LinkedHashSet<>()).add(memberId);
                notices.remove(memberId);
            }
            ListTag pupilTags = relations.getList("Pupils", Tag.TAG_INT_ARRAY);
            for (Tag pupilTag : pupilTags) {
                UUID pupilId = NbtUtils.loadUUID(pupilTag);
                masters.put(pupilId, memberId);
                pupils.computeIfAbsent(memberId, key -> new LinkedHashSet<>()).add(pupilId);
                notices.remove(pupilId);
            }
            CompoundTag nameTags = relations.getCompound("Names");
            for (String key : nameTags.getAllKeys()) {
                try {
                    Component name = Component.Serializer.fromJson(nameTags.getString(key));
                    if (name != null) {
                        names.put(UUID.fromString(key), name);
                    }
                } catch (RuntimeException ignored) {
                    // 单条名称损坏时跳过
                }
            }
            mentorship.remember(npc);
        } catch (Throwable throwable) {
            mentorReflectionFailed = true;
        }
    }

    private static boolean initMentorshipReflection() {
        if (mentorReflectionFailed) {
            return false;
        }
        if (mentorMastersField != null) {
            return true;
        }
        try {
            mentorMastersField = Mentorship.class.getDeclaredField("masters");
            mentorPupilsField = Mentorship.class.getDeclaredField("pupils");
            mentorNamesField = Mentorship.class.getDeclaredField("names");
            mentorDeathNoticesField = Mentorship.class.getDeclaredField("masterDeathNotices");
            mentorMastersField.setAccessible(true);
            mentorPupilsField.setAccessible(true);
            mentorNamesField.setAccessible(true);
            mentorDeathNoticesField.setAccessible(true);
            return true;
        } catch (Throwable throwable) {
            mentorReflectionFailed = true;
            return false;
        }
    }

    /** 抓取 NPC 当前 NBT，供手动卡魂处理时保存装备与功法。 */
    public static CompoundTag captureSnapshot(WanderingCultivatorEntity npc) {
        CompoundTag snapshot = new CompoundTag();
        npc.save(snapshot);
        return snapshot;
    }

    /** 终止亡魂对应的原模组死亡回执，避免重生后与仓库/遗体重复发放装备。 */
    public static void markDeathReceiptReanimated(MinecraftServer server, WanderingCultivatorEntity soul) {
        try {
            UUID receiptId = soul.getPendingNpcDeathReceiptId();
            if (receiptId != null) {
                NpcDeathReceiptSavedData.get(server).markReanimated(server, receiptId);
            }
        } catch (RuntimeException ignored) {
            // 原模组接口变化时不影响重生本体
        }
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
