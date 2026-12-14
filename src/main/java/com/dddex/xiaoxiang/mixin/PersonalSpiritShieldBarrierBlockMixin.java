package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.block.formation.PersonalSpiritShieldBarrierBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 关闭灵盾隐藏方块对生物行动的阻挡。
 *
 * <p>注入方块自身的私有判定方法（模组方法不会被重映射）：
 * 除投掷物外，所有实体与无实体上下文都视为可穿过，
 * 因此棺木放出、化骨等空间检查也能正常通过；
 * 箭矢、火球等投掷物仍走原判定，继续由灵盾吸收伤害。
 */
@Mixin(value = PersonalSpiritShieldBarrierBlock.class, remap = false)
public abstract class PersonalSpiritShieldBarrierBlockMixin {
    @Inject(method = "shouldIgnoreForEntity", at = @At("HEAD"), cancellable = true, remap = false)
    private static void xdd$ignoreForNonProjectiles(BlockGetter level, BlockPos pos,
                                                    CollisionContext context,
                                                    CallbackInfoReturnable<Boolean> callback) {
        if (!XddConfig.enabled(XddFeature.SHIELD_PASSABLE)) {
            return;
        }
        Entity entity = context instanceof EntityCollisionContext entityContext
                ? entityContext.getEntity() : null;
        if (!(entity instanceof Projectile)) {
            callback.setReturnValue(true);
        }
    }
}
