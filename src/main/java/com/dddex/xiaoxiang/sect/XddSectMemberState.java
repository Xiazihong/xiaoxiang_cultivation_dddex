package com.dddex.xiaoxiang.sect;

import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 反射读写宗门成员记录中的亡魂状态（npcSoulState）。
 * 原模组把“肉身死亡但尚未勾魂/转世”的成员标记为亡魂，若实体所在区块长期不加载，
 * 亡魂计时不会推进，成员会永久卡在“魂”状态。
 */
public final class XddSectMemberState {
    private static Field membersField;
    private static Field sectsField;
    private static Field soulStateField;
    private static boolean failed;
    private static boolean sectsFailed;

    private XddSectMemberState() {
    }

    /**
     * 按成员 UUID 反查所属宗门。
     *
     * <p>NPC 转亡魂或死亡结算后，实体上的宗门数据可能已被清理，
     * 不能再依赖 {@code sectIdOf(entity)}；这里直接遍历宗门存档。
     */
    public static String findSectId(SectSavedData data, UUID memberId) {
        try {
            if (sectsField == null && !sectsFailed) {
                sectsField = SectSavedData.class.getDeclaredField("sects");
                sectsField.setAccessible(true);
            }
            if (sectsField == null) {
                return null;
            }
            Object value = sectsField.get(data);
            if (value instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() instanceof String sectId
                            && entry.getValue() instanceof SectSavedData.SectRecord record
                            && hasMember(record, memberId)) {
                        return sectId;
                    }
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            sectsFailed = true;
            sectsField = null;
        }
        return null;
    }

    /** 该宗门所有处于亡魂状态的 NPC 成员。 */
    public static List<UUID> soulMembers(SectSavedData.SectRecord record) {
        Map<UUID, Object> members = members(record);
        if (members == null) {
            return List.of();
        }
        List<UUID> result = new ArrayList<>();
        for (Map.Entry<UUID, Object> entry : members.entrySet()) {
            if (readSoul(entry.getValue())) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    /** 成员当前是否仍被标记为亡魂状态。 */
    public static boolean isSoulState(SectSavedData.SectRecord record, UUID memberId) {
        Map<UUID, Object> members = members(record);
        return members != null && readSoul(members.get(memberId));
    }

    /** 读取成员记录对象；返回值保持 Object，避免依赖原模组的内部嵌套类型。 */
    public static Object memberRecord(SectSavedData.SectRecord record, UUID memberId) {
        Map<UUID, Object> members = members(record);
        return members == null ? null : members.get(memberId);
    }

    /** 成员记录是否仍存在于名册中（死亡后会记录讣告并排除出名册接口，但成员表记录保留）。 */
    public static boolean hasMember(SectSavedData.SectRecord record, UUID memberId) {
        Map<UUID, Object> members = members(record);
        return members != null && members.containsKey(memberId);
    }

    /** 清除成员的亡魂标记；返回是否发生了变更。 */
    public static boolean clearSoulState(SectSavedData.SectRecord record, UUID memberId) {
        Map<UUID, Object> members = members(record);
        if (members == null) {
            return false;
        }
        Object member = members.get(memberId);
        if (member == null || !readSoul(member)) {
            return false;
        }
        try {
            prepare();
            soulStateField.setBoolean(member, false);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return false;
        }
    }

    private static boolean readSoul(Object member) {
        if (member == null || !prepare()) {
            return false;
        }
        try {
            return soulStateField.getBoolean(member);
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, Object> members(SectSavedData.SectRecord record) {
        if (!prepare()) {
            return null;
        }
        try {
            Object value = membersField.get(record);
            return value instanceof Map<?, ?> map ? (Map<UUID, Object>) map : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return null;
        }
    }

    private static boolean prepare() {
        if (failed) {
            return false;
        }
        if (membersField != null) {
            return true;
        }
        try {
            membersField = SectSavedData.SectRecord.class.getDeclaredField("members");
            membersField.setAccessible(true);
            Class<?> memberType = Class.forName(
                    "com.xiaoxiang.cultivation.cultivation.sect.SectSavedData$MemberRecord");
            soulStateField = memberType.getDeclaredField("npcSoulState");
            soulStateField.setAccessible(true);
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            failed = true;
            return false;
        }
    }
}
