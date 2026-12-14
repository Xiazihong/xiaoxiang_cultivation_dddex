package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.sect.BoneReclaimHandler;
import com.dddex.xiaoxiang.sect.XddBoneExpiry;
import com.xiaoxiang.cultivation.block.BoneRemainsBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 持久化骸骨到期时间，保证重启后仍按原计划回收。
 */
@Mixin(BoneRemainsBlockEntity.class)
public abstract class BoneRemainsBlockEntityMixin implements XddBoneExpiry {
    @Unique
    private long xdd$expireAt;

    @Override
    public long xddExpireAt() {
        return this.xdd$expireAt;
    }

    @Override
    public void xddSetExpireAt(long expireAt) {
        this.xdd$expireAt = expireAt;
    }

    @Inject(method = "<init>(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
            at = @At("TAIL"), remap = false)
    private void xdd$track(BlockPos pos, BlockState state, CallbackInfo callback) {
        BoneReclaimHandler.track((BoneRemainsBlockEntity) (Object) this);
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void xdd$saveExpiry(CompoundTag tag, CallbackInfo callback) {
        tag.putLong("XddBoneExpireAt", this.xdd$expireAt);
    }

    @Inject(method = "load", at = @At("TAIL"))
    private void xdd$loadExpiry(CompoundTag tag, CallbackInfo callback) {
        if (tag.contains("XddBoneExpireAt")) {
            this.xdd$expireAt = tag.getLong("XddBoneExpireAt");
        }
    }
}
