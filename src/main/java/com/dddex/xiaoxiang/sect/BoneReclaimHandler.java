package com.dddex.xiaoxiang.sect;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.dddex.xiaoxiang.config.XddConfig;
import com.xiaoxiang.cultivation.block.BoneBlock;
import com.xiaoxiang.cultivation.block.BoneRemainsBlockEntity;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 骸骨自动回收。
 *
 * <p>到期后按 /xdd clearRemains 的处理方式清理：
 * 先清空容器避免掉落物品，再移除骸骨方块与相邻的配对头颅。
 * 时间由配置 {@code [decay] boneReclaimSeconds} 控制，0 秒表示关闭。
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class BoneReclaimHandler {
    /** 每 20 tick 检查一次，降低大量骸骨时的逐 tick 开销。 */
    private static final long CHECK_INTERVAL = 20L;

    /** 弱引用跟踪，骸骨被移除后条目可自动释放，避免长期占用内存。 */
    private static final Map<BoneRemainsBlockEntity, Boolean> TRACKED =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * JournaledLootMenu 的 authority 字段，值为骸骨方块实体本身。
     *
     * <p>界面槽位用的是快照容器（{@code JournaledLootMenu$View}），
     * {@code slot.container} 并不是骸骨，只能通过该字段反查真正的数据源。
     */
    private static final Field JOURNAL_AUTHORITY = resolveAuthorityField();

    private BoneReclaimHandler() {
    }

    /** 骸骨方块实体创建时登记；世界加载与玩家放置都会经过构造函数。 */
    public static void track(BoneRemainsBlockEntity remains) {
        TRACKED.put(remains, Boolean.TRUE);
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.level.isClientSide()) {
            return;
        }
        long now = event.level.getGameTime();
        if (now % CHECK_INTERVAL != 0L) {
            return;
        }
        int seconds = XddConfig.boneReclaimSeconds();
        if (seconds <= 0) {
            return;
        }
        List<BoneRemainsBlockEntity> due = new ArrayList<>();
        synchronized (TRACKED) {
            Iterator<BoneRemainsBlockEntity> iterator = TRACKED.keySet().iterator();
            while (iterator.hasNext()) {
                BoneRemainsBlockEntity remains = iterator.next();
                if (remains.isRemoved()) {
                    iterator.remove();
                    continue;
                }
                Level level = remains.getLevel();
                if (level != event.level) {
                    continue;
                }
                XddBoneExpiry expiry = (XddBoneExpiry) (Object) remains;
                long expireAt = expiry.xddExpireAt();
                if (expireAt <= 0L) {
                    expiry.xddSetExpireAt(now + seconds * 20L);
                    continue;
                }
                if (now >= expireAt) {
                    // 有玩家正在查看时不清理，并重新计时，关闭界面后仍保留完整展示时间
                    if (isBeingViewed(event.level, remains)) {
                        expiry.xddSetExpireAt(now + seconds * 20L);
                        continue;
                    }
                    due.add(remains);
                }
            }
        }
        for (BoneRemainsBlockEntity remains : due) {
            remove(event.level, remains);
        }
    }

    /**
     * 缓存 {@code JournaledLootMenu.authority} 字段；加载失败时返回 null。
     *
     * <p>该字段属于原模组代码，不会被混淆重映射，可直接按名字反射。
     */
    private static Field resolveAuthorityField() {
        try {
            Field field = Class.forName(
                            "com.xiaoxiang.cultivation.inventory.JournaledLootMenu",
                            false,
                            BoneReclaimHandler.class.getClassLoader())
                    .getDeclaredField("authority");
            field.setAccessible(true);
            return field;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /**
     * 判断是否有玩家正在查看该骸骨的界面。
     *
     * <p>只在骸骨到期时执行一次：仅遍历同维度、菜单有效距离内的玩家，
     * 读取其当前菜单并比对 {@code authority}，避免常驻的打开/关闭登记开销。
     */
    private static boolean isBeingViewed(Level level, BoneRemainsBlockEntity remains) {
        Field field = JOURNAL_AUTHORITY;
        if (field == null) {
            return false;
        }
        MinecraftServer server = level.getServer();
        if (server == null) {
            return false;
        }
        BlockPos pos = remains.getBlockPos();
        double centerX = pos.getX() + 0.5D;
        double centerY = pos.getY() + 0.5D;
        double centerZ = pos.getZ() + 0.5D;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() != level) {
                continue;
            }
            // 与原版箱子一致的有效交互距离（8 格）
            if (player.distanceToSqr(centerX, centerY, centerZ) > 64.0D) {
                continue;
            }
            AbstractContainerMenu menu = player.containerMenu;
            if (menu == null || !field.getDeclaringClass().isInstance(menu)) {
                continue;
            }
            try {
                if (field.get(menu) == remains) {
                    return true;
                }
            } catch (IllegalAccessException ignored) {
                return false;
            }
        }
        return false;
    }

    private static void remove(Level level, BoneRemainsBlockEntity remains) {
        if (remains.isRemoved()) {
            return;
        }
        BlockPos pos = remains.getBlockPos();
        BlockState state = level.getBlockState(pos);
        // 与清理骸骨命令一致：先清空容器，避免 removeBlock 把内容物变成掉落物
        remains.clearContent();
        if (state.getBlock() instanceof BoneBlock) {
            BlockPos headPos = pos.relative(state.getValue(HorizontalDirectionalBlock.FACING));
            if (level.getBlockState(headPos).is(Blocks.SKELETON_SKULL)) {
                level.removeBlock(headPos, false);
            }
        }
        level.removeBlock(pos, false);
    }
}
