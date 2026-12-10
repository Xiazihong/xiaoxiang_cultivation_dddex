package com.dddex.xiaoxiang.sect;

import com.xiaoxiang.cultivation.entity.npc.MengPoEntity;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;

/**
 * 宗门招募资格判定。
 *
 * <p>孟婆、地府使者与天机阁门徒/天奉使属于特殊身份 NPC，由各自系统管理，
 * 不参与“邀请加入本宗”流程，避免被当作普通外门修士收编。
 */
public final class NpcRecruitRules {
    private NpcRecruitRules() {
    }

    /** 该 NPC 是否可以作为普通外门修士被邀请入宗。 */
    public static boolean isRecruitable(WanderingCultivatorEntity npc) {
        if (npc == null || npc.isDifuReaper() || npc instanceof MengPoEntity) {
            return false;
        }
        // tianjiState 的 Role：1 = 天机阁门徒，2 = 天奉使；无天机身份时为 0
        return npc.tianjiState().getInt("Role") <= 0;
    }
}
