package com.dddex.xiaoxiang.client.screen;

import com.dddex.xiaoxiang.network.ForceTeleportMembersPacket;
import com.dddex.xiaoxiang.network.XddNetwork;
import com.xiaoxiang.cultivation.client.screen.StyledPopupScreen;
import com.xiaoxiang.cultivation.client.screen.UnifiedPopupStyle;
import com.xiaoxiang.cultivation.client.screen.widget.PopupButton;
import com.xiaoxiang.cultivation.cultivation.realm.Realm;
import com.xiaoxiang.cultivation.cultivation.realm.SubStage;
import com.xiaoxiang.cultivation.cultivation.sect.SectRole;
import com.xiaoxiang.cultivation.entity.npc.CultivatorNames;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;

/**
 * 人员管理界面（宗主专属）。
 * 左侧为全部成员（每页 5 人，服务端已按修为从高到低排序），
 * 右侧暂时只有“一键强制传送不在宗门的成员回宗门”命令。
 */
public final class XddPersonnelScreen extends StyledPopupScreen {
    private static final int PAGE_SIZE = 5;

    private final CompoundTag data;
    private final Screen origin;
    private final List<PopupButton> rowButtons = new ArrayList<>();
    /** 当前页每一行的悬浮文案，按行缓存，避免每帧重建 */
    private final List<List<Component>> rowTooltips = new ArrayList<>();
    private float scale;
    private float left;
    private float top;
    private int page;

    public XddPersonnelScreen(CompoundTag data, Screen origin) {
        super(Component.translatable("xdd.personnel.title"));
        this.data = data.copy();
        this.origin = origin;
    }

    @Override
    protected void init() {
        super.init();
        this.scale = Math.min(1.0F, Math.min(((float) this.width - 8.0F) / 500.0F,
                ((float) this.height - 8.0F) / 360.0F));
        this.left = ((float) this.width - 500.0F * this.scale) / 2.0F;
        this.top = ((float) this.height - 360.0F * this.scale) / 2.0F;
        this.addClose(0, 0, 500);

        List<CompoundTag> members = members();
        this.page = Math.max(0, Math.min(this.page, pageCount(members) - 1));
        this.rowButtons.clear();
        this.rowTooltips.clear();
        for (int i = 0; i < PAGE_SIZE; i++) {
            int index = this.page * PAGE_SIZE + i;
            PopupButton button = new PopupButton(18, 106 + i * 26, 208, 22,
                    Component.empty(), ignored -> {
            }, false);
            if (index < members.size()) {
                this.rowTooltips.add(memberTooltip(members.get(index)));
            } else {
                button.visible = false;
                this.rowTooltips.add(List.of());
            }
            this.rowButtons.add(this.addRenderableWidget(button));
        }

        PopupButton previous = this.addRenderableWidget(new PopupButton(18, 300, 68, 18,
                Component.translatable("xdd.personnel.prev"), ignored -> {
            if (this.page > 0) {
                this.page--;
                this.rebuildWidgets();
            }
        }, false));
        previous.active = this.page > 0;

        PopupButton next = this.addRenderableWidget(new PopupButton(94, 300, 68, 18,
                Component.translatable("xdd.personnel.next"), ignored -> {
            if (this.page + 1 < pageCount(members())) {
                this.page++;
                this.rebuildWidgets();
            }
        }, false));
        next.active = this.page + 1 < pageCount(members);

        PopupButton teleport = this.addRenderableWidget(new PopupButton(270, 106, 212, 22,
                Component.translatable("xdd.personnel.teleport"), ignored ->
                XddNetwork.CHANNEL.sendToServer(new ForceTeleportMembersPacket()), true));
        teleport.setTooltip(Tooltip.create(Component.translatable("xdd.personnel.teleport.tooltip")));

        this.addRenderableWidget(new PopupButton(270, 324, 212, 22,
                Component.translatable("xdd.personnel.back"), ignored -> this.onClose(), true));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);
        int localMouseX = (int) (((float) mouseX - this.left) / this.scale);
        int localMouseY = (int) (((float) mouseY - this.top) / this.scale);
        graphics.pose().pushPose();
        graphics.pose().translate(this.left, this.top, 0.0F);
        graphics.pose().scale(this.scale, this.scale, 1.0F);

        this.popup(graphics, 0, 0, 500, 360);
        UnifiedPopupStyle.section(graphics, this.font,
                Component.translatable("xdd.personnel.members"), 18, 56, 236);
        UnifiedPopupStyle.section(graphics, this.font,
                Component.translatable("xdd.personnel.orders"), 270, 56, 212);

        super.render(graphics, localMouseX, localMouseY, partialTick);

        List<CompoundTag> members = members();
        for (int i = 0; i < PAGE_SIZE && this.page * PAGE_SIZE + i < members.size(); i++) {
            CompoundTag row = members.get(this.page * PAGE_SIZE + i);
            this.text(graphics, CultivatorNames.displayStored(row.getString("Name")),
                    24, 113 + i * 26, 196, -13678493);
        }
        if (members.isEmpty()) {
            this.text(graphics, Component.translatable("xdd.personnel.empty"),
                    24, 113, 196, -9344679);
        }
        this.text(graphics, Component.translatable("xdd.personnel.page",
                this.page + 1, pageCount(members)), 18, 286, 208, -9344679);

        graphics.pose().popPose();

        // 成员悬浮提示必须在缩放坐标之外用多行组件绘制，直接给单组件塞换行会被画成控制字符
        for (int i = 0; i < PAGE_SIZE && i < this.rowTooltips.size(); i++) {
            int index = this.page * PAGE_SIZE + i;
            if (index >= members.size()) {
                break;
            }
            int rowY = 106 + i * 26;
            if (localMouseX >= 18 && localMouseX < 226 && localMouseY >= rowY && localMouseY < rowY + 22) {
                graphics.renderComponentTooltip(this.font, this.rowTooltips.get(i), mouseX, mouseY);
                break;
            }
        }
    }

    private List<CompoundTag> members() {
        List<CompoundTag> result = new ArrayList<>();
        ListTag list = this.data.getList("Members", Tag.TAG_COMPOUND);
        for (Tag tag : list) {
            if (tag instanceof CompoundTag member) {
                result.add(member);
            }
        }
        return result;
    }

    private static int pageCount(List<CompoundTag> members) {
        return Math.max(1, (members.size() + PAGE_SIZE - 1) / PAGE_SIZE);
    }

    private List<Component> memberTooltip(CompoundTag row) {
        SectRole role = SectRole.byId(row.getString("Role"));
        Component roleText = role == null
                ? Component.literal(row.getString("Role"))
                : role.displayName();
        return List.of(
                Component.translatable("xdd.personnel.member.role", roleText),
                Component.translatable("xdd.personnel.member.realm", realmText(row)));
    }

    private Component realmText(CompoundTag row) {
        Realm realm = Realm.byId(row.getString("Realm"));
        if (realm == null) {
            return Component.translatable("xdd.personnel.unknown");
        }
        SubStage subStage = SubStage.byId(row.getString("SubStage"));
        if (subStage == null) {
            return realm.displayName();
        }
        return realm.displayName().copy().append(" ").append(subStage.displayName());
    }

    private void text(GuiGraphics graphics, Component text, int x, int y, int width, int color) {
        float fit = Math.min(1.0F, (float) width / (float) Math.max(1, this.font.width(text)));
        graphics.pose().pushPose();
        graphics.pose().translate((float) x, (float) y, 0.0F);
        graphics.pose().scale(fit, fit, 1.0F);
        graphics.drawString(this.font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(this.origin);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        return super.mouseClicked((mouseX - (double) this.left) / (double) this.scale,
                (mouseY - (double) this.top) / (double) this.scale, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return super.mouseReleased((mouseX - (double) this.left) / (double) this.scale,
                (mouseY - (double) this.top) / (double) this.scale, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return super.mouseDragged((mouseX - (double) this.left) / (double) this.scale,
                (mouseY - (double) this.top) / (double) this.scale,
                button, dragX / (double) this.scale, dragY / (double) this.scale);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
