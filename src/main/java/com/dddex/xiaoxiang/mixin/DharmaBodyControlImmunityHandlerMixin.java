package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.event.DharmaBodyControlImmunityHandler;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 创造模式免疫原模组的控制类法术（水牢、冰封、定身等）：
 * 直接在控制免疫判定的源头返回“免疫”，而不是等控制状态挂上后再清除。
 */
@Mixin(value = DharmaBodyControlImmunityHandler.class, remap = false)
public abstract class DharmaBodyControlImmunityHandlerMixin {
    @Inject(
        method = "isImmune(Lnet/minecraft/world/entity/LivingEntity;Lcom/xiaoxiang/cultivation/event/DharmaBodyControlImmunityHandler$ControlKind;Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"), cancellable = true, remap = false
    )
    private static void xdd$creativeImmune(
        LivingEntity target,
        DharmaBodyControlImmunityHandler.ControlKind kind,
        Entity source,
        CallbackInfoReturnable<Boolean> callback
    ) {
        if (!XddConfig.enabled(XddFeature.CREATIVE_IMMUNITY)) {
            return;
        }
        if (target instanceof Player player && player.isCreative()) {
            callback.setReturnValue(true);
        }
    }

    @Inject(
        method = "isDharmaImmune(Lnet/minecraft/world/entity/LivingEntity;Lcom/xiaoxiang/cultivation/event/DharmaBodyControlImmunityHandler$ControlKind;)Z",
        at = @At("HEAD"), cancellable = true, remap = false
    )
    private static void xdd$creativeDharmaImmune(
        LivingEntity target,
        DharmaBodyControlImmunityHandler.ControlKind kind,
        CallbackInfoReturnable<Boolean> callback
    ) {
        if (!XddConfig.enabled(XddFeature.CREATIVE_IMMUNITY)) {
            return;
        }
        if (target instanceof Player player && player.isCreative()) {
            callback.setReturnValue(true);
        }
    }
}
