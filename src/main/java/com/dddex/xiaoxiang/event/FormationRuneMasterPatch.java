package com.dddex.xiaoxiang.event;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.xiaoxiang.cultivation.block.formation.FormationMovementGuard;
import com.xiaoxiang.cultivation.block.formation.FormationRuneBlock;
import com.xiaoxiang.cultivation.cultivation.CultivationCapability;
import com.xiaoxiang.cultivation.cultivation.CultivationData;
import com.xiaoxiang.cultivation.cultivation.sect.SectRole;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import com.xiaoxiang.cultivation.cultivation.technique.TechniqueBonusHelper;
import com.xiaoxiang.cultivation.cultivation.trial.InnerWorldDeploymentRules;
import com.xiaoxiang.cultivation.event.CapabilityEvents;
import com.xiaoxiang.cultivation.event.SectProtectionDomeHandler;
import com.xiaoxiang.cultivation.event.SpawnTerrainProtectionHandler;
import com.xiaoxiang.cultivation.registry.ModBlocks;
import com.xiaoxiang.cultivation.registry.ModItems;
import com.xiaoxiang.cultivation.registry.ModParticles;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * 只放宽“本宗宗主（含老祖）在自己宗门领地内刻阵纹”这一种情况。
 *
 * <p>原模组 {@code FormationRuneHandler} 通过
 * {@code SpellTerrainConstructionHelper.refusedRuneInscription} 把任何宗门领地都视为
 * 受保护区域，导致宗主也无法在自家领地刻纹。本补丁在 HIGHEST 优先级接管该场景并复刻
 * 原版刻纹流程；其余情况（他人领地、出生点保护区、护宗大阵、洞天、普通法术改地形、
 * 方块破坏/放置等）完全保持原模组行为。
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class FormationRuneMasterPatch {
    private static final long CARVE_QI_COST = 10L;

    private FormationRuneMasterPatch() {
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!XddConfig.enabled(XddFeature.FORMATION_RUNE_MASTER)) {
            return;
        }
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        ItemStack stack = player.getItemInHand(event.getHand());
        if (!stack.is(ModItems.FORMATION_INSCRIPTION_KNIFE.get())) {
            return;
        }
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        Direction face = event.getFace();
        if (face == null) {
            return;
        }

        // 与 FormationRuneHandler 完全一致的支撑面/阵纹位置推导
        BlockPos supportPos = event.getPos();
        BlockState support = level.getBlockState(supportPos);
        if (support.getBlock() instanceof FormationRuneBlock) {
            Direction existingFace = support.getValue(FormationRuneBlock.FACING);
            if (face == existingFace || face == existingFace.getOpposite()) {
                return;
            }
            supportPos = supportPos.relative(existingFace.getOpposite());
            support = level.getBlockState(supportPos);
        }
        BlockPos runePos = supportPos.relative(face);
        BlockState target = level.getBlockState(runePos);
        if (!support.isFaceSturdy(level, supportPos, face)
                || target.getBlock() instanceof FormationRuneBlock
                || !target.isAir()) {
            return;
        }

        // 洞天、出生点保护区、阵法禁改区仍交给原模组拒绝
        if (InnerWorldDeploymentRules.isInnerWorld(level)
                || SpawnTerrainProtectionHandler.isProtected(level, runePos)
                || FormationMovementGuard.deniesTerrain(level, runePos, player)) {
            return;
        }
        // 护宗大阵范围内仍需原模组的权限判定
        if (!canCarveAt(player, level, supportPos) || !canCarveAt(player, level, runePos)) {
            return;
        }
        // 仅接管“本宗宗主 + 本宗领地”的情况，其余原样放行给原模组处理
        if (!isOwnTerritoryMaster(level, player, runePos)) {
            return;
        }

        // 原流程会在 refusedRuneInscription 处因领地保护拒绝，这里由宗主特权放行
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(false));
        if (!consumeQi(player)) {
            tell(player, "message.xiaoxiang_cultivation.formation_rune.no_qi", ChatFormatting.RED);
            return;
        }
        carve(level, player, stack, event.getHand(), face, runePos);
    }

    /**
     * 判定玩家是否为覆盖该阵纹位置的本宗宗主或老祖。
     */
    private static boolean isOwnTerritoryMaster(ServerLevel level, ServerPlayer player, BlockPos runePos) {
        SectSavedData saved = SectSavedData.get(level);
        String mySect = saved.sectIdOf(player);
        if (mySect == null || mySect.isBlank()) {
            return false;
        }
        if (!saved.roleOf(player).sameOrHigherThan(SectRole.MASTER)) {
            return false;
        }
        String owner = saved.territoryOwner(level.dimension().location().toString(), runePos);
        return mySect.equals(owner);
    }

    private static boolean canCarveAt(Player player, Level level, BlockPos pos) {
        return !SectProtectionDomeHandler.isProtectedByAnySectProtectionDome(level, pos)
                || SectProtectionDomeHandler.canPlayerCarveFormationRuneAt(player, level, pos);
    }

    private static boolean consumeQi(Player player) {
        if (player.getAbilities().instabuild) {
            return true;
        }
        CultivationData data = CultivationCapability.get(player).orElse(null);
        long cost = TechniqueBonusHelper.applyQiCostMultiplier(player, CARVE_QI_COST);
        if (data != null && data.consumeQi(cost)) {
            if (player instanceof ServerPlayer serverPlayer) {
                CapabilityEvents.syncToClient(serverPlayer);
            }
            return true;
        }
        return false;
    }

    private static void carve(
            ServerLevel level, Player player, ItemStack stack, InteractionHand hand,
            Direction face, BlockPos runePos
    ) {
        BlockState runeState = FormationRuneBlock.updateConnections(
                FormationRuneBlock.stateForFace(face), level, runePos);
        level.setBlock(runePos, runeState, 3);

        for (Direction direction : Direction.values()) {
            level.updateNeighborsAt(runePos.relative(direction), ModBlocks.FORMATION_RUNE.get());
        }

        damageKnife(player, stack, hand);
        player.swing(hand, true);
        level.sendParticles((SimpleParticleType) ModParticles.AMBIENT_QI_LIGHTNING.get(),
                runePos.getX() + 0.5, runePos.getY() + 0.5, runePos.getZ() + 0.5,
                14, 0.25, 0.25, 0.25, 0.012);
        level.playSound(null, runePos, SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, 0.55F, 1.35F);
        level.playSound(null, runePos, SoundEvents.GRINDSTONE_USE, SoundSource.PLAYERS, 0.18F, 1.85F);
        tell(player, "message.xiaoxiang_cultivation.formation_rune.carved", ChatFormatting.AQUA);
    }

    private static void damageKnife(Player player, ItemStack stack, InteractionHand hand) {
        if (!player.getAbilities().instabuild) {
            stack.hurtAndBreak(1, player, p -> p.broadcastBreakEvent(hand));
        }
    }

    private static void tell(Player player, String key, ChatFormatting color) {
        player.displayClientMessage(Component.translatable(key).withStyle(color), true);
    }
}
