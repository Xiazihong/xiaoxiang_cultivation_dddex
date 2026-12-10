package com.dddex.xiaoxiang.client;

import com.dddex.xiaoxiang.client.screen.XddPersonnelScreen;
import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.network.PersonnelRosterRequestPacket;
import com.dddex.xiaoxiang.network.XddNetwork;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;

/**
 * 人员管理界面的客户端入口与响应处理。
 */
public final class XddPersonnelClient {
    private static UUID pending;
    private static Screen origin;

    private XddPersonnelClient() {
    }

    public static void requestRoster() {
        if (!XddConfig.enabled(XddFeature.PERSONNEL_UI)) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        origin = minecraft.screen;
        pending = UUID.randomUUID();
        XddNetwork.CHANNEL.sendToServer(new PersonnelRosterRequestPacket(pending));
    }

    public static void receive(UUID requestId, CompoundTag data) {
        if (pending == null || !pending.equals(requestId)) {
            return;
        }
        pending = null;
        Minecraft minecraft = Minecraft.getInstance();
        Screen back = origin != null ? origin : minecraft.screen;
        origin = null;
        if (minecraft.player != null && data != null) {
            minecraft.setScreen(new XddPersonnelScreen(data, back));
        }
    }
}
