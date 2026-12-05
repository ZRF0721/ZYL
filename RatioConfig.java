package com.bwgratio.config;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 配置文件：config/bwg-terrain-ratio.json
 *
 * <p>字段名用 Gson 的 LOWER_CASE_WITH_UNDERSCORES 策略，所以 Java 里的 bwgShare 对应 json 的 bwg_share。
 */
public final class RatioConfig {

	public static final String FILE_NAME = "bwg-terrain-ratio.json";

	private static final Gson GSON = new GsonBuilder()
			.setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
			.setPrettyPrinting()
			.disableHtmlEscaping()
			.create();

	private static final String DEFAULT_JSON = """
			{
			  "_readme": [
			    "BWG Terrain Ratio —— 控制 BWG(Oh The Biomes We've Gone) 地形与原版地形的生成比例。",
			    "",
			    "bwg_share: BWG 地形占主世界地表面积的比例，取值 0.0 ~ 1.0。",
			    "           0.3 = 约 30% 是 BWG 地形，剩下 70% 是原版地形；0 = 纯原版；1 = 几乎全是 BWG。",
			    "           注意这是『大块区域』的比例，BWG 和原版是成片分布的，不是逐方块混合。",
			    "namespaces: 算作 BWG 的命名空间。其它 region（原版、其它群系 mod）会按各自原有比例平分剩下的份额。",
			    "per_region_multipliers: 可选，BWG 内部各个 region 的权重倍数（1.0 = 不变，2.0 = 出现面积翻倍）。",
			    "                        例：{\\"biomeswevegone:region_0\\": 2.0}",
			    "precision: 权重换算用的总权重，默认 10000 已经足够精确，一般不用改。",
			    "log_weights: 进入世界时是否在日志里打印『原始权重 -> 新权重』的表格，方便确认效果。"
			  ],
			  "enabled": true,
			  "bwg_share": 0.3,
			  "namespaces": [
			    "biomeswevegone"
			  ],
			  "per_region_multipliers": {},
			  "precision": 10000,
			  "log_weights": true
			}
			""";

	/** 是否启用。关掉后完全不改任何权重。 */
	public boolean enabled = true;

	/** BWG 地形占主世界地表的比例，0.0 ~ 1.0。 */
	public double bwgShare = 0.3;

	/** 视为 BWG 的命名空间。 */
	public List<String> namespaces = new ArrayList<>(List.of("biomeswevegone"));

	/** BWG 内部各 region 的权重倍数（1.0 = 原始权重），键形如 biomeswevegone:region_0。 */
	public Map<String, Double> perRegionMultipliers = new LinkedHashMap<>();

	/** 权重换算的总量。 */
	public int precision = 10000;

	/** 是否打印权重表。 */
	public boolean logWeights = true;

	public static RatioConfig load(Path file, Logger logger) {
		try {
			if (!Files.exists(file)) {
				Path parent = file.getParent();
				if (parent != null) {
					Files.createDirectories(parent);
				}
				Files.writeString(file, DEFAULT_JSON, StandardCharsets.UTF_8);
				logger.info("已生成默认配置文件 {}", file);
			}

			String json = Files.readString(file, StandardCharsets.UTF_8);
			RatioConfig config = GSON.fromJson(json, RatioConfig.class);
			if (config == null) {
				config = new RatioConfig();
			}
			config.sanitize(logger);
			return config;
		} catch (Exception e) {
			logger.error("读取配置 {} 失败，本次使用默认值", file, e);
			RatioConfig fallback = new RatioConfig();
			fallback.sanitize(logger);
			return fallback;
		}
	}

	/** 修正明显不合法的值，避免玩家手改配置写错后出现诡异结果。 */
	public void sanitize(Logger logger) {
		if (!Double.isFinite(bwgShare)) {
			logger.warn("bwg_share 不是有效数字，已改回 0.3");
			bwgShare = 0.3;
		}
		if (bwgShare > 1.0 && bwgShare <= 100.0) {
			logger.warn("bwg_share={} 看起来是百分数，已按 {}/100 处理（想写百分数也可以，但推荐 0.0~1.0）", bwgShare, bwgShare);
			bwgShare = bwgShare / 100.0;
		}
		if (bwgShare < 0.0) {
			bwgShare = 0.0;
		}
		if (bwgShare > 1.0) {
			bwgShare = 1.0;
		}

		if (precision < 100) {
			precision = 100;
		}
		if (precision > 1_000_000) {
			precision = 1_000_000;
		}

		if (namespaces == null) {
			namespaces = new ArrayList<>();
		}
		List<String> cleanedNamespaces = new ArrayList<>();
		for (String namespace : namespaces) {
			if (namespace == null) {
				continue;
			}
			String value = namespace.trim().toLowerCase(Locale.ROOT);
			if (!value.isEmpty() && !cleanedNamespaces.contains(value)) {
				cleanedNamespaces.add(value);
			}
		}
		if (cleanedNamespaces.isEmpty()) {
			logger.warn("namespaces 为空，已补上默认的 biomeswevegone");
			cleanedNamespaces.add("biomeswevegone");
		}
		namespaces = cleanedNamespaces;

		if (perRegionMultipliers == null) {
			perRegionMultipliers = new LinkedHashMap<>();
		}
		Map<String, Double> cleanedWeights = new LinkedHashMap<>();
		perRegionMultipliers.forEach((key, value) -> {
			if (key == null || value == null || !Double.isFinite(value) || value <= 0.0) {
				return;
			}
			cleanedWeights.put(key.trim().toLowerCase(Locale.ROOT), value);
		});
		perRegionMultipliers = cleanedWeights;
	}
}
