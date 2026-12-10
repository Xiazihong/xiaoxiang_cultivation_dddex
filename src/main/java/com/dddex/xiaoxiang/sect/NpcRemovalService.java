package com.dddex.xiaoxiang.sect;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.xiaoxiang.cultivation.city.CityDefense;
import com.xiaoxiang.cultivation.cultivation.companion.CompanionLedger;
import com.xiaoxiang.cultivation.cultivation.yuling.BeastPacts;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import com.xiaoxiang.cultivation.entity.summon.SummonOwnerRules;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 野生修士/妖族 NPC 的批量移除与撤销。
 *
 * <p>移除使用 {@link Entity#discard()}，不触发死亡、掉落和击杀事件。
 * 每次移除前把实体完整 NBT 存入内存，仅保留该执行者最近一次记录；执行者退出或服务器停止时清空。
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class NpcRemovalService {
    /** 撤销复原时临时标记，避免被领地生成抑制再次拦截。 */
    public static final String RESTORE_PASS_TAG = "XddRestorePass";
    /** 最近一次移除记录，key 为命令执行者。 */
    private static final Map<UUID, List<RemovalEntry>> LAST_REMOVALS = new HashMap<>();
    /** 单次最多处理数量，避免大范围清理造成主线程卡顿。 */
    private static final int MAX_REMOVED = 1024;

    private NpcRemovalService() {
    }

    /**
     * 移除玩家周围的野生修士/妖族 NPC，并级联移除它们驯服/契约/召唤的个体。
     *
     * @return 实际移除数量；同时覆盖该玩家上一次的撤销记录
     */
    public static int removeAround(ServerPlayer player, int radius) {
        ServerLevel origin = player.serverLevel();
        Set<Entity> toRemove = new LinkedHashSet<>();

        // 直接目标：周围无宗门归属、且本身没有主人的野生修士/妖族，以及妖兽实体
        for (Mob mob : origin.getEntitiesOfClass(
                Mob.class,
                player.getBoundingBox().inflate(radius),
                mob -> mob.isAlive() && !mob.isRemoved()
                        && (mob instanceof WanderingCultivatorEntity || BeastPacts.owner(mob) != null))) {
            if (mob instanceof WanderingCultivatorEntity npc) {
                if (npc.getSectId() != null && !npc.getSectId().isBlank()) {
                    continue;
                }
                // 城市岗位 NPC 由城市系统管理，移除会留下幽灵岗位
                if (CityDefense.member(npc) != null) {
                    continue;
                }
            }
            // 契约兽主人仍是玩家或存活个体时保留；主人已死亡/不存在则视为野生（与 killBeast 口径一致）
            if (isPactProtected(mob, player.server)) {
                continue;
            }
            // 玩家道侣不清理
            if (isPlayerPartner(mob, player.server)) {
                continue;
            }
            LivingEntity owner = SummonOwnerRules.rulingActor(mob, origin);
            if (owner != null && owner != mob) {
                // 有主人的个体交给主人被移除时的级联处理
                continue;
            }
            toRemove.add(mob);
            if (toRemove.size() >= MAX_REMOVED) {
                break;
            }
        }

        if (toRemove.isEmpty()) {
            LAST_REMOVALS.put(player.getUUID(), List.of());
            return 0;
        }

        // 建立“主人 UUID -> 驯服/契约/召唤个体”索引（跨维度），供级联移除
        Map<UUID, List<Entity>> ownedBy = new HashMap<>();
        for (ServerLevel level : player.server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof Player || !(entity instanceof LivingEntity living)) {
                    continue;
                }
                LivingEntity owner = SummonOwnerRules.rulingActor(living, level);
                if (owner != null && owner != entity) {
                    ownedBy.computeIfAbsent(owner.getUUID(), key -> new ArrayList<>()).add(entity);
                }
            }
        }

        Deque<UUID> queue = new ArrayDeque<>();
        for (Entity entity : toRemove) {
            queue.add(entity.getUUID());
        }
        while (!queue.isEmpty() && toRemove.size() < MAX_REMOVED) {
            UUID ownerId = queue.poll();
            for (Entity child : ownedBy.getOrDefault(ownerId, List.of())) {
                if (child instanceof Player || child.isRemoved()) {
                    continue;
                }
                if (toRemove.add(child)) {
                    queue.add(child.getUUID());
                }
            }
        }

        // 先保存再移除；剥离乘客避免复原时重复生成
        List<RemovalEntry> entries = new ArrayList<>(toRemove.size());
        for (Entity entity : toRemove) {
            if (entity instanceof Player) {
                continue;
            }
            CompoundTag tag = new CompoundTag();
            entity.save(tag);
            tag.remove("Passengers");
            entries.add(new RemovalEntry(entity.level().dimension(), entity.getUUID(), tag));
            entity.discard();
        }
        LAST_REMOVALS.put(player.getUUID(), entries);
        return entries.size();
    }

    /**
     * 契约兽（妖兽）是否受保护：主人是玩家（含离线，playerdata 存在）或仍存活的实体时保留；
     * 主人已死亡、不存在则视为野生，可被移除。
     */
    private static boolean isPactProtected(Mob mob, MinecraftServer server) {
        UUID ownerId = BeastPacts.owner(mob);
        if (ownerId == null) {
            return false;
        }
        if (isKnownPlayer(server, ownerId)) {
            return true;
        }
        for (ServerLevel level : server.getAllLevels()) {
            Entity ownerEntity = level.getEntity(ownerId);
            if (ownerEntity instanceof LivingEntity living
                    && !living.isDeadOrDying() && !living.isRemoved()) {
                return true;
            }
        }
        return false;
    }

    /** 该 NPC 是否为某位玩家（含离线）的道侣。 */
    private static boolean isPlayerPartner(Mob mob, MinecraftServer server) {
        UUID partnerId = CompanionLedger.get(server).partner(mob.getUUID());
        return partnerId != null && isKnownPlayer(server, partnerId);
    }

    /** UUID 是否属于玩家：在线玩家或存档中存在 playerdata。 */
    private static boolean isKnownPlayer(MinecraftServer server, UUID playerId) {
        if (server.getPlayerList().getPlayer(playerId) != null) {
            return true;
        }
        Path playerData = server.getWorldPath(LevelResource.ROOT)
                .resolve("playerdata").resolve(playerId + ".dat");
        return Files.exists(playerData);
    }

    /**
     * 复原该玩家上一次移除的全部 NPC。
     *
     * @return 复原数量；没有记录时返回 -1
     */
    public static int restoreLast(ServerPlayer player) {
        List<RemovalEntry> entries = LAST_REMOVALS.remove(player.getUUID());
        if (entries == null || entries.isEmpty()) {
            return -1;
        }
        int restored = 0;
        for (RemovalEntry entry : entries) {
            ServerLevel level = player.server.getLevel(entry.dimension());
            if (level == null) {
                continue;
            }
            EntityType<?> type = EntityType.byString(entry.tag().getString("id")).orElse(null);
            if (type == null) {
                continue;
            }
            Entity entity = type.create(level);
            if (entity == null) {
                continue;
            }
            try {
                entity.load(entry.tag());
            } catch (RuntimeException e) {
                continue;
            }
            // 保留原 UUID，保证驯服/契约/召唤的主人引用仍然有效
            entity.setUUID(entry.uuid());
            entity.getPersistentData().putBoolean(RESTORE_PASS_TAG, true);
            boolean added = level.addFreshEntity(entity);
            if (added) {
                entity.getPersistentData().remove(RESTORE_PASS_TAG);
                restored++;
            }
        }
        return restored;
    }

    @SubscribeEvent
    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            LAST_REMOVALS.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        LAST_REMOVALS.clear();
    }

    private record RemovalEntry(ResourceKey<Level> dimension, UUID uuid, CompoundTag tag) {
    }
}
