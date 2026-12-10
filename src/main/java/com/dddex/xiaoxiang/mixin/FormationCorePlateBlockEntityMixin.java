package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.block.formation.FormationCorePlateBlockEntity;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让本宗成员在自家阵法内被视作友方。
 *
 * <p>基础模组的 {@code isFriendlyToCore} 只认“绑定当前阵盘坐标的令牌”和生成宗门的外交宾客，
 * 玩家自建宗门的令牌锚点是宗门石碑，导致宗主和成员在本宗阵盘上会被禁空、迷宫等阵法压制。
 * 这里在方法入口补充“成员所属宗门拥有该阵盘所在领地”的判断。
 *
 * <p>禁空阵、迷宫阵、护宗大阵护罩伤害、回春阵都复用该方法，因此统一生效。
 */
@Mixin(FormationCorePlateBlockEntity.class)
public abstract class FormationCorePlateBlockEntityMixin {
    @Inject(method = "isFriendlyToCore", at = @At("HEAD"), cancellable = true, remap = false)
    private void xdd$allowSectMember(LivingEntity entity, CallbackInfoReturnable<Boolean> cir) {
        if (!XddConfig.enabled(XddFeature.FORMATION_FRIENDLY)) {
            return;
        }
        FormationCorePlateBlockEntity self = (FormationCorePlateBlockEntity) (Object) this;
        if (!(self.getLevel() instanceof ServerLevel level)) {
            return;
        }
        SectSavedData data = SectSavedData.get(level);
        String memberSect = data.sectIdOf(entity);
        if (memberSect == null) {
            return;
        }
        // 阵盘所在领地归属该成员宗门时放行；避免跨宗领地误判
        if (data.sectsContaining274(level, self.getBlockPos()).contains(memberSect)) {
            cir.setReturnValue(true);
        }
    }
}
