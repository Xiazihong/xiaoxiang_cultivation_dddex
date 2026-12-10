package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.sect.ShieldPassageRules;
import com.xiaoxiang.cultivation.entity.summon.SummonOwnerRules;
import com.xiaoxiang.cultivation.event.PersonalSpiritShieldHandler;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 服务端同步放宽灵盾方块碰撞：同宗门/同队伍的生物可以进入友方灵盾罩。
 * 客户端由 DharmaShellClientCollisionMixin 同步放开。
 */
@Mixin(value = PersonalSpiritShieldHandler.class, remap = false)
public abstract class PersonalSpiritShieldHandlerMixin {
    @Inject(method = "livingMayPassPersonalShield", at = @At("RETURN"), cancellable = true, remap = false)
    private static void xdd$allowSameSectOrTeam(
        Level level, BlockPos pos, LivingEntity living, CallbackInfoReturnable<Boolean> callback
    ) {
        if (!XddConfig.enabled(XddFeature.SHIELD_PASSAGE)) {
            return;
        }
        if (callback.getReturnValueZ() || !(level instanceof ServerLevel serverLevel) || pos == null || living == null) {
            return;
        }
        // 创造模式无视所有人释放的灵盾，直接放行
        if (living instanceof Player player && player.isCreative()) {
            callback.setReturnValue(true);
            return;
        }

        List<LivingEntity> owners = ShieldPassageRules.claimingOwners(serverLevel, pos);
        if (owners.isEmpty()) {
            return;
        }
        LivingEntity actor = SummonOwnerRules.rulingActor(living, serverLevel);
        if (actor == null) {
            actor = living;
        }
        for (LivingEntity owner : owners) {
            // 只要该方块还被敌对盾主的灵盾占据，就保持原版阻挡
            if (!ShieldPassageRules.mayPassShield(actor, owner)) {
                return;
            }
        }
        callback.setReturnValue(true);
    }
}
