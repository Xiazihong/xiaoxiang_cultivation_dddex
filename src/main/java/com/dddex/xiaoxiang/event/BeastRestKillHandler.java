package com.dddex.xiaoxiang.event;

import com.xiaoxiang.cultivation.cultivation.yuling.BeastCare;
import com.xiaoxiang.cultivation.cultivation.yuling.BeastPacts;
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

/**
 * 契兽进入休眠时自动处理主人已死亡的非玩家契兽。
 *
 * <p>等价于原 /xdd killBeast 的完整判定：必须是有契约主人的休眠契兽，
 * 且主人不是真实玩家、主人已死亡或不在世界中，避免误伤玩家宠物。
 */
public final class BeastRestKillHandler {
    private BeastRestKillHandler() {
    }

    public static void onEnterRest(Mob mob) {
        if (!(mob.level() instanceof ServerLevel level) || mob.isRemoved()) {
            return;
        }
        MinecraftServer server = level.getServer();
        // 延后 1 tick，等原模组完成休眠状态写入，再用 genericKill 绕过休眠保护
        server.tell(new TickTask(server.getTickCount() + 1, () -> killIfEligible(mob)));
    }

    private static void killIfEligible(Mob mob) {
        if (mob.isRemoved() || mob.isDeadOrDying() || !(mob.level() instanceof ServerLevel level)) {
            return;
        }
        // 条件 1：必须是契约兽（有主人）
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
        // 条件 3：主人已死亡（主人实体不存在或处于死亡状态）
        Entity ownerEntity = level.getEntity(owner);
        boolean ownerDead = ownerEntity == null
                || ownerEntity instanceof LivingEntity living && living.isDeadOrDying();
        if (!ownerDead) {
            return;
        }
        // genericKill 属于 BYPASSES_INVULNERABILITY，可绕过休眠保护真正击杀
        mob.kill();
    }
}
