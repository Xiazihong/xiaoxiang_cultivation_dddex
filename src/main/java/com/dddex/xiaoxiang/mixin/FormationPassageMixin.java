package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.block.formation.FormationPassage;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 阵法通行判定补上“本宗成员放行”。
 *
 * <p>基础模组只按 {@code dome.sect} 判断成员身份，而该字段只对世界生成的宗门填充，
 * 玩家自建宗门的护宗大阵阵核永远为空，导致本宗成员被自家护罩、迷宫阵拦下。
 * 这里在返回前补充“成员所属宗门拥有该阵核所在领地”的判断。
 */
@Mixin(FormationPassage.class)
public abstract class FormationPassageMixin {
    @Inject(method = "mayPass", at = @At("RETURN"), cancellable = true, remap = false)
    private static void xdd$allowSectMember(Entity entity, Level level, BlockPos corePos,
            CallbackInfoReturnable<Boolean> cir) {
        if (!XddConfig.enabled(XddFeature.FORMATION_FRIENDLY)) {
            return;
        }
        if (cir.getReturnValue() || entity == null || corePos == null || !(level instanceof ServerLevel server)) {
            return;
        }
        SectSavedData data = SectSavedData.get(server);
        String memberSect = data.sectIdOf(entity);
        if (memberSect != null && data.sectsContaining274(server, corePos).contains(memberSect)) {
            cir.setReturnValue(true);
        }
    }
}
