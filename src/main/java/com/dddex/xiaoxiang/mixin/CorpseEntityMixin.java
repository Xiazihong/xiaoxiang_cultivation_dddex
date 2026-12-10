package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.entity.npc.CorpseEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * 提高玩家手动化骨的推进速度。
 *
 * <p>原版每次点击只累加 800 tick（800 / 24000 ≈ 3.33%），改为 7200 tick（30%）。
 * 只改加速常量，其他校验（视线、冷却、距离）仍由原方法处理。
 */
@Mixin(CorpseEntity.class)
public abstract class CorpseEntityMixin {
    @ModifyConstant(method = "accelerateDecay", constant = @Constant(longValue = 800L), remap = false)
    private long xdd$manualDecayStep(long original) {
        return XddConfig.enabled(XddFeature.CORPSE_DECAY_SPEEDUP) ? 7200L : original;
    }
}
