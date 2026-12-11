package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.sect.SectNpcRespawnHandler;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在原模组把 NPC 死亡转为亡魂之前抓取完整身体快照。
 *
 * <p>原模组的 {@code SoulReaperOrderHandler} 在 {@code LivingDeathEvent} 的 HIGHEST
 * 阶段就会结算死亡战利品并进入亡魂状态，普通事件监听拿不到死亡前状态，
 * 因此必须在 {@code die} 入口提前记录。
 */
@Mixin(WanderingCultivatorEntity.class)
public abstract class WanderingCultivatorDeathMixin {
    @Inject(method = "die", at = @At("HEAD"))
    private void xdd$captureBeforeSoul(DamageSource source, CallbackInfo callback) {
        SectNpcRespawnHandler.captureBeforeDeath((WanderingCultivatorEntity) (Object) this);
    }
}
