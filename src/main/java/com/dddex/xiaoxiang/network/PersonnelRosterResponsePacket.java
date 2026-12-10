package com.dddex.xiaoxiang.network;

import com.dddex.xiaoxiang.client.XddPersonnelClient;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkEvent;

/**
 * 服务端返回的人员名册。
 */
public record PersonnelRosterResponsePacket(UUID requestId, CompoundTag data) {
    public void encode(FriendlyByteBuf buf) {
        buf.writeUUID(this.requestId);
        buf.writeNbt(this.data);
    }

    public static PersonnelRosterResponsePacket decode(FriendlyByteBuf buf) {
        return new PersonnelRosterResponsePacket(buf.readUUID(), buf.readNbt());
    }

    public void handle(Supplier<NetworkEvent.Context> supplier) {
        NetworkEvent.Context context = supplier.get();
        context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                () -> () -> XddPersonnelClient.receive(this.requestId, this.data)));
        context.setPacketHandled(true);
    }
}
