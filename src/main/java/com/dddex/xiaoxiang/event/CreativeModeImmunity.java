package com.dddex.xiaoxiang.event;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraftforge.event.entity.living.MobEffectEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 创造模式保护：
 * 在有害效果写入实体之前直接拒绝，避免“先中 debuff 再清理”的滞后。
 * 切换到创造模式时清理一次已经存在的有害效果，防止旧效果继续残留。
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class CreativeModeImmunity {
    private CreativeModeImmunity() {
    }

    @SubscribeEvent
    public static void onEffectApplicable(MobEffectEvent.Applicable event) {
        if (!XddConfig.enabled(XddFeature.CREATIVE_IMMUNITY)) {
            return;
        }
        if (!(event.getEntity() instanceof Player player) || !player.isCreative()) {
            return;
        }
        MobEffectInstance instance = event.getEffectInstance();
        if (instance == null) {
            return;
        }
        if (instance.getEffect().getCategory() == MobEffectCategory.HARMFUL) {
            // 源头拦截：拒绝这次效果写入，实体不会获得该 debuff
            event.setResult(Event.Result.DENY);
        }
    }

    @SubscribeEvent
    public static void onGameModeChange(PlayerEvent.PlayerChangeGameModeEvent event) {
        if (!XddConfig.enabled(XddFeature.CREATIVE_IMMUNITY)) {
            return;
        }
        if (event.getNewGameMode() != GameType.CREATIVE) {
            return;
        }
        Player player = event.getEntity();
        if (player == null) {
            return;
        }
        List<MobEffect> harmful = new ArrayList<>();
        for (MobEffectInstance instance : player.getActiveEffects()) {
            if (instance.getEffect().getCategory() == MobEffectCategory.HARMFUL) {
                harmful.add(instance.getEffect());
            }
        }
        for (MobEffect effect : harmful) {
            player.removeEffect(effect);
        }
    }
}
