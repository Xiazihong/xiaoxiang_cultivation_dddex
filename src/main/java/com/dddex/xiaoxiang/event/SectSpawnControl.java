package com.dddex.xiaoxiang.event;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.data.XddSectSettings;
import com.dddex.xiaoxiang.sect.NpcRemovalService;
import com.xiaoxiang.cultivation.city.CityDefense;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import com.xiaoxiang.cultivation.entity.summon.SummonOwnerRules;
import com.xiaoxiang.cultivation.registry.ModEntities;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 玩家宗门领地生成抑制。
 * 只处理自然生成、区块生成、巡逻和事件生成的非本宗门修士、野兽与妖族；
 * 不影响玩家/NPC 驯服、契约、召唤以及每日申请人等人类访客。
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class SectSpawnControl {
    /** 基础模组的命名空间。 */
    private static final String XIAOXIANG_NAMESPACE = "xiaoxiang_cultivation";
    /** 需要抑制的生成原因：自然/区块，以及会在玩家身边突然刷怪的巡逻与事件。 */
    private static final Set<MobSpawnType> SUPPRESSED_SPAWN_TYPES = EnumSet.of(
            MobSpawnType.NATURAL,
            MobSpawnType.CHUNK_GENERATION,
            MobSpawnType.PATROL,
            MobSpawnType.EVENT
    );

    private SectSpawnControl() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFinalizeSpawn(MobSpawnEvent.FinalizeSpawn event) {
        if (!XddConfig.enabled(XddFeature.SECT_SPAWN_LOCK)) {
            return;
        }
        if (!isSuppressedType(event.getEntity().getType())) {
            return;
        }
        MobSpawnType spawnType = event.getSpawnType();
        if (!SUPPRESSED_SPAWN_TYPES.contains(spawnType)) {
            return;
        }
        // 事件生成只拦邪修与野兽/妖族，保留人类访客、每日申请人等原有内容
        if (spawnType == MobSpawnType.EVENT && !isHostileEventSpawn(event)) {
            return;
        }

        // 区块异步生成时刷怪事件跑在 Worker 线程，此时禁止访问 SectSavedData（会抛异常崩溃）
        ServerLevel level = event.getLevel().getLevel();
        if (!level.getServer().isSameThread()) {
            return;
        }

        // 被玩家/NPC 驯服、契约或召唤的个体放行，不做抑制
        LivingEntity owner = SummonOwnerRules.rulingActor(event.getEntity(), level);
        if (owner != null && owner != event.getEntity()) {
            return;
        }

        BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        SectSavedData data = SectSavedData.get(level);
        XddSectSettings settings = XddSectSettings.get(level);
        Set<String> lockedSects = lockedSectsAt(data, level, pos, settings);
        if (lockedSects.isEmpty()) {
            return;
        }

        String npcSect = event.getEntity() instanceof WanderingCultivatorEntity npc ? npc.getSectId() : null;
        for (String sectId : lockedSects) {
            // 本宗门成员放行
            if (npcSect != null && npcSect.equals(sectId)) {
                continue;
            }
            event.setSpawnCancelled(true);
            event.setCanceled(true);
            return;
        }
    }

    /**
     * 兜底拦截：基础模组很多刷怪逻辑在自己的类里直接调用 finalizeSpawn 后 addFreshEntity，
     * 不会触发 FinalizeSpawn 事件；这里在实体真正加入世界时再判断一次。
     *
     * <p>忽略从存档加载的实体（避免每次加载区块把已有 NPC 清掉）；
     * 保留每日申请人、驯服/契约/召唤个体、宗门 NPC 和城市岗位 NPC。
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!XddConfig.enabled(XddFeature.SECT_SPAWN_LOCK)) {
            return;
        }
        if (event.loadedFromDisk()) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Entity entity = event.getEntity();
        if (!(entity instanceof Mob mob)) {
            return;
        }
        // 只处理基础模组的生物
        if (!XIAOXIANG_NAMESPACE.equals(EntityType.getKey(mob.getType()).getNamespace())) {
            return;
        }
        if (!level.getServer().isSameThread()) {
            return;
        }

        CompoundTag persistent = mob.getPersistentData();
        // 撤销命令复原的实体放行；每日申请人放行
        if (persistent.getBoolean(NpcRemovalService.RESTORE_PASS_TAG) || persistent.contains("SectApplicant270")) {
            return;
        }
        if (mob instanceof WanderingCultivatorEntity npc) {
            String npcSect = npc.getSectId();
            if (npcSect != null && !npcSect.isBlank()) {
                return;
            }
            // 城市岗位 NPC 由城市系统管理
            if (CityDefense.member(npc) != null) {
                return;
            }
        }
        // 被玩家或宗门 NPC 驯服/契约/召唤的个体放行
        LivingEntity owner = SummonOwnerRules.rulingActor(mob, level);
        if (owner != null && owner != mob) {
            return;
        }

        SectSavedData data = SectSavedData.get(level);
        XddSectSettings settings = XddSectSettings.get(level);
        if (!lockedSectsAt(data, level, mob.blockPosition(), settings).isEmpty()) {
            event.setCanceled(true);
        }
    }

    /**
     * 事件生成是否属于需要拦截的敌对个体。
     * 野兽/妖族（含邪修兽形）一律拦截；修士只有魔道种族（邪修）才拦截，
     * 避免把天机访客、伏魔小队、每日申请人这类人类事件 NPC 一起清掉。
     */
    private static boolean isHostileEventSpawn(MobSpawnEvent.FinalizeSpawn event) {
        if (event.getEntity().getType() != ModEntities.WANDERING_CULTIVATOR.get()) {
            return true;
        }
        CompoundTag spawnTag = event.getSpawnTag();
        return spawnTag != null && "demon".equals(spawnTag.getString("forcedRaceId"));
    }

    /**
     * 找出该位置所属、且开启了生成抑制的玩家宗门。
     *
     * <p>先按原模组的领地判定（已登记的区块）；玩家宗门的领地区块可能只登记了一部分，
     * 再用宗门中心与半径兜底，避免基地边缘或新扩建区域漏判。
     */
    private static Set<String> lockedSectsAt(SectSavedData data, ServerLevel level, BlockPos pos,
            XddSectSettings settings) {
        Set<String> locked = new HashSet<>();
        for (String sectId : data.sectsContaining274(level, pos)) {
            if (sectId.startsWith("player:") && settings.isSpawnLockEnabled(sectId)) {
                locked.add(sectId);
            }
        }

        String dimension = level.dimension().location().toString();
        for (String sectId : settings.spawnLockSects()) {
            if (locked.contains(sectId) || !sectId.startsWith("player:")) {
                continue;
            }
            SectSavedData.SectRecord record = data.byId(sectId).orElse(null);
            if (record == null || !dimension.equals(record.dimension)) {
                continue;
            }
            long dx = (long) pos.getX() - record.center.getX();
            long dz = (long) pos.getZ() - record.center.getZ();
            long radius = Math.max(1, record.radius);
            if (dx * dx + dz * dz <= radius * radius && Math.abs(pos.getY() - record.center.getY()) <= 96) {
                locked.add(sectId);
            }
        }
        return locked;
    }

    /**
     * 原模组会刷出的野生修士、野兽、妖族与魔物。
     * 只拦截这些实体，避免误伤原版动物或其他模组生物。
     */
    private static boolean isSuppressedType(EntityType<?> type) {
        return type == ModEntities.WANDERING_CULTIVATOR.get()
                || type == ModEntities.SHUANGYA_XUELANG.get()
                || type == ModEntities.TAIBEI_LINGHE.get()
                || type == ModEntities.JINYU_XUANHUANG.get()
                || type == ModEntities.XUANYUAN_LONGGUI.get()
                || type == ModEntities.JIAOREN.get()
                || type == ModEntities.QINGXIAO_YULIN.get()
                || type == ModEntities.HUANGSHULANG.get()
                || type == ModEntities.BAISHE.get()
                || type == ModEntities.MAOYAO.get()
                || type == ModEntities.QINGQIU_FOX.get()
                || type == ModEntities.XUAN_GUI.get()
                || type == ModEntities.XUANTING_SUANNI.get()
                || type == ModEntities.XIANJIN_BINGYONG.get()
                || type == ModEntities.XIANJIN_BINGYONG_WINGED.get()
                || type == ModEntities.MOWU.get()
                || type == ModEntities.MOYUAN.get()
                || type == ModEntities.JIANGSHI.get();
    }
}
