package com.dddex.xiaoxiang.config;

import com.dddex.xiaoxiang.XiaoxiangCultivationDddex;
import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import net.minecraftforge.fml.loading.FMLPaths;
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

    public static final ForgeConfigSpec.ConfigValue<Integer> CORPSE_DECAY_SECONDS;
    public static final ForgeConfigSpec.ConfigValue<Integer> DISTURBED_DECAY_SECONDS;
    public static final ForgeConfigSpec.ConfigValue<Integer> BONE_RECLAIM_SECONDS;

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final List<String> VERSION_PATH = List.of("meta", "configVersion");
    private static final Map<XddFeature, ForgeConfigSpec.BooleanValue> VALUES =
            new EnumMap<>(XddFeature.class);

    /** 已加载的配置文件句柄，供兜底轮询使用。 */
    private static volatile ModConfig activeConfig;

    /** 上次记录的文件时间戳（修改时间 + 大小）。 */
    private static long lastFileStamp;

    private static int pollTicks;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();

        builder.comment(
                "命令开关（默认全部开启）。",
                "关闭后对应命令不再出现在 /xdd 帮助中；命令仍注册，直接执行会提示“该功能已被配置文件禁用”。",
                "修改后立即生效（Forge 会自动监听配置文件变化）。"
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
                "多人游戏下客户端与服务端各自读取本地配置；修改后立即生效。"
        ).push("features");
        for (XddFeature feature : XddFeature.values()) {
            if (!"features".equals(feature.category())) {
                continue;
            }
            builder.comment(feature.comment());
            VALUES.put(feature, builder.define(feature.configKey(), true));
        }
        builder.pop();

        builder.comment(
                "尸体化骨与骸骨回收时间（单位：秒，按现实时间计算，20 tick = 1 秒）。",
                "只影响时间，不改变化骨产物、战利品与骸骨内容；修改后立即生效。"
        ).push("decay");
        builder.comment(
                "正常尸体（战利品未被翻动）化为骸骨的时间。",
                "默认 900 秒（15 分钟）；范围：大于等于 1 秒、小于等于 86400 秒，超出范围按默认值处理。"
        );
        CORPSE_DECAY_SECONDS = builder.define("corpseDecaySeconds", 900);
        builder.comment(
                "战利品被翻动过的尸体化为骸骨的时间。",
                "默认 180 秒（3 分钟）；范围：大于等于 1 秒、小于等于 86400 秒，超出范围按默认值处理。",
                "原版会按 4 倍速推进，这里按填写的秒数精确计算。"
        );
        DISTURBED_DECAY_SECONDS = builder.define("disturbedDecaySeconds", 180);
        builder.comment(
                "骸骨（含配对头颅）自动回收时间。",
                "默认 120 秒（2 分钟）；范围：大于等于 0 秒、小于等于 86400 秒，超出范围按默认值处理。",
                "到期后清空骸骨内容并移除方块，与 /xdd clearRemains 行为一致。",
                "设为 0 表示关闭骸骨自动回收。"
        );
        BONE_RECLAIM_SECONDS = builder.define("boneReclaimSeconds", 120);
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

    /** 正常尸体化为骸骨的时间（秒）。 */
    public static int corpseDecaySeconds() {
        return intValue(CORPSE_DECAY_SECONDS, 900, 1, 86400);
    }

    /** 战利品被翻动过的尸体化为骸骨的时间（秒）。 */
    public static int disturbedDecaySeconds() {
        return intValue(DISTURBED_DECAY_SECONDS, 180, 1, 86400);
    }

    /** 骸骨自动回收时间（秒）；0 表示关闭。 */
    public static int boneReclaimSeconds() {
        return intValue(BONE_RECLAIM_SECONDS, 120, 0, 86400);
    }

    /**
     * 读取整型配置；配置未加载、读取异常或取值越界时按默认值处理，
     * 保证错误配置不会影响功能运行。
     */
    private static int intValue(ForgeConfigSpec.ConfigValue<Integer> value, int fallback, int min, int max) {
        if (!SPEC.isLoaded()) {
            return fallback;
        }
        try {
            Integer current = value.get();
            return current == null || current < min || current > max ? fallback : current;
        } catch (RuntimeException e) {
            return fallback;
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
        activeConfig = config;
        CommentedConfig data = config.getConfigData();
        if (data == null) {
            return;
        }
        int stored = CONFIG_VERSION;
        Object raw = data.get(VERSION_PATH);
        if (raw instanceof Number number) {
            stored = number.intValue();
        }
        boolean corrected = validateDecayValues(data, config.getFileName());
        if (stored == CONFIG_VERSION) {
            if (corrected) {
                save(config);
            }
            return;
        }
        if (stored > CONFIG_VERSION) {
            LOGGER.warn("配置文件 {} 的结构版本 {} 高于当前附属支持的 {}，已保留原配置不做降级。",
                    config.getFileName(), stored, CONFIG_VERSION);
            if (corrected) {
                save(config);
            }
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

    /** 任一时间配置非法（类型错误、越界）时恢复默认值，并写回文件。 */
    private static boolean validateDecayValues(CommentedConfig data, String fileName) {
        boolean corrected = resetInvalidValue(data, List.of("decay", "corpseDecaySeconds"), 900, 1, 86400);
        corrected |= resetInvalidValue(data, List.of("decay", "disturbedDecaySeconds"), 180, 1, 86400);
        corrected |= resetInvalidValue(data, List.of("decay", "boneReclaimSeconds"), 120, 0, 86400);
        if (corrected) {
            LOGGER.warn("配置文件 {} 中存在非法的时间配置，已恢复为默认值。", fileName);
        }
        return corrected;
    }

    private static boolean resetInvalidValue(CommentedConfig data, List<String> path,
                                             int defaultValue, int min, int max) {
        Object value = data.get(path);
        if (value instanceof Number number) {
            long current = number.longValue();
            if (current >= min && current <= max) {
                return false;
            }
        }
        data.set(path, defaultValue);
        return true;
    }

    private static void save(ModConfig config) {
        try {
            config.save();
        } catch (RuntimeException e) {
            LOGGER.warn("保存配置文件 {} 失败", config.getFileName(), e);
        }
    }

    /**
     * 兜底检查配置文件是否被外部修改；每 40 tick（约 2 秒）执行一次文件属性读取。
     *
     * <p>仅在时间戳变化时重新加载，正常游戏过程中没有额外开销。
     */
    public static synchronized void pollFileChange() {
        if (!SPEC.isLoaded()) {
            return;
        }
        if (++pollTicks % 40 != 0) {
            return;
        }
        ModConfig config = activeConfig;
        if (config == null) {
            return;
        }
        Path path = FMLPaths.CONFIGDIR.get().resolve(config.getFileName());
        long stamp = fileStamp(path);
        if (stamp == Long.MIN_VALUE) {
            return;
        }
        if (lastFileStamp == 0L) {
            lastFileStamp = stamp;
            return;
        }
        if (stamp == lastFileStamp) {
            return;
        }
        reload(config);
        long afterReload = fileStamp(path);
        lastFileStamp = afterReload == Long.MIN_VALUE ? stamp : afterReload;
    }

    private static void reload(ModConfig config) {
        if (!(config.getConfigData() instanceof CommentedFileConfig fileConfig)) {
            return;
        }
        try {
            fileConfig.load();
            if (!SPEC.isCorrect(fileConfig)) {
                SPEC.correct(fileConfig);
                fileConfig.save();
            }
            SPEC.afterReload();
            upgrade(config);
            LOGGER.info("检测到配置文件 {} 发生变化，已自动重新加载。", config.getFileName());
        } catch (RuntimeException e) {
            LOGGER.warn("自动重新加载配置文件 {} 失败", config.getFileName(), e);
        }
    }

    private static long fileStamp(Path path) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
            return attributes.lastModifiedTime().toMillis() * 1_000_003L + attributes.size();
        } catch (IOException e) {
            return Long.MIN_VALUE;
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
