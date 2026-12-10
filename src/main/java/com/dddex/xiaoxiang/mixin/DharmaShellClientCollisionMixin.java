package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.sect.ShieldPassageRules;
import com.xiaoxiang.cultivation.client.DharmaBodyClientEffects;
import com.xiaoxiang.cultivation.client.DharmaShellClientCollision;
import com.xiaoxiang.cultivation.event.DharmaBodyProtectionGeometry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 同宗门或同队伍的玩家/生物可以穿过友方法身显化的灵盾罩。
 * 只放宽“进入友方灵盾”这一条，敌对单位依然会被灵盾挡住。
 */
@Mixin(value = DharmaShellClientCollision.class, remap = false)
public abstract class DharmaShellClientCollisionMixin {
    private static final double XDD_SHELL_BAND_TOLERANCE = 1.6;

    @Shadow(remap = false)
    private static DharmaBodyProtectionGeometry cachedGeometry(
        Level level, long tick, int entityId, float scale, float yawDegrees, int ageTicks
    ) {
        throw new AssertionError();
    }

    @Shadow(remap = false)
    private static int transitionBucket(int ageTicks) {
        throw new AssertionError();
    }

    @Shadow(remap = false)
    private static double livingCollisionInflation(LivingEntity living) {
        throw new AssertionError();
    }

    @Inject(method = "livingMayPass", at = @At("RETURN"), cancellable = true, remap = false)
    private static void xdd$allowSameSectOrTeam(
        Level level, BlockPos pos, LivingEntity living, CallbackInfoReturnable<Boolean> callback
    ) {
        if (!XddConfig.enabled(XddFeature.SHIELD_PASSAGE)) {
            return;
        }
        // 原版已经允许通行时无需干预
        if (callback.getReturnValueZ() || level == null || pos == null || living == null) {
            return;
        }
        // 创造模式无视所有人释放的灵盾
        if (living instanceof Player player && player.isCreative()) {
            callback.setReturnValue(true);
            return;
        }
        if (!DharmaBodyClientEffects.hasAnyActiveShell()) {
            return;
        }

        Vec3 cellCenter = Vec3.atCenterOf(pos);
        Vec3 livingCenter = living.getBoundingBox().getCenter();
        double inflation = livingCollisionInflation(living);
        long tick = level.getGameTime();
        boolean[] blockedByEnemy = new boolean[]{false};

        DharmaBodyClientEffects.forEachActiveShell(tick, (entityId, scale, yawDegrees, ageTicks) -> {
            if (blockedByEnemy[0] || living.getId() == entityId) {
                return;
            }
            if (!(level.getEntity(entityId) instanceof LivingEntity owner)) {
                // 主人在客户端不可见时保持原版阻挡，避免误放行
                blockedByEnemy[0] = true;
                return;
            }
            DharmaBodyProtectionGeometry geometry = cachedGeometry(
                level, tick, entityId, scale, yawDegrees, transitionBucket(ageTicks)
            );
            if (geometry == null) {
                return;
            }
            boolean onShell = geometry.contains(cellCenter, XDD_SHELL_BAND_TOLERANCE)
                && !geometry.contains(cellCenter, -XDD_SHELL_BAND_TOLERANCE);
            boolean outsideShell = !geometry.contains(livingCenter, inflation);
            if (onShell && outsideShell && !ShieldPassageRules.mayPassShield(living, owner)) {
                blockedByEnemy[0] = true;
            }
        });

        // 所有挡路的灵盾都来自同宗/同队时才放行
        if (!blockedByEnemy[0]) {
            callback.setReturnValue(true);
        }
    }
}
