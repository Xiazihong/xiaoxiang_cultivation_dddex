package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.block.formation.PersonalSpiritShieldBarrierBlock;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让玩家放置方块时把灵盾隐藏方块视为可替换。
 *
 * <p>灵盾屏障的 {@code canBeReplaced(BlockState, Fluid)} 固定返回 false，
 * 而方块放置走的是 {@code BlockBehaviour#canBeReplaced(BlockState, BlockPlaceContext)}，
 * 默认依赖 {@code replaceable} 属性（同样为 false）。于是棺木这类多方块结构
 * 只要放置范围内有一格是灵盾方块，整次放置就会失败。
 *
 * <p>灵盾对玩家本身已是可穿行状态，这里只对“玩家放置”把灵盾方块视为空气，
 * 使放置照常进行；投掷物、生物、其他系统仍走原判定，宗门护宗大阵等其它屏障不受影响。
 */
@Mixin(BlockBehaviour.class)
public abstract class BlockBehaviourMixin {
    @Inject(
        method = "canBeReplaced(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/item/context/BlockPlaceContext;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void xdd$allowPlaceThroughSpiritShield(BlockState state, BlockPlaceContext context,
                                                  CallbackInfoReturnable<Boolean> callback) {
        if (state.getBlock() instanceof PersonalSpiritShieldBarrierBlock
                && context.getPlayer() instanceof Player
                && XddConfig.enabled(XddFeature.SHIELD_PASSABLE)) {
            callback.setReturnValue(true);
        }
    }
}
