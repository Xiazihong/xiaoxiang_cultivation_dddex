package com.dddex.xiaoxiang;

import com.dddex.xiaoxiang.config.XddConfig;
import com.dddex.xiaoxiang.network.XddNetwork;
import com.mojang.logging.LogUtils;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

@Mod(XiaoxiangCultivationDddex.MODID)
public class XiaoxiangCultivationDddex {
    public static final String MODID = "xiaoxiang_cultivation_dddex";
    private static final Logger LOGGER = LogUtils.getLogger();

    public XiaoxiangCultivationDddex() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, XddConfig.SPEC);
        XddNetwork.register();
        LOGGER.info("Xiaoxiang Cultivation DDDEX 附属模组已加载");
    }
}
