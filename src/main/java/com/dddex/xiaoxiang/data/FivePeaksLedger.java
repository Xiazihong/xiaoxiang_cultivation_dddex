package com.dddex.xiaoxiang.data;

import com.mojang.logging.LogUtils;
import com.xiaoxiang.cultivation.entity.FivePeaksSealEntity;
import com.xiaoxiang.cultivation.entity.FivePeaksSealShape;
import it.unimi.dsi.fastutil.bytes.ByteArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 按维度记录“五岳镇天”实际生成的山峰方块，供 /xdd clearPeaks 清理。
 *
 * <p>只在实体完成融合时记录“当前方块仍等于山峰材质”的位置：被保护地形挡住、
 * 未实际放置、或玩家已经改动的方块都不会进入账本。
 */
public final class FivePeaksLedger extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String DATA_NAME = "xiaoxiang_dddex_five_peaks";
    /** 最多保留的山峰记录数，超出后按插入顺序淘汰最旧记录。 */
    private static final int MAX_CASTS = 64;
    /** 单座山峰最多记录的方块数：中央峰 12000 + 裙边 3072，留出余量。 */
    private static final int MAX_POSITIONS_PER_CAST = 20000;

    public static final byte MATERIAL_DEEPSLATE = 0;
    public static final byte MATERIAL_TUFF = 1;
    public static final byte MATERIAL_STONE = 2;

    private final Map<UUID, CastRecord> casts = new LinkedHashMap<>();

    private FivePeaksLedger() {
    }

    public static FivePeaksLedger get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                FivePeaksLedger::load, FivePeaksLedger::new, DATA_NAME);
    }

    public boolean hasCast(UUID id) {
        return this.casts.containsKey(id);
    }

    /**
     * 记录实体完成融合后实际留下的山峰方块；同一实体只记录一次。
     */
    public void record(ServerLevel level, FivePeaksSealEntity seal) {
        UUID id = seal.getUUID();
        if (this.casts.containsKey(id)) {
            return;
        }
        BlockPos anchor = seal.anchorBlock();
        int baseY = seal.landingBaseY();
        int visualSeed = seal.visualSeed();
        int peakIndex = seal.peakIndex();
        LongArrayList positions = new LongArrayList();
        ByteArrayList materials = new ByteArrayList();

        for (FivePeaksSealShape.MountainBlock block : seal.shapePlan().blocks()) {
            if (positions.size() >= MAX_POSITIONS_PER_CAST) {
                break;
            }
            collect(level, anchor, baseY, block.localPos(), block.state(), positions, materials);
        }
        for (BlockPos local : seal.skirtRows()) {
            if (positions.size() >= MAX_POSITIONS_PER_CAST) {
                break;
            }
            collect(level, anchor, baseY, local,
                    FivePeaksSealShape.skirtState(visualSeed, peakIndex, local), positions, materials);
        }
        if (positions.isEmpty()) {
            return;
        }

        while (this.casts.size() >= MAX_CASTS) {
            Iterator<UUID> iterator = this.casts.keySet().iterator();
            if (!iterator.hasNext()) {
                break;
            }
            UUID oldest = iterator.next();
            iterator.remove();
            LOGGER.warn("五岳镇天记录已超过 {} 座上，淘汰最旧记录 {}；如需保留请先执行 /xdd clearPeaks",
                    MAX_CASTS, oldest);
        }

        this.casts.put(id, new CastRecord(
                id, anchor.immutable(), baseY, peakIndex, seal.sizePermille(), visualSeed,
                level.getGameTime(), positions.toLongArray(), materials.toByteArray()));
        this.setDirty();
    }

    /**
     * 校验并收集单个计划位置：只有目标区块已加载且当前方块精确等于期望材质时才记录。
     */
    private static void collect(
            ServerLevel level, BlockPos anchor, int baseY, BlockPos local,
            BlockState expected, LongArrayList positions, ByteArrayList materials
    ) {
        byte material = materialOf(expected);
        if (material < 0) {
            return;
        }
        BlockPos worldPos = new BlockPos(
                anchor.getX() + local.getX(),
                baseY + local.getY(),
                anchor.getZ() + local.getZ());
        if (!level.isInWorldBounds(worldPos)) {
            return;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(worldPos.getX() >> 4, worldPos.getZ() >> 4);
        if (chunk == null || !chunk.getBlockState(worldPos).equals(expected)) {
            return;
        }
        positions.add(worldPos.asLong());
        materials.add(material);
    }

    /**
     * 返回锚点水平距离在 range 内的山峰记录快照，避免命令执行期间修改账本导致并发遍历问题。
     */
    public List<CastRecord> castsNear(BlockPos center, double range) {
        double rangeSqr = range * range;
        List<CastRecord> result = new ArrayList<>();
        for (CastRecord cast : this.casts.values()) {
            double dx = cast.anchor().getX() - center.getX();
            double dz = cast.anchor().getZ() - center.getZ();
            if (dx * dx + dz * dz <= rangeSqr) {
                result.add(cast);
            }
        }
        return result;
    }

    public void removeCast(UUID id) {
        if (this.casts.remove(id) != null) {
            this.setDirty();
        }
    }

    /**
     * 材质码转回山峰方块默认状态；未知材质返回 null。
     */
    public static BlockState stateFor(byte material) {
        return switch (material) {
            case MATERIAL_DEEPSLATE -> Blocks.DEEPSLATE.defaultBlockState();
            case MATERIAL_TUFF -> Blocks.TUFF.defaultBlockState();
            case MATERIAL_STONE -> Blocks.STONE.defaultBlockState();
            default -> null;
        };
    }

    private static byte materialOf(BlockState state) {
        if (state.is(Blocks.DEEPSLATE)) {
            return MATERIAL_DEEPSLATE;
        }
        if (state.is(Blocks.TUFF)) {
            return MATERIAL_TUFF;
        }
        if (state.is(Blocks.STONE)) {
            return MATERIAL_STONE;
        }
        // 原模组当前只使用这三种材质；出现未知材质时跳过，避免清理时误判
        return -1;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag rows = new ListTag();
        for (CastRecord cast : this.casts.values()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("Id", cast.id());
            row.putInt("AnchorX", cast.anchor().getX());
            row.putInt("AnchorY", cast.anchor().getY());
            row.putInt("AnchorZ", cast.anchor().getZ());
            row.putInt("LandingBaseY", cast.landingBaseY());
            row.putInt("PeakIndex", cast.peakIndex());
            row.putInt("SizePermille", cast.sizePermille());
            row.putInt("VisualSeed", cast.visualSeed());
            row.putLong("Created", cast.createdAt());
            row.putLongArray("Positions", cast.positions());
            row.putByteArray("Materials", cast.materials());
            rows.add(row);
        }
        tag.put("Casts", rows);
        return tag;
    }

    private static FivePeaksLedger load(CompoundTag tag) {
        FivePeaksLedger ledger = new FivePeaksLedger();
        ListTag rows = tag.getList("Casts", 10);
        for (int index = 0; index < rows.size() && ledger.casts.size() < MAX_CASTS; index++) {
            CompoundTag row = rows.getCompound(index);
            if (!row.hasUUID("Id")) {
                continue;
            }
            long[] positions = row.getLongArray("Positions");
            byte[] materials = row.getByteArray("Materials");
            // 坐标与材质一一对应才可用，否则整条记录丢弃
            if (positions.length == 0 || positions.length != materials.length) {
                continue;
            }
            UUID id = row.getUUID("Id");
            BlockPos anchor = new BlockPos(
                    row.getInt("AnchorX"), row.getInt("AnchorY"), row.getInt("AnchorZ"));
            ledger.casts.put(id, new CastRecord(
                    id, anchor, row.getInt("LandingBaseY"), row.getInt("PeakIndex"),
                    row.getInt("SizePermille"), row.getInt("VisualSeed"), row.getLong("Created"),
                    positions, materials));
        }
        return ledger;
    }

    public record CastRecord(
            UUID id,
            BlockPos anchor,
            int landingBaseY,
            int peakIndex,
            int sizePermille,
            int visualSeed,
            long createdAt,
            long[] positions,
            byte[] materials
    ) {
    }
}
