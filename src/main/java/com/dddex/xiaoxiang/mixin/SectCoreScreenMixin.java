package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.client.SectCoreDragHelper;
import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.client.screen.SectCoreScreen;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 为原模组宗门核心界面增加领地拖拽快捷操作：
 * <ul>
 *   <li>Shift + 左键按住拖动：指针划过的未划入区块批量划入领地</li>
 *   <li>Shift + 右键按住拖动：指针划过的已划入区块批量取消划入</li>
 * </ul>
 * 拖动过程只做客户端收集并显示半透明预览，松开后交给 {@link SectCoreDragHelper}
 * 按原版限流逐个提交，所有服务端校验与提示保持原样。
 */
@Mixin(SectCoreScreen.class)
public abstract class SectCoreScreenMixin {
    @Shadow(remap = false)
    @Final
    private CompoundTag snapshot;

    @Shadow(remap = false)
    @Final
    private BlockPos core;

    @Shadow(remap = false)
    @Final
    private int startX;

    @Shadow(remap = false)
    @Final
    private int startZ;

    @Shadow(remap = false)
    private float scale;

    @Shadow(remap = false)
    private float left;

    @Shadow(remap = false)
    private float top;

    @Shadow(remap = false)
    private boolean housingPage;

    @Shadow(remap = false)
    private boolean laborPage;

    @Unique
    private final Set<Long> xdd$dragChunks = new LinkedHashSet<>();

    @Unique
    private final Set<Long> xdd$claimedChunks = new HashSet<>();

    @Unique
    private boolean xdd$dragging;

    @Unique
    private int xdd$dragButton;

    @Unique
    private String xdd$dragAction = "claim";

    @Inject(method = "init", at = @At("TAIL"))
    private void xdd$syncQueue(CallbackInfo callback) {
        if (!XddConfig.enabled(XddFeature.TERRITORY_DRAG)) {
            return;
        }
        SectCoreDragHelper.sync(this.snapshot, this.core);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void xdd$tickQueue(CallbackInfo callback) {
        if (!XddConfig.enabled(XddFeature.TERRITORY_DRAG)) {
            return;
        }
        SectCoreDragHelper.tick();
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void xdd$onMouseClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> callback) {
        if (!XddConfig.enabled(XddFeature.TERRITORY_DRAG)) {
            return;
        }
        if (!Screen.hasShiftDown() || this.housingPage || this.laborPage) {
            return;
        }
        if (!this.snapshot.getBoolean("Active") || !this.snapshot.getBoolean("Manage")) {
            return;
        }
        if (button != 0 && button != 1) {
            return;
        }
        double localX = this.xdd$localX(mouseX);
        double localY = this.xdd$localY(mouseY);
        if (!xdd$insideMap(localX, localY)) {
            return;
        }
        String action = button == 1 ? "release" : "claim";
        if (!SectCoreDragHelper.canAccept(this.core, this.snapshot.getString("Id"), action)) {
            return;
        }

        this.xdd$dragging = true;
        this.xdd$dragButton = button;
        this.xdd$dragAction = action;
        this.xdd$dragChunks.clear();
        this.xdd$claimedChunks.clear();
        for (long claim : this.snapshot.getLongArray("Claims")) {
            this.xdd$claimedChunks.add(claim);
        }
        this.xdd$addChunk(localX, localY);
        callback.setReturnValue(true);
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true)
    private void xdd$onMouseDragged(
            double mouseX, double mouseY, int button, double dragX, double dragY, CallbackInfoReturnable<Boolean> callback
    ) {
        if (!XddConfig.enabled(XddFeature.TERRITORY_DRAG)) {
            return;
        }
        if (!this.xdd$dragging) {
            return;
        }
        if (button != this.xdd$dragButton) {
            callback.setReturnValue(true);
            return;
        }
        double localX = this.xdd$localX(mouseX);
        double localY = this.xdd$localY(mouseY);
        if (xdd$insideMap(localX, localY)) {
            this.xdd$addChunk(localX, localY);
        }
        callback.setReturnValue(true);
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true)
    private void xdd$onMouseReleased(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> callback) {
        if (!XddConfig.enabled(XddFeature.TERRITORY_DRAG)) {
            return;
        }
        if (!this.xdd$dragging) {
            return;
        }
        if (button == this.xdd$dragButton) {
            if (!this.xdd$dragChunks.isEmpty()) {
                SectCoreDragHelper.submit(this.core, this.snapshot, this.xdd$dragAction, this.xdd$dragChunks);
            }
            this.xdd$dragging = false;
            this.xdd$dragChunks.clear();
            this.xdd$claimedChunks.clear();
        }
        callback.setReturnValue(true);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void xdd$renderDragPreview(
            GuiGraphics graphics, int mouseX, int mouseY, float partialTick, CallbackInfo callback
    ) {
        if (!XddConfig.enabled(XddFeature.TERRITORY_DRAG)) {
            return;
        }
        if (this.housingPage || this.laborPage) {
            return;
        }
        if (!this.xdd$dragging && SectCoreDragHelper.isEmpty()) {
            return;
        }

        String action = this.xdd$dragging ? this.xdd$dragAction : SectCoreDragHelper.action();
        boolean release = "release".equals(action);
        int dragColor = release ? 0x99CC4444 : 0x9933CC66;
        int pendingColor = release ? 0x66CC4444 : 0x6633CC66;

        graphics.pose().pushPose();
        graphics.pose().translate(this.left, this.top, 0.0F);
        graphics.pose().scale(this.scale, this.scale, 1.0F);
        if (this.xdd$dragging) {
            for (long key : this.xdd$dragChunks) {
                this.xdd$fillCell(graphics, key, dragColor);
            }
        }
        SectCoreDragHelper.forEachPending(key -> this.xdd$fillCell(graphics, key, pendingColor));
        graphics.flush();
        graphics.pose().popPose();
    }

    @Unique
    private void xdd$addChunk(double localX, double localY) {
        int cellX = (int)(localX - 14.0) / 16;
        int cellZ = (int)(localY - 54.0) / 16;
        if (cellX < 0 || cellX >= 13 || cellZ < 0 || cellZ >= 13) {
            return;
        }
        long key = ChunkPos.asLong((this.startX >> 4) + cellX, (this.startZ >> 4) + cellZ);
        boolean claimed = this.xdd$claimedChunks.contains(key);
        if ("claim".equals(this.xdd$dragAction)) {
            if (claimed) {
                return;
            }
        } else {
            long coreChunk = ChunkPos.asLong(this.core.getX() >> 4, this.core.getZ() >> 4);
            if (!claimed || key == coreChunk) {
                return;
            }
        }
        this.xdd$dragChunks.add(key);
    }

    @Unique
    private void xdd$fillCell(GuiGraphics graphics, long key, int color) {
        int cellX = ChunkPos.getX(key) - (this.startX >> 4);
        int cellZ = ChunkPos.getZ(key) - (this.startZ >> 4);
        if (cellX >= 0 && cellX < 13 && cellZ >= 0 && cellZ < 13) {
            graphics.fill(
                    14 + cellX * 16 + 1, 54 + cellZ * 16 + 1,
                    14 + cellX * 16 + 16, 54 + cellZ * 16 + 16,
                    color
            );
        }
    }

    @Unique
    private double xdd$localX(double x) {
        return Math.rint((x - (double)this.left) / (double)this.scale * 1000.0) / 1000.0;
    }

    @Unique
    private double xdd$localY(double y) {
        return Math.rint((y - (double)this.top) / (double)this.scale * 1000.0) / 1000.0;
    }

    @Unique
    private static boolean xdd$insideMap(double x, double y) {
        return x >= 14.0 && x < 222.0 && y >= 54.0 && y < 262.0;
    }
}
