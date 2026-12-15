package com.dddex.xiaoxiang.config;

import java.util.Locale;

/**
 * 附属模组可开关功能清单。
 *
 * <p>每项对应配置文件中的一个布尔开关，注释会直接写入 TOML 文件。
 * 命令类功能关闭后不再出现在 /xdd 帮助中，执行时提示“功能已被配置文件禁用”；
 * 非命令功能关闭后恢复原模组行为。
 */
public enum XddFeature {
    // ---- 命令开关 ----
    SECT_SPAWN_LOCK("commands", "sectSpawnLock", new String[]{
            "本宗领地生成抑制开关。开启时，玩家创建的宗门领地内不再自然生成非本宗修士、野兽与妖族",
            "（自然、区块、巡逻与事件生成均拦截；本宗成员、被驯服/契约/召唤单位与人类访客放行）。",
            "关闭后不再拦截生成，既有宗门锁定设置保留但不生效；同时控制 /xdd sect spawnLock 命令。"
    }),
    SECT_SOULS("commands", "sectSouls", new String[]{
            "卡魂成员修复开关。开启时允许 /xdd sect souls 清除卡在亡魂状态的宗门成员并安排重生。",
            "关闭后该命令不再出现在帮助中，直接执行会提示功能已禁用。"
    }),
    SECT_PASS("commands", "sectPass", new String[]{
            "临时通行令牌开关。开启时 /xdd sect pass 可为当前所处宗门签发临时通行令牌，",
            "用于宗门缺少守山弟子的情况。关闭后该命令不再出现在帮助中且无法执行。"
    }),
    SECT_VIEW("commands", "sectView", new String[]{
            "宗门界面查看开关。开启时 /xdd sectView 打开玩家当前所处宗门的宗门总览（只读），",
            "成员全部阵亡、已被标记解散但记录仍在的宗门也可以查看。",
            "关闭后该命令不再出现在帮助中且无法执行。"
    }),
    SECT_REVIVE("commands", "sectRevive", new String[]{
            "宗门成员强制复活开关。开启时 /xdd sectRevive 立即复活玩家当前所处宗门的全部",
            "亡魂（魂）与待重生（重）成员，无视重生冷却，包含 NPC 自立的宗门。",
            "关闭后该命令不再出现在帮助中且无法执行。"
    }),
    NPC_CLEAR("commands", "npcClear", new String[]{
            "野生 NPC 清理/复原开关。开启时 /xdd npc clear 移除周围野生修士、妖族与妖兽实体，",
            "/xdd npc restore 复原最近一次移除（只保留最近一次记录）。",
            "关闭后这两条命令同时隐藏并禁止执行；城市岗位 NPC、本宗成员与玩家随从本就不会被清理。"
    }),
    HOSTILITY_CLEAR("commands", "hostilityClear", new String[]{
            "清除 NPC 敌意开关。开启时 /xdd hostility clear 清空修士/宗门/邪修阵营对目标的敌视，",
            "并把负好感重置为 0（正向好感保持不变）。关闭后该命令隐藏且无法执行。"
    }),
    DEMON_GRUDGE_CLEAR("commands", "demonGrudgeClear", new String[]{
            "清除魔道仇恨开关。开启时 /xdd demonGrudge clear 清除妖族个人记仇、移除相关攻城记录，",
            "并让参战记录退出对应战役。关闭后该命令隐藏且无法执行。"
    }),
    SPAWN_GUARD("commands", "spawnGuard", new String[]{
            "生成城卫开关。开启时 /xdd spawnGuard 在光标所在城市内生成一名绑定真实城防岗位的守卫。",
            "关闭后该命令隐藏且无法执行。"
    }),
    SPAWN_RESIDENT("commands", "spawnResident", new String[]{
            "生成城市居民开关。开启时 /xdd spawnResident 在光标所在城市内生成指定或随机职业的居民。",
            "关闭后该命令隐藏且无法执行。"
    }),
    CLEAR_REMAINS("commands", "clearRemains", new String[]{
            "清理遗骸开关。开启时 /xdd clearRemains 清理当前维度已加载区域内的骸骨与配对头颅，",
            "骸骨容器内的物品会一并清除。关闭后该命令隐藏且无法执行。"
    }),
    CLEAR_BARRIER("commands", "clearBarrier", new String[]{
            "清理护宗屏障开关。开启时 /xdd clearBarrier 清理附近已加载区块中不属于任何活阵的护宗屏障，",
            "并回收失效穹顶记录。关闭后该命令隐藏且无法执行。"
    }),
    CLEAR_PEAKS("commands", "clearPeaks", new String[]{
            "清理五岳镇天残留开关。开启时 /xdd clearPeaks 清理安装附属后由五岳镇天生成并被台账记录的山峰方块，",
            "只删除仍保持原始材质的方块，玩家改动过的位置会跳过。关闭后该命令隐藏且无法执行。"
    }),
    ZHENYUAN("commands", "zhenyuan", new String[]{
            "增加真元开关。开启时 /xdd zhenyuan add 为目标玩家增加未炼化真元（可分配属性点）。",
            "关闭后该命令隐藏且无法执行。"
    }),
    FOUNDATION_DAO("commands", "foundationDao", new String[]{
            "道基查询/设置开关。开启时 /xdd foundationDao 可查询或设置玩家的筑基道基（human/earth/heaven），",
            "只修改记录，不追溯已形成的金丹。关闭后全部道基子命令隐藏且无法执行。"
    }),

    // ---- 功能开关 ----
    PERSONNEL_UI("features", "personnelUi", new String[]{
            "人员管理界面与强制传送开关。开启时宗主可在宗门成员页打开人员管理界面，",
            "查看按修为排序的完整名册并强制传送 NPC 成员回宗门石碑。",
            "关闭后入口按钮隐藏、客户端不再请求，服务端拒绝相关网络包并提示功能已禁用。"
    }),
    NPC_RESPAWN("features", "npcRespawn", new String[]{
            "宗门 NPC 重生开关。开启时玩家宗门名册中的 NPC 阵亡后按修为延迟在宗门石碑上方重生，",
            "重生期间成员列表显示“重”印记。关闭后不再进入重生队列、不再显示印记，已排队记录也不再处理。"
    }),
    INVITE_NPC("features", "inviteNpc", new String[]{
            "邀请 NPC 入宗开关。开启时在未入宗外门修士的交流对话中追加“邀请加入本宗”选项，",
            "复用原版每日申请人准入流程（长老权限、距离、视线等校验不变）。",
            "关闭后不追加选项，服务端拒绝邀请网络包并提示功能已禁用。"
    }),
    PORTAL_PROTECTION("features", "portalProtection", new String[]{
            "传送门保护开关。开启时 NPC、妖兽与假玩家无法破坏正在生效的原版/模组传送门与界门，",
            "爆炸破坏同样拦截。关闭后恢复原模组行为。"
    }),
    CORPSE_DECAY_SPEEDUP("features", "corpseDecaySpeedup", new String[]{
            "化骨加速开关。开启时玩家手动化骨每次推进 7200 tick（约 30%）；",
            "关闭后恢复原版 800 tick（约 3.33%）。"
    }),
    SHIELD_PASSABLE("features", "shieldPassable", new String[]{
            "灵盾方块放行开关。开启时玩家、NPC 与生物可自由穿过灵盾/法身显化的隐藏方块，",
            "投掷物仍会被格挡并正常吸收伤害；关闭后恢复原模组碰撞，实体无法穿过灵盾。"
    }),
    CREATIVE_IMMUNITY("features", "creativeImmunity", new String[]{
            "创造模式免疫开关。开启时创造模式玩家免疫有害状态效果与模组控制类法术（水牢、冰封、定身等），",
            "切换到创造模式时会清理已有的有害效果。关闭后恢复原模组行为。"
    }),
    FORMATION_FRIENDLY("features", "formationFriendly", new String[]{
            "阵盘友方判定开关。开启时本宗成员在自家领地内的阵盘被视作友方，",
            "不再被禁空阵、迷宫阵、护宗大阵护罩伤害与回春阵误伤。关闭后恢复原模组判定。"
    }),
    REFINEMENT_PRESERVE("features", "refinementPreserve", new String[]{
            "换装保留精炼开关。开启时宗门统一换装会把旧装备的精炼词条迁移到同槽位的新装备；",
            "旧装备没有精炼时保留新套装的随机精炼。关闭后恢复原模组换装结果。"
    }),
    NARRATOR_HOTKEY_BLOCK("features", "narratorHotkeyBlock", new String[]{
            "屏蔽 Ctrl+B 复述快捷键开关。开启时取消原版写死的“切换复述功能”快捷键，",
            "输入框内输入不受影响。关闭后恢复原版快捷键行为。"
    }),
    SECT_DASHBOARD_FAST("features", "sectDashboardFast", new String[]{
            "宗门面板锁定缩短开关。开启时宗门总览操作后的界面锁定由 100 tick 缩短为 20 tick，",
            "并额外保持 5 tick 按钮防抖以避开服务端限流。关闭后恢复原版 5 秒等待。"
    }),
    TERRITORY_DRAG("features", "territoryDrag", new String[]{
            "宗门核心领地拖拽开关。开启时在宗门核心界面按住 Shift 拖动，可批量划入或取消领地区块，",
            "仍按原版限流逐个提交并由服务端校验。关闭后拖拽预览与提交全部停用。"
    }),
    FORMATION_RUNE_MASTER("features", "formationRuneMaster", new String[]{
            "宗主刻阵纹开关。开启时宗主（含老祖）可在自家宗门领地内刻阵纹；",
            "他人领地、出生点保护区、洞天、护宗大阵等仍按原模组拒绝。关闭后完全交还原模组处理。"
    }),
    FIVE_PEAKS_LEDGER("features", "fivePeaksLedger", new String[]{
            "五岳镇天山峰台账开关。开启时记录五岳镇天实际留下的山峰方块，供 /xdd clearPeaks 精确清理。",
            "关闭后不再记录，清理命令也找不到新生成的山峰记录。"
    });

    private final String category;
    private final String configKey;
    private final String[] comment;

    XddFeature(String category, String configKey, String[] comment) {
        this.category = category;
        this.configKey = configKey;
        this.comment = comment;
    }

    public String category() {
        return this.category;
    }

    public String configKey() {
        return this.configKey;
    }

    /** 写入配置文件的注释行，每行一条，避免 TOML 注释中出现裸换行。 */
    public String[] comment() {
        return this.comment;
    }

    /** 禁用提示中展示的功能名称。 */
    public String labelKey() {
        return "xdd.feature." + name().toLowerCase(Locale.ROOT);
    }
}
