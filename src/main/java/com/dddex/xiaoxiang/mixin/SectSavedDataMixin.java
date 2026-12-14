package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.sect.CrossDimensionInvite;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 允许跨维度邀请 NPC 加入本宗。
 *
 * <p>原版 {@code canAdmitApplicant} 的第一处 {@code String.equals} 是
 * “宗门所属维度 == 被邀请者所在维度”的判断，离开宗门维度后邀请必然失败。
 * 只有在一次邀请调用期间 {@link CrossDimensionInvite} 置位时才跳过该判断，
 * 其余准入条件（住所容量、权限、距离、视线、是否已有宗门等）保持原样。
 */
@Mixin(SectSavedData.class)
public abstract class SectSavedDataMixin {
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
}
