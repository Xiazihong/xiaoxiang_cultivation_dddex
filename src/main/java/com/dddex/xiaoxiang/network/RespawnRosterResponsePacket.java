package com.dddex.xiaoxiang.network;

import com.dddex.xiaoxiang.client.XddRespawnClient;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端下发：宗门阵亡重生中的 NPC 成员名单。
 */
public record RespawnRosterResponsePacket(CompoundTag data) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeNbt(this.data);
    }

    public static RespawnRosterResponsePacket decode(FriendlyByteBuf buf) {
        CompoundTag tag = buf.readNbt();
        return new RespawnRosterResponsePacket(tag == null ? new CompoundTag() : tag);
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> XddRespawnClient.receive(this.data)));
        context.setPacketHandled(true);
    }
}
