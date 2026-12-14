package com.dddex.xiaoxiang.mixin;

import com.xiaoxiang.cultivation.block.CoffinPicking;
import com.xiaoxiang.cultivation.client.VoraciousGulpClient;
import com.xiaoxiang.cultivation.item.HumanBloodEssenceItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.client.event.InputEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 狼吞虎咽启用时，蹲下持人族精血右键棺木仍交给棺木交互处理。
 *
 * <p>原模组的吞噬输入会抢先取消使用键，导致棺木收不到喂养请求；
 * 这里在蹲下、持人族精血且准星指向棺木时跳过吞噬拦截。
 */
@Mixin(value = VoraciousGulpClient.class, remap = false)
public abstract class VoraciousGulpClientMixin {
    @Inject(method = "input", at = @At("HEAD"), cancellable = true)
    private static void xdd$allowCoffinFeeding(InputEvent.InteractionKeyMappingTriggered event,
                                               CallbackInfo callback) {
        if (!event.isUseItem()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null || !player.isShiftKeyDown()) {
            return;
        }
        if (!(player.getItemInHand(event.getHand()).getItem() instanceof HumanBloodEssenceItem)) {
            return;
        }
        if (CoffinPicking.pick(player, minecraft.getFrameTime()).isEmpty()) {
            return;
        }
        callback.cancel();
    }
}
