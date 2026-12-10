package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.dddex.xiaoxiang.client.XddPersonnelClient;
import com.dddex.xiaoxiang.client.XddRespawnClient;
import com.dddex.xiaoxiang.client.XddSectUiAccess;
import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.client.screen.SectScreen;
import com.xiaoxiang.cultivation.cultivation.sect.SectRole;
import java.lang.reflect.Field;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * 缩短宗门总览（含宗门设施升级）操作后的界面锁定时间。
 *
 * <p>原版每次操作会把 {@code dashboardWaiting} 设为 100 tick（5 秒）；
 * 服务端对宗门面板操作有 4 tick 的最小间隔，落在间隔内的请求不会回包，
 * 客户端只能等满 5 秒超时，表现为“点两下升级要等几秒”。
 * 这里把超时缩短为 20 tick，并额外保持 5 tick 的按钮锁定，
 * 既避开服务端限流窗口，也不会再出现几秒的等待。
 */
@Mixin(SectScreen.class)
public abstract class SectScreenMixin {
    @Shadow(remap = false)
    private int dashboardWaiting;

    @Shadow(remap = false)
    private UUID dashboardRequest;

    @Shadow(remap = false)
    private boolean viewerMember;

    @Shadow(remap = false)
    private SectRole viewerRole;

    @Unique
    private int xdd$personnelX;

    @Unique
    private int xdd$personnelY;

    @Unique
    private int xdd$personnelWidth;

    @Unique
    private int xdd$personnelHeight;

    @Unique
    private UUID xdd$requestBefore;

    @Unique
    private int xdd$dashboardCooldown;

    /**
     * 原版 Tab 枚举是包私有类型，附属无法直接引用，这里用反射读取当前页签；
     * 反射失败时保持入口可用，避免功能完全不可达。
     */
    @Unique
    private static Field xdd$tabField;

    @Unique
    private static boolean xdd$tabReflectFailed;

    @Unique
    private boolean xdd$onMembersTab() {
        if (xdd$tabField == null) {
            if (xdd$tabReflectFailed) {
                return true;
            }
            try {
                Field field = SectScreen.class.getDeclaredField("tab");
                field.setAccessible(true);
                xdd$tabField = field;
            } catch (Throwable throwable) {
                xdd$tabReflectFailed = true;
                return true;
            }
        }
        try {
            Object value = xdd$tabField.get(this);
            return value instanceof Enum<?> tab && "MEMBERS".equals(tab.name());
        } catch (Throwable throwable) {
            xdd$tabReflectFailed = true;
            xdd$tabField = null;
            return true;
        }
    }

    @Inject(method = "requestDashboard", at = @At("HEAD"), remap = false)
    private void xdd$captureRequest(String action, String value, CallbackInfo callback) {
        if (!XddConfig.enabled(XddFeature.SECT_DASHBOARD_FAST)) {
            return;
        }
        this.xdd$requestBefore = this.dashboardRequest;
    }

    @Inject(method = "requestDashboard", at = @At("RETURN"), remap = false)
    private void xdd$shortenWait(String action, String value, CallbackInfo callback) {
        if (!XddConfig.enabled(XddFeature.SECT_DASHBOARD_FAST)) {
            return;
        }
        // 只有本次确实发出了请求（生成了新的 request UUID）才调整等待
        if (this.dashboardRequest != null && !this.dashboardRequest.equals(this.xdd$requestBefore)) {
            this.dashboardWaiting = 20;
            this.xdd$dashboardCooldown = 5;
        }
        this.xdd$requestBefore = null;
    }

    @Inject(method = "waiting", at = @At("HEAD"), cancellable = true, remap = false)
    private void xdd$waiting(CallbackInfoReturnable<Boolean> callback) {
        if (!XddConfig.enabled(XddFeature.SECT_DASHBOARD_FAST)) {
            return;
        }
        if (this.xdd$dashboardCooldown > 0) {
            callback.setReturnValue(true);
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void xdd$tickCooldown(CallbackInfo callback) {
        if (!XddConfig.enabled(XddFeature.SECT_DASHBOARD_FAST)) {
            return;
        }
        if (this.xdd$dashboardCooldown > 0) {
            this.xdd$dashboardCooldown--;
        }
    }

    /**
     * 在宗主界面右上角绘制“人员管理”入口，仅宗主可见。
     * 该按钮独立于成员卡滚动位置，保证滚动后仍能找到入口。
     */
    @Inject(method = "render", at = @At("TAIL"))
    private void xdd$renderPersonnelButton(GuiGraphics graphics, int mouseX, int mouseY,
                                           float partialTick, CallbackInfo callback) {
        // 重生状态：请求同步并按成员卡绘制“重”印记（与宗主身份无关）
        if (XddConfig.enabled(XddFeature.NPC_RESPAWN)
                && this.viewerMember && this.xdd$onMembersTab()) {
            XddRespawnClient.requestIfStale();
            this.xdd$renderRespawnSeals(graphics);
        }
        if (!XddConfig.enabled(XddFeature.PERSONNEL_UI)
                || !this.viewerMember || this.viewerRole != SectRole.MASTER || !this.xdd$onMembersTab()) {
            this.xdd$personnelWidth = 0;
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        int screenWidth = minecraft.getWindow().getGuiScaledWidth();
        int screenHeight = minecraft.getWindow().getGuiScaledHeight();
        int x = screenWidth / 2 + 96;
        int y = screenHeight / 2 - 60;
        int width = 64;
        int height = 16;
        this.xdd$personnelX = x;
        this.xdd$personnelY = y;
        this.xdd$personnelWidth = width;
        this.xdd$personnelHeight = height;

        boolean hovered = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        graphics.fill(x, y, x + width, y + height, hovered ? 0xDD2A2418 : 0xCC1B1B1B);
        graphics.fill(x, y, x + width, y + 1, 0xFFD8B45A);
        graphics.fill(x, y + height - 1, x + width, y + height, 0xFFD8B45A);
        graphics.fill(x, y, x + 1, y + height, 0xFFD8B45A);
        graphics.fill(x + width - 1, y, x + width, y + height, 0xFFD8B45A);

        Component label = Component.translatable("xdd.personnel.open");
        int labelWidth = minecraft.font.width(label);
        graphics.drawString(minecraft.font, label, x + (width - labelWidth) / 2, y + 4,
                0xFFF5E6C8, false);
        if (hovered) {
            graphics.renderComponentTooltip(minecraft.font, List.of(
                    Component.translatable("xdd.personnel.open.tooltip"),
                    Component.translatable("xdd.personnel.open.tooltip.provider",
                            XiaoxiangCultivationDddex.MODID)), mouseX, mouseY);
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void xdd$openPersonnel(double mouseX, double mouseY, int button,
                                   CallbackInfoReturnable<Boolean> callback) {
        if (!XddConfig.enabled(XddFeature.PERSONNEL_UI)
                || button != 0 || !this.viewerMember || this.viewerRole != SectRole.MASTER
                || !this.xdd$onMembersTab() || this.xdd$personnelWidth <= 0) {
            return;
        }
        if (mouseX >= this.xdd$personnelX && mouseX < this.xdd$personnelX + this.xdd$personnelWidth
                && mouseY >= this.xdd$personnelY
                && mouseY < this.xdd$personnelY + this.xdd$personnelHeight) {
            XddPersonnelClient.requestRoster();
            callback.setReturnValue(true);
        }
    }

    @Inject(method = "renderHoverTooltip", at = @At("HEAD"), cancellable = true, remap = false)
    private void xdd$respawnTooltip(GuiGraphics graphics, int localX, int localY, int screenX, int screenY,
                                    CallbackInfo callback) {
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        UUID member = XddSectUiAccess.respawningAt((SectScreen) (Object) this, localX, localY);
        if (member == null) {
            return;
        }
        List<Component> lines = XddSectUiAccess.tooltip((SectScreen) (Object) this, member);
        if (!lines.isEmpty()) {
            graphics.renderComponentTooltip(Minecraft.getInstance().font, lines, screenX, screenY);
            callback.cancel();
        }
    }

    /** 在重生成员的成员卡右上角绘制“重”印记，覆盖原模组的“死”印记。 */
    @Unique
    private void xdd$renderRespawnSeals(GuiGraphics graphics) {
        if (!XddConfig.enabled(XddFeature.NPC_RESPAWN)) {
            return;
        }
        List<XddSectUiAccess.RespawnRect> rects = XddSectUiAccess.respawningRects((SectScreen) (Object) this);
        if (rects.isEmpty()) {
            return;
        }
        float[] viewport = XddSectUiAccess.viewport((SectScreen) (Object) this);
        if (viewport == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        Component seal = Component.translatable("xdd.respawn.seal");
        graphics.pose().pushPose();
        graphics.pose().translate(viewport[0], viewport[1], 0.0F);
        graphics.pose().scale(viewport[2], viewport[2], 1.0F);
        for (XddSectUiAccess.RespawnRect rect : rects) {
            int x = rect.x() + rect.w() - (rect.w() == 60 ? 13 : 14);
            int y = rect.y() + 3;
            graphics.fill(x, y, x + 11, y + 11, 0xFF3A2418);
            graphics.fill(x, y, x + 11, y + 1, 0xFFD8B45A);
            graphics.fill(x, y + 10, x + 11, y + 11, 0xFFD8B45A);
            graphics.fill(x, y, x + 1, y + 11, 0xFFD8B45A);
            graphics.fill(x + 10, y, x + 11, y + 11, 0xFFD8B45A);
            graphics.drawCenteredString(minecraft.font, seal, x + 5, y + 2, 0xFFD8B45A);
        }
        graphics.pose().popPose();
    }
}
