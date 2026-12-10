package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.sect.PortalProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 阻止 NPC/妖兽/假玩家破坏正在生效的传送门（原版与修仙模组的传送门）。
 */
@Mixin(Level.class)
public abstract class LevelPortalProtectionMixin {
    @Inject(
            method = "destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;I)Z",
            at = @At("HEAD"),
            cancellable = true
    )
    private void xdd$protectActivePortal(BlockPos pos, boolean dropBlock, Entity breaker, int recursionLeft,
            CallbackInfoReturnable<Boolean> cir) {
        if (!XddConfig.enabled(XddFeature.PORTAL_PROTECTION)) {
            return;
        }
        if (breaker == null || !PortalProtection.breaksAsCreature(breaker)) {
            return;
        }
        Level level = (Level) (Object) this;
        BlockState state = level.getBlockState(pos);
        if (PortalProtection.isActivePortal(level, pos, state)) {
            cir.setReturnValue(false);
        }
    }
}
