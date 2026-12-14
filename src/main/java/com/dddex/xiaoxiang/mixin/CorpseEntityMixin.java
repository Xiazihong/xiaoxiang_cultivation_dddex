package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.block.formation.PersonalSpiritShieldBarrierBlock;
import com.xiaoxiang.cultivation.entity.npc.CorpseEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 提高玩家手动化骨的推进速度，并避免化骨完成时因周围没有空位永久卡住。
 */
@Mixin(CorpseEntity.class)
public abstract class CorpseEntityMixin {
    /** 原版判定阈值固定为 24000 tick，这里按比例换算成配置时长。 */
    @Unique
    private static final double BASE_DECAY_TICKS = 24000.0D;

    @Shadow(remap = false)
    private long createdGameTime;

    @Shadow(remap = false)
    private long lootDisturbedGameTime;

    @Shadow(remap = false)
    private long acceleratedDecayTicks;

    @ModifyConstant(method = "accelerateDecay", constant = @Constant(longValue = 800L), remap = false)
    private long xdd$manualDecayStep(long original) {
        return XddConfig.enabled(XddFeature.CORPSE_DECAY_SPEEDUP) ? 7200L : original;
    }

    /**
     * 用配置秒数替换原版尸体化骨时长。
     *
     * <p>原版：正常 24000 tick（20 分钟），翻动战利品后按 4 倍速（5 分钟）。
     * 这里保留 24000 的判定阈值，把有效年龄按比例换算，
     * 从而让正常/翻动两条路径分别按配置的秒数精确到期；
     * 手动化骨追加的 {@code acceleratedDecayTicks} 不参与缩放。
     */
    @Inject(method = "effectiveDecayAgeTicks(J)J", at = @At("HEAD"),
            cancellable = true, remap = false)
    private void xdd$customDecayTime(long now, CallbackInfoReturnable<Long> callback) {
        if (this.createdGameTime == Long.MIN_VALUE) {
            return;
        }
        int normalSeconds = XddConfig.corpseDecaySeconds();
        int disturbedSeconds = XddConfig.disturbedDecaySeconds();
        if (normalSeconds <= 0 || disturbedSeconds <= 0) {
            return;
        }
        double normalFactor = BASE_DECAY_TICKS / (normalSeconds * 20.0D);
        if (this.lootDisturbedGameTime == Long.MIN_VALUE) {
            long age = Math.max(0L, now - this.createdGameTime);
            callback.setReturnValue((long) (age * normalFactor) + this.acceleratedDecayTicks);
            return;
        }
        double disturbedFactor = BASE_DECAY_TICKS / (disturbedSeconds * 20.0D);
        long disturbedStart = Math.max(this.createdGameTime,
                Math.min(now, this.lootDisturbedGameTime));
        long before = Math.max(0L, disturbedStart - this.createdGameTime);
        long after = Math.max(0L, now - disturbedStart);
        callback.setReturnValue((long) (before * normalFactor + after * disturbedFactor)
                + this.acceleratedDecayTicks);
    }

    /**
     * 原版只检查尸体脚下与头顶，且骸骨头颅所需的相邻位置被占用时会一直重试。
     *
     * <p>这里在原检查基础上扩大到 5×5×5 范围寻找可用位置；
     * 灵盾隐藏方块不再阻挡实体且会自行清理，允许骸骨直接顶替。
     */
    @Inject(method = "findBonePlacement", at = @At("RETURN"), cancellable = true, remap = false)
    private void xdd$fallbackBonePlacement(ServerLevel level, CallbackInfoReturnable<BlockPos> callback) {
        CorpseEntity corpse = (CorpseEntity) (Object) this;
        Direction head = Direction.fromYRot(corpse.getYRot()).getOpposite();
        BlockPos current = callback.getReturnValue();
        // 原方法已找到位置，但相邻头颅位被挡住时同样会永久重试，需要一并校正
        if (current != null && xdd$prepareHead(level, current, head)) {
            return;
        }
        BlockPos origin = current != null ? current : corpse.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(
                origin.offset(-2, -2, -2), origin.offset(2, 2, 2))) {
            if (!xdd$canReplaceBone(level, pos)) {
                continue;
            }
            if (xdd$prepareHead(level, pos, head)) {
                callback.setReturnValue(pos.immutable());
                return;
            }
        }
    }

    /** 骸骨主体允许顶替灵盾隐藏方块。 */
    @Unique
    private static boolean xdd$canReplaceBone(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.canBeReplaced() || state.getBlock() instanceof PersonalSpiritShieldBarrierBlock;
    }

    /**
     * 头颅位置必须是可替换方块；若被灵盾隐藏方块占据则直接移除，
     * 保证原版随后的放置校验能够通过。
     */
    @Unique
    private static boolean xdd$prepareHead(ServerLevel level, BlockPos bonePos, Direction head) {
        BlockPos headPos = bonePos.relative(head);
        BlockState state = level.getBlockState(headPos);
        if (state.canBeReplaced()) {
            return true;
        }
        if (state.getBlock() instanceof PersonalSpiritShieldBarrierBlock) {
            level.removeBlock(headPos, false);
            return true;
        }
        return false;
    }
}
