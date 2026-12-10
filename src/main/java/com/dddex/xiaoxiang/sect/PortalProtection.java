package com.dddex.xiaoxiang.sect;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.realmgate.RealmGateBlock;
import com.xiaoxiang.cultivation.realmgate.RealmGateCore;
import com.xiaoxiang.cultivation.realmgate.RealmGateFrameBlock;
import com.xiaoxiang.cultivation.transport.TransportPortalBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 传送门保护：禁止生物（NPC/妖兽/假玩家）破坏正在生效的传送门方块。
 *
 * <p>所有传送门都按“当前是否生效”判断，而不是简单禁止方块：
 * 原版传送门、修仙模组传送阵/升降阵、跨界门（界门核心 + 青玉界门石）均只在生效状态受保护。
 */
@Mod.EventBusSubscriber(modid = "xiaoxiang_cultivation_dddex")
public final class PortalProtection {
    /** 跨界门最大跨度 64 格，核心可能距离方块 4 个区块，留一格余量。 */
    private static final int GATE_CHUNK_SCAN = 5;

    private PortalProtection() {
    }

    /** 生物爆炸同样不能破坏生效中的传送门。 */
    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!XddConfig.enabled(XddFeature.PORTAL_PROTECTION)) {
            return;
        }
        Entity actor = event.getExplosion().getIndirectSourceEntity();
        if (actor == null || !breaksAsCreature(actor)) {
            return;
        }
        Level level = event.getLevel();
        event.getAffectedBlocks().removeIf(pos -> isActivePortal(level, pos, level.getBlockState(pos)));
    }

    /** 是否为正在生效的传送门方块。 */
    public static boolean isActivePortal(Level level, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.NETHER_PORTAL || block == Blocks.END_PORTAL || block == Blocks.END_GATEWAY) {
            return true;
        }
        if (block instanceof TransportPortalBlock) {
            // 只有绑定阵盘且传送/升降阵法生效时才视为“正在使用”
            return TransportPortalBlock.plate(level, pos, state) != null;
        }
        if (block instanceof RealmGateBlock || block instanceof RealmGateFrameBlock) {
            // 界门核心自身状态为激活，或其属于某个已激活界门的门框
            return state.getValue(RealmGateBlock.ACTIVE)
                    || (level instanceof ServerLevel server && belongsToActiveGate(server, pos));
        }
        return false;
    }

    /** 破坏方是否为非玩家生物：模组 NPC 用假玩家执行劳动，同样按 NPC 处理。 */
    public static boolean breaksAsCreature(Entity breaker) {
        return breaker instanceof FakePlayer || breaker instanceof Mob;
    }

    /**
     * 判断界门方块是否属于某个已激活的界门。
     * 只扫描附近已加载区块中的界门核心，不额外加载区块。
     */
    private static boolean belongsToActiveGate(ServerLevel level, BlockPos pos) {
        ChunkPos center = new ChunkPos(pos);
        Vec3 centerPos = Vec3.atCenterOf(pos);
        for (int dx = -GATE_CHUNK_SCAN; dx <= GATE_CHUNK_SCAN; dx++) {
            for (int dz = -GATE_CHUNK_SCAN; dz <= GATE_CHUNK_SCAN; dz++) {
                LevelChunk chunk = level.getChunkSource().getChunk(center.x + dx, center.z + dz, false);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity blockEntity : chunk.getBlockEntities().values()) {
                    if (blockEntity instanceof RealmGateCore core
                            && core.active
                            && core.region != null
                            && core.region.bounds(core.getBlockPos()).contains(centerPos)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
