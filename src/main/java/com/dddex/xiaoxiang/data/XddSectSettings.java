package com.dddex.xiaoxiang.data;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 附属的宗门级设置。
 * 目前保存“领地生成抑制”开关：开启后，玩家创建的宗门领地内不再自然生成非本宗门修士。
 */
public final class XddSectSettings extends SavedData {
    private static final String DATA_NAME = "xiaoxiang_cultivation_dddex_sect_settings";
    private static final String TAG_SPAWN_LOCK = "SpawnLockSects";

    private final Set<String> spawnLockSects = new HashSet<>();

    public static XddSectSettings get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage()
                .computeIfAbsent(XddSectSettings::load, XddSectSettings::new, DATA_NAME);
    }

    public boolean isSpawnLockEnabled(String sectId) {
        return sectId != null && spawnLockSects.contains(sectId);
    }

    /** 已开启生成抑制的宗门 id 快照。 */
    public Set<String> spawnLockSects() {
        return Set.copyOf(spawnLockSects);
    }

    public void setSpawnLock(String sectId, boolean enabled) {
        if (sectId == null || sectId.isBlank()) {
            return;
        }
        boolean changed = enabled ? spawnLockSects.add(sectId) : spawnLockSects.remove(sectId);
        if (changed) {
            setDirty();
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (String sectId : spawnLockSects) {
            list.add(StringTag.valueOf(sectId));
        }
        tag.put(TAG_SPAWN_LOCK, list);
        return tag;
    }

    private static XddSectSettings load(CompoundTag tag) {
        XddSectSettings settings = new XddSectSettings();
        ListTag list = tag.getList(TAG_SPAWN_LOCK, Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            String sectId = list.getString(i);
            if (!sectId.isBlank()) {
                settings.spawnLockSects.add(sectId);
            }
        }
        return settings;
    }
}
