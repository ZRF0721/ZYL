package com.bwgratio;

import com.bwgratio.command.RatioCommand;
import com.bwgratio.config.RatioConfig;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * BWG Terrain Ratio
 *
 * <p>控制 Oh The Biomes We've Gone（BWG）地形与原版地形的生成比例。
 *
 * <p>实现思路：BWG 通过 TerraBlender 注册了 3 个主世界 region，TerraBlender 会在
 * {@code InitialLayer} 里按 {@code Region.getWeight()} 做加权随机，为每个坐标挑选
 * 一套 biome 参数表（RTree）。因此只要按目标比例改写各 region 的权重，
 * 就能控制「BWG 地形占多大面积」。
 */
public class BwgTerrainRatio implements ModInitializer {

	public static final String MOD_ID = "bwg_terrain_ratio";

	public static final Logger LOGGER = LoggerFactory.getLogger("BWG Terrain Ratio");

	private static volatile RatioConfig config = new RatioConfig();

	public static RatioConfig config() {
		return config;
	}

	public static void setConfig(RatioConfig newConfig) {
		config = newConfig;
	}

	@Override
	public void onInitialize() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve(RatioConfig.FILE_NAME);
		setConfig(RatioConfig.load(file, LOGGER));

		RatioCommand.register();

		RatioConfig cfg = config();
		LOGGER.info("BWG Terrain Ratio 已加载：enabled={}, bwg_share={}, 配置文件={}", cfg.enabled, cfg.bwgShare, file);
	}
}
