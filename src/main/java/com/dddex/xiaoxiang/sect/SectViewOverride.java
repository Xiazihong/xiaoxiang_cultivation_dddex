package com.dddex.xiaoxiang.sect;

import java.util.function.Supplier;

/**
 * 宗门总览快照的“目标宗门”覆盖。
 *
 * <p>原模组 {@code SectSavedData.snapshot} 只能取“对话 NPC 所属宗门”或“玩家自己所属宗门”，
 * 没有按宗门 id 生成快照的公开入口。这里在一次快照调用期间临时指定目标宗门，
 * Mixin 据此替换内部推导出的宗门 id，从而让 /xdd sectView 打开任意当前所处宗门。
 *
 * <p>只在服务端一次同步调用内生效，用完立即复原，不影响其他任何取快照的流程。
 */
public final class SectViewOverride {
    /** 服务器逻辑本身是单线程的，ThreadLocal 只是避免与其他线程互相干扰。 */
    private static final ThreadLocal<String> VIEW_SECT = new ThreadLocal<>();

    private SectViewOverride() {
    }

    /** 当前覆盖的目标宗门 id；未覆盖时为 null。 */
    public static String current() {
        return VIEW_SECT.get();
    }

    /** 在指定目标宗门下执行一次快照调用，结束后恢复原状态（支持嵌套）。 */
    public static <T> T run(String sectId, Supplier<T> action) {
        String previous = VIEW_SECT.get();
        VIEW_SECT.set(sectId);
        try {
            return action.get();
        } finally {
            VIEW_SECT.set(previous);
        }
    }
}
