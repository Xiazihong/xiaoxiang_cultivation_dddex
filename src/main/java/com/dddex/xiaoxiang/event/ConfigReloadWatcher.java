package com.dddex.xiaoxiang.event;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.dddex.xiaoxiang.config.XddConfig;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 配置文件变化兜底监听。
 *
 * <p>Forge 自带的 FileWatcher 在部分编辑器“替换式保存”下可能漏掉事件，
 * 这里每 2 秒检查一次文件时间戳，发现变化才重新加载，开销可以忽略。
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class ConfigReloadWatcher {
    private ConfigReloadWatcher() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            XddConfig.pollFileChange();
        }
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            XddConfig.pollFileChange();
        }
    }
}
