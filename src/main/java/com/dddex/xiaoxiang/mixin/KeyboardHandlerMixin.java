package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 屏蔽原版写死的 Ctrl+B“切换复述功能”快捷键。
 *
 * <p>1.20.1 的复述快捷键不是 KeyMapping，无法在“选项 → 控制”里解绑；
 * 只要文本转语音库可用，按 Ctrl+B 就会在“关闭/全部/聊天/系统”之间循环切换。
 * 这里在 keyPress 入口直接取消该组合键，行为与“解绑”一致，且不产生提示音或 Toast。
 * 仅客户端生效（mixin 配置的 client 段），不影响服务端逻辑。
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void xdd$blockNarratorHotkey(
            long window, int key, int scancode, int action, int modifiers, CallbackInfo callback
    ) {
        if (!XddConfig.enabled(XddFeature.NARRATOR_HOTKEY_BLOCK)) {
            return;
        }
        // action != 0 对应按下与长按重复，与原版复述切换条件一致
        if (action == 0 || key != GLFW.GLFW_KEY_B || !Screen.hasControlDown()) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!minecraft.getNarrator().isActive()) {
            return;
        }
        // 原版在输入框可消费输入时不切换复述，这里保持一致，避免影响输入框内的 Ctrl+B
        Screen screen = minecraft.screen;
        if (screen != null && screen.getFocused() instanceof EditBox editBox && editBox.canConsumeInput()) {
            return;
        }
        callback.cancel();
    }
}
