package com.dddex.xiaoxiang.config;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 功能开关的统一校验入口：禁用时发送提示并阻止后续逻辑。
 */
public final class FeatureGuard {
    private static final String DISABLED_KEY =
            "command.xiaoxiang_cultivation_dddex.feature.disabled";

    private FeatureGuard() {
    }

    public static boolean allow(CommandSourceStack source, XddFeature feature) {
        if (XddConfig.enabled(feature)) {
            return true;
        }
        source.sendFailure(Component.translatable(DISABLED_KEY,
                Component.translatable(feature.labelKey())));
        return false;
    }

    public static boolean allow(ServerPlayer player, XddFeature feature) {
        if (XddConfig.enabled(feature)) {
            return true;
        }
        if (player != null) {
            player.displayClientMessage(Component.translatable(DISABLED_KEY,
                    Component.translatable(feature.labelKey())), false);
        }
        return false;
    }
}
