package com.dddex.xiaoxiang.command;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.dddex.xiaoxiang.config.FeatureGuard;
import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.config.XddFeature;
import com.dddex.xiaoxiang.data.FivePeaksLedger;
import com.dddex.xiaoxiang.data.XddSectSettings;
import com.dddex.xiaoxiang.sect.NpcRemovalService;
import com.dddex.xiaoxiang.sect.SectNpcRespawnHandler;
import com.dddex.xiaoxiang.sect.SectViewOverride;
import com.dddex.xiaoxiang.sect.XddRespawnData;
import com.dddex.xiaoxiang.sect.XddSectMemberState;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.xiaoxiang.cultivation.block.BoneRemainsBlockEntity;
import com.xiaoxiang.cultivation.block.formation.ActiveDomeIndex;
import com.xiaoxiang.cultivation.block.formation.DomeShellScheduler;
import com.xiaoxiang.cultivation.block.formation.FormationCorePlateBlock;
import com.xiaoxiang.cultivation.block.formation.FormationCorePlateBlockEntity;
import com.xiaoxiang.cultivation.city.CityDefense;
import com.xiaoxiang.cultivation.city.CityDefenseAccess;
import com.xiaoxiang.cultivation.city.CityRole;
import com.xiaoxiang.cultivation.city.CitySavedData;
import com.xiaoxiang.cultivation.city.CityTrades;
import com.xiaoxiang.cultivation.cultivation.CultivationCapability;
import com.xiaoxiang.cultivation.cultivation.CultivationData;
import com.xiaoxiang.cultivation.cultivation.FoundationDao;
import com.xiaoxiang.cultivation.cultivation.realm.Realm;
import com.xiaoxiang.cultivation.cultivation.realm.SubStage;
import com.xiaoxiang.cultivation.cultivation.siege.DemonSiegeAlliance;
import com.xiaoxiang.cultivation.cultivation.siege.DemonSiegeCensus;
import com.xiaoxiang.cultivation.cultivation.siege.DemonSiegeData;
import com.xiaoxiang.cultivation.cultivation.siege.DemonSiegeTickets;
import com.xiaoxiang.cultivation.cultivation.sect.SectSavedData;
import com.xiaoxiang.cultivation.entity.npc.WanderingCultivatorEntity;
import com.xiaoxiang.cultivation.event.CapabilityEvents;
import com.xiaoxiang.cultivation.event.DemonHatredHandler;
import com.xiaoxiang.cultivation.event.SoulStateHandler;
import com.xiaoxiang.cultivation.item.SectTokenItem;
import com.xiaoxiang.cultivation.network.ModNetwork;
import com.xiaoxiang.cultivation.network.OpenSectScreenPacket;
import com.xiaoxiang.cultivation.registry.ModBlocks;
import com.xiaoxiang.cultivation.registry.ModEntities;
import com.xiaoxiang.cultivation.registry.ModItems;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID)
public final class XddCommand {
    private static final CityRole[] RESIDENT_ROLES = {
            CityRole.COMMONER, CityRole.FARMER, CityRole.HUNTER, CityRole.FISHER,
            CityRole.WOODCUTTER, CityRole.MINER, CityRole.TEA_KEEPER, CityRole.BREWER, CityRole.SMITH
    };

    private static final SuggestionProvider<CommandSourceStack> RESIDENT_ROLE_SUGGESTIONS =
            (context, builder) -> SharedSuggestionProvider.suggest(
                    Arrays.stream(RESIDENT_ROLES).map(CityRole::id).toList(), builder);

    private XddCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("xdd")
                        .requires(source -> source.hasPermission(2))
                        .executes(XddCommand::showHelp)
                        .then(Commands.literal("sect")
                                .then(Commands.literal("spawnLock")
                                        .then(Commands.literal("on")
                                                .executes(context -> setSpawnLock(context, true)))
                                        .then(Commands.literal("off")
                                                .executes(context -> setSpawnLock(context, false))))
                                .then(Commands.literal("souls")
                                        .executes(XddCommand::sweepSouls))
                                .then(Commands.literal("pass")
                                        .executes(XddCommand::grantPassToken)))
                        .then(Commands.literal("sectView")
                                .executes(XddCommand::openSectView))
                        .then(Commands.literal("sectRevive")
                                .executes(XddCommand::forceReviveSectMembers))
                        .then(Commands.literal("npc")
                                .then(Commands.literal("clear")
                                        .executes(context -> clearWildNpcs(context, 64))
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(1, 128))
                                                .executes(context -> clearWildNpcs(
                                                        context,
                                                        IntegerArgumentType.getInteger(context, "radius")))))
                                .then(Commands.literal("restore")
                                        .executes(XddCommand::restoreNpcs)))
                        .then(Commands.literal("hostility")
                                .then(Commands.literal("clear")
                                        .executes(context -> clearHostility(context, context.getSource().getPlayerOrException()))
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(context -> clearHostilityTargets(
                                                        context, EntityArgument.getPlayers(context, "targets"))))))
                        .then(Commands.literal("demonGrudge")
                                .then(Commands.literal("clear")
                                        .executes(context -> clearDemonGrudge(context, context.getSource().getPlayerOrException()))
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(context -> clearDemonGrudgeTargets(
                                                        context, EntityArgument.getPlayers(context, "targets"))))))
                        .then(Commands.literal("spawnGuard")
                                .executes(XddCommand::spawnGuard))
                        .then(Commands.literal("spawnResident")
                                .executes(context -> spawnResident(context, null))
                                .then(Commands.argument("role", StringArgumentType.word())
                                        .suggests(RESIDENT_ROLE_SUGGESTIONS)
                                        .executes(context -> spawnResident(
                                                context, StringArgumentType.getString(context, "role")))))
                        .then(Commands.literal("clearRemains")
                                .executes(context -> clearRemains(context, context.getSource().getPlayerOrException())))
                        .then(Commands.literal("clearBarrier")
                                .executes(context -> clearBarrier(context, context.getSource().getPlayerOrException(), 8))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 32))
                                        .executes(context -> clearBarrier(
                                                context,
                                                context.getSource().getPlayerOrException(),
                                                IntegerArgumentType.getInteger(context, "radius")))))
                        .then(Commands.literal("clearPeaks")
                                .executes(context -> clearPeaks(context, context.getSource().getPlayerOrException(), 8))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(1, 32))
                                        .executes(context -> clearPeaks(
                                                context,
                                                context.getSource().getPlayerOrException(),
                                                IntegerArgumentType.getInteger(context, "radius")))))
                        .then(Commands.literal("zhenyuan")
                                .then(Commands.literal("add")
                                        .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                                                .executes(context -> addZhenyuan(
                                                        context,
                                                        IntegerArgumentType.getInteger(context, "amount"),
                                                        List.of(context.getSource().getPlayerOrException())))
                                                .then(Commands.argument("targets", EntityArgument.players())
                                                        .executes(context -> addZhenyuan(
                                                                context,
                                                                IntegerArgumentType.getInteger(context, "amount"),
                                                                EntityArgument.getPlayers(context, "targets")))))))
                        .then(Commands.literal("foundationDao")
                                .executes(XddCommand::showSelfFoundationDao)
                                .then(Commands.literal("get")
                                        .executes(XddCommand::showSelfFoundationDao)
                                        .then(Commands.argument("targets", EntityArgument.players())
                                                .executes(XddCommand::showTargetsFoundationDao)))
                                .then(Commands.literal("set")
                                        .then(daoSetNode("human", FoundationDao.HUMAN))
                                        .then(daoSetNode("earth", FoundationDao.EARTH))
                                        .then(daoSetNode("heaven", FoundationDao.HEAVEN)))));
    }

    private static int showHelp(CommandContext<CommandSourceStack> context) {
        List<Component> lines = new ArrayList<>();
        addHelpLine(lines, XddFeature.SECT_SPAWN_LOCK,
                "/xdd sect spawnLock <on|off>",
                "command.xiaoxiang_cultivation_dddex.help.sect_spawn_lock");
        addHelpLine(lines, XddFeature.SECT_SOULS,
                "/xdd sect souls",
                "command.xiaoxiang_cultivation_dddex.help.sect_souls");
        addHelpLine(lines, XddFeature.SECT_PASS,
                "/xdd sect pass",
                "command.xiaoxiang_cultivation_dddex.help.sect_pass");
        addHelpLine(lines, XddFeature.SECT_VIEW,
                "/xdd sectView",
                "command.xiaoxiang_cultivation_dddex.help.sect_view");
        addHelpLine(lines, XddFeature.SECT_REVIVE,
                "/xdd sectRevive",
                "command.xiaoxiang_cultivation_dddex.help.sect_revive");
        addHelpLine(lines, XddFeature.NPC_CLEAR,
                "/xdd npc clear [radius]",
                "command.xiaoxiang_cultivation_dddex.help.clear_npc");
        addHelpLine(lines, XddFeature.NPC_CLEAR,
                "/xdd npc restore",
                "command.xiaoxiang_cultivation_dddex.help.restore_npc");
        addHelpLine(lines, XddFeature.HOSTILITY_CLEAR,
                "/xdd hostility clear [targets]",
                "command.xiaoxiang_cultivation_dddex.help.hostility");
        addHelpLine(lines, XddFeature.DEMON_GRUDGE_CLEAR,
                "/xdd demonGrudge clear [targets]",
                "command.xiaoxiang_cultivation_dddex.help.demon");
        addHelpLine(lines, XddFeature.SPAWN_GUARD,
                "/xdd spawnGuard",
                "command.xiaoxiang_cultivation_dddex.help.spawn_guard");
        addHelpLine(lines, XddFeature.SPAWN_RESIDENT,
                "/xdd spawnResident [role]",
                "command.xiaoxiang_cultivation_dddex.help.spawn_resident");
        addHelpLine(lines, XddFeature.CLEAR_REMAINS,
                "/xdd clearRemains",
                "command.xiaoxiang_cultivation_dddex.help.clear_remains");
        addHelpLine(lines, XddFeature.CLEAR_BARRIER,
                "/xdd clearBarrier [radius]",
                "command.xiaoxiang_cultivation_dddex.help.clear_barrier");
        addHelpLine(lines, XddFeature.CLEAR_PEAKS,
                "/xdd clearPeaks [radius]",
                "command.xiaoxiang_cultivation_dddex.help.clear_peaks");
        addHelpLine(lines, XddFeature.ZHENYUAN,
                "/xdd zhenyuan add <amount> [targets]",
                "command.xiaoxiang_cultivation_dddex.help.zhenyuan");
        addHelpLine(lines, XddFeature.FOUNDATION_DAO,
                "/xdd foundationDao",
                "command.xiaoxiang_cultivation_dddex.help.foundation_query");
        addHelpLine(lines, XddFeature.FOUNDATION_DAO,
                "/xdd foundationDao get [targets]",
                "command.xiaoxiang_cultivation_dddex.help.foundation_get");
        addHelpLine(lines, XddFeature.FOUNDATION_DAO,
                "/xdd foundationDao set human|earth|heaven [targets]",
                "command.xiaoxiang_cultivation_dddex.help.foundation_set");

        Component help = Component.translatable("command.xiaoxiang_cultivation_dddex.help.header")
                .withStyle(ChatFormatting.GOLD);
        for (Component line : lines) {
            help = help.copy().append(Component.literal("\n")).append(line);
        }
        Component result = help;
        context.getSource().sendSuccess(() -> result, false);
        return 1;
    }

    private static void addHelpLine(List<Component> lines, XddFeature feature,
            String command, String descriptionKey) {
        if (XddConfig.enabled(feature)) {
            lines.add(helpLine(command, descriptionKey));
        }
    }

    private static Component helpLine(String command, String descriptionKey) {
        return Component.literal(command).withStyle(style -> style
                        .withColor(ChatFormatting.YELLOW)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                Component.translatable("command.xiaoxiang_cultivation_dddex.help.click"))))
                .append(Component.literal("  # ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.translatable(descriptionKey).withStyle(ChatFormatting.GRAY));
    }

    private static int setSpawnLock(CommandContext<CommandSourceStack> context, boolean enabled) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.SECT_SPAWN_LOCK)) {
            return 0;
        }
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.player_only"));
            return 0;
        }

        ServerLevel level = player.serverLevel();
        SectSavedData data = SectSavedData.get(level);
        String sectId = data.sectIdOf(player);
        if (sectId.isBlank()) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.no_sect"));
            return 0;
        }
        if (!sectId.startsWith("player:")) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.not_player_sect"));
            return 0;
        }

        XddSectSettings.get(level).setSpawnLock(sectId, enabled);
        source.sendSuccess(() -> Component.translatable(enabled
                ? "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.on"
                : "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.off"), true);
        return 1;
    }

    /** 获取当前所处宗门的临时通行令牌（宗门缺少守山弟子时使用）。 */
    private static int grantPassToken(CommandContext<CommandSourceStack> context) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.SECT_PASS)) {
            return 0;
        }
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.player_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        SectSavedData data = SectSavedData.get(level);
        java.util.List<String> sects = data.sectsContaining274(level, player.blockPosition());
        if (sects.isEmpty()) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.pass.none"));
            return 0;
        }
        String ownSect = data.sectIdOf(player);
        String target = null;
        for (String candidate : sects) {
            if (!candidate.equals(ownSect)) {
                target = candidate;
                break;
            }
        }
        if (target == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.pass.own"));
            return 0;
        }
        java.util.Optional<SectSavedData.SectRecord> recordOpt = data.byId(target);
        BlockPos core = data.corePos(target);
        if (recordOpt.isEmpty() || core == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.pass.no_core"));
            return 0;
        }
        SectSavedData.SectRecord record = recordOpt.get();
        ServerLevel coreLevel = level;
        if (!record.dimension.equals(level.dimension().location().toString())) {
            coreLevel = null;
            for (ServerLevel candidate : player.server.getAllLevels()) {
                if (candidate.dimension().location().toString().equals(record.dimension)) {
                    coreLevel = candidate;
                    break;
                }
            }
        }
        if (coreLevel == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.pass.no_core"));
            return 0;
        }
        ItemStack token = new ItemStack(ModItems.SECT_TOKEN.get());
        SectTokenItem.linkToCore(token, coreLevel, core, record.name,
                player.getGameProfile().getName(), true);
        if (!player.getInventory().add(token)) {
            player.drop(token, false);
        }
        String sectName = record.name;
        source.sendSuccess(() -> Component.translatable(
                "command.xiaoxiang_cultivation_dddex.sect.pass.done", sectName), false);
        return 1;
    }

    /**
     * 打开当前所处宗门的宗门总览界面（只读）。
     *
     * <p>宗门 id 由当前位置所在领地推导，再借助 {@link SectViewOverride} 让原版快照
     * 按该宗门生成；因此不是成员也能查看，成员全部阵亡的遗留宗门同样可以打开。
     */
    private static int openSectView(CommandContext<CommandSourceStack> context) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.SECT_VIEW)) {
            return 0;
        }
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.player_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        SectSavedData data = SectSavedData.get(level);
        String target = pickSectAt(data, level, player.blockPosition(), data.sectIdOf(player));
        if (target == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_view.none"));
            return 0;
        }
        Optional<SectSavedData.SectRecord> recordOpt = data.byId(target);
        if (recordOpt.isEmpty()) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_view.none"));
            return 0;
        }
        SectSavedData.SectRecord record = recordOpt.get();
        CompoundTag snapshot = SectViewOverride.run(target, () -> data.snapshot(player, null));
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new OpenSectScreenPacket(snapshot));
        if (data.isSectDestroyed(target)) {
            // 灭宗后记录仍在：界面可正常打开，这里额外说明这只是遗留数据
            source.sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_view.destroyed", record.name), false);
        } else {
            source.sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_view.done", record.name), false);
        }
        return 1;
    }

    /**
     * 取玩家当前所处宗门：优先本宗，其次领地内其他宗门；
     * 都没有时回退到“已解散但记录仍在”的宗门（按中心与半径判定）。
     */
    private static String pickSectAt(SectSavedData data, ServerLevel level, BlockPos pos, String ownSect) {
        List<String> live = data.sectsContaining274(level, pos);
        if (live.contains(ownSect)) {
            return ownSect;
        }
        if (!live.isEmpty()) {
            return live.get(0);
        }
        // 成员全部阵亡后原模组会把宗门标记为解散并跳过领地检索，这里按中心半径兜底
        String dimension = level.dimension().location().toString();
        String best = null;
        double bestDistance = Double.MAX_VALUE;
        for (String id : data.allSectIdsForGameTest()) {
            if (!data.isSectDestroyed(id)) {
                continue;
            }
            Optional<SectSavedData.SectRecord> recordOpt = data.byId(id);
            if (recordOpt.isEmpty()) {
                continue;
            }
            SectSavedData.SectRecord record = recordOpt.get();
            if (record.center == null || !dimension.equals(record.dimension)) {
                continue;
            }
            // 与原版领地判定一致：水平半径内且高度差不超过 96
            long dx = (long) pos.getX() - (long) record.center.getX();
            long dz = (long) pos.getZ() - (long) record.center.getZ();
            long radius = Math.max(1, record.radius);
            if (Math.abs(pos.getY() - record.center.getY()) > 96) {
                continue;
            }
            double distance = (double) (dx * dx + dz * dz);
            if (distance > (double) (radius * radius) || distance >= bestDistance) {
                continue;
            }
            bestDistance = distance;
            best = id;
        }
        return best;
    }

    /**
     * 强制复活当前所处宗门的全部亡魂/待重生成员（无视重生冷却）。
     *
     * <p>宗门由当前位置所在领地推导，NPC 自立宗门同样可用；
     * 只因冷却而排队的“重”成员与卡在“魂”状态的名册成员都会被直接具现为肉身。
     */
    private static int forceReviveSectMembers(CommandContext<CommandSourceStack> context) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.SECT_REVIVE)) {
            return 0;
        }
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.player_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        SectSavedData data = SectSavedData.get(level);
        String target = pickSectAt(data, level, player.blockPosition(), data.sectIdOf(player));
        if (target == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_view.none"));
            return 0;
        }
        Optional<SectSavedData.SectRecord> recordOpt = data.byId(target);
        if (recordOpt.isEmpty()) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_view.none"));
            return 0;
        }
        SectSavedData.SectRecord record = recordOpt.get();
        if (data.isSectDestroyed(target)) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_revive.destroyed", record.name));
            return 0;
        }
        int revived = SectNpcRespawnHandler.forceReviveAll(player.server, data, record, target);
        if (revived <= 0) {
            source.sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_revive.none", record.name), false);
        } else {
            source.sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect_revive.done", record.name, revived), false);
        }
        return revived;
    }

    /** 处理卡在“魂”状态的宗门成员：丢弃残留亡魂、复位标记并安排重生。 */
    private static int sweepSouls(CommandContext<CommandSourceStack> context) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.SECT_SOULS)) {
            return 0;
        }
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.player_only"));
            return 0;
        }
        ServerLevel level = player.serverLevel();
        SectSavedData data = SectSavedData.get(level);
        String sectId = data.sectIdOf(player);
        if (sectId.isBlank()) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.no_sect"));
            return 0;
        }
        if (!sectId.startsWith("player:")) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.not_player_sect"));
            return 0;
        }
        java.util.Optional<SectSavedData.SectRecord> recordOpt = data.byId(sectId);
        if (recordOpt.isEmpty()) {
            source.sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.spawn_lock.no_sect"));
            return 0;
        }
        SectSavedData.SectRecord record = recordOpt.get();
        java.util.List<UUID> souls = XddSectMemberState.soulMembers(record);
        if (souls.isEmpty()) {
            source.sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.sect.souls.none"), false);
            return 0;
        }

        java.util.Map<UUID, String> names = new java.util.HashMap<>();
        for (net.minecraft.nbt.CompoundTag row : data.diplomaticRoster(sectId)) {
            names.put(row.getUUID("Uuid"), row.getString("Name"));
        }
        XddRespawnData respawns = XddRespawnData.get(player.server);
        BlockPos spawn = record.corePos != null ? record.corePos.above(2) : record.center.above();
        long now = level.getGameTime();
        int fixed = 0;
        for (UUID memberId : souls) {
            // 丢弃残留的亡魂实体，并保留其装备、物品与功法快照
            CompoundTag snapshot = null;
            for (ServerLevel candidate : player.server.getAllLevels()) {
                if (candidate.getEntity(memberId) instanceof WanderingCultivatorEntity npc
                        && npc.isNpcSoulState()) {
                    snapshot = SectNpcRespawnHandler.captureSnapshot(npc);
                    SectNpcRespawnHandler.markDeathReceiptReanimated(player.server, npc);
                    npc.discard();
                    break;
                }
            }
            if (!XddSectMemberState.clearSoulState(record, memberId)) {
                continue;
            }
            fixed++;
            if (respawns.entry(memberId) == null) {
                String realmId = data.memberRealmIdForGameTest(sectId, memberId);
                String subStageId = data.memberSubStageIdForGameTest(sectId, memberId);
                String hallId = data.memberHallIdForGameTest(sectId, memberId);
                respawns.schedule(new XddRespawnData.Entry(
                        memberId,
                        sectId,
                        names.getOrDefault(memberId, ""),
                        realmId,
                        subStageId,
                        hallId,
                        record.dimension,
                        spawn,
                        now + SectNpcRespawnHandler.respawnTicks(realmId, subStageId),
                        0,
                        snapshot,
                        null));
            }
        }
        data.setDirty();
        int count = fixed;
        source.sendSuccess(() -> Component.translatable(
                "command.xiaoxiang_cultivation_dddex.sect.souls.done", count), true);
        return count;
    }

    private static int clearWildNpcs(CommandContext<CommandSourceStack> context, int radius)
            throws CommandSyntaxException {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.NPC_CLEAR)) {
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayerOrException();
        int removed = NpcRemovalService.removeAround(player, radius);
        if (removed == 0) {
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.npc.clear.none"), false);
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.xiaoxiang_cultivation_dddex.npc.clear.done", removed), true);
        return removed;
    }

    private static int restoreNpcs(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.NPC_CLEAR)) {
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayerOrException();
        int restored = NpcRemovalService.restoreLast(player);
        if (restored < 0) {
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.npc.restore.none"), false);
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.xiaoxiang_cultivation_dddex.npc.restore.done", restored), true);
        return restored;
    }

    private static int clearHostility(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.HOSTILITY_CLEAR)) {
            return 0;
        }
        SoulStateHandler.clearReincarnationHostility(target);
        // 修复：玩家攻击过 NPC 会留下好感度 < -10 的持久敌对记录，原清理不清该项；
        // 只重置负好感为 0，正好感（玩家积累的友好）保持不动
        int reset = 0;
        for (ServerLevel level : target.server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof WanderingCultivatorEntity npc
                        && npc.getFavorabilityToward(target) < 0
                        && npc.setFavorabilityToward(target, 0)) {
                    reset++;
                }
            }
        }
        int finalReset = reset;
        context.getSource().sendSuccess(
                () -> Component.translatable("command.xiaoxiang_cultivation_dddex.hostility.clear",
                        target.getDisplayName(), finalReset),
                true);
        return 1;
    }

    private static int clearHostilityTargets(
            CommandContext<CommandSourceStack> context, Collection<ServerPlayer> targets
    ) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.HOSTILITY_CLEAR)) {
            return 0;
        }
        int cleared = 0;
        for (ServerPlayer target : targets) {
            cleared += clearHostility(context, target);
        }
        return cleared;
    }

    private static int clearDemonGrudge(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.DEMON_GRUDGE_CLEAR)) {
            return 0;
        }
        DemonResult result = clearDemonGrudge(target);
        if (!result.hadGrudge() && result.ended() == 0 && result.left() == 0) {
            context.getSource().sendSuccess(
                    () -> Component.translatable("command.xiaoxiang_cultivation_dddex.demon.none", target.getDisplayName()),
                    false);
            return 0;
        }
        context.getSource().sendSuccess(
                () -> Component.translatable("command.xiaoxiang_cultivation_dddex.demon.clear",
                        target.getDisplayName(), result.ended()),
                true);
        return 1;
    }

    private static int clearDemonGrudgeTargets(
            CommandContext<CommandSourceStack> context, Collection<ServerPlayer> targets
    ) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.DEMON_GRUDGE_CLEAR)) {
            return 0;
        }
        int cleared = 0;
        for (ServerPlayer target : targets) {
            cleared += clearDemonGrudge(context, target);
        }
        return cleared;
    }

    private static int spawnGuard(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.SPAWN_GUARD)) {
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayerOrException();
        ServerLevel level = player.serverLevel();
        // 生成点：光标所指方块的上方；未指向方块时退化为身前 2 格
        HitResult blockHit = player.pick(8.0D, 0.0F, false);
        BlockPos base = blockHit.getType() == HitResult.Type.BLOCK
                ? ((BlockHitResult) blockHit).getBlockPos().above()
                : player.blockPosition().relative(player.getDirection(), 2);

        CitySavedData data = CitySavedData.get(level);
        CitySavedData.Record record = findCityRecord(data, player.blockPosition());
        if (record == null) {
            record = findCityRecord(data, base);
        }
        if (record == null) {
            // 城防 AI 依赖真实城市档案，荒野无法绑定岗位
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_guard.no_city"));
            return 0;
        }

        WanderingCultivatorEntity npc = ModEntities.WANDERING_CULTIVATOR.get().create(level);
        if (npc == null) {
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_guard.failed"));
            return 0;
        }

        // 从目标点向上寻找可容纳实体的空间，避免卡进方块
        BlockPos at = null;
        for (int dy = 0; dy <= 3 && at == null; dy++) {
            BlockPos candidate = base.above(dy);
            npc.moveTo(candidate.getX() + 0.5D, candidate.getY(), candidate.getZ() + 0.5D,
                    player.getYRot(), 0.0F);
            if (level.noCollision(npc)) {
                at = candidate;
            }
        }
        if (at == null) {
            npc.discard();
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_guard.no_space"));
            return 0;
        }

        // 与城市人口系统生成守卫时相同的强制档案：凡人、人族
        CompoundTag tag = new CompoundTag();
        tag.putString("forcedRealmId", Realm.MORTAL.id());
        tag.putString("forcedSubStageId", SubStage.EARLY.id());
        tag.putString("forcedRaceId", "human");
        tag.putBoolean("forcedHumanForm", true);
        npc.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.COMMAND, null, tag);

        // 关键：在城市档案中新建一个守卫岗位，并让 NPC 的 UUID/持久数据与岗位一致。
        // CityDefense.member() 只认「城市档案岗位 + UUID 匹配」，否则 CityGuardGoal 永远不会启动
        CitySavedData.Slot slot = createCitySlot(record, "xdd_guard_", "guard",
                CityDefenseAccess.Role.SENTRY, at, player.getDirection());
        if (slot == null) {
            npc.discard();
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_guard.failed"));
            return 0;
        }
        record.slots.put(slot.id, slot);
        data.setDirty();

        npc.setUUID(slot.uuid);
        long seed = record.seed ^ slot.uuid.getLeastSignificantBits();
        CompoundTag persistent = npc.getPersistentData();
        persistent.putString("City355Id", record.id);
        persistent.putString("City355Slot", slot.id);
        persistent.putString("City355Role", "guard");
        persistent.putString("City355Name", record.name);
        persistent.putLong("City355Seed", seed);
        persistent.putLong("City355Station", at.asLong());

        // 城市身份与守卫装备（玄绒甲、武器、盾），驻守范围 64 格与真实城卫一致
        npc.syncCityIdentity(CityRole.GUARD, record.name);
        CityDefense.configureGuard(npc, CityDefenseAccess.Role.SENTRY);
        npc.restrictTo(at, 64);
        // 凡人市民配置：清空随机功法，给初始功法与交易
        npc.initializeCityMortalProfile(seed);
        npc.setHealth(npc.getMaxHealth());

        // 绑定校验：member 为空说明档案未对上，回滚岗位，避免留下幽灵守卫
        if (CityDefense.member(npc) == null || !level.noCollision(npc) || !level.addFreshEntity(npc)) {
            record.slots.remove(slot.id);
            data.setDirty();
            npc.discard();
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_guard.failed"));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.xiaoxiang_cultivation_dddex.spawn_guard.done", npc.getDisplayName()), true);
        return 1;
    }

    private static int spawnResident(CommandContext<CommandSourceStack> context, String roleId)
            throws CommandSyntaxException {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.SPAWN_RESIDENT)) {
            return 0;
        }
        ServerPlayer player = context.getSource().getPlayerOrException();
        // 未指定职业时随机抽取一种民用职业；非法职业直接失败，不做任何世界改动
        CityRole role;
        if (roleId == null) {
            role = RESIDENT_ROLES[player.getRandom().nextInt(RESIDENT_ROLES.length)];
        } else {
            role = CityRole.byId(roleId);
            if (!role.isMortalResident() || role == CityRole.GUARD) {
                context.getSource().sendFailure(Component.translatable(
                        "command.xiaoxiang_cultivation_dddex.spawn_resident.bad_role", roleId));
                return 0;
            }
        }

        ServerLevel level = player.serverLevel();
        // 生成点：光标所指方块的上方；未指向方块时退化为身前 2 格
        HitResult blockHit = player.pick(8.0D, 0.0F, false);
        BlockPos base = blockHit.getType() == HitResult.Type.BLOCK
                ? ((BlockHitResult) blockHit).getBlockPos().above()
                : player.blockPosition().relative(player.getDirection(), 2);

        CitySavedData data = CitySavedData.get(level);
        CitySavedData.Record record = findCityRecord(data, player.blockPosition());
        if (record == null) {
            record = findCityRecord(data, base);
        }
        if (record == null) {
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_resident.no_city"));
            return 0;
        }

        WanderingCultivatorEntity npc = ModEntities.WANDERING_CULTIVATOR.get().create(level);
        if (npc == null) {
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_resident.failed"));
            return 0;
        }

        // 从目标点向上寻找可容纳实体的空间，避免卡进方块
        BlockPos at = null;
        for (int dy = 0; dy <= 3 && at == null; dy++) {
            BlockPos candidate = base.above(dy);
            npc.moveTo(candidate.getX() + 0.5D, candidate.getY(), candidate.getZ() + 0.5D,
                    player.getYRot(), 0.0F);
            if (level.noCollision(npc)) {
                at = candidate;
            }
        }
        if (at == null) {
            npc.discard();
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_guard.no_space"));
            return 0;
        }

        // 与城市人口系统生成居民时相同的强制档案：凡人、人族
        CompoundTag tag = new CompoundTag();
        tag.putString("forcedRealmId", Realm.MORTAL.id());
        tag.putString("forcedSubStageId", SubStage.EARLY.id());
        tag.putString("forcedRaceId", "human");
        tag.putBoolean("forcedHumanForm", true);
        npc.finalizeSpawn(level, level.getCurrentDifficultyAt(at), MobSpawnType.COMMAND, null, tag);

        // 居民游荡 AI 依赖 CityDefense.member()：必须新建真实岗位并让 UUID 与档案一致
        CitySavedData.Slot slot = createCitySlot(record, "xdd_resident_", role.id(),
                CityDefenseAccess.Role.CIVILIAN, at, player.getDirection());
        if (slot == null) {
            npc.discard();
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_resident.failed"));
            return 0;
        }
        record.slots.put(slot.id, slot);
        data.setDirty();

        npc.setUUID(slot.uuid);
        long seed = record.seed ^ slot.uuid.getLeastSignificantBits();
        CompoundTag persistent = npc.getPersistentData();
        persistent.putString("City355Id", record.id);
        persistent.putString("City355Slot", slot.id);
        persistent.putString("City355Role", role.id());
        persistent.putString("City355Name", record.name);
        persistent.putLong("City355Seed", seed);
        persistent.putLong("City355Station", at.asLong());

        // 身份与居民配置，与 CityPopulation.spawn 的普通居民分支保持一致
        npc.syncCityIdentity(role, record.name);
        npc.setMorality(0);
        npc.setPersistenceRequired();
        npc.restrictTo(at, 10);
        npc.initializeCityMortalProfile(seed);
        npc.getInventory().clearContent();
        for (EquipmentSlot equipment : EquipmentSlot.values()) {
            npc.setItemSlot(equipment, ItemStack.EMPTY);
        }
        for (ItemStack stack : CityTrades.initialStock(role, seed)) {
            npc.getInventory().addItem(stack);
        }
        CityDefense.configureGuard(npc, CityDefenseAccess.Role.CIVILIAN);
        npc.regenerateOffers();
        npc.setHealth(npc.getMaxHealth());

        // 绑定校验失败时回滚岗位，避免留下幽灵居民
        if (CityDefense.member(npc) == null || !level.noCollision(npc) || !level.addFreshEntity(npc)) {
            record.slots.remove(slot.id);
            data.setDirty();
            npc.discard();
            context.getSource().sendFailure(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.spawn_resident.failed"));
            return 0;
        }
        // 标记岗位已生成，避免重载后人口系统在同一岗位重复生成
        slot.spawned = true;
        data.setDirty();
        Component identity = role.identity(record.name);
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.xiaoxiang_cultivation_dddex.spawn_resident.done",
                npc.getDisplayName(), identity), true);
        return 1;
    }

    private static CitySavedData.Record findCityRecord(CitySavedData data, BlockPos pos) {
        for (CitySavedData.Record record : data.records()) {
            if (record.bounds.contains(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)) {
                return record;
            }
        }
        return null;
    }

    private static CitySavedData.Slot createCitySlot(CitySavedData.Record record, String idPrefix,
            String occupation, CityDefenseAccess.Role role, BlockPos station, Direction facing) {
        String slotId = idPrefix + UUID.randomUUID();
        try {
            // Slot 构造器为包内可见；岗位 UUID 由 (城市档案 id + 岗位 id) 确定性派生
            Constructor<CitySavedData.Slot> ctor = CitySavedData.Slot.class.getDeclaredConstructor(
                    String.class, String.class, String.class, CityDefenseAccess.Role.class,
                    BlockPos.class, BlockPos.class, String.class, Direction.class, boolean.class, List.class);
            ctor.setAccessible(true);
            return ctor.newInstance(record.id, slotId, occupation, role,
                    station, null, "", facing, false, List.of());
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static int clearRemains(CommandContext<CommandSourceStack> context, ServerPlayer player) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.CLEAR_REMAINS)) {
            return 0;
        }
        ServerLevel level = player.serverLevel();
        // ChunkMap.getChunks 是 protected，改为遍历在线玩家周边已加载 chunk（去重）
        Set<Long> scanned = new HashSet<>();
        int removed = 0;
        int radius = 8;
        for (ServerPlayer viewer : level.players()) {
            int centerX = viewer.chunkPosition().x;
            int centerZ = viewer.chunkPosition().z;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    long key = ChunkPos.asLong(centerX + dx, centerZ + dz);
                    if (!scanned.add(key)) {
                        continue;
                    }
                    // getChunkNow 只返回已加载 chunk，不会触发同步加载
                    LevelChunk chunk = level.getChunkSource().getChunkNow(centerX + dx, centerZ + dz);
                    if (chunk == null) {
                        continue;
                    }
                    // 先收集后删除，避免边遍历边改方块
                    List<BlockPos> bones = new ArrayList<>();
                    for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                        if (entry.getValue() instanceof BoneRemainsBlockEntity) {
                            bones.add(entry.getKey());
                        }
                    }
                    for (BlockPos pos : bones) {
                        BlockState state = level.getBlockState(pos);
                        // 先清空骸骨容器：BoneBlock.onRemove 会调用 Containers.dropContents，
                        // 不清空的话 removeBlock 会把里面的物品变成掉落物
                        if (level.getBlockEntity(pos) instanceof BoneRemainsBlockEntity remains) {
                            remains.clearContent();
                        }
                        // 顺带清理骸骨 FACING 方向的配对骷髅头颅
                        BlockPos headPos = pos.relative(state.getValue(HorizontalDirectionalBlock.FACING));
                        if (level.getBlockState(headPos).is(Blocks.SKELETON_SKULL)) {
                            level.removeBlock(headPos, false);
                        }
                        level.removeBlock(pos, false);
                        removed++;
                    }
                }
            }
        }
        int finalRemoved = removed;
        if (removed == 0) {
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.clear_remains.none"), false);
        } else {
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.clear_remains.done", finalRemoved), true);
        }
        return removed;
    }

    private static int clearBarrier(CommandContext<CommandSourceStack> context, ServerPlayer player, int radius) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.CLEAR_BARRIER)) {
            return 0;
        }
        ServerLevel level = player.serverLevel();
        BlockPos center = player.blockPosition();
        ActiveDomeIndex index = ActiveDomeIndex.get(level);
        Block barrier = ModBlocks.SECT_PROTECTION_BARRIER.get();

        // 先清理失效穹顶记录：核心区块已加载、但阵盘已消失/未激活/身份不匹配
        int staleDomes = 0;
        int unloadedDomes = 0;
        double maxDistSqr = (double) radius * 16.0 * radius * 16.0;
        for (ActiveDomeIndex.Dome dome : List.copyOf(index.all())) {
            BlockPos core = dome.core();
            if (core.distSqr(center) > maxDistSqr) {
                continue;
            }
            LevelChunk coreChunk = level.getChunkSource().getChunkNow(core.getX() >> 4, core.getZ() >> 4);
            if (coreChunk == null) {
                unloadedDomes++;
                continue;
            }
            BlockState coreState = level.getBlockState(core);
            if (coreState.getBlock() instanceof FormationCorePlateBlock) {
                BlockEntity blockEntity = level.getBlockEntity(core);
                if (blockEntity == null) {
                    // 方块实体尚未加载，无法判断，先跳过避免误删
                    continue;
                }
                if (blockEntity instanceof FormationCorePlateBlockEntity plate
                        && plate.isActive()
                        && plate.transportId().equals(dome.identity())) {
                    continue;
                }
                index.remove(level, core);
                staleDomes++;
            } else {
                index.remove(level, core);
                staleDomes++;
            }
        }

        // 立即清扫已加载区块中的孤儿屏障，单次最多 2048 颗，避免一次改块造成卡顿
        final int maxRemove = 2048;
        int removedNow = 0;
        int skippedActive = 0;
        int scannedChunks = 0;
        int unloadedChunks = 0;
        boolean limitHit = false;
        ChunkPos chunkPos = player.chunkPosition();
        outer:
        for (int cx = chunkPos.x - radius; cx <= chunkPos.x + radius; cx++) {
            for (int cz = chunkPos.z - radius; cz <= chunkPos.z + radius; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    unloadedChunks++;
                    continue;
                }
                scannedChunks++;
                LevelChunkSection[] sections = chunk.getSections();
                int minY = level.getMinBuildHeight();
                for (int sectionIndex = 0; sectionIndex < sections.length; sectionIndex++) {
                    LevelChunkSection section = sections[sectionIndex];
                    // 先用调色板判断 section 是否含屏障，避免逐格扫描空 section
                    if (section == null || section.hasOnlyAir()
                            || !section.getStates().maybeHas(state -> state.is(barrier))) {
                        continue;
                    }
                    int baseY = minY + (sectionIndex << 4);
                    for (int ly = 0; ly < 16; ly++) {
                        for (int lz = 0; lz < 16; lz++) {
                            for (int lx = 0; lx < 16; lx++) {
                                BlockState state = section.getBlockState(lx, ly, lz);
                                if (!state.is(barrier)) {
                                    continue;
                                }
                                BlockPos pos = new BlockPos((cx << 4) + lx, baseY + ly, (cz << 4) + lz);
                                // 仍属于活阵的屏障一律保留，判定与 DomeShellScheduler 一致
                                if (index.onSurface(pos, 1) != null) {
                                    skippedActive++;
                                    continue;
                                }
                                if (removedNow >= maxRemove) {
                                    limitHit = true;
                                    break outer;
                                }
                                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                                removedNow++;
                            }
                        }
                    }
                }
            }
        }

        // 清扫上限之外的孤儿屏障交给原版逐 tick 拆除队列
        DomeShellScheduler.auditNear(level, center, radius * 16);

        final int finalRemoved = removedNow;
        final int finalSkipped = skippedActive;
        final int finalStale = staleDomes;
        final int finalScanned = scannedChunks;
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.xiaoxiang_cultivation_dddex.clear_barrier.done",
                finalRemoved, finalSkipped, finalStale, finalScanned), true);
        if (unloadedChunks > 0) {
            final int finalUnloaded = unloadedChunks;
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.clear_barrier.unloaded", finalUnloaded), false);
        }
        if (unloadedDomes > 0) {
            final int finalUnloadedDomes = unloadedDomes;
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.clear_barrier.unloaded_domes", finalUnloadedDomes), false);
        }
        if (limitHit) {
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.clear_barrier.limit"), false);
        }
        return removedNow;
    }

    private static int clearPeaks(CommandContext<CommandSourceStack> context, ServerPlayer player, int radius) {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.CLEAR_PEAKS)) {
            return 0;
        }
        ServerLevel level = player.serverLevel();
        BlockPos center = player.blockPosition();
        FivePeaksLedger ledger = FivePeaksLedger.get(level);
        // 山峰外峰偏移 15、半径 5，额外加 32 格余量避免站在山脚时找不到记录
        double range = radius * 16.0 + 32.0;
        List<FivePeaksLedger.CastRecord> casts = ledger.castsNear(center, range);
        if (casts.isEmpty()) {
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.clear_peaks.none"), false);
            return 0;
        }

        // 单次改块上限，避免一次清理整座山造成主线程卡顿
        final int maxRemove = 4096;
        int removed = 0;
        int skipped = 0;
        int unloaded = 0;
        int processedCasts = 0;
        boolean limitHit = false;

        outer:
        for (FivePeaksLedger.CastRecord cast : casts) {
            processedCasts++;
            long[] positions = cast.positions();
            byte[] materials = cast.materials();
            boolean allLoaded = true;
            for (int index = 0; index < positions.length; index++) {
                if (removed >= maxRemove) {
                    limitHit = true;
                    break outer;
                }
                BlockPos pos = BlockPos.of(positions[index]);
                LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk == null) {
                    unloaded++;
                    allLoaded = false;
                    continue;
                }
                BlockState expected = FivePeaksLedger.stateFor(materials[index]);
                if (expected == null) {
                    continue;
                }
                // 只删除仍保持记录材质的方块，玩家改动过的位置一律跳过
                if (chunk.getBlockState(pos).equals(expected)) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), 18);
                    removed++;
                } else {
                    skipped++;
                }
            }
            if (allLoaded) {
                // 所有位置都已检查过，账本记录可以回收
                ledger.removeCast(cast.id());
            }
        }

        final int finalRemoved = removed;
        final int finalSkipped = skipped;
        final int finalCasts = processedCasts;
        context.getSource().sendSuccess(() -> Component.translatable(
                "command.xiaoxiang_cultivation_dddex.clear_peaks.done",
                finalRemoved, finalSkipped, finalCasts), true);
        if (unloaded > 0) {
            final int finalUnloaded = unloaded;
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.clear_peaks.unloaded", finalUnloaded), false);
        }
        if (limitHit) {
            context.getSource().sendSuccess(() -> Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.clear_peaks.limit", maxRemove), false);
        }
        return removed;
    }

    private static int addZhenyuan(
            CommandContext<CommandSourceStack> context, int amount, Collection<ServerPlayer> targets
    ) throws CommandSyntaxException {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.ZHENYUAN)) {
            return 0;
        }
        boolean notifyTarget = targets != null;
        Collection<ServerPlayer> resolved = notifyTarget
                ? targets
                : List.of(context.getSource().getPlayerOrException());
        int applied = 0;
        for (ServerPlayer target : resolved) {
            Optional<CultivationData> optional = CultivationCapability.get(target);
            if (optional.isEmpty()) {
                context.getSource().sendFailure(Component.translatable(
                        "command.xiaoxiang_cultivation_dddex.zhenyuan.no_data", target.getDisplayName()));
                continue;
            }
            CultivationData data = optional.get();
            int current = data.getUnallocatedZhenyuan();
            int next = (int) Math.min(Integer.MAX_VALUE, (long) current + amount);
            int actual = next - current;
            if (actual <= 0) {
                context.getSource().sendFailure(Component.translatable(
                        "command.xiaoxiang_cultivation_dddex.zhenyuan.max", target.getDisplayName()));
                continue;
            }
            data.setUnallocatedZhenyuan(next);
            CapabilityEvents.syncToClient(target);
            if (notifyTarget) {
                target.sendSystemMessage(Component.translatable(
                        "command.xiaoxiang_cultivation_dddex.zhenyuan.notify", actual, next));
            }
            context.getSource().sendSuccess(
                    () -> Component.translatable("command.xiaoxiang_cultivation_dddex.zhenyuan.add",
                            target.getDisplayName(), actual, next),
                    true);
            applied++;
        }
        return applied;
    }

    private static DemonResult clearDemonGrudge(ServerPlayer player) {
        MinecraftServer server = player.server;
        DemonSiegeData data = DemonSiegeData.get(server);
        UUID playerId = player.getUUID();
        boolean hadGrudge = data.grudges.containsKey(playerId);
        // 清个人妖族记仇 + DEMON_HATRED 效果
        DemonHatredHandler.consumeOrdinary(player);

        int ended = 0;
        int left = 0;
        for (DemonSiegeData.Campaign campaign : data.campaigns.values()) {
            if (campaign.phase == DemonSiegeData.Phase.ENDED) {
                continue;
            }
            boolean instigator = campaign.target != null
                    && campaign.target.hasUUID("Instigator")
                    && playerId.equals(campaign.target.getUUID("Instigator"));
            boolean killer = campaign.killers.contains(playerId);
            if (!instigator && !killer) {
                continue;
            }
            if (instigator) {
                endCampaign(server, data, campaign, playerId);
                ended++;
            } else {
                // 只是参战者：退出该战役，不结束他人的攻城
                campaign.killers.remove(playerId);
                left++;
            }
        }
        if (ended > 0 || left > 0) {
            data.setDirty();
        }
        DemonHatredHandler.refresh(player);
        return new DemonResult(hadGrudge, ended, left);
    }

    private static void endCampaign(
            MinecraftServer server, DemonSiegeData data, DemonSiegeData.Campaign campaign, UUID playerId
    ) {
        campaign.phase = DemonSiegeData.Phase.ENDED;
        for (DemonSiegeData.Unit unit : data.units.values()) {
            if (unit.battleId.equals(campaign.battleId)) {
                unit.retreat = true;
            }
        }
        campaign.killers.remove(playerId);
        DemonSiegeCensus.forget(campaign);
        DemonSiegeTickets.release(server, "camp:" + campaign.battleId);
        DemonSiegeTickets.release(server, "front:" + campaign.battleId);
        Entity commander = findEntity(server, campaign.leaderId);
        if (commander != null) {
            DemonSiegeAlliance.clear(commander);
        }
    }

    private static Entity findEntity(MinecraftServer server, UUID id) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(id);
            if (entity != null) {
                return entity;
            }
        }
        return null;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> daoSetNode(String id, FoundationDao dao) {
        return Commands.literal(id)
                .executes(context -> setFoundationDao(context, dao, null))
                .then(Commands.argument("targets", EntityArgument.players())
                        .executes(context -> setFoundationDao(context, dao, EntityArgument.getPlayers(context, "targets"))));
    }

    private static int showSelfFoundationDao(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.FOUNDATION_DAO)) {
            return 0;
        }
        return showFoundationDao(context, context.getSource().getPlayerOrException());
    }

    private static int showTargetsFoundationDao(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.FOUNDATION_DAO)) {
            return 0;
        }
        int shown = 0;
        for (ServerPlayer target : EntityArgument.getPlayers(context, "targets")) {
            shown += showFoundationDao(context, target);
        }
        return shown;
    }

    private static int showFoundationDao(CommandContext<CommandSourceStack> context, ServerPlayer target) {
        Optional<CultivationData> optional = CultivationCapability.get(target);
        if (optional.isEmpty()) {
            context.getSource().sendFailure(
                    Component.translatable("command.xiaoxiang_cultivation_dddex.foundation_dao.no_data", target.getDisplayName()));
            return 0;
        }
        Component daoName = Component.translatable(optional.get().getFoundationDao().translationKey());
        context.getSource().sendSuccess(
                () -> Component.translatable("command.xiaoxiang_cultivation_dddex.foundation_dao.get",
                        target.getDisplayName(), daoName),
                false);
        return 1;
    }

    private static int setFoundationDao(
            CommandContext<CommandSourceStack> context, FoundationDao dao, Collection<ServerPlayer> targets
    ) throws CommandSyntaxException {
        if (!FeatureGuard.allow(context.getSource(), XddFeature.FOUNDATION_DAO)) {
            return 0;
        }
        boolean notifyTarget = targets != null;
        Collection<ServerPlayer> resolved = notifyTarget
                ? targets
                : List.of(context.getSource().getPlayerOrException());
        int applied = 0;
        for (ServerPlayer target : resolved) {
            if (applyFoundationDao(context, target, dao, notifyTarget)) {
                applied++;
            }
        }
        return applied;
    }

    private static boolean applyFoundationDao(
            CommandContext<CommandSourceStack> context, ServerPlayer target, FoundationDao dao, boolean notifyTarget
    ) {
        Optional<CultivationData> optional = CultivationCapability.get(target);
        if (optional.isEmpty()) {
            context.getSource().sendFailure(
                    Component.translatable("command.xiaoxiang_cultivation_dddex.foundation_dao.no_data", target.getDisplayName()));
            return false;
        }
        CultivationData data = optional.get();
        if (data.getRealm().ordinal() < Realm.FOUNDATION_BUILDING.ordinal()) {
            context.getSource().sendFailure(
                    Component.translatable("command.xiaoxiang_cultivation_dddex.foundation_dao.too_low", target.getDisplayName()));
            return false;
        }
        data.setFoundationDao(dao);
        CapabilityEvents.syncToClient(target);
        Component daoName = Component.translatable(dao.translationKey());
        context.getSource().sendSuccess(
                () -> Component.translatable("command.xiaoxiang_cultivation_dddex.foundation_dao.set",
                        target.getDisplayName(), daoName),
                true);
        if (notifyTarget) {
            target.sendSystemMessage(Component.translatable(
                    "command.xiaoxiang_cultivation_dddex.foundation_dao.notify", daoName));
        }
        if (data.getRealm().ordinal() > Realm.FOUNDATION_BUILDING.ordinal()) {
            context.getSource().sendSuccess(
                    () -> Component.translatable(
                            "command.xiaoxiang_cultivation_dddex.foundation_dao.golden_core_warning",
                            target.getDisplayName()),
                    false);
        }
        return true;
    }

    private record DemonResult(boolean hadGrudge, int ended, int left) {
    }
}
