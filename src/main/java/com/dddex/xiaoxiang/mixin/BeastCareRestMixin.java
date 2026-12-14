package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.event.BeastRestKillHandler;
import com.xiaoxiang.cultivation.cultivation.yuling.BeastCare;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 契兽进入休眠后触发主人死亡判定。
 *
 * <p>原模组只在致死伤害或死亡事件里调用 {@code enterRest}，
 * 在 TAIL 处接入可确保休眠状态已经写入，再由处理器决定是否击杀。
 */
@Mixin(BeastCare.class)
public abstract class BeastCareRestMixin {
    @Inject(method = "enterRest", at = @At("TAIL"), remap = false)
    private static void xdd$killDeadOwnerBeast(Mob mob, CallbackInfo callback) {
        BeastRestKillHandler.onEnterRest(mob);
    }
}
