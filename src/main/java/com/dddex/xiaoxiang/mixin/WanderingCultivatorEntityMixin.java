package com.dddex.xiaoxiang.mixin;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.cultivation.refining.RefinementBonus;
import com.xiaoxiang.cultivation.cultivation.refining.RefinementData;
import com.xiaoxiang.cultivation.cultivation.refining.RefinementEnchantments;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.EnumMap;
import java.util.Map;

/**
 * 宗门统一换装时保留旧装备的精炼属性。
 *
 * <p>原版 {@code applyInitialSectDefaultLoadout} 会把旧护甲/武器丢到地上，
 * 再给新宗门套装随机生成精炼。这里在换装前快照旧装备的
 * {@code XiaoxiangRefinement}（等级 + 各项加成），换装后写回同槽位的新装备：
 * 装备仍是宗门套装，但精炼词条沿用旧装备；旧装备没有精炼时保留新套装的随机精炼。
 */
@Mixin(WanderingCultivatorEntity.class)
public abstract class WanderingCultivatorEntityMixin {
    @Unique
    private Map<EquipmentSlot, ItemStack> xdd$capturedRefinedEquipment;

    @Inject(method = "applyInitialSectDefaultLoadout", at = @At("HEAD"), remap = false)
    private void xdd$captureReplacedRefinements(
        String expectedSectId,
        boolean preserveReplacedEquipment,
        CallbackInfoReturnable<Boolean> callback
    ) {
        if (!XddConfig.enabled(XddFeature.REFINEMENT_PRESERVE)) {
            return;
        }
        this.xdd$capturedRefinedEquipment = null;
        WanderingCultivatorEntity self = (WanderingCultivatorEntity) (Object) this;
        if (!(self.level() instanceof ServerLevel)) {
            return;
        }
        // 原版换装只涉及四件护甲与（茂山套的）主手武器
        EquipmentSlot[] slots = {
            EquipmentSlot.HEAD,
            EquipmentSlot.CHEST,
            EquipmentSlot.LEGS,
            EquipmentSlot.FEET,
            EquipmentSlot.MAINHAND
        };
        Map<EquipmentSlot, ItemStack> captured = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : slots) {
            ItemStack stack = self.getItemBySlot(slot);
            if (stack.isEmpty() || !stack.hasTag()) {
                continue;
            }
            CompoundTag tag = stack.getTag();
            if (tag != null && !tag.getCompound(RefinementData.KEY).isEmpty()) {
                captured.put(slot, stack.copy());
            }
        }
        if (!captured.isEmpty()) {
            this.xdd$capturedRefinedEquipment = captured;
        }
    }

    @Inject(method = "applyInitialSectDefaultLoadout", at = @At("RETURN"), remap = false)
    private void xdd$restoreReplacedRefinements(
        String expectedSectId,
        boolean preserveReplacedEquipment,
        CallbackInfoReturnable<Boolean> callback
    ) {
        if (!XddConfig.enabled(XddFeature.REFINEMENT_PRESERVE)) {
            return;
        }
        Map<EquipmentSlot, ItemStack> captured = this.xdd$capturedRefinedEquipment;
        this.xdd$capturedRefinedEquipment = null;
        if (captured == null) {
            return;
        }
        WanderingCultivatorEntity self = (WanderingCultivatorEntity) (Object) this;
        for (Map.Entry<EquipmentSlot, ItemStack> entry : captured.entrySet()) {
            ItemStack current = self.getItemBySlot(entry.getKey());
            if (current.isEmpty() || ItemStack.matches(entry.getValue(), current)) {
                // 该槽位没有被替换，无需处理
                continue;
            }
            CompoundTag oldTag = entry.getValue().getTag();
            if (oldTag == null) {
                continue;
            }
            ItemStack updated = current.copy();
            updated.getOrCreateTag().put(RefinementData.KEY, oldTag.getCompound(RefinementData.KEY).copy());
            // 主手武器可能带灼烧/冰冻精炼，补回对应灌注附魔
            if (RefinementData.investedValue(updated, RefinementBonus.BURN) > 0.0) {
                RefinementEnchantments.sync(updated, RefinementBonus.BURN);
            }
            if (RefinementData.investedValue(updated, RefinementBonus.FREEZE) > 0.0) {
                RefinementEnchantments.sync(updated, RefinementBonus.FREEZE);
            }
            // 用新副本回写，确保装备变化能正常同步到客户端
            self.setItemSlot(entry.getKey(), updated);
        }
    }
}
