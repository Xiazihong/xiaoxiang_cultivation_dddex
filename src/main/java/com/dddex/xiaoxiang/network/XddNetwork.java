package com.dddex.xiaoxiang.network;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

/**
 * 附属模组的网络通道。
 *
 * <p>只承载附属自定义的请求包；协议版本固定，客户端与服务端不一致时由 Forge 拒绝连接，
 * 避免新旧版本互发结构不同的包。
 */
public final class XddNetwork {
    private static final String PROTOCOL_VERSION = "3";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
        ResourceLocation.fromNamespaceAndPath(XiaoxiangCultivationDddex.MODID, "main"),
        () -> PROTOCOL_VERSION,
        PROTOCOL_VERSION::equals,
        PROTOCOL_VERSION::equals
    );

    private static boolean registered;

    private XddNetwork() {
    }

    /** 在模组构造阶段调用，重复调用无副作用。 */
    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        CHANNEL.registerMessage(
            0,
            InviteNpcToSectPacket.class,
            InviteNpcToSectPacket::encode,
            InviteNpcToSectPacket::decode,
            InviteNpcToSectPacket::handle
        );
        CHANNEL.registerMessage(
            1,
            PersonnelRosterRequestPacket.class,
            PersonnelRosterRequestPacket::encode,
            PersonnelRosterRequestPacket::decode,
            PersonnelRosterRequestPacket::handle
        );
        CHANNEL.registerMessage(
            2,
            PersonnelRosterResponsePacket.class,
            PersonnelRosterResponsePacket::encode,
            PersonnelRosterResponsePacket::decode,
            PersonnelRosterResponsePacket::handle
        );
        CHANNEL.registerMessage(
            3,
            ForceTeleportMembersPacket.class,
            ForceTeleportMembersPacket::encode,
            ForceTeleportMembersPacket::decode,
            ForceTeleportMembersPacket::handle
        );
        CHANNEL.registerMessage(
            4,
            RespawnRosterRequestPacket.class,
            RespawnRosterRequestPacket::encode,
            RespawnRosterRequestPacket::decode,
            RespawnRosterRequestPacket::handle
        );
        CHANNEL.registerMessage(
            5,
            RespawnRosterResponsePacket.class,
            RespawnRosterResponsePacket::encode,
            RespawnRosterResponsePacket::decode,
            RespawnRosterResponsePacket::handle
        );
    }
}
