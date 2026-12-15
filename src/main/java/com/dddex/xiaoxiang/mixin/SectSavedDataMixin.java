package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.sect.CrossDimensionInvite;
import com.dddex.xiaoxiang.sect.SectViewOverride;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 宗门准入与宗门总览的服务端修正。
 *
 * <p>1. {@code canAdmitApplicant}：允许跨维度邀请 NPC 入宗。
 * 原版第一处 {@code String.equals} 是“宗门所属维度 == 被邀请者所在维度”的判断，
 * 离开宗门维度后邀请必然失败；只有在一次邀请调用期间
 * {@link CrossDimensionInvite} 置位时才跳过，其余准入条件保持不变。
 *
 * <p>2. {@code snapshotAtGameTime}：允许按指定宗门 id 生成总览快照。
 * 原版目标宗门只来自对话 NPC 或玩家自己，{@link SectViewOverride} 置位时
 * 用其指定值替换，供 /xdd sectView 打开当前所处宗门。
 */
@Mixin(SectSavedData.class)
public abstract class SectSavedDataMixin {
    /** 原版内部方法：玩家自己登记的宗门 id（可能是 null）。 */
    @Shadow(remap = false)
    private String registeredSectIdFor(ServerPlayer player) {
        throw new AssertionError();
    }

    @Redirect(
        method = "canAdmitApplicant",
        at = @At(
            value = "INVOKE",
            target = "Ljava/lang/String;equals(Ljava/lang/Object;)Z",
            ordinal = 0
        ),
        remap = false
    )
    private boolean xdd$allowCrossDimensionInvite(String self, Object other) {
        if (CrossDimensionInvite.active()) {
            return true;
        }
        return self.equals(other);
    }

    @Redirect(
        method = "snapshotAtGameTime",
        at = @At(
            value = "INVOKE",
            target = "Lcom/xiaoxiang/cultivation/cultivation/sect/SectSavedData;"
                + "registeredSectIdFor(Lnet/minecraft/server/level/ServerPlayer;)Ljava/lang/String;"
        ),
        remap = false
    )
    private String xdd$overrideSnapshotSect(SectSavedData data, ServerPlayer player) {
        String override = SectViewOverride.current();
        return override != null ? override : this.registeredSectIdFor(player);
    }
}
