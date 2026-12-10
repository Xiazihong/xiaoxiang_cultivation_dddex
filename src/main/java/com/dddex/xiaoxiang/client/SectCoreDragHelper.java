package com.dddex.xiaoxiang.client;

import com.xiaoxiang.cultivation.network.EditSectTerritoryPacket;
import com.xiaoxiang.cultivation.network.ModNetwork;
import com.xiaoxiang.cultivation.network.RequestSectCorePacket;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.function.LongConsumer;

/**
 * 宗门领地拖拽批量操作的客户端队列。
 *
 * <p>拖动时只收集区块，松开后按原版服务端限制（每 4 tick 允许一次领地编辑）逐个提交，
 * 复用原版 {@link EditSectTerritoryPacket}，因此角色权限、容量、连通性、冲突、
 * 已加载区块等校验全部保持原样，也不会一次性给服务端造成大量计算。
 * 仅客户端使用。
 */
public final class SectCoreDragHelper {
    /** 原版服务端两次编辑间隔至少 4 tick，这里留 1 tick 余量 */
    private static final int SEND_INTERVAL_TICKS = 5;
    /** 等待快照的上限；超过后主动请求刷新 */
    private static final int SNAPSHOT_TIMEOUT_TICKS = 30;

    private static BlockPos core;
    private static String dimension = "";
    private static String sectId = "";
    private static String action = "claim";
    private static long revision;
    private static final LinkedHashSet<Long> pending = new LinkedHashSet<>();
    private static long inFlight = Long.MIN_VALUE;
    private static boolean awaitingSnapshot;
    private static int cooldown;
    private static int waited;
    private static long lastActiveMs;

    private SectCoreDragHelper() {
    }

    public static boolean isEmpty() {
        return core == null;
    }

    public static String action() {
        return action;
    }

    /**
     * 队列排空后才允许开始新的拖拽；排队期间原版快照会重建界面，避免拖拽状态被打断。
     */
    public static boolean canAccept(BlockPos corePos, String id, String act) {
        return core == null;
    }

    /**
     * 提交一次拖拽收集到的区块；队列为空时初始化。
     */
    public static void submit(BlockPos corePos, CompoundTag snapshot, String act, Collection<Long> chunks) {
        if (chunks.isEmpty()) {
            return;
        }
        if (core == null) {
            core = corePos.immutable();
            dimension = snapshot.getString("Dimension");
            sectId = snapshot.getString("Id");
            action = act;
            revision = snapshot.getLong("Revision");
            awaitingSnapshot = false;
            inFlight = Long.MIN_VALUE;
            cooldown = 0;
            waited = 0;
        } else if (!core.equals(corePos) || !sectId.equals(snapshot.getString("Id")) || !action.equals(act)) {
            return;
        }
        pending.addAll(chunks);
        lastActiveMs = System.currentTimeMillis();
    }

    /**
     * 新快照到达（SectCoreScreen.init）时同步权威 revision 并确认在途区块。
     */
    public static void sync(CompoundTag snapshot, BlockPos screenCore) {
        if (core == null) {
            return;
        }
        if (!core.equals(screenCore)) {
            clear();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastActiveMs > 5000L) {
            // 界面关闭太久，丢弃剩余队列，避免下次打开时继续划地
            clear();
            return;
        }
        lastActiveMs = now;

        if (awaitingSnapshot && inFlight != Long.MIN_VALUE) {
            boolean claimed = containsClaim(snapshot, inFlight);
            boolean applied = "claim".equals(action) == claimed;
            if (applied) {
                pending.remove(inFlight);
                inFlight = Long.MIN_VALUE;
                awaitingSnapshot = false;
                waited = 0;
            } else {
                String result = snapshot.getString("Result");
                if (!result.isEmpty() && !"success".equals(result)) {
                    // 服务端明确拒绝（连通/容量/越界等），界面会显示原因
                    clear();
                    return;
                }
                // 超时刷新得到的快照无法确认，允许重新提交队首
                awaitingSnapshot = false;
                inFlight = Long.MIN_VALUE;
                waited = 0;
            }
        }

        revision = snapshot.getLong("Revision");
        if (pending.isEmpty() && inFlight == Long.MIN_VALUE) {
            clear();
        }
    }

    /**
     * 每个客户端 tick 调用：按限流发送队首区块。
     */
    public static void tick() {
        if (core == null) {
            return;
        }
        lastActiveMs = System.currentTimeMillis();
        if (cooldown > 0) {
            cooldown--;
        }
        if (awaitingSnapshot) {
            waited++;
            if (waited == SNAPSHOT_TIMEOUT_TICKS) {
                ModNetwork.CHANNEL.sendToServer(new RequestSectCorePacket(core));
            } else if (waited > SNAPSHOT_TIMEOUT_TICKS * 2) {
                clear();
            }
            return;
        }
        if (pending.isEmpty()) {
            clear();
            return;
        }
        if (cooldown > 0) {
            return;
        }

        long key = pending.iterator().next();
        inFlight = key;
        awaitingSnapshot = true;
        waited = 0;
        cooldown = SEND_INTERVAL_TICKS;
        ModNetwork.CHANNEL.sendToServer(new EditSectTerritoryPacket(
                core, dimension, sectId, revision, action,
                ChunkPos.getX(key), ChunkPos.getZ(key), ""
        ));
    }

    public static void forEachPending(LongConsumer consumer) {
        if (core == null) {
            return;
        }
        for (long key : pending) {
            consumer.accept(key);
        }
    }

    private static boolean containsClaim(CompoundTag snapshot, long key) {
        for (long claim : snapshot.getLongArray("Claims")) {
            if (claim == key) {
                return true;
            }
        }
        return false;
    }

    public static void clear() {
        core = null;
        pending.clear();
        inFlight = Long.MIN_VALUE;
        awaitingSnapshot = false;
        cooldown = 0;
        waited = 0;
        lastActiveMs = 0L;
    }
}
