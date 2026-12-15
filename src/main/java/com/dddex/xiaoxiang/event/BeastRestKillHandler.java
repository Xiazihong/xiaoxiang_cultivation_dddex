package com.dddex.xiaoxiang.event;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.xiaoxiang.cultivation.cultivation.yuling.BeastCare;
import com.xiaoxiang.cultivation.cultivation.yuling.BeastPacts;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 自动处理主人已死亡的非玩家契兽。
 *
 * <p>等价于原 /xdd killBeast 的完整判定：必须是有契约主人的休眠契兽，
 * 且主人不是真实玩家、主人已死亡或不在世界中，避免误伤玩家宠物。
 *
 * <p>判定时机有两处：契兽刚进入休眠时，以及主人死亡之后。
 * 前者覆盖“击杀时主人已死”，后者覆盖“先打进休眠、之后主人才死”，
 * 避免沉睡中的契兽因休眠保护长期保持无敌。
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class BeastRestKillHandler {
    private BeastRestKillHandler() {
    }

    /** 契兽刚进入休眠：延后 1 tick，等原模组完成休眠状态写入后再判定。 */
    public static void onEnterRest(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || mob.isRemoved()) {
            return;
        }
        MinecraftServer server = level.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> killIfEligible(mob)));
    }

    /**
     * 主人死亡后补做一次判定。
     *
     * <p>原模组会把 NPC 死亡取消并转为亡魂状态，因此需要 receiveCanceled 与 LOWEST，
     * 确保在死亡流程完全结算后再检查；保命效果救回的死亡在下一 tick 时主人仍存活，不会误杀。
     */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onOwnerDeath(LivingDeathEvent event) {
        Entity entity = event.getEntity();
        if (!(entity instanceof LivingEntity owner) || !(owner.level() instanceof ServerLevel level)) {
            return;
        }
        // 快速过滤：绝大多数死亡事件的主体都不是契兽主人
        MinecraftServer server = level.getServer();
        UUID ownerId = owner.getUUID();
        if (BeastPacts.get(level).count(ownerId) <= 0) {
            return;
        }
        server.tell(new TickTask(server.getTickCount() + 1,
                () -> killOwnedRestingBeasts(server, ownerId)));
    }

    /** 对主人名下的所有已加载契兽重新做一次击杀判定（内部会再次确认主人确实死亡）。 */
    private static void killOwnedRestingBeasts(MinecraftServer server, UUID ownerId) {
        for (UUID petId : BeastPacts.get(server.overworld()).pets(ownerId)) {
            for (ServerLevel level : server.getAllLevels()) {
                Entity pet = level.getEntity(petId);
                if (pet instanceof Mob mob) {
                    killIfEligible(mob);
                    break;
                }
            }
        }
    }

    private static void killIfEligible(Mob mob) {
        if (mob.isRemoved() || mob.isDeadOrDying() || !(mob.level() instanceof ServerLevel level)) {
            return;
        }
        // 条件 1：必须是契约兽（有主人）且正处于休眠状态
        UUID owner = BeastPacts.owner(mob);
        if (owner == null || !BeastCare.sleeping(mob)) {
            return;
        }
        MinecraftServer server = level.getServer();
        // 条件 2：主人是真实玩家（playerdata 存档存在）时不处理
        Path ownerData = server.getWorldPath(LevelResource.ROOT)
                .resolve("playerdata").resolve(owner + ".dat");
        if (Files.exists(ownerData)) {
            return;
        }
        // 条件 3：主人已死亡（主人实体不存在、处于死亡状态或已化为亡魂）
        if (!isOwnerDead(server, owner)) {
            return;
        }
        // genericKill 属于 BYPASSES_INVULNERABILITY，可绕过休眠保护真正击杀
        mob.kill();
    }

    /**
     * 主人是否已死亡：遍历所有维度，存在仍存活（且未化为亡魂）的主人实体则视为未死亡。
     * 主人在其他维度存活时不应误杀其契兽。
     */
    private static boolean isOwnerDead(MinecraftServer server, UUID ownerId) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity owner = level.getEntity(ownerId);
            if (owner == null || owner.isRemoved()) {
                continue;
            }
            if (owner instanceof LivingEntity living) {
                if (living.isDeadOrDying()
                        || living instanceof WanderingCultivatorEntity npc && npc.isNpcSoulState()) {
                    return true;
                }
                return false;
            }
        }
        return true;
    }
}
