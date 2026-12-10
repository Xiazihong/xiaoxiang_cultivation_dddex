package com.dddex.xiaoxiang.config;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.electronwill.nightconfig.core.CommentedConfig;
import com.mojang.logging.LogUtils;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import org.slf4j.Logger;

/**
 * 附属模组配置文件（config/xiaoxiang_cultivation_dddex-common.toml）。
 *
 * <p>使用 COMMON 类型：客户端与服务端都会加载，命令、事件与 Mixin 均可读取。
 * 所有开关默认开启，升级后行为与原版本一致。
 *
 * <p>旧配置升级说明：
 * <ul>
 *   <li>Forge 加载时会按当前 spec 自动补齐缺失键、更新注释、清理已删除功能的键，
 *       合法值（包括关闭状态的开关）保持不变；</li>
 *   <li>spec 无法表达的“键改名/移动”由 {@link #migrate(int, CommentedConfig)} 处理，
 *       通过 {@code [meta] configVersion} 判断是否需要迁移。</li>
 * </ul>
 */
@Mod.EventBusSubscriber(modid = XiaoxiangCultivationDddex.MODID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class XddConfig {
    /** 当前配置结构版本；新增、改名或删除配置项时递增。 */
    public static final int CONFIG_VERSION = 1;

    public static final ForgeConfigSpec SPEC;

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<String> VERSION_PATH = List.of("meta", "configVersion");
    private static final Map<XddFeature, ForgeConfigSpec.BooleanValue> VALUES =
            new EnumMap<>(XddFeature.class);

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment(
                "命令开关（默认全部开启）。",
                "关闭后对应命令不再出现在 /xdd 帮助中；命令仍注册，直接执行会提示“该功能已被配置文件禁用”。",
                "修改后需重新加载配置或重启游戏生效。"
        ).push("commands");
        for (XddFeature feature : XddFeature.values()) {
            if (!"commands".equals(feature.category())) {
                continue;
            }
            builder.comment(feature.comment());
            VALUES.put(feature, builder.define(feature.configKey(), true));
        }
        builder.pop();

        builder.comment(
                "功能开关（默认全部开启）。",
                "关闭后对应自动行为恢复原模组表现，影响事件处理器、界面入口与 Mixin 注入点。",
                "多人游戏下客户端与服务端各自读取本地配置；修改后建议重启游戏。"
        ).push("features");
        for (XddFeature feature : XddFeature.values()) {
            if (!"features".equals(feature.category())) {
                continue;
            }
            builder.comment(feature.comment());
            VALUES.put(feature, builder.define(feature.configKey(), true));
        }
        builder.pop();

        builder.comment("配置元数据：由附属自动维护，通常无需手动修改。").push("meta");
        builder.comment(
                "配置结构版本。",
                "附属升级时会据此自动迁移旧配置：仅调整键名与注释，保留所有开关的当前值（原本关闭的仍保持关闭）。",
                "已删除功能的键会被自动清理；请勿手动修改此值。"
        ).define("configVersion", CONFIG_VERSION);
        builder.pop();

        SPEC = builder.build();
    }

    private XddConfig() {
    }

    /** 功能是否启用；配置尚未加载或读取失败时按启用处理，避免早期调用出错。 */
    public static boolean enabled(XddFeature feature) {
        if (!SPEC.isLoaded()) {
            return true;
        }
        ForgeConfigSpec.BooleanValue value = VALUES.get(feature);
        if (value == null) {
            return true;
        }
        try {
            return value.get();
        } catch (RuntimeException e) {
            return true;
        }
    }

    @SubscribeEvent
    public static void onConfigLoading(ModConfigEvent.Loading event) {
        upgrade(event.getConfig());
    }

    @SubscribeEvent
    public static void onConfigReloading(ModConfigEvent.Reloading event) {
        upgrade(event.getConfig());
    }

    /**
     * 旧配置升级入口。
     *
     * <p>Forge 在加载时已自动补齐缺失项、更新注释并清理已删除功能的键，且保留所有合法值；
     * 这里只补充处理 spec 无法表达的“键改名/移动”，并维护结构版本号。
     */
    private static void upgrade(ModConfig config) {
        if (config.getSpec() != SPEC) {
            return;
        }
        CommentedConfig data = config.getConfigData();
        if (data == null) {
            return;
        }
        int stored = CONFIG_VERSION;
        Object raw = data.get(VERSION_PATH);
        if (raw instanceof Number number) {
            stored = number.intValue();
        }
        if (stored == CONFIG_VERSION) {
            return;
        }
        if (stored > CONFIG_VERSION) {
            LOGGER.warn("配置文件 {} 的结构版本 {} 高于当前附属支持的 {}，已保留原配置不做降级。",
                    config.getFileName(), stored, CONFIG_VERSION);
            return;
        }
        migrate(stored, data);
        data.set(VERSION_PATH, CONFIG_VERSION);
        try {
            config.save();
            LOGGER.info("已升级配置文件 {}：结构版本 {} -> {}，现有开关值保持不变。",
                    config.getFileName(), stored, CONFIG_VERSION);
        } catch (RuntimeException e) {
            LOGGER.warn("保存升级后的配置文件 {} 失败", config.getFileName(), e);
        }
    }

    /**
     * 按旧版本号迁移“改名/移动”的键；已删除功能的键由 Forge 自动清理，无需在此处理。
     *
     * <p>新增版本时的写法示例：
     * <pre>
     * if (fromVersion &lt; 2) {
     *     Object old = data.remove(List.of("commands", "oldName"));
     *     if (old != null) {
     *         data.set(List.of("commands", "newName"), old);
     *     }
     * }
     * </pre>
     */
    private static void migrate(int fromVersion, CommentedConfig data) {
        // 版本 1 为初始版本，暂无需要迁移的键。
    }
}
