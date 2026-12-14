package com.dddex.xiaoxiang.sect;

/**
 * 骸骨到期时间访问接口，由 {@code BoneRemainsBlockEntityMixin} 实现。
 */
public interface XddBoneExpiry {
    long xddExpireAt();

    void xddSetExpireAt(long expireAt);
}
