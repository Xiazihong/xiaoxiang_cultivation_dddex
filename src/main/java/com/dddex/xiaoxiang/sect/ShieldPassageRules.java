package com.dddex.xiaoxiang.sect;

import com.xiaoxiang.cultivation.cultivation.CultivationCapability;
import com.xiaoxiang.cultivation.cultivation.CultivationData;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import com.xiaoxiang.cultivation.entity.summon.SummonOwnerRules;
import com.xiaoxiang.cultivation.event.PersonalSpiritShieldHandler;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.scores.Team;

/**
 * 法身灵盾的友方通行规则：同宗门或同队伍的生物可以进入友方灵盾罩。
 * 敌对单位仍然遵循原版阻挡逻辑。
 */
public final class ShieldPassageRules {
    /** 盾主在罩内，罩面方块可能离主人较远，扫描半径留足余量 */
    private static final double OWNER_SCAN_RADIUS = 48.0;
    private static final long OWNER_CACHE_TICKS = 10L;
    private static final int OWNER_CACHE_LIMIT = 256;
    private static final Map<OwnerCacheKey, OwnerCacheEntry> OWNER_CACHE = new HashMap<>();

    private ShieldPassageRules() {
    }

    public static boolean mayPassShield(LivingEntity living, LivingEntity owner) {
        // 创造模式无视所有人释放的灵盾
        if (living instanceof Player player && player.isCreative()) {
            return true;
        }
        return sameSectOrTeam(living, owner);
    }

    public static boolean sameSectOrTeam(LivingEntity a, LivingEntity b) {
        if (a == null || b == null) {
            return false;
        }
        Team teamA = a.getTeam();
        Team teamB = b.getTeam();
        if (teamA != null && teamB != null && Objects.equals(teamA.getName(), teamB.getName())) {
            return true;
        }
        String sectA = sectId(a);
        return !sectA.isBlank() && sectA.equals(sectId(b));
    }

    public static String sectId(LivingEntity entity) {
        if (entity instanceof WanderingCultivatorEntity npc) {
            return npc.getSectId();
        }
        if (entity instanceof Player player) {
            return CultivationCapability.get(player).map(CultivationData::getSectId).orElse("");
        }
        return "";
    }

    /**
     * 服务端：找出占据指定灵盾方块的实际盾主（已换算为召唤物的支配者）。
     * 结果按“维度+方块坐标”做 10 tick 短缓存，避免移动碰撞检测反复扫描实体。
     */
    public static List<LivingEntity> claimingOwners(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return List.of();
        }
        long now = level.getGameTime();
        OwnerCacheKey key = new OwnerCacheKey(level.dimension(), pos.asLong());
        OwnerCacheEntry cached = OWNER_CACHE.get(key);
        if (cached != null && cached.expiresAt() >= now) {
            List<LivingEntity> resolved = resolveOwners(level, cached.ownerIds());
            if (!resolved.isEmpty() || cached.ownerIds().isEmpty()) {
                return resolved;
            }
        }

        List<LivingEntity> owners = level.getEntitiesOfClass(
            LivingEntity.class,
            new AABB(pos).inflate(OWNER_SCAN_RADIUS),
            candidate -> candidate != null && PersonalSpiritShieldHandler.isPersonalBarrierOwnedBy(level, pos, candidate)
        );
        List<LivingEntity> actors = new ArrayList<>(owners.size());
        List<UUID> ids = new ArrayList<>(owners.size());
        for (LivingEntity owner : owners) {
            LivingEntity actor = SummonOwnerRules.rulingActor(owner, level);
            actors.add(actor == null ? owner : actor);
            ids.add(owner.getUUID());
        }

        if (OWNER_CACHE.size() > OWNER_CACHE_LIMIT) {
            OWNER_CACHE.clear();
        }
        OWNER_CACHE.put(key, new OwnerCacheEntry(List.copyOf(ids), now + OWNER_CACHE_TICKS));
        return actors;
    }

    private static List<LivingEntity> resolveOwners(ServerLevel level, List<UUID> ownerIds) {
        List<LivingEntity> resolved = new ArrayList<>(ownerIds.size());
        for (UUID id : ownerIds) {
            if (!(level.getEntity(id) instanceof LivingEntity owner)) {
                return List.of();
            }
            LivingEntity actor = SummonOwnerRules.rulingActor(owner, level);
            resolved.add(actor == null ? owner : actor);
        }
        return resolved;
    }

    private record OwnerCacheKey(ResourceKey<Level> dimension, long pos) {
    }

    private record OwnerCacheEntry(List<UUID> ownerIds, long expiresAt) {
    }
}
