package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.network.InviteNpcToSectPacket;
import com.dddex.xiaoxiang.network.XddNetwork;
import com.dddex.xiaoxiang.sect.NpcRecruitRules;
import com.xiaoxiang.cultivation.client.screen.SectJoinDialogueScreen;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

/**
 * 在“右键 NPC → 交流”打开的对话中追加“邀请加入本宗”选项。
 *
 * <p>只处理服务端下发的交流对话（{@code conversation != null}），且目标必须是
 * 尚未加入任何宗门的外门修士 NPC；若对话里已存在原版收人入口（每日申请人标签、
 * 收徒邀请/转宗邀请），则不重复追加。点击后发送附属请求包，由服务端复用原版
 * 每日申请人准入逻辑完成入宗。
 */
@Mixin(SectJoinDialogueScreen.class)
public abstract class SectJoinDialogueScreenMixin {
    @Shadow(remap = false)
    @Final
    private int targetEntityId;

    @Shadow(remap = false)
    private SectJoinDialogueScreen.Conversation conversation;

    /** 追加选项前的原始对话，用于目标状态变化后还原。 */
    @Unique
    private SectJoinDialogueScreen.Conversation xdd$originalConversation;

    @Inject(
        method = "<init>(ILcom/xiaoxiang/cultivation/client/screen/SectJoinDialogueScreen$Conversation;)V",
        at = @At("RETURN"),
        remap = false
    )
    private void xdd$appendInviteToSectOption(
        int targetEntityId,
        SectJoinDialogueScreen.Conversation conversation,
        CallbackInfo callback
    ) {
        if (!XddConfig.enabled(XddFeature.INVITE_NPC)) {
            return;
        }
        if (conversation == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return;
        }
        if (!(minecraft.level.getEntity(this.targetEntityId) instanceof WanderingCultivatorEntity npc)) {
            return;
        }
        if (npc.hasSectMembership() || !npc.isAlive() || npc.isNpcSoulState()
                || !NpcRecruitRules.isRecruitable(npc)) {
            return;
        }

        List<Component> originalChoices = conversation.choices();
        if (originalChoices.isEmpty()) {
            // 结果页/等待页不追加，避免原版接纳结果页重复出现收人入口
            return;
        }
        for (Component choice : originalChoices) {
            if (xdd$isRecruitmentChoice(choice)) {
                // 原版已经提供了收人入口，避免出现两个功能重复的选项
                return;
            }
        }

        int inviteAnswer = originalChoices.size() + 1;
        List<Component> choices = new ArrayList<>(inviteAnswer);
        choices.addAll(originalChoices);
        choices.add(Component.translatable("screen.xiaoxiang_cultivation_dddex.dialogue.invite_to_sect"));

        IntConsumer answer = action -> {
            if (action == inviteAnswer) {
                XddNetwork.CHANNEL.sendToServer(new InviteNpcToSectPacket(this.targetEntityId));
                // 再按原版“暂且离开”流程结束服务端会话，避免对话状态残留
                conversation.answer().accept(-1);
                minecraft.setScreen(null);
            } else {
                conversation.answer().accept(action);
            }
        };
        IntPredicate enabled = action -> action == inviteAnswer || conversation.enabled().test(action);
        IntFunction<List<Component>> tooltips = action -> {
            if (action == inviteAnswer) {
                return List.of(Component.translatable("screen.xiaoxiang_cultivation_dddex.dialogue.invite_to_sect.tooltip"));
            }
            return conversation.tooltips().apply(action);
        };

        this.xdd$originalConversation = conversation;
        this.conversation = new SectJoinDialogueScreen.Conversation(
            conversation.id(),
            conversation.name(),
            conversation.role(),
            conversation.message(),
            choices,
            answer,
            enabled,
            tooltips,
            conversation.fullText()
        );
    }

    /**
     * 每帧构建选项前复查目标状态：实体数据同步存在延迟，
     * NPC 入宗/死亡/进入灵魂态后要把追加的选项撤掉。
     */
    @Inject(method = "dialogueOptions", at = @At("HEAD"), remap = false)
    private void xdd$dropStaleInviteOption(CallbackInfoReturnable<?> callback) {
        if (!XddConfig.enabled(XddFeature.INVITE_NPC)) {
            return;
        }
        if (this.xdd$originalConversation == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        boolean stale;
        if (minecraft.level == null) {
            stale = true;
        } else {
            Entity target = minecraft.level.getEntity(this.targetEntityId);
            stale = !(target instanceof WanderingCultivatorEntity npc)
                || !npc.isAlive()
                || npc.hasSectMembership()
                || npc.isNpcSoulState()
                || !NpcRecruitRules.isRecruitable(npc);
        }
        if (stale) {
            this.conversation = this.xdd$originalConversation;
            this.xdd$originalConversation = null;
        }
    }

    /** 原版收人选项的翻译键，命中即说明对话已有收人入口。 */
    @Unique
    private static boolean xdd$isRecruitmentChoice(Component component) {
        if (component.getContents() instanceof TranslatableContents contents) {
            String key = contents.getKey();
            return "mentorship.admit".equals(key)
                || "mentorship.sect_offer".equals(key)
                || "mentorship.sect_transfer_offer".equals(key);
        }
        return false;
    }
}
