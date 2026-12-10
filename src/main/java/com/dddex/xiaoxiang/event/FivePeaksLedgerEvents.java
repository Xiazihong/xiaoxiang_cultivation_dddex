package com.dddex.xiaoxiang.event;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.data.FivePeaksLedger;
import com.xiaoxiang.cultivation.entity.FivePeaksSealEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/**
 * 捕获“五岳镇天”实体完成融合的时机，把实际留下的山峰方块写入 {@link FivePeaksLedger}。
 *
 * <p>实体进入 COMPLETED 后还会保留 2 tick 才 discard，服务端 LevelTickEvent.END
 * 阶段一定能读到，因此不依赖 EntityLeaveLevelEvent 的触发顺序。
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class FivePeaksLedgerEvents {
    /** 只跟踪服务端加载中的五岳镇天实体，正常情况下数量为个位数。 */
    private static final Set<FivePeaksSealEntity> TRACKED = new HashSet<>();

    private FivePeaksLedgerEvents() {
    }

    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!XddConfig.enabled(XddFeature.FIVE_PEAKS_LEDGER)) {
            return;
        }
        if (event.getLevel() instanceof ServerLevel && event.getEntity() instanceof FivePeaksSealEntity seal) {
            TRACKED.add(seal);
        }
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (!XddConfig.enabled(XddFeature.FIVE_PEAKS_LEDGER)) {
            return;
        }
        if (event.phase != TickEvent.Phase.END
                || !(event.level instanceof ServerLevel level)
                || TRACKED.isEmpty()) {
            return;
        }
        FivePeaksLedger ledger = null;
        for (Iterator<FivePeaksSealEntity> iterator = TRACKED.iterator(); iterator.hasNext(); ) {
            FivePeaksSealEntity seal = iterator.next();
            if (seal.isRemoved()) {
                iterator.remove();
                continue;
            }
            if (seal.level() != level) {
                continue;
            }
            if (seal.phase() != FivePeaksSealEntity.Phase.COMPLETED) {
                continue;
            }
            if (ledger == null) {
                ledger = FivePeaksLedger.get(level);
            }
            ledger.record(level, seal);
            iterator.remove();
        }
    }

    /**
     * 兜底：实体因完成融合被 discard 时补记一次，覆盖重启后实体重新加载、
     * 未被 EntityJoinLevelEvent 跟踪到的极端情况；区块卸载不算完成，直接跳过。
     */
    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!XddConfig.enabled(XddFeature.FIVE_PEAKS_LEDGER)) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)
                || !(event.getEntity() instanceof FivePeaksSealEntity seal)) {
            return;
        }
        TRACKED.remove(seal);
        if (seal.getRemovalReason() == Entity.RemovalReason.UNLOADED_TO_CHUNK
                || seal.phase() != FivePeaksSealEntity.Phase.COMPLETED) {
            return;
        }
        FivePeaksLedger.get(level).record(level, seal);
    }

    @SubscribeEvent
    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            TRACKED.removeIf(seal -> seal.isRemoved() || seal.level() == level);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        TRACKED.clear();
    }
}
