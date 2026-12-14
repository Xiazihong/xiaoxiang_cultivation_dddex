package com.dddex.xiaoxiang.sect;

import java.util.function.BooleanSupplier;

/**
 * 跨维度邀请的临时放行标记。
 *
 * <p>原模组 {@code canAdmitApplicant} 要求被邀请者必须站在宗门所属维度，
 * 玩家带外门修士外出到别的维度后就无法邀请。这里只在一次“邀请加入本宗”的处理期间置位，
 * 供 Mixin 跳过那条维度一致性判断；住所容量、权限、距离、视线、目标是否已有宗门等
 * 其余校验仍由原方法完成，不做任何放宽。
 */
public final class CrossDimensionInvite {
    /** 服务端逻辑本身是单线程的，用 ThreadLocal 只是避免与客户端线程互相干扰。 */
    private static final ThreadLocal<Boolean> ACTIVE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private CrossDimensionInvite() {
    }

    /** 当前是否处于跨维度邀请的放行状态。 */
    public static boolean active() {
        return ACTIVE.get();
    }

    /**
     * 在放行状态下执行一次准入调用，结束后恢复原状态。
     *
     * <p>允许嵌套调用，内层不会提前清除标记，保证多段校验都处于同一状态下。
     */
    public static boolean run(BooleanSupplier action) {
        if (ACTIVE.get()) {
            return action.getAsBoolean();
        }
        ACTIVE.set(Boolean.TRUE);
        try {
            return action.getAsBoolean();
        } finally {
            ACTIVE.set(Boolean.FALSE);
        }
    }
}
