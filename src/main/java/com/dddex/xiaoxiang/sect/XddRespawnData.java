package com.dddex.xiaoxiang.sect;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 玩家宗门 NPC 成员的阵亡重生队列（持久化）。
 */
public final class XddRespawnData extends SavedData {
    private static final String FILE_ID = "xiaoxiang_cultivation_dddex_respawns";

    /** 单个待重生成员；snapshot 为死亡瞬间的实体 NBT，relations 为死亡前师徒关系快照。 */
    public record Entry(UUID id, String sectId, String name, String realmId, String subStageId, String hallId,
                       String dimension, BlockPos spawnPos, long dueGameTime, int attempts,
                       CompoundTag snapshot, CompoundTag relations) {
    }

    private final Map<UUID, Entry> entries = new HashMap<>();

    public static XddRespawnData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                (java.util.function.Function<CompoundTag, XddRespawnData>) XddRespawnData::load,
                XddRespawnData::new, FILE_ID);
    }

    public Entry entry(UUID id) {
        return this.entries.get(id);
    }

    /** 登记一个待重生成员；已存在则忽略。 */
    public void schedule(Entry entry) {
        if (this.entries.putIfAbsent(entry.id(), entry) == null) {
            this.setDirty();
        }
    }

    /** 该宗门所有待重生成员，按到期时间升序。 */
    public List<Entry> forSect(String sectId) {
        List<Entry> result = new ArrayList<>();
        for (Entry entry : this.entries.values()) {
            if (entry.sectId().equals(sectId)) {
                result.add(entry);
            }
        }
        result.sort((a, b) -> Long.compare(a.dueGameTime(), b.dueGameTime()));
        return result;
    }

    /** 已到期的成员。 */
    public List<Entry> due(long gameTime) {
        List<Entry> result = new ArrayList<>();
        for (Entry entry : this.entries.values()) {
            if (entry.dueGameTime() <= gameTime) {
                result.add(entry);
            }
        }
        return result;
    }

    public void remove(UUID id) {
        if (this.entries.remove(id) != null) {
            this.setDirty();
        }
    }

    /** 重生失败后延迟重试。 */
    public void reschedule(Entry entry, long dueGameTime, int attempts) {
        this.entries.put(entry.id(), new Entry(entry.id(), entry.sectId(), entry.name(), entry.realmId(),
                entry.subStageId(), entry.hallId(), entry.dimension(), entry.spawnPos(), dueGameTime, attempts,
                entry.snapshot(), entry.relations()));
        this.setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Entry entry : this.entries.values()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("Uuid", entry.id());
            row.putString("SectId", entry.sectId());
            row.putString("Name", entry.name());
            row.putString("RealmId", entry.realmId() == null ? "" : entry.realmId());
            row.putString("SubStageId", entry.subStageId() == null ? "" : entry.subStageId());
            row.putString("HallId", entry.hallId() == null ? "" : entry.hallId());
            row.putString("Dimension", entry.dimension());
            row.putLong("Pos", entry.spawnPos().asLong());
            row.putLong("Due", entry.dueGameTime());
            row.putInt("Attempts", entry.attempts());
            if (entry.snapshot() != null) {
                row.put("Snapshot", entry.snapshot().copy());
            }
            if (entry.relations() != null) {
                row.put("Relations", entry.relations().copy());
            }
            list.add(row);
        }
        tag.put("Entries", list);
        return tag;
    }

    private static XddRespawnData load(CompoundTag tag) {
        XddRespawnData data = new XddRespawnData();
        for (Tag element : tag.getList("Entries", Tag.TAG_COMPOUND)) {
            CompoundTag row = (CompoundTag) element;
            if (!row.hasUUID("Uuid")) {
                continue;
            }
            UUID id = row.getUUID("Uuid");
            CompoundTag snapshot = row.contains("Snapshot", Tag.TAG_COMPOUND)
                    ? row.getCompound("Snapshot")
                    : null;
            CompoundTag relations = row.contains("Relations", Tag.TAG_COMPOUND)
                    ? row.getCompound("Relations")
                    : null;
            data.entries.put(id, new Entry(
                    id,
                    row.getString("SectId"),
                    row.getString("Name"),
                    row.getString("RealmId"),
                    row.getString("SubStageId"),
                    row.getString("HallId"),
                    row.getString("Dimension"),
                    BlockPos.of(row.getLong("Pos")),
                    row.getLong("Due"),
                    row.getInt("Attempts"),
                    snapshot == null || snapshot.isEmpty() ? null : snapshot,
                    relations == null || relations.isEmpty() ? null : relations));
        }
        return data;
    }
}
